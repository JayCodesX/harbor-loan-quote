package com.jaycodesx.mortgage.mcp;

import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyEvent.Type;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService.Caller;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The gateway in front of the MCP endpoints (ADR-0053, ADR-0059). The filter is driven
 * directly, with the key check stubbed, so its promises are tested one at a time: no valid key
 * means no entry, a key needs the right scope, each key has its own request budget, and nothing
 * outside the MCP paths is affected.
 */
class McpGatewayFilterTest {

    private static final String KEY = "hbr_aaaaaaaa_key-one";
    private static final String OTHER_KEY = "hbr_bbbbbbbb_key-two";
    private static final String STAFF_ONLY_KEY = "hbr_cccccccc_staff-only";
    private static final String SLOW_KEY = "hbr_dddddddd_one-a-minute";

    private AgentApiKeyService apiKeys;

    @BeforeEach
    void stubKeys() {
        apiKeys = mock(AgentApiKeyService.class);
        when(apiKeys.authenticate(any())).thenReturn(Optional.empty());
        when(apiKeys.authenticate(KEY)).thenReturn(Optional.of(
                new Caller(1L, "one@example.com", Set.of("pricing:read"), null)));
        when(apiKeys.authenticate(OTHER_KEY)).thenReturn(Optional.of(
                new Caller(2L, "two@example.com", Set.of("pricing:read", "staff:read"), null)));
        when(apiKeys.authenticate(STAFF_ONLY_KEY)).thenReturn(Optional.of(
                new Caller(3L, "staff@example.com", Set.of("staff:read"), null)));
        when(apiKeys.authenticate(SLOW_KEY)).thenReturn(Optional.of(
                new Caller(4L, "slow@example.com", Set.of("pricing:read"), 1)));
    }

    @Test
    void requestWithoutAKeyIsRejected() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "POST", "/mcp", null, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void requestWithAKeyTheServiceDoesNotAcceptIsRejected() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "POST", "/mcp", "hbr_zzzzzzzz_revoked", chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getErrorMessage()).isEqualTo("Missing or invalid API key");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void requestWithAnAcceptedKeyReachesTheServerAndCarriesItsCaller() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "POST", "/mcp", KEY, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(chain.getRequest().getAttribute(McpGatewayFilter.CALLER_ATTRIBUTE))
                .isInstanceOfSatisfying(Caller.class, caller -> {
                    assertThat(caller.keyId()).isEqualTo(1L);
                    assertThat(caller.ownerSubject()).isEqualTo("one@example.com");
                });
    }

    @Test
    void theKeyIsAlsoAcceptedAsABearerToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer " + KEY);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter(true, 5).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void aKeyWithoutThePricingScopeIsForbiddenAndTheRefusalIsRecorded() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "POST", "/mcp", STAFF_ONLY_KEY, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getErrorMessage()).contains("pricing:read");
        assertThat(chain.getRequest()).isNull();
        verify(apiKeys).recordOccasionally(3L, Type.REFUSED_SCOPE, "pricing:read");
    }

    @Test
    void aKeyThatSpendsItsBudgetGets429AndThatIsRecorded() throws Exception {
        McpGatewayFilter filter = filter(true, 3);

        for (int i = 0; i < 3; i++) {
            assertThat(call(filter, "POST", "/mcp", KEY).getStatus()).isEqualTo(200);
        }
        MockFilterChain blockedChain = new MockFilterChain();
        MockHttpServletResponse blocked = call(filter, "POST", "/mcp", KEY, blockedChain);

        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentAsString()).contains("Rate limit exceeded");
        assertThat(blockedChain.getRequest()).isNull();
        verify(apiKeys).recordOccasionally(1L, Type.RATE_LIMITED, null);
    }

    @Test
    void eachKeyHasItsOwnBudget() throws Exception {
        McpGatewayFilter filter = filter(true, 1);

        assertThat(call(filter, "POST", "/mcp", KEY).getStatus()).isEqualTo(200);
        assertThat(call(filter, "POST", "/mcp", KEY).getStatus()).isEqualTo(429);
        assertThat(call(filter, "POST", "/mcp", OTHER_KEY).getStatus()).isEqualTo(200);
    }

    @Test
    void aKeyWithItsOwnLimitUsesThatLimitAndNotTheDefault() throws Exception {
        McpGatewayFilter filter = filter(true, 50);

        assertThat(call(filter, "POST", "/mcp", SLOW_KEY).getStatus()).isEqualTo(200);
        assertThat(call(filter, "POST", "/mcp", SLOW_KEY).getStatus()).isEqualTo(429);
    }

    @Test
    void openingASessionIsRecordedAndAMessageIsNot() throws Exception {
        McpGatewayFilter filter = filter(true, 5);

        MockHttpServletRequest message = new MockHttpServletRequest("POST", "/mcp");
        message.addHeader(McpGatewayFilter.API_KEY_HEADER, KEY);
        message.addHeader(McpGatewayFilter.SESSION_HEADER, "a-session-id");
        filter.doFilter(message, new MockHttpServletResponse(), new MockFilterChain());
        verify(apiKeys, never()).record(anyLong(), eq(Type.SESSION_OPENED), any());

        // The first request of a session is the only one with no session id yet.
        call(filter, "POST", "/mcp", KEY);
        verify(apiKeys).record(1L, Type.SESSION_OPENED, null);
    }

    @Test
    void theListeningStreamAndTheSessionEndAreGuardedToo() throws Exception {
        McpGatewayFilter filter = filter(true, 5);

        assertThat(call(filter, "GET", "/mcp", null).getStatus()).isEqualTo(401);
        assertThat(call(filter, "DELETE", "/mcp", null).getStatus()).isEqualTo(401);
        assertThat(call(filter, "POST", "/mcp/anything", null).getStatus()).isEqualTo(401);
    }

    @Test
    void theRetiredSsePathIsNoLongerAnMcpPath() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        call(filter(true, 5), "GET", "/sse", null, chain);

        // Not guarded because nothing is served there any more: it falls through to a 404.
        assertThat(chain.getRequest()).isNotNull();
        verify(apiKeys, never()).authenticate(any());
    }

    @Test
    void pathsOutsideTheMcpTransportAreNotGuarded() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "GET", "/actuator/health", null, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        verify(apiKeys, never()).authenticate(any());
    }

    @Test
    void whenTheGatewayIsSwitchedOffEverythingPassesThrough() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(false, 5), "POST", "/mcp", null, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void theGatewayIsOnUnlessItIsSwitchedOff() throws Exception {
        McpGatewayFilter filter = new McpGatewayFilter(new McpSecurityProperties(null, 0), apiKeys);

        assertThat(call(filter, "POST", "/mcp", null).getStatus()).isEqualTo(401);
    }

    private McpGatewayFilter filter(boolean enabled, int requestsPerMinute) {
        return new McpGatewayFilter(new McpSecurityProperties(enabled, requestsPerMinute), apiKeys);
    }

    private static MockHttpServletResponse call(McpGatewayFilter filter, String method, String path, String apiKey)
            throws ServletException, IOException {
        return call(filter, method, path, apiKey, new MockFilterChain());
    }

    private static MockHttpServletResponse call(McpGatewayFilter filter, String method, String path, String apiKey,
                                                MockFilterChain chain) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        if (apiKey != null) {
            request.addHeader(McpGatewayFilter.API_KEY_HEADER, apiKey);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }
}
