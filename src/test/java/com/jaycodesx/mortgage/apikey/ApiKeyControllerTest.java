package com.jaycodesx.mortgage.apikey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService.SignedInUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.HttpClientErrorException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The account page's API key endpoints (ADR-0059). These tests send real HTTP requests through
 * the controller and pin the rule that matters: the owner of a key is always the signed-in
 * user from the token, and the scopes are decided here, never taken from the request.
 */
class ApiKeyControllerTest {

    private static final String USER = "Bearer user-token";
    private static final String ADMIN = "Bearer admin-token";
    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 9, 0);

    private final ObjectMapper json = new ObjectMapper();
    private ApiKeyClientService pricing;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        pricing = mock(ApiKeyClientService.class);
        UserTokenAuthorizationService tokens = mock(UserTokenAuthorizationService.class);
        when(tokens.signedInUser(isNull())).thenThrow(new IllegalArgumentException("Missing bearer token"));
        when(tokens.signedInUser("Bearer forged")).thenThrow(new IllegalArgumentException("Invalid or expired user token"));
        when(tokens.signedInUser(USER)).thenReturn(new SignedInUser("jay@example.com", false));
        when(tokens.signedInUser(ADMIN)).thenReturn(new SignedInUser("admin@example.com", true));

        JsonNode created = json.readTree("{\"id\":7,\"name\":\"My laptop\",\"key\":\"hbr_abcdefgh_secret\"}");
        when(pricing.create(anyString(), anyString(), any(), any())).thenReturn(created);
        when(pricing.list(anyString())).thenReturn(json.readTree("[{\"id\":7,\"name\":\"My laptop\",\"key\":null}]"));
        when(pricing.revoke(anyLong(), anyString())).thenReturn(json.readTree("{\"id\":7,\"status\":\"REVOKED\"}"));

        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        mockMvc = MockMvcBuilders.standaloneSetup(new ApiKeyController(pricing, tokens, clock)).build();
    }

    @Test
    void nobodyReachesApiKeysWithoutSigningIn() throws Exception {
        assertThat(send(get("/account/api-keys"), null).getResponse().getStatus()).isEqualTo(401);
        assertThat(send(post("/account/api-keys").content("{\"name\":\"x\"}"), null).getResponse().getStatus()).isEqualTo(401);
        assertThat(send(delete("/account/api-keys/7"), null).getResponse().getStatus()).isEqualTo(401);
        assertThat(send(get("/account/api-keys"), "Bearer forged").getResponse().getStatus()).isEqualTo(401);

        verifyNoInteractions(pricing);
    }

    @Test
    void aSignedInUserCreatesAKeyForTheirOwnAccountWithThePricingScope() throws Exception {
        MvcResult result = send(post("/account/api-keys").content("{\"name\":\"My laptop\"}"), USER);

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(json.readTree(result.getResponse().getContentAsString()).get("key").asText())
                .isEqualTo("hbr_abcdefgh_secret");
        verify(pricing).create("jay@example.com", "My laptop", Set.of("pricing:read"), null);
    }

    @Test
    void theOwnerAndScopesComeFromTheTokenNeverFromTheRequest() throws Exception {
        String body = "{\"name\":\"Sneaky\",\"ownerSubject\":\"victim@example.com\","
                + "\"scopes\":[\"pricing:read\",\"staff:read\"],\"requestsPerMinute\":600}";

        assertThat(send(post("/account/api-keys").content(body), USER).getResponse().getStatus()).isEqualTo(201);

        verify(pricing).create("jay@example.com", "Sneaky", Set.of("pricing:read"), null);
    }

    @Test
    void onlyAnAdminAccountCanAskForStaffAccess() throws Exception {
        String body = "{\"name\":\"Ops agent\",\"staffAccess\":true}";

        MvcResult refused = send(post("/account/api-keys").content(body), USER);
        assertThat(refused.getResponse().getStatus()).isEqualTo(403);
        verifyNoInteractions(pricing);

        assertThat(send(post("/account/api-keys").content(body), ADMIN).getResponse().getStatus()).isEqualTo(201);
        verify(pricing).create("admin@example.com", "Ops agent", Set.of("pricing:read", "staff:read"), null);
    }

    @Test
    void anExpiryInDaysBecomesAUtcTime() throws Exception {
        send(post("/account/api-keys").content("{\"name\":\"Thirty days\",\"expiresInDays\":30}"), USER);

        verify(pricing).create("jay@example.com", "Thirty days", Set.of("pricing:read"), NOW.plusDays(30));
    }

    @Test
    void anExpiryOutsideOneToThreeHundredSixtyFiveDaysIsRefused() throws Exception {
        for (String days : new String[]{"0", "-1", "366"}) {
            MvcResult result = send(post("/account/api-keys")
                    .content("{\"name\":\"Bad\",\"expiresInDays\":" + days + "}"), USER);
            assertThat(result.getResponse().getStatus()).as("expiresInDays %s", days).isEqualTo(400);
        }
        verifyNoInteractions(pricing);
    }

    @Test
    void aUserListsOnlyTheirOwnKeys() throws Exception {
        MvcResult result = send(get("/account/api-keys"), USER);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(result.getResponse().getContentAsString())).hasSize(1);
        verify(pricing).list("jay@example.com");
    }

    @Test
    void aUserRevokesAKeyAsThemselves() throws Exception {
        MvcResult result = send(delete("/account/api-keys/7"), USER);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        verify(pricing).revoke(7L, "jay@example.com");
    }

    @Test
    void aRefusalFromPricingServiceIsPassedBackWithItsMessage() throws Exception {
        when(pricing.revoke(8L, "jay@example.com")).thenThrow(rejected(HttpStatus.NOT_FOUND, "API key not found"));
        ArgumentCaptor<String> owner = ArgumentCaptor.forClass(String.class);
        when(pricing.create(owner.capture(), anyString(), any(), any()))
                .thenThrow(rejected(HttpStatus.BAD_REQUEST, "An account can have 5 active keys. Revoke one before creating another."));

        MvcResult missing = send(delete("/account/api-keys/8"), USER);
        MvcResult tooMany = send(post("/account/api-keys").content("{\"name\":\"Sixth\"}"), USER);

        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(json.readTree(missing.getResponse().getContentAsString()).get("message").asText())
                .isEqualTo("API key not found");
        assertThat(tooMany.getResponse().getStatus()).isEqualTo(400);
        assertThat(json.readTree(tooMany.getResponse().getContentAsString()).get("message").asText())
                .contains("5 active keys");
    }

    private static HttpClientErrorException rejected(HttpStatus status, String message) {
        byte[] body = ("{\"message\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8);
        return HttpClientErrorException.create(status, status.getReasonPhrase(), HttpHeaders.EMPTY, body,
                StandardCharsets.UTF_8);
    }

    private MvcResult send(MockHttpServletRequestBuilder request, String authorization) throws Exception {
        request.contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mockMvc.perform(request).andReturn();
    }
}
