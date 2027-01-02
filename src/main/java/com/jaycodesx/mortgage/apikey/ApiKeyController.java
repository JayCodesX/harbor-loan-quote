package com.jaycodesx.mortgage.apikey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService.SignedInUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A signed-in user's API keys for connecting an AI agent to the pricing tools (ADR-0059).
 *
 * <p>Two rules hold for every call here:
 * <ul>
 *   <li>The account a call acts on is the one in the user's token. Nothing in the request can
 *       name another account.</li>
 *   <li>The scopes on a new key are decided here. Every key gets {@code pricing:read}. The
 *       staff scope is added only when the user asks for it and their token has the admin
 *       role.</li>
 * </ul>
 */
@RestController
@RequestMapping("/account/api-keys")
public class ApiKeyController {

    static final String SCOPE_PRICING_READ = "pricing:read";
    static final String SCOPE_STAFF_READ = "staff:read";
    private static final int MAX_EXPIRY_DAYS = 365;
    private static final ObjectMapper ERROR_BODY_READER = new ObjectMapper();

    private final ApiKeyClientService pricing;
    private final UserTokenAuthorizationService tokens;
    private final Clock clock;

    @Autowired
    public ApiKeyController(ApiKeyClientService pricing, UserTokenAuthorizationService tokens) {
        this(pricing, tokens, Clock.systemUTC());
    }

    ApiKeyController(ApiKeyClientService pricing, UserTokenAuthorizationService tokens, Clock clock) {
        this.pricing = pricing;
        this.tokens = tokens;
        this.clock = clock;
    }

    @GetMapping
    public ResponseEntity<Object> list(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader) {
        return forSignedInUser(authorizationHeader, user -> ok(HttpStatus.OK, () -> pricing.list(user.subject())));
    }

    @PostMapping
    public ResponseEntity<Object> create(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody ApiKeyCreateRequestDto request) {
        return forSignedInUser(authorizationHeader, user -> {
            Set<String> scopes = new LinkedHashSet<>();
            scopes.add(SCOPE_PRICING_READ);
            if (Boolean.TRUE.equals(request.staffAccess())) {
                if (!user.admin()) {
                    return refused(HttpStatus.FORBIDDEN, "Staff access needs an admin account");
                }
                scopes.add(SCOPE_STAFF_READ);
            }
            LocalDateTime expiresAt = null;
            if (request.expiresInDays() != null) {
                if (request.expiresInDays() < 1 || request.expiresInDays() > MAX_EXPIRY_DAYS) {
                    return refused(HttpStatus.BAD_REQUEST,
                            "expiresInDays must be between 1 and " + MAX_EXPIRY_DAYS);
                }
                expiresAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).plusDays(request.expiresInDays());
            }
            String name = request.name() == null ? "" : request.name();
            LocalDateTime expiry = expiresAt;
            return ok(HttpStatus.CREATED, () -> pricing.create(user.subject(), name, Set.copyOf(scopes), expiry));
        });
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Object> revoke(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable long id) {
        return forSignedInUser(authorizationHeader, user -> ok(HttpStatus.OK, () -> pricing.revoke(id, user.subject())));
    }

    private interface SignedInCall {
        ResponseEntity<Object> run(SignedInUser user);
    }

    private ResponseEntity<Object> forSignedInUser(String authorizationHeader, SignedInCall call) {
        SignedInUser user;
        try {
            user = tokens.signedInUser(authorizationHeader);
        } catch (IllegalArgumentException notSignedIn) {
            return refused(HttpStatus.UNAUTHORIZED, "Sign in to manage API keys");
        }
        return call.run(user);
    }

    /** Runs a pricing-service call. A 4xx from it is passed back with its message. */
    private static ResponseEntity<Object> ok(HttpStatus status, Supplier<JsonNode> call) {
        try {
            return ResponseEntity.status(status).body(call.get());
        } catch (RestClientResponseException rejected) {
            if (!rejected.getStatusCode().is4xxClientError()) {
                throw rejected;
            }
            String message = "The request was refused";
            try {
                JsonNode answered = ERROR_BODY_READER.readTree(rejected.getResponseBodyAsString());
                if (answered != null && answered.hasNonNull("message")) {
                    message = answered.get("message").asText();
                }
            } catch (Exception unreadable) {
                // Keep the generic message.
            }
            return refused(HttpStatus.valueOf(rejected.getStatusCode().value()), message);
        }
    }

    private static ResponseEntity<Object> refused(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
