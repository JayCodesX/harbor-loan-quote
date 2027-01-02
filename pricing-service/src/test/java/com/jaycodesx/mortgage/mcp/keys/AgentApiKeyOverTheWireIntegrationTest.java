package com.jaycodesx.mortgage.mcp.keys;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.infrastructure.metrics.QuoteMetricsService;
import com.jaycodesx.mortgage.infrastructure.security.OutboundServiceTokenService;
import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenValidator;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyEvent.Type;
import com.jaycodesx.mortgage.pricing.service.PricingCacheService;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;

/**
 * Per-account API keys end to end (ADR-0059): created through the management endpoint that
 * harbor-api calls, then presented to the real MCP gateway over HTTP, against a real MySQL
 * database. No key is configured anywhere; every key here was issued during the test.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.kafka.enabled=false",
                "app.transport.type=noop",
                "app.rabbitmq.consumer.enabled=false",
                // No Redis in this test: a stray Redis call fails here as it would in CI.
                "spring.data.redis.port=1"
        })
@Testcontainers
class AgentApiKeyOverTheWireIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    // The internal service token is not what is under test. The mock accepts any token and
    // refuses a request that carries none.
    @MockitoBean
    ServiceTokenValidator serviceTokenValidator;
    @MockitoBean
    OutboundServiceTokenService outboundServiceTokenService;
    @MockitoBean
    PricingCacheService pricingCacheService;
    @MockitoBean
    QuoteMetricsService quoteMetricsService;

    @LocalServerPort
    int port;

    @Autowired
    AgentApiKeyService service;

    private static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26",
            "capabilities":{},"clientInfo":{"name":"key-test","version":"1"}}}""";

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private String owner;

    @BeforeEach
    void newOwner() {
        owner = "owner-" + UUID.randomUUID() + "@example.com";
        doThrow(new IllegalArgumentException("Missing service bearer token"))
                .when(serviceTokenValidator).validatePricingTokenHeader(isNull());
    }

    @Test
    void aKeyIsShownOnceWhenCreatedAndNeverAgain() throws Exception {
        JsonNode created = createKey(owner, "My laptop", List.of("pricing:read"), null);

        assertThat(created.get("key").asText()).matches("hbr_[a-z0-9]{8}_[A-Za-z0-9_-]{43}");
        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(created.get("keyPrefix").asText()).hasSize(8);
        assertThat(created.has("keyHash")).isFalse();

        JsonNode listed = listKeys(owner);

        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).get("name").asText()).isEqualTo("My laptop");
        assertThat(listed.get(0).get("key").isNull()).as("the key is not returned by the list").isTrue();
        assertThat(listed.toString()).doesNotContain(created.get("key").asText());
    }

    @Test
    void anAgentWithACreatedKeyCanUseTheTools() throws Exception {
        String key = createKey(owner, "My laptop", List.of("pricing:read"), null).get("key").asText();

        McpSyncClient agent = agent("X-API-Key", key);
        try {
            agent.initialize();
            assertThat(agent.listTools().tools()).hasSize(3);
            assertThat(agent.callTool(new CallToolRequest("listLoanPrograms", Map.of())).isError())
                    .isNotEqualTo(Boolean.TRUE);
        } finally {
            agent.closeGracefully();
        }

        assertThat(listKeys(owner).get(0).get("lastUsedAt").isNull()).isFalse();
    }

    @Test
    void theKeyIsAcceptedAsABearerTokenToo() throws Exception {
        String key = createKey(owner, "Connector", List.of("pricing:read"), null).get("key").asText();

        assertThat(openSession("Authorization", "Bearer " + key)).isEqualTo(200);
    }

    @Test
    void aRevokedKeyStopsWorkingOnTheNextMessageEvenWithTheSessionStillOpen() throws Exception {
        JsonNode created = createKey(owner, "My laptop", List.of("pricing:read"), null);
        String key = created.get("key").asText();
        long id = created.get("id").asLong();

        McpSyncClient agent = agent("X-API-Key", key);
        try {
            agent.initialize();
            assertThat(agent.callTool(new CallToolRequest("listLoanPrograms", Map.of())).isError())
                    .isNotEqualTo(Boolean.TRUE);

            HttpResponse<String> revoked = revoke(id, owner);
            assertThat(revoked.statusCode()).isEqualTo(200);
            assertThat(json.readTree(revoked.body()).get("status").asText()).isEqualTo("REVOKED");

            // Same open session, next message: refused.
            assertThatThrownBy(() -> agent.callTool(new CallToolRequest("listLoanPrograms", Map.of())))
                    .isInstanceOf(RuntimeException.class);
        } finally {
            agent.close();
        }

        // And it cannot open a new session.
        assertThat(openSession("X-API-Key", key)).isEqualTo(401);
        assertThat(service.events(id)).extracting(AgentApiKeyEvent::getEventType)
                .containsSubsequence(Type.CREATED, Type.SESSION_OPENED, Type.REVOKED, Type.REFUSED_REVOKED);
    }

    @Test
    void oneAccountCannotSeeOrRevokeAnotherAccountsKey() throws Exception {
        JsonNode created = createKey(owner, "Mine", List.of("pricing:read"), null);
        String intruder = "intruder-" + UUID.randomUUID() + "@example.com";

        assertThat(listKeys(intruder)).isEmpty();

        HttpResponse<String> attempt = revoke(created.get("id").asLong(), intruder);

        assertThat(attempt.statusCode()).isEqualTo(404);
        assertThat(openSession("X-API-Key", created.get("key").asText())).isEqualTo(200);
    }

    @Test
    void aKeyWithoutThePricingScopeCannotReachThePricingTools() throws Exception {
        String key = createKey(owner, "Staff only", List.of("staff:read"), null).get("key").asText();

        assertThat(openSession("X-API-Key", key)).isEqualTo(403);
    }

    @Test
    void aKeyIsHeldToItsOwnRateLimit() throws Exception {
        JsonNode created = createKey(owner, "Two a minute", List.of("pricing:read"), 2);
        String key = created.get("key").asText();

        assertThat(postMessage(key)).isNotIn(401, 403, 429);
        assertThat(postMessage(key)).isNotIn(401, 403, 429);
        assertThat(postMessage(key)).isEqualTo(429);
        assertThat(service.events(created.get("id").asLong())).extracting(AgentApiKeyEvent::getEventType)
                .contains(Type.RATE_LIMITED);
    }

    @Test
    void aMadeUpKeyAndNoKeyAreBothRefused() throws Exception {
        assertThat(openSession("X-API-Key", "hbr_aaaaaaaa_" + "A".repeat(43))).isEqualTo(401);
        assertThat(openSession("X-API-Key", "test-key-123")).isEqualTo(401);
        assertThat(openSession(null, null)).isEqualTo(401);
    }

    @Test
    void theRetiredSseTransportIsNotServedAnyMore() throws Exception {
        String key = createKey(owner, "Old client", List.of("pricing:read"), null).get("key").asText();

        for (String path : List.of("/sse", "/mcp/message")) {
            int status = http.send(
                    HttpRequest.newBuilder(uri(path)).header("X-API-Key", key).GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode();
            assertThat(status).as(path).isIn(404, 405);
        }
    }

    @Test
    void endingASessionWithTheKeyClosesItForGood() throws Exception {
        String key = createKey(owner, "My laptop", List.of("pricing:read"), null).get("key").asText();
        HttpResponse<String> opened = http.send(mcp(key, null).POST(HttpRequest.BodyPublishers.ofString(INITIALIZE)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(opened.statusCode()).isEqualTo(200);
        String sessionId = opened.headers().firstValue("Mcp-Session-Id").orElseThrow();

        // Ending it needs the key like everything else.
        assertThat(http.send(HttpRequest.newBuilder(uri("/mcp")).header("Mcp-Session-Id", sessionId).DELETE().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
        assertThat(http.send(mcp(key, sessionId).DELETE().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);

        // The session is gone: the next message on it is not found.
        assertThat(http.send(mcp(key, sessionId).POST(HttpRequest.BodyPublishers.ofString(
                        "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(404);
    }

    @Test
    void aClientThatCanOnlyStartALocalProgramReachesTheToolsThroughTheBridge() throws Exception {
        String key = createKey(owner, "Claude Desktop", List.of("pricing:read"), null).get("key").asText();

        McpSyncClient desktop = throughTheBridge(key);
        try {
            assertThat(desktop.initialize().instructions()).contains("getRateQuote");
            assertThat(desktop.listTools().tools()).hasSize(3);
            CallToolResult quote = desktop.callTool(new CallToolRequest("getRateQuote", Map.of(
                    "homePrice", 525000, "downPayment", 60000, "zipCode", "89101",
                    "loanProgram", "CONVENTIONAL", "propertyUse", "PRIMARY_RESIDENCE", "termYears", 30)));
            assertThat(quote.isError()).as("tool error: %s", quote.content()).isNotEqualTo(Boolean.TRUE);
            assertThat(quote.content().toString()).contains("estimatedMonthlyPayment").contains("Wells Fargo");
        } finally {
            desktop.closeGracefully();
        }

        assertThat(listKeys(owner).get(0).get("lastUsedAt").isNull()).isFalse();
    }

    @Test
    void theBridgeTellsTheClientWhyWhenTheKeyIsRefused() throws Exception {
        McpSyncClient desktop = throughTheBridge("hbr_aaaaaaaa_" + "A".repeat(43));
        try {
            // The client wraps the reason it was given. It has to be in there.
            assertThatThrownBy(desktop::initialize)
                    .hasStackTraceContaining("Harbor refused the API key");
        } finally {
            desktop.close();
        }
    }

    @Test
    void theManagementEndpointsNeedTheServiceToken() throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(uri("/internal/agent-keys?owner=" + owner)).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void aBadCreateRequestSaysWhatIsWrong() throws Exception {
        HttpResponse<String> response = http.send(
                internal("/internal/agent-keys")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                                "ownerSubject", owner, "name", "", "scopes", List.of("everything")))))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json.readTree(response.body()).get("message").asText())
                .contains("name is required")
                .contains("unknown scope 'everything'");
    }

    private JsonNode createKey(String ownerSubject, String name, List<String> scopes, Integer requestsPerMinute)
            throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("ownerSubject", ownerSubject);
        body.put("name", name);
        body.put("scopes", scopes);
        body.put("requestsPerMinute", requestsPerMinute);
        HttpResponse<String> response = http.send(
                internal("/internal/agent-keys")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("create key: %s", response.body()).isEqualTo(201);
        return json.readTree(response.body());
    }

    private JsonNode listKeys(String ownerSubject) throws Exception {
        HttpResponse<String> response = http.send(
                internal("/internal/agent-keys?owner=" + ownerSubject).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpResponse<String> revoke(long id, String ownerSubject) throws Exception {
        return http.send(
                internal("/internal/agent-keys/" + id + "?owner=" + ownerSubject).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder internal(String path) {
        return HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer any-token-the-validator-is-mocked");
    }

    private McpSyncClient agent(String header, String value) {
        return McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                        .endpoint("/mcp")
                        .customizeRequest(request -> request.header(header, value))
                        .build())
                .requestTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** Asks to open a session with the given header and returns the status the caller gets. */
    private int openSession(String header, String value) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri("/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE));
        if (header != null) {
            request.header(header, value);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** A message with no session behind it. Only the gateway's answer matters to the caller. */
    private int postMessage(String key) throws Exception {
        return http.send(
                HttpRequest.newBuilder(uri("/mcp"))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .header("Mcp-Session-Id", "no-such-session")
                        .header("X-API-Key", key)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}"))
                        .build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /**
     * A real MCP client talking over standard input and output to the bridge program, the way
     * a client configured with a command (and not a URL) starts it.
     */
    private McpSyncClient throughTheBridge(String key) {
        Path bridge = Path.of("..", "mcp-client-demo", "harbor_stdio_bridge.py").toAbsolutePath().normalize();
        assertThat(Files.exists(bridge)).as("bridge program at %s", bridge).isTrue();
        ServerParameters program = ServerParameters.builder("python3")
                .args(bridge.toString())
                .env(Map.of("MCP_URL", "http://localhost:" + port + "/mcp", "MCP_API_KEY", key))
                .build();
        return McpClient.sync(new StdioClientTransport(program, new JacksonMcpJsonMapper(new ObjectMapper())))
                .requestTimeout(Duration.ofSeconds(20))
                .build();
    }

    private HttpRequest.Builder mcp(String key, String sessionId) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri("/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("X-API-Key", key);
        if (sessionId != null) {
            request.header("Mcp-Session-Id", sessionId);
        }
        return request;
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
