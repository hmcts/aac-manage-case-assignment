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
    private static final String CLEANUP_FEATURES = "@F-201 or @F-202 or @F-203 or @F-209";
    private static final ThreadLocal<Map<String, CleanupCase>> CREATED_CASES = new ThreadLocal<>();

    @Before(value = CLEANUP_FEATURES, order = 0)
    public void initialiseCleanup() {
        CREATED_CASES.set(new LinkedHashMap<>());
    }

    static Object registerCreatedCase(BackEndFunctionalTestScenarioContext caseContext) {
        var response = caseContext.getTestData().getActualResponse();
        Object caseId = response.getBody() == null ? null : response.getBody().get("id");
        if (!(caseId instanceof Number)) {
            throw new FunctionalTestException("Case creation did not return a numeric case ID");
        }
        // Shared creation fixtures also serve features that have not opted into cleanup.
        Map<String, CleanupCase> createdCases = CREATED_CASES.get();
        if (createdCases == null) {
            return caseId;
        }
        var data = caseContext.getTestData();
        if (response.getResponseCode() < 200 || response.getResponseCode() >= 300
            || !caseId.toString().matches("[0-9]{16}") || !"POST".equals(data.getMethod())
            || data.getUri() == null || !data.getUri().contains("/case-types/")
            || !data.getUri().endsWith("/cases")) {
            throw new FunctionalTestException("Cannot register cleanup: case creation did not return a valid case ID");
        }

        BackEndFunctionalTestScenarioContext rootContext = caseContext;
        while (rootContext.getParentContext() != null) {
            rootContext = rootContext.getParentContext();
        }

        // Setup calls can authenticate users before the main scenario reaches request preparation.
        createdCases.put(caseId.toString(),
                         new CleanupCase(caseId.toString(), rootContext, caseContext.getTheInvokingUser().getId()));
        return caseId;
    }

    @After(value = CLEANUP_FEATURES, order = 0)
    public void removeCreatedCaseRoles() throws ExecutionException {
        List<Exception> failures = new ArrayList<>();
        try {
            Map<String, CleanupCase> createdCases = CREATED_CASES.get();
            if (createdCases == null || createdCases.isEmpty()) {
                return;
            }
            RequestSpecification cleanupRequest = cleanupRequest();
            for (CleanupCase createdCase : createdCases.values()) {
                try {
                    cleanupCase(createdCase, cleanupRequest, failures);
                } catch (RuntimeException exception) {
                    failures.add(new FunctionalTestException(
                        "Could not complete cleanup for case " + createdCase.caseId(), exception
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

    private static void cleanupCase(CleanupCase createdCase, RequestSpecification cleanupRequest,
                                    List<Exception> failures) {
        Map<String, Set<String>> rolesByUser = new LinkedHashMap<>();
        collectPreparedRoles(createdCase.rootContext(), createdCase.caseId(), rolesByUser);
        if (createdCase.creatorId() != null && !createdCase.creatorId().isBlank()) {
            rolesByUser.computeIfAbsent(createdCase.creatorId(), ignored -> new LinkedHashSet<>()).add("[CREATOR]");
        }

        // Assignment and NoC endpoints can grant roles that are not explicit in a /case-users request.
        // Retain recorded roles as a fallback so a search failure cannot prevent all deletion attempts.
        try {
            getCaseRoles(createdCase.caseId(), cleanupRequest).forEach(role ->
                rolesByUser.computeIfAbsent(role.getUserId(), ignored -> new LinkedHashSet<>())
                    .add(role.getCaseRole()));
        } catch (RuntimeException exception) {
            failures.add(new FunctionalTestException(
                "Could not discover roles for case " + createdCase.caseId(), exception
            ));
        }

        for (var entry : rolesByUser.entrySet()) {
            try {
                List<CaseAssignedUserRole> assignments = entry.getValue().stream()
                    .map(role -> new CaseAssignedUserRole(createdCase.caseId(), entry.getKey(), role)).toList();
                requireOk(given().spec(cleanupRequest)
                    .body(Map.of("case_users", assignments))
                    .delete(CASE_USERS), "DELETE " + CASE_USERS);
            } catch (RuntimeException exception) {
                failures.add(new FunctionalTestException(
                    "Could not clean roles for case " + createdCase.caseId() + " and user " + entry.getKey(), exception
                ));
            }
        }

        if (!getCaseRoles(createdCase.caseId(), cleanupRequest).isEmpty()) {
            throw new FunctionalTestException("Case-user roles remain after cleanup for case " + createdCase.caseId());
        }
    }

    private static void collectPreparedRoles(BackEndFunctionalTestScenarioContext context, String caseId,
                                            Map<String, Set<String>> rolesByUser) {
        var data = context.getTestData();
        if (data != null && data.getUri() != null && data.getUri().endsWith(CASE_USERS)
            && ("POST".equals(data.getMethod()) || "DELETE".equals(data.getMethod()))
            && data.getRequest() != null && data.getRequest().getBody() != null
            && data.getRequest().getBody().get("case_users") instanceof List<?> assignments) {
            for (Object assignment : assignments) {
                if (assignment instanceof Map<?, ?> role && caseId.equals(String.valueOf(role.get("case_id")))
                    && role.get("user_id") instanceof String userId && !userId.isBlank()
                    && role.get("case_role") instanceof String caseRole && caseRole.matches("\\[.+]")) {
                    rolesByUser.computeIfAbsent(userId, ignored -> new LinkedHashSet<>()).add(caseRole);
                }
            }
        }
        context.getChildContexts().values()
            .forEach(child -> collectPreparedRoles(child, caseId, rolesByUser));
    }

    private static List<CaseAssignedUserRole> getCaseRoles(String caseId, RequestSpecification cleanupRequest) {
        Response response = requireOk(given().spec(cleanupRequest)
            .body(Map.of("case_ids", List.of(caseId), "user_ids", List.of()))
            .post(CASE_USERS + "/search"), "POST " + CASE_USERS + "/search");

        List<CaseAssignedUserRole> roles = response.jsonPath().getList("case_users", CaseAssignedUserRole.class);
        if (roles == null || roles.stream().anyMatch(role ->
            role == null || !caseId.equals(role.getCaseDataId())
                || role.getUserId() == null || role.getUserId().isBlank()
                || role.getCaseRole() == null || role.getCaseRole().isBlank())) {
            throw new FunctionalTestException("Cleanup query returned unexpected case-user roles for case " + caseId);
        }
        return roles;
    }

    private static RequestSpecification cleanupRequest() throws ExecutionException {
        UserData user = new UserData(requiredEnvironmentVariable("BEFTA_IDAM_CAA_USERNAME"),
                                     requiredEnvironmentVariable("BEFTA_IDAM_CAA_PASSWORD"));
        BeftaMain.getAdapter().authenticate(user, "xuiwebapp");
        return given()
            .baseUri(requiredEnvironmentVariable("CCD_DATA_STORE_API_BASE_URL"))
            .contentType(ContentType.JSON)
            .header("Authorization", "Bearer " + user.getAccessToken())
            .header("ServiceAuthorization", BeftaMain.getAdapter().getNewS2SToken("aac_manage_case_assignment"));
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

    private record CleanupCase(String caseId, BackEndFunctionalTestScenarioContext rootContext, String creatorId) {
    }
}
