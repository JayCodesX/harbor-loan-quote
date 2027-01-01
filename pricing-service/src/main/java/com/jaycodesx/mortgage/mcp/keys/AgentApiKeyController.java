package com.jaycodesx.mortgage.mcp.keys;

import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenValidator;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService.IssuedKey;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Key management for harbor-api (ADR-0059). Internal: every call needs the service token, and
 * harbor-api says which account it is acting for after checking the user's own sign-in.
 *
 * <p>The list and revoke calls take the owner and only ever touch that owner's keys.
 */
@RestController
@RequestMapping("/internal/agent-keys")
public class AgentApiKeyController {

    private final AgentApiKeyService service;
    private final ServiceTokenValidator serviceTokenValidator;
    private final Clock clock;

    public AgentApiKeyController(AgentApiKeyService service, ServiceTokenValidator serviceTokenValidator,
                                 Clock clock) {
        this.service = service;
        this.serviceTokenValidator = serviceTokenValidator;
        this.clock = clock;
    }

    @PostMapping
    public ResponseEntity<Object> create(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody AgentApiKeyRequestDto request
    ) {
        requireServiceToken(authorizationHeader);
        try {
            IssuedKey issued = service.issue(request.ownerSubject(), request.name(), request.scopes(),
                    request.requestsPerMinute(), request.expiresAt());
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(AgentApiKeyDto.of(issued.record(), now(), issued.key()));
        } catch (IllegalArgumentException rejected) {
            return refused(rejected);
        }
    }

    @GetMapping
    public ResponseEntity<List<AgentApiKeyDto>> list(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestParam("owner") String ownerSubject
    ) {
        requireServiceToken(authorizationHeader);
        LocalDateTime now = now();
        return ResponseEntity.ok(service.list(ownerSubject).stream()
                .map(key -> AgentApiKeyDto.of(key, now, null))
                .toList());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Object> revoke(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestParam("owner") String ownerSubject
    ) {
        requireServiceToken(authorizationHeader);
        try {
            return ResponseEntity.ok(AgentApiKeyDto.of(service.revoke(id, ownerSubject), now(), null));
        } catch (IllegalArgumentException rejected) {
            return refused(rejected);
        }
    }

    /** Anything but a valid service token is a plain 401, with no detail about why. */
    private void requireServiceToken(String authorizationHeader) {
        try {
            serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Service token required");
        }
    }

    private static ResponseEntity<Object> refused(IllegalArgumentException rejected) {
        HttpStatus status = "API key not found".equals(rejected.getMessage())
                ? HttpStatus.NOT_FOUND
                : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(Map.of("message", String.valueOf(rejected.getMessage())));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
