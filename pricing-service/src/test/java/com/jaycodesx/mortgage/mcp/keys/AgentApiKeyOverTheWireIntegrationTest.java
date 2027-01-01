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
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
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

import java.io.InputStream;
import java.net.URI;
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

        assertThat(openStream("Authorization", "Bearer " + key)).isEqualTo(200);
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
        assertThat(openStream("X-API-Key", key)).isEqualTo(401);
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
        assertThat(openStream("X-API-Key", created.get("key").asText())).isEqualTo(200);
    }

    @Test
    void aKeyWithoutThePricingScopeCannotReachThePricingTools() throws Exception {
        String key = createKey(owner, "Staff only", List.of("staff:read"), null).get("key").asText();

        assertThat(openStream("X-API-Key", key)).isEqualTo(403);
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
        assertThat(openStream("X-API-Key", "hbr_aaaaaaaa_" + "A".repeat(43))).isEqualTo(401);
        assertThat(openStream("X-API-Key", "test-key-123")).isEqualTo(401);
        assertThat(openStream(null, null)).isEqualTo(401);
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
        return McpClient.sync(HttpClientSseClientTransport.builder("http://localhost:" + port)
                        .customizeRequest(request -> request.header(header, value))
                        .build())
                .requestTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** Opens the event stream with the given header and returns the status, then hangs up. */
    private int openStream(String header, String value) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri("/sse")).GET();
        if (header != null) {
            request.header(header, value);
        }
        HttpResponse<InputStream> response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        response.body().close();
        return response.statusCode();
    }

    /** A message with no session behind it. Only the gateway's answer matters to the caller. */
    private int postMessage(String key) throws Exception {
        return http.send(
                HttpRequest.newBuilder(uri("/mcp/message?sessionId=none"))
                        .header("Content-Type", "application/json")
                        .header("X-API-Key", key)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}"))
                        .build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
