package com.jaycodesx.mortgage.apikey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jaycodesx.mortgage.infrastructure.admin.InternalServiceClientProperties;
import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * Talks to pricing-service's key management endpoints for one account (ADR-0059).
 *
 * <p>pricing-service stores and checks the keys because it owns the agent boundary. This class
 * adds the service token and says which account the call is for. The caller has already
 * established who that is from the user's own token.
 *
 * <p>Each method throws {@link org.springframework.web.client.RestClientResponseException} when
 * pricing-service refuses; the controller relays its status and message.
 */
@Service
@EnableConfigurationProperties(InternalServiceClientProperties.class)
public class ApiKeyClientService {

    private static final String PATH = "/internal/agent-keys";

    private final InternalServiceClientProperties properties;
    private final ServiceTokenService serviceTokenService;

    public ApiKeyClientService(InternalServiceClientProperties properties, ServiceTokenService serviceTokenService) {
        this.properties = properties;
        this.serviceTokenService = serviceTokenService;
    }

    /** Creates a key. The answer is the only place the key itself ever appears. */
    public JsonNode create(String ownerSubject, String name, Set<String> scopes, LocalDateTime expiresAt) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("ownerSubject", ownerSubject);
        body.put("name", name);
        scopes.stream().sorted().forEach(body.putArray("scopes")::add);
        if (expiresAt != null) {
            body.put("expiresAt", expiresAt.toString());
        }
        return client().post()
                .uri(PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode list(String ownerSubject) {
        return client().get()
                .uri(uri -> uri.path(PATH).queryParam("owner", ownerSubject).build())
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode revoke(long id, String ownerSubject) {
        return client().delete()
                .uri(uri -> uri.path(PATH + "/{id}").queryParam("owner", ownerSubject).build(id))
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .retrieve()
                .body(JsonNode.class);
    }

    private RestClient client() {
        return RestClient.builder().baseUrl(properties.pricingBaseUrl()).build();
    }

    private String bearer() {
        return "Bearer " + serviceTokenService.generateToken(properties.pricingAudience(), properties.pricingScope());
    }
}
