package com.jaycodesx.mortgage.infrastructure.admin;

import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/admin")
public class AdminOperationsController {

    private static final ObjectMapper ERROR_BODY_READER = new ObjectMapper();

    private final UserTokenAuthorizationService userTokenAuthorizationService;
    private final AdminMetricsClientService adminMetricsClientService;
    private final AdminReportService adminReportService;

    public AdminOperationsController(
            UserTokenAuthorizationService userTokenAuthorizationService,
            AdminMetricsClientService adminMetricsClientService,
            AdminReportService adminReportService
    ) {
        this.userTokenAuthorizationService = userTokenAuthorizationService;
        this.adminMetricsClientService = adminMetricsClientService;
        this.adminReportService = adminReportService;
    }

    @GetMapping("/products")
    public Mono<ResponseEntity<List<AdminPricingProductResponseDto>>> getProducts(@RequestHeader(value = "Authorization", required = false) String authorizationHeader) {
        return adminCall(authorizationHeader, () -> ResponseEntity.ok(adminMetricsClientService.fetchProducts()));
    }

    @PostMapping("/products")
    public Mono<ResponseEntity<JsonNode>> createProduct(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody JsonNode request
    ) {
        return catalogCall(authorizationHeader, HttpStatus.CREATED, HttpMethod.POST, "/products", request);
    }

    @PutMapping("/products/{id}")
    public Mono<ResponseEntity<JsonNode>> updateProduct(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody JsonNode request
    ) {
        return catalogCall(authorizationHeader, HttpStatus.OK, HttpMethod.PUT, "/products/" + id, request);
    }

    @GetMapping("/products/{id}/terms-versions")
    public Mono<ResponseEntity<JsonNode>> getTermsVersions(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id
    ) {
        return catalogCall(authorizationHeader, HttpStatus.OK, HttpMethod.GET, "/products/" + id + "/terms-versions", null);
    }

    /** Saving changed terms never edits a version. It writes a new one with its own effective time. */
    @PostMapping("/products/{id}/terms-versions")
    public Mono<ResponseEntity<JsonNode>> createTermsVersion(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody JsonNode request
    ) {
        return catalogCall(authorizationHeader, HttpStatus.CREATED, HttpMethod.POST, "/products/" + id + "/terms-versions", request);
    }

    @GetMapping("/products/{id}/markup-versions")
    public Mono<ResponseEntity<JsonNode>> getMarkupVersions(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id
    ) {
        return catalogCall(authorizationHeader, HttpStatus.OK, HttpMethod.GET, "/products/" + id + "/markup-versions", null);
    }

    @PostMapping("/products/{id}/markup-versions")
    public Mono<ResponseEntity<JsonNode>> createMarkupVersion(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody JsonNode request
    ) {
        return catalogCall(authorizationHeader, HttpStatus.CREATED, HttpMethod.POST, "/products/" + id + "/markup-versions", request);
    }

    @GetMapping("/investors")
    public Mono<ResponseEntity<JsonNode>> getInvestors(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader
    ) {
        return catalogCall(authorizationHeader, HttpStatus.OK, HttpMethod.GET, "/investors", null);
    }

    @PostMapping("/investors")
    public Mono<ResponseEntity<JsonNode>> createInvestor(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody JsonNode request
    ) {
        return catalogCall(authorizationHeader, HttpStatus.CREATED, HttpMethod.POST, "/investors", request);
    }

    @PutMapping("/investors/{id}")
    public Mono<ResponseEntity<JsonNode>> updateInvestor(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody JsonNode request
    ) {
        return catalogCall(authorizationHeader, HttpStatus.OK, HttpMethod.PUT, "/investors/" + id, request);
    }

    @PostMapping("/reports/query")
    public Mono<ResponseEntity<AdminReportResponseDto>> queryReport(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody AdminReportQueryDto query
    ) {
        return adminCall(authorizationHeader, () -> ResponseEntity.ok(adminReportService.runReport(query)));
    }

    @PostMapping("/rate-sheets")
    public Mono<ResponseEntity<Object>> publishRateSheet(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody AdminRateSheetPublishRequestDto request
    ) {
        return adminCall(authorizationHeader, () -> {
            try {
                return ResponseEntity.status(HttpStatus.CREATED).body((Object) adminMetricsClientService.publishRateSheet(request));
            } catch (RestClientResponseException rejected) {
                return relay(rejected);
            }
        });
    }

    /**
     * Runs one catalog request against pricing-service for an admin. When pricing-service
     * rejects it, its status and message are passed back so the admin console can show why.
     */
    private Mono<ResponseEntity<JsonNode>> catalogCall(String authorizationHeader, HttpStatus onSuccess,
                                                       HttpMethod method, String path, JsonNode body) {
        return adminCall(authorizationHeader, () -> {
            try {
                return ResponseEntity.status(onSuccess).body(adminMetricsClientService.pricingCatalog(method, path, body));
            } catch (RestClientResponseException rejected) {
                return relay(rejected);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> ResponseEntity<T> relay(RestClientResponseException rejected) {
        if (!rejected.getStatusCode().is4xxClientError()) {
            throw rejected;
        }
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        String message = null;
        try {
            JsonNode answered = ERROR_BODY_READER.readTree(rejected.getResponseBodyAsString());
            if (answered != null && answered.hasNonNull("message")) {
                message = answered.get("message").asText();
            }
        } catch (JsonProcessingException unreadable) {
            // Not JSON: fall through to the generic message.
        }
        body.put("message", message != null ? message : "pricing-service rejected the request");
        return (ResponseEntity<T>) ResponseEntity.status(rejected.getStatusCode()).body(body);
    }

    private <T> Mono<ResponseEntity<T>> adminCall(String authorizationHeader, Callable<ResponseEntity<T>> callable) {
        try {
            userTokenAuthorizationService.requireAdminUser(authorizationHeader);
            return Mono.fromCallable(callable).subscribeOn(Schedulers.boundedElastic());
        } catch (IllegalArgumentException ex) {
            HttpStatus status = "Admin role required".equals(ex.getMessage()) ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED;
            return Mono.error(new ResponseStatusException(status, ex.getMessage(), ex));
        }
    }
}
