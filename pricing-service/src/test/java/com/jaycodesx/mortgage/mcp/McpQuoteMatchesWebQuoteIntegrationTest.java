package com.jaycodesx.mortgage.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.infrastructure.metrics.QuoteMetricsService;
import com.jaycodesx.mortgage.infrastructure.security.OutboundServiceTokenService;
import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenValidator;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService;
import com.jaycodesx.mortgage.pricing.service.PricingCacheService;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.InitializeResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An agent asking over MCP gets the same quote as the website.
 *
 * <p>Both paths are driven over the wire against one running pricing-service with a real MySQL
 * database and the example catalog:
 * <ul>
 *   <li>the web path is the HTTP call harbor-api makes, {@code POST /internal/quotes/calculate};</li>
 *   <li>the agent path is a real MCP session (Streamable HTTP on {@code /mcp}: initialize, {@code tools/call})
 *       through the API-key gateway, with a key issued to an account for the test.</li>
 * </ul>
 * Every figure, id, pro, con and reason the agent receives must equal what the web path returned
 * for the same scenario. The Redis cache and the Redis-backed metrics are mocked, so each call
 * runs the pricing engine and nothing needs a Redis server.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.kafka.enabled=false",
                "app.transport.type=noop",
                "app.rabbitmq.consumer.enabled=false",
                // No Redis in this test. A closed port makes a stray Redis call fail here the same
                // way it fails in CI, instead of quietly reaching whatever listens on 6379.
                "spring.data.redis.port=1",
                "harbor.mcp.requests-per-minute=600"
        })
@Testcontainers
class McpQuoteMatchesWebQuoteIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    // Outside what is under test: mocked so the context needs no RSA key, HMAC secret or Redis.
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

    private static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26",
            "capabilities":{},"clientInfo":{"name":"no-key-test","version":"1"}}}""";

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired
    AgentApiKeyService apiKeys;

    private McpSyncClient agent;
    private InitializeResult session;

    @BeforeEach
    void openAgentSession() {
        String key = apiKeys.issue("parity-" + UUID.randomUUID() + "@example.com", "Parity test",
                Set.of(AgentApiKeyService.SCOPE_PRICING_READ), null, null).key();
        agent = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                        .endpoint("/mcp")
                        .customizeRequest(request -> request.header("X-API-Key", key))
                        .build())
                .requestTimeout(Duration.ofSeconds(20))
                .build();
        session = agent.initialize();
    }

    @AfterEach
    void closeAgentSession() {
        if (agent != null) {
            agent.closeGracefully();
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "Conventional 30 on a primary home,      525000,  60000,  CONVENTIONAL, PRIMARY_RESIDENCE, 30",
            "Conventional 15 on a primary home,      525000,  60000,  CONVENTIONAL, PRIMARY_RESIDENCE, 15",
            "Conventional 30 on an investment home,  450000,  120000, CONVENTIONAL, INVESTMENT,        30",
            "FHA 30,                                 350000,  20000,  FHA,          PRIMARY_RESIDENCE, 30",
            "VA 30,                                  420000,  0,      VA,           PRIMARY_RESIDENCE, 30",
            "Jumbo 30,                               1400000, 350000, JUMBO,        PRIMARY_RESIDENCE, 30",
            "Jumbo 30 on a loan too small for jumbo, 400000,  80000,  JUMBO,        PRIMARY_RESIDENCE, 30"
    })
    void theAgentReceivesTheSameQuoteAsTheWebsite(String scenario, BigDecimal homePrice, BigDecimal downPayment,
                                                  String program, String propertyUse, int termYears) throws Exception {
        JsonNode web = webQuote(homePrice, downPayment, program, propertyUse, termYears);
        JsonNode mcp = agentQuote(homePrice, downPayment, program, propertyUse, termYears);

        // Same options, in the same order, with every field the agent sees equal to the web value.
        assertThat(mcp.get("options")).as("options for %s", scenario).hasSameSizeAs(web.get("options"));
        for (int i = 0; i < web.get("options").size(); i++) {
            JsonNode webOption = web.get("options").get(i);
            JsonNode mcpOption = mcp.get("options").get(i);
            for (Iterator<String> fields = mcpOption.fieldNames(); fields.hasNext(); ) {
                String field = fields.next();
                assertThat(webOption.has(field)).as("web option has field %s", field).isTrue();
                assertSame(mcpOption.get(field), webOption.get(field),
                        scenario + ", option " + webOption.get("investorCode").asText() + ", " + field);
            }
        }

        // Same headline figures and the same suggestion.
        for (String field : List.of("estimatedRate", "estimatedApr", "estimatedMonthlyPayment",
                "estimatedCashToClose", "qualificationTier", "suggestionReason")) {
            assertSame(mcp.get(field), web.get(field), scenario + ", " + field);
        }
        assertThat(textOrNull(mcp.get("suggestedInvestor"))).as("suggested investor for %s", scenario)
                .isEqualTo(suggestedInvestor(web));

        // Same products turned down, for the same reasons.
        assertThat(mcp.get("notOffered")).as("products not offered for %s", scenario)
                .hasSameSizeAs(web.get("ineligibleProducts"));
        for (int i = 0; i < web.get("ineligibleProducts").size(); i++) {
            for (String field : List.of("investorCode", "investorName", "productName", "reasons")) {
                assertSame(mcp.get("notOffered").get(i).get(field), web.get("ineligibleProducts").get(i).get(field),
                        scenario + ", not offered " + i + ", " + field);
            }
        }

        // The scenario list is only worth something if it covers both outcomes.
        if (scenario.contains("too small")) {
            assertThat(web.get("options")).isEmpty();
            assertThat(web.get("ineligibleProducts")).isNotEmpty();
        } else {
            assertThat(web.get("options")).isNotEmpty();
        }
    }

    @Test
    void theAgentSeesTheThreePricingTools() {
        assertThat(agent.listTools().tools()).extracting(Tool::name)
                .containsExactlyInAnyOrder("getRateQuote", "listLoanPrograms", "getLoanProgramDetails");
    }

    /**
     * A model that is not told otherwise will answer an eligibility question from what it
     * already knows about mortgages, which is not what this catalog says. The server's
     * instructions, sent to every agent when the session opens, say to price with the tools.
     */
    @Test
    void theServerTellsEveryAgentToAnswerFromTheToolsAndNotFromMemory() {
        assertThat(session.instructions().replaceAll("\\s+", " "))
                .contains("getRateQuote")
                .containsIgnoringCase("general knowledge");
    }

    /** The two catalog tools do not carry eligibility limits, and they say where to get them. */
    @Test
    void theCatalogToolsSendAnAgentToGetRateQuoteForEligibility() {
        assertThat(agent.listTools().tools())
                .filteredOn(tool -> !tool.name().equals("getRateQuote"))
                .hasSize(2)
                .allSatisfy(tool -> assertThat(tool.description().replaceAll("\\s+", " ")).as(tool.name())
                        .contains("do not include eligibility limits")
                        .contains("getRateQuote"));
    }

    @Test
    void theTimeAQuoteWasPricedReachesTheAgentAsTextItCanRead() throws Exception {
        JsonNode mcp = agentQuote(new BigDecimal("525000"), new BigDecimal("60000"), "CONVENTIONAL",
                "PRIMARY_RESIDENCE", 30);

        // Not an array of numbers such as [2027,1,2,2,13,16,454941000].
        assertThat(mcp.get("pricedAt").isTextual()).as("pricedAt: %s", mcp.get("pricedAt")).isTrue();
        assertThat(mcp.get("pricedAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?");
    }

    @Test
    void aRequestWithoutAKeyIsRefusedBeforeASessionOpens() throws Exception {
        HttpResponse<Void> response = http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp"))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE))
                        .build(),
                HttpResponse.BodyHandlers.discarding());

        assertThat(response.statusCode()).isEqualTo(401);
    }

    /** The call harbor-api makes for a public quote. */
    private JsonNode webQuote(BigDecimal homePrice, BigDecimal downPayment, String program, String propertyUse,
                              int termYears) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobType", "PUBLIC_QUOTE");
        body.put("quoteId", 1L);
        body.put("homePrice", homePrice);
        body.put("downPayment", downPayment);
        body.put("zipCode", "89101");
        body.put("loanProgram", program);
        body.put("propertyUse", propertyUse);
        body.put("termYears", termYears);

        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/internal/quotes/calculate"))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer any-token-the-validator-is-mocked")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).as("web quote status: %s", response.body()).isEqualTo(200);
        return json.readTree(response.body());
    }

    /** The same scenario asked for over MCP, as an agent would. */
    private JsonNode agentQuote(BigDecimal homePrice, BigDecimal downPayment, String program, String propertyUse,
                                int termYears) throws Exception {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("homePrice", homePrice);
        arguments.put("downPayment", downPayment);
        arguments.put("zipCode", "89101");
        arguments.put("loanProgram", program);
        arguments.put("propertyUse", propertyUse);
        arguments.put("termYears", termYears);

        CallToolResult result = agent.callTool(new CallToolRequest("getRateQuote", arguments));

        assertThat(result.isError()).as("tool error: %s", result.content()).isNotEqualTo(Boolean.TRUE);
        return json.readTree(((TextContent) result.content().get(0)).text());
    }

    private static String suggestedInvestor(JsonNode web) {
        JsonNode suggestedProductId = web.get("suggestedProductId");
        if (suggestedProductId == null || suggestedProductId.isNull()) {
            return null;
        }
        List<String> matches = new ArrayList<>();
        web.get("options").forEach(option -> {
            if (option.get("productId").asLong() == suggestedProductId.asLong()) {
                matches.add(option.get("investorCode").asText());
            }
        });
        assertThat(matches).hasSize(1);
        return matches.get(0);
    }

    private static String textOrNull(JsonNode node) {
        return node == null || node.isNull() ? null : node.asText();
    }

    /** Equal JSON values, comparing numbers by value so 6.1750 and 6.175 count as the same. */
    private static void assertSame(JsonNode agentValue, JsonNode webValue, String what) {
        if (agentValue != null && webValue != null && agentValue.isNumber() && webValue.isNumber()) {
            assertThat(agentValue.decimalValue()).as(what).isEqualByComparingTo(webValue.decimalValue());
            return;
        }
        assertThat(agentValue).as(what).isEqualTo(webValue);
    }
}
