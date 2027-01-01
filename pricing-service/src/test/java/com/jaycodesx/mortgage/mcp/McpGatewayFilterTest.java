package com.jaycodesx.mortgage.mcp;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The gateway is the only thing between an outside agent and the pricing engine,
 * so its three promises are tested directly: no key means no entry, each key has
 * its own request budget, and nothing outside the MCP paths is affected.
 */
class McpGatewayFilterTest {

    private static final String KEY = "test-key-1";
    private static final String OTHER_KEY = "test-key-2";

    @Test
    void requestWithoutAKeyIsRejected() throws Exception {
        MockHttpServletResponse response = call(filter(true, 5), "GET", "/sse", null);

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void requestWithAnUnknownKeyIsRejected() throws Exception {
        MockHttpServletResponse response = call(filter(true, 5), "POST", "/mcp/message", "not-a-real-key");

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void requestWithAKnownKeyReachesTheServer() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "GET", "/sse", KEY, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void aKeyThatSpendsItsBudgetGets429UntilItRefills() throws Exception {
        McpGatewayFilter filter = filter(true, 3);

        for (int i = 0; i < 3; i++) {
            assertThat(call(filter, "POST", "/mcp/message", KEY).getStatus()).isEqualTo(200);
        }
        MockFilterChain blockedChain = new MockFilterChain();
        MockHttpServletResponse blocked = call(filter, "POST", "/mcp/message", KEY, blockedChain);

        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentAsString()).contains("Rate limit exceeded");
        assertThat(blockedChain.getRequest()).isNull();
    }

    @Test
    void eachKeyHasItsOwnBudget() throws Exception {
        McpGatewayFilter filter = filter(true, 1);

        assertThat(call(filter, "GET", "/sse", KEY).getStatus()).isEqualTo(200);
        assertThat(call(filter, "GET", "/sse", KEY).getStatus()).isEqualTo(429);
        assertThat(call(filter, "GET", "/sse", OTHER_KEY).getStatus()).isEqualTo(200);
    }

    @Test
    void pathsOutsideTheMcpTransportAreNotGuarded() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(true, 5), "GET", "/actuator/health", null, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void whenTheGatewayIsOffEverythingPassesThrough() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = call(filter(false, 5), "GET", "/sse", null, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void enabledWithNoKeysConfiguredRejectsEveryone() throws Exception {
        McpGatewayFilter filter = new McpGatewayFilter(new McpSecurityProperties(true, List.of(), 5));

        assertThat(call(filter, "GET", "/sse", KEY).getStatus()).isEqualTo(401);
    }

    private static McpGatewayFilter filter(boolean enabled, int requestsPerMinute) {
        return new McpGatewayFilter(new McpSecurityProperties(enabled, List.of(KEY, OTHER_KEY), requestsPerMinute));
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
