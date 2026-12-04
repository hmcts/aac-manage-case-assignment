package uk.gov.hmcts.reform.managecase.befta;

import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import uk.gov.hmcts.befta.BeftaMain;
import uk.gov.hmcts.befta.data.UserData;
import uk.gov.hmcts.befta.exception.FunctionalTestException;
import uk.gov.hmcts.befta.player.BackEndFunctionalTestScenarioContext;
import uk.gov.hmcts.reform.managecase.api.payload.CaseAssignedUserRole;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import static io.restassured.RestAssured.given;

public class CaseUsersCleanupHooks {

    private static final String CASE_USERS = "/case-users";
    private static final ThreadLocal<Map<String, CleanupCase>> CREATED_CASES =
        ThreadLocal.withInitial(LinkedHashMap::new);

    @Before(value = "@F-210", order = 0)
    public void initialiseCleanup() {
        CREATED_CASES.remove();
    }

    static Object registerCreatedCase(BackEndFunctionalTestScenarioContext caseContext) {
        var response = caseContext.getTestData().getActualResponse();
        Object caseId = response.getBody() == null ? null : response.getBody().get("id");
        if (response.getResponseCode() < 200 || response.getResponseCode() >= 300 || !(caseId instanceof Number)
            || !caseId.toString().matches("[0-9]{16}")) {
            throw new FunctionalTestException("Cannot register cleanup: case creation did not return a valid case ID");
        }

        BackEndFunctionalTestScenarioContext rootContext = caseContext;
        while (rootContext.getParentContext() != null) {
            rootContext = rootContext.getParentContext();
        }

        // Setup calls can authenticate users before the main scenario reaches request preparation.
        CREATED_CASES.get().put(caseId.toString(),
                               new CleanupCase(caseId.toString(), rootContext, caseContext.getTheInvokingUser()));
        return caseId;
    }

    @After(value = "@F-210", order = 0)
    public void removeCreatedCaseRoles() {
        List<Exception> failures = new ArrayList<>();
        try {
            if (CREATED_CASES.get().isEmpty()) {
                return;
            }
            String serviceToken = BeftaMain.getAdapter().getNewS2SToken("aac_manage_case_assignment");
            for (CleanupCase createdCase : CREATED_CASES.get().values()) {
                try {
                    cleanupCase(createdCase, serviceToken, failures);
                } catch (RuntimeException | ExecutionException exception) {
                    failures.add(new FunctionalTestException(
                        "Could not initialise cleanup for case " + createdCase.caseId(), exception
                    ));
                }
            }
        } finally {
            CREATED_CASES.remove();
        }
        if (!failures.isEmpty()) {
            FunctionalTestException failure = new FunctionalTestException("Case-user role cleanup failed");
            failures.forEach(failure::addSuppressed);
            throw failure;
        }
    }

    private static void cleanupCase(CleanupCase createdCase, String serviceToken, List<Exception> failures)
        throws ExecutionException {
        Map<String, UserData> usersById = new LinkedHashMap<>();
        Set<PreparedRole> preparedRoles = new LinkedHashSet<>();
        collectCleanupData(createdCase.rootContext(), createdCase.caseId(), usersById, preparedRoles);
        UserData cleanupUser = new UserData(requiredEnvironmentVariable("BEFTA_IDAM_CAA_USERNAME"),
                                            requiredEnvironmentVariable("BEFTA_IDAM_CAA_PASSWORD"));
        BeftaMain.getAdapter().authenticate(cleanupUser, "xuiwebapp");
        UserData creator = createdCase.creator();
        preparedRoles.add(new PreparedRole(creator.getId(), "[CREATOR]"));
        // Keep the creator's case access until all other users have been processed.
        usersById.remove(creator.getId());
        usersById.put(creator.getId(), creator);
        for (UserData user : usersById.values()) {
            try {
                List<CaseAssignedUserRole> assignments = preparedRoles.stream()
                    .filter(role -> user.getId().equals(role.userId()))
                    .map(role -> new CaseAssignedUserRole(createdCase.caseId(), role.userId(), role.caseRole()))
                    .toList();
                removeCaseRoles(createdCase.caseId(), user.getId(), cleanupUser, serviceToken, assignments);
            } catch (RuntimeException exception) {
                failures.add(new FunctionalTestException(
                    "Could not clean roles for case " + createdCase.caseId() + " and user " + user.getId(), exception
                ));
            }
        }
    }

    private static void collectCleanupData(BackEndFunctionalTestScenarioContext context, String caseId,
                                          Map<String, UserData> usersById, Set<PreparedRole> preparedRoles) {
        var data = context.getTestData();
        if (data != null) {
            for (UserData user : data.getUsers().values()) {
                if (user != null && user.getId() != null) {
                    usersById.put(user.getId(), user);
                }
            }
        }
        if (data != null && data.getUri() != null && data.getUri().endsWith(CASE_USERS)
            && ("POST".equals(data.getMethod()) || "DELETE".equals(data.getMethod()))
            && data.getRequest() != null && data.getRequest().getBody() != null
            && data.getRequest().getBody().get("case_users") instanceof List<?> assignments) {
            for (Object assignment : assignments) {
                if (assignment instanceof Map<?, ?> role && caseId.equals(String.valueOf(role.get("case_id")))
                    && role.get("user_id") instanceof String userId && !userId.isBlank()
                    && role.get("case_role") instanceof String caseRole && caseRole.matches("\\[.+]")) {
                    preparedRoles.add(new PreparedRole(userId, caseRole));
                }
            }
        }
        context.getChildContexts().values()
            .forEach(child -> collectCleanupData(child, caseId, usersById, preparedRoles));
    }

    private static void removeCaseRoles(String caseId, String userId, UserData cleanupUser, String serviceToken,
                                       List<CaseAssignedUserRole> assignments) {
        // Use Data Store directly so an AAC regression cannot prevent the recorded deletions.
        if (!assignments.isEmpty()) {
            requireOk(request(cleanupUser, serviceToken)
                .body(Map.of("case_users", assignments))
                .delete(CASE_USERS), "DELETE " + CASE_USERS);
        }

        // The cleanup account verifies deletion without requiring an assignee login.
        if (!getCaseRoles(caseId, userId, cleanupUser, serviceToken).isEmpty()) {
            throw new FunctionalTestException("Case-user roles remain after cleanup for case " + caseId);
        }
    }

    private static List<CaseAssignedUserRole> getCaseRoles(String caseId, String userId, UserData cleanupUser,
                                                         String serviceToken) {
        Response response = requireOk(request(cleanupUser, serviceToken)
            .body(Map.of("case_ids", List.of(caseId), "user_ids", List.of(userId)))
            .post(CASE_USERS + "/search"), "POST " + CASE_USERS + "/search");

        List<CaseAssignedUserRole> roles = response.jsonPath().getList("case_users", CaseAssignedUserRole.class);
        if (roles == null || roles.stream().anyMatch(role ->
            role == null || !caseId.equals(role.getCaseDataId()) || !userId.equals(role.getUserId())
                || role.getCaseRole() == null)) {
            throw new FunctionalTestException("Cleanup query returned unexpected case-user roles for case " + caseId);
        }
        return roles;
    }

    private static RequestSpecification request(UserData user, String serviceToken) {
        return given()
            .baseUri(requiredEnvironmentVariable("CCD_DATA_STORE_API_BASE_URL"))
            .contentType(ContentType.JSON)
            .header("Authorization", "Bearer " + user.getAccessToken())
            .header("ServiceAuthorization", serviceToken);
    }

    private static String requiredEnvironmentVariable(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new FunctionalTestException("Cannot initialise Data Store cleanup: " + name + " is not set");
        }
        return value;
    }

    private static Response requireOk(Response response, String operation) {
        if (response.statusCode() != 200) {
            throw new FunctionalTestException(
                "Data Store cleanup " + operation + " returned HTTP " + response.statusCode()
            );
        }
        return response;
    }

    private record CleanupCase(String caseId, BackEndFunctionalTestScenarioContext rootContext, UserData creator) {
    }

    private record PreparedRole(String userId, String caseRole) {
    }
}
