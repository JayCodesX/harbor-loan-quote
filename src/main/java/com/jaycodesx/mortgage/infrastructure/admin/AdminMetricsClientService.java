package com.jaycodesx.mortgage.infrastructure.admin;

import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.ParameterizedTypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;

@Service
@EnableConfigurationProperties(InternalServiceClientProperties.class)
public class AdminMetricsClientService {

    private final InternalServiceClientProperties properties;
    private final ServiceTokenService serviceTokenService;

    public AdminMetricsClientService(
            InternalServiceClientProperties properties,
            ServiceTokenService serviceTokenService
    ) {
        this.properties = properties;
        this.serviceTokenService = serviceTokenService;
    }

    public PricingMetricsResponseDto fetchPricingMetrics() {
        return get(properties.pricingBaseUrl(), properties.pricingAudience(), properties.pricingScope(), PricingMetricsResponseDto.class);
    }

    public NotificationMetricsResponseDto fetchNotificationMetrics() {
        return get(properties.notificationBaseUrl(), properties.notificationAudience(), properties.notificationScope(), NotificationMetricsResponseDto.class);
    }

    public List<AdminPricingProductResponseDto> fetchProducts() {
        return getList(properties.pricingBaseUrl(), properties.pricingAudience(), properties.pricingScope(),
                "/internal/admin/products", new ParameterizedTypeReference<List<AdminPricingProductResponseDto>>() {});
    }

    /**
     * Forwards one admin request to pricing-service's catalog endpoints and returns its answer.
     *
     * <p>The investor, product, terms version and markup version shapes belong to
     * pricing-service, and so does their validation. harbor-api adds the admin check (in the
     * controller) and the service token (here) and otherwise stays out of the way, so a field
     * added to a terms version needs no change in this service.
     *
     * @param path the path under {@code /internal/admin}, for example {@code /products/7/terms-versions}
     * @param body the request body, or null for a GET
     * @throws org.springframework.web.client.RestClientResponseException when pricing-service
     *         rejects the request; the controller relays its status and message
     */
    public JsonNode pricingCatalog(HttpMethod method, String path, JsonNode body) {
        RestClient.RequestBodySpec request = RestClient.builder().baseUrl(properties.pricingBaseUrl()).build()
                .method(method)
                .uri("/internal/admin" + path)
                .header(HttpHeaders.AUTHORIZATION, bearer(properties.pricingAudience(), properties.pricingScope()));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return request.retrieve().body(JsonNode.class);
    }

    public AdminRateSheetPublishResponseDto publishRateSheet(AdminRateSheetPublishRequestDto request) {
        return RestClient.builder().baseUrl(properties.pricingBaseUrl()).build()
                .post()
                .uri("/internal/admin/rate-sheets")
                .header(HttpHeaders.AUTHORIZATION, bearer(properties.pricingAudience(), properties.pricingScope()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(AdminRateSheetPublishResponseDto.class);
    }

    private <T> T get(String baseUrl, String audience, String scope, Class<T> responseType) {
        return RestClient.builder().baseUrl(baseUrl).build()
                .get()
                .uri("/internal/admin/metrics")
                .header(HttpHeaders.AUTHORIZATION, bearer(audience, scope))
                .retrieve()
                .body(responseType);
    }

    private <T> List<T> getList(String baseUrl, String audience, String scope, String uri,
                                ParameterizedTypeReference<List<T>> responseType) {
        return RestClient.builder().baseUrl(baseUrl).build()
                .get()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, bearer(audience, scope))
                .retrieve()
                .body(responseType);
    }

    private String bearer(String audience, String scope) {
        return "Bearer " + serviceTokenService.generateToken(audience, scope);
    }
}
