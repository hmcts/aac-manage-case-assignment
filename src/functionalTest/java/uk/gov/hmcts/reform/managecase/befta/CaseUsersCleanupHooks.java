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
import uk.gov.hmcts.reform.managecase.api.payload.CaseAssignedUserRoleWithOrganisation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
                         new CleanupCase(caseId.toString(), rootContext, caseContext.getTheInvokingUser().getId(),
                                         String.valueOf(response.getBody().get("jurisdiction")),
                                         String.valueOf(response.getBody().get("case_type_id"))));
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
            CleanupClient cleanupRequest = cleanupRequest();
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

    private static void cleanupCase(CleanupCase createdCase, CleanupClient cleanupRequest,
                                    List<Exception> failures) {
        Map<String, Map<String, String>> rolesByUser = new LinkedHashMap<>();
        collectPreparedRoles(createdCase.rootContext(), createdCase.caseId(), rolesByUser);
        if (createdCase.creatorId() != null && !createdCase.creatorId().isBlank()) {
            rolesByUser.computeIfAbsent(createdCase.creatorId(), ignored -> new LinkedHashMap<>())
                .put("[CREATOR]", null);
        }

        // Assignment and NoC endpoints can grant roles that are not explicit in a /case-users request.
        // Retain recorded roles as a fallback so a search failure cannot prevent all deletion attempts.
        try {
            getCaseRoles(createdCase.caseId(), cleanupRequest).forEach(role ->
                rolesByUser.computeIfAbsent(role.getUserId(), ignored -> new LinkedHashMap<>())
                    .putIfAbsent(role.getCaseRole(), role.getOrganisationId()));
        } catch (RuntimeException exception) {
            failures.add(new FunctionalTestException(
                "Could not discover roles for case " + createdCase.caseId(), exception
            ));
        }

        Map<String, String> organisationsByUser = resolveOrganisations(createdCase, cleanupRequest, failures);

        for (var entry : rolesByUser.entrySet()) {
            try {
                List<CaseAssignedUserRoleWithOrganisation> assignments = entry.getValue().entrySet().stream()
                    .map(role -> {
                        String organisationId = role.getValue();
                        if ("[CREATOR]".equalsIgnoreCase(role.getKey())) {
                            organisationId = null;
                        } else if (organisationId == null) {
                            organisationId = organisationsByUser.get(entry.getKey());
                        }
                        return new CaseAssignedUserRoleWithOrganisation(createdCase.caseId(), entry.getKey(),
                            role.getKey(), organisationId);
                    })
                    .toList();
                requireOk(cleanupRequest.request()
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
        if (getOrganisationCounts(createdCase, cleanupRequest).values().stream()
            .anyMatch(count -> count.doubleValue() != 0)) {
            throw new FunctionalTestException("Organisation user counts remain after cleanup for case "
                + createdCase.caseId());
        }
    }

    private static Map<String, String> resolveOrganisations(CleanupCase createdCase, CleanupClient cleanupRequest,
                                                           List<Exception> failures) {
        Map<String, String> organisationsByUser = new LinkedHashMap<>();
        Set<String> ambiguousUsers = new HashSet<>();
        try {
            for (var organisation : getOrganisationCounts(createdCase, cleanupRequest).entrySet()) {
                if (organisation.getValue().longValue() > 0) {
                    try {
                        Response response = requireOk(cleanupRequest.request()
                            .baseUri(requiredEnvironmentVariable("RD_PROFESSIONAL_API_BASE_URL"))
                            .queryParam("returnRoles", false)
                            .get("/refdata/internal/v1/organisations/{orgId}/users", organisation.getKey()),
                            "PRD GET organisation users");
                        List<String> userIds = response.jsonPath().getList("users.userIdentifier", String.class);
                        if (userIds == null || userIds.stream().anyMatch(id -> id == null || id.isBlank())) {
                            throw new FunctionalTestException("Cleanup received invalid organisation users");
                        }
                        for (String userId : userIds) {
                            if (ambiguousUsers.contains(userId)) {
                                continue;
                            }
                            String previous = organisationsByUser.putIfAbsent(userId, organisation.getKey());
                            if (previous != null && !previous.equals(organisation.getKey())) {
                                organisationsByUser.remove(userId);
                                ambiguousUsers.add(userId);
                                failures.add(new FunctionalTestException(
                                    "Cannot resolve cleanup organisation for user " + userId));
                            }
                        }
                    } catch (RuntimeException exception) {
                        failures.add(new FunctionalTestException(
                            "Could not resolve cleanup users for organisation " + organisation.getKey(), exception));
                    }
                }
            }
        } catch (RuntimeException exception) {
            failures.add(new FunctionalTestException(
                "Could not read organisation counts for case " + createdCase.caseId(), exception));
        }

        return organisationsByUser;
    }

    private static void collectPreparedRoles(BackEndFunctionalTestScenarioContext context, String caseId,
                                            Map<String, Map<String, String>> rolesByUser) {
        var data = context.getTestData();
        if (data != null && data.getUri() != null && data.getUri().endsWith(CASE_USERS)
            && ("POST".equals(data.getMethod()) || "DELETE".equals(data.getMethod()))
            && data.getRequest() != null && data.getRequest().getBody() != null
            && data.getRequest().getBody().get("case_users") instanceof List<?> assignments) {
            for (Object assignment : assignments) {
                if (assignment instanceof Map<?, ?> role && caseId.equals(String.valueOf(role.get("case_id")))
                    && role.get("user_id") instanceof String userId && !userId.isBlank()
                    && role.get("case_role") instanceof String caseRole && caseRole.matches("\\[.+]")) {
                    Object organisationId = role.get("organisation_id");
                    Map<String, String> roles = rolesByUser.computeIfAbsent(userId, ignored -> new LinkedHashMap<>());
                    if (organisationId instanceof String id && !id.isBlank()) {
                        roles.put(caseRole, id);
                    } else {
                        roles.putIfAbsent(caseRole, null);
                    }
                }
            }
        }
        context.getChildContexts().values()
            .forEach(child -> collectPreparedRoles(child, caseId, rolesByUser));
    }

    private static List<CaseAssignedUserRoleWithOrganisation> getCaseRoles(String caseId,
                                                                        CleanupClient cleanupRequest) {
        Response response = requireOk(cleanupRequest.request()
            .body(Map.of("case_ids", List.of(caseId), "user_ids", List.of()))
            .post(CASE_USERS + "/search"), "POST " + CASE_USERS + "/search");

        List<CaseAssignedUserRoleWithOrganisation> roles = response.jsonPath()
            .getList("case_users", CaseAssignedUserRoleWithOrganisation.class);
        if (roles == null || roles.stream().anyMatch(role ->
            role == null || !caseId.equals(role.getCaseDataId())
                || role.getUserId() == null || role.getUserId().isBlank()
                || role.getCaseRole() == null || role.getCaseRole().isBlank())) {
            throw new FunctionalTestException("Cleanup query returned unexpected case-user roles for case " + caseId);
        }
        return roles;
    }

    private static Map<String, Number> getOrganisationCounts(CleanupCase createdCase, CleanupClient client) {
        Response response = requireOk(client.request()
            .pathParam("uid", client.userId()).pathParam("jid", createdCase.jurisdiction())
            .pathParam("ctid", createdCase.caseType()).pathParam("cid", createdCase.caseId())
            .get("/caseworkers/{uid}/jurisdictions/{jid}/case-types/{ctid}/cases/{cid}"), "GET case details");
        if (!createdCase.caseId().equals(response.jsonPath().getString("id"))) {
            throw new FunctionalTestException("Cleanup received an unexpected case when reading organisation counts");
        }
        Map<String, Number> counts = response.jsonPath().getMap("supplementary_data.orgs_assigned_users");
        return counts == null ? Map.of() : counts;
    }

    private static CleanupClient cleanupRequest() throws ExecutionException {
        UserData user = new UserData(requiredEnvironmentVariable("BEFTA_IDAM_CAA_USERNAME"),
                                     requiredEnvironmentVariable("BEFTA_IDAM_CAA_PASSWORD"));
        BeftaMain.getAdapter().authenticate(user, "xuiwebapp");
        return new CleanupClient(given()
            .baseUri(requiredEnvironmentVariable("CCD_DATA_STORE_API_BASE_URL"))
            .contentType(ContentType.JSON)
            .header("Authorization", "Bearer " + user.getAccessToken())
            .header("ServiceAuthorization", BeftaMain.getAdapter().getNewS2SToken("aac_manage_case_assignment")),
            user.getId());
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
                "Cleanup " + operation + " returned HTTP " + response.statusCode()
            );
        }
        return response;
    }

    private record CleanupCase(String caseId, BackEndFunctionalTestScenarioContext rootContext, String creatorId,
                               String jurisdiction, String caseType) {
    }

    private record CleanupClient(RequestSpecification specification, String userId) {
        RequestSpecification request() {
            return given().spec(specification);
        }
    }
}
