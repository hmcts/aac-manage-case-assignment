package uk.gov.hmcts.reform.managecase.api.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.endpoint.web.WebEndpointsSupplier;
import org.springframework.boot.actuate.endpoint.web.servlet.WebMvcEndpointHandlerMapping;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import uk.gov.hmcts.reform.authorisation.exceptions.InvalidTokenException;
import uk.gov.hmcts.reform.authorisation.filters.ServiceAuthFilter;
import uk.gov.hmcts.reform.authorisation.validators.AuthTokenValidator;
import uk.gov.hmcts.reform.managecase.config.MapperConfig;
import uk.gov.hmcts.reform.managecase.config.SecurityConfiguration;
import uk.gov.hmcts.reform.managecase.repository.IdamRepository;
import uk.gov.hmcts.reform.managecase.security.JwtGrantedAuthoritiesConverter;
import uk.gov.hmcts.reform.managecase.service.CaseAssignmentService;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CaseAssignmentController.class)
@AutoConfigureMockMvc
@Import({
    MapperConfig.class,
    SecurityConfiguration.class,
    JwtGrantedAuthoritiesConverter.class,
    CaseAssignmentControllerSecurityTest.TestSecurityConfiguration.class
})
@TestPropertySource(properties = {
    "spring.security.oauth2.client.provider.oidc.issuer-uri=http://idam.example/o",
    "oidc.issuer=http://idam.example/o"
})
class CaseAssignmentControllerSecurityTest {

    private static final String CASE_ID = "1588234985453946";
    private static final String USER_TOKEN = "user-token";
    private static final String SERVICE_TOKEN = "s2s-token";

    @MockitoBean
    private CaseAssignmentService service;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private AuthTokenValidator authTokenValidator;

    @MockitoBean
    private IdamRepository idamRepository;

    @MockitoBean
    private WebEndpointsSupplier webEndpointsSupplier;

    @MockitoBean
    private WebMvcEndpointHandlerMapping webMvcEndpointHandlerMapping;

    @org.springframework.beans.factory.annotation.Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        when(jwtDecoder.decode(USER_TOKEN)).thenReturn(jwt());
        when(authTokenValidator.getServiceName("Bearer " + SERVICE_TOKEN)).thenReturn("xui_webapp");
        when(service.getCaseAssignments(List.of(CASE_ID))).thenReturn(List.of());
    }

    @Test
    void rejectsUnauthenticatedRequest() throws Exception {
        mockMvc.perform(getCaseAssignments())
            .andExpect(status().isUnauthorized());
    }

    @Test
    void allowsRequestWithValidUserAndServiceTokens() throws Exception {
        mockMvc.perform(getCaseAssignments()
                .header(AUTHORIZATION, "Bearer " + USER_TOKEN)
                .header(ServiceAuthFilter.AUTHORISATION, SERVICE_TOKEN))
            .andExpect(status().isOk());
    }

    @Test
    void rejectsRequestWithValidUserButMissingServiceToken() throws Exception {
        mockMvc.perform(getCaseAssignments()
                .header(AUTHORIZATION, "Bearer " + USER_TOKEN))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsRequestWithValidServiceButMissingUserToken() throws Exception {
        mockMvc.perform(getCaseAssignments()
                .header(ServiceAuthFilter.AUTHORISATION, SERVICE_TOKEN))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsRequestWithValidServiceButInvalidUserToken() throws Exception {
        when(jwtDecoder.decode("invalid-user-token")).thenThrow(new BadJwtException("Invalid user token"));

        mockMvc.perform(getCaseAssignments()
                .header(AUTHORIZATION, "Bearer invalid-user-token")
                .header(ServiceAuthFilter.AUTHORISATION, SERVICE_TOKEN))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsRequestWithValidUserButInvalidServiceToken() throws Exception {
        when(authTokenValidator.getServiceName("Bearer invalid-s2s-token"))
            .thenThrow(new InvalidTokenException("Invalid service token"));

        mockMvc.perform(getCaseAssignments()
                .header(AUTHORIZATION, "Bearer " + USER_TOKEN)
                .header(ServiceAuthFilter.AUTHORISATION, "Bearer invalid-s2s-token"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsRequestWithServiceOutsideTheAllowlist() throws Exception {
        when(authTokenValidator.getServiceName("Bearer unallowlisted-s2s-token")).thenReturn("other-service");

        mockMvc.perform(getCaseAssignments()
                .header(AUTHORIZATION, "Bearer " + USER_TOKEN)
                .header(ServiceAuthFilter.AUTHORISATION, "Bearer unallowlisted-s2s-token"))
            .andExpect(status().isForbidden());
    }

    private MockHttpServletRequestBuilder getCaseAssignments() {
        return get(CaseAssignmentController.CASE_ASSIGNMENTS_PATH).param("case_ids", CASE_ID);
    }

    private Jwt jwt() {
        Instant now = Instant.now();
        return Jwt.withTokenValue(USER_TOKEN)
            .header("alg", "none")
            .claim("sub", "user-id")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();
    }

    @TestConfiguration
    static class TestSecurityConfiguration {

        @Bean
        ServiceAuthFilter serviceAuthFilter(AuthTokenValidator authTokenValidator) {
            return new ServiceAuthFilter(authTokenValidator, List.of("xui_webapp"));
        }
    }
}
