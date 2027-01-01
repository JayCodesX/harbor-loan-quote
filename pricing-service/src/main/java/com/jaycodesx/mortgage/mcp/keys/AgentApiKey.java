package com.jaycodesx.mortgage.mcp.keys;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * One account holder's key for the agent boundary (ADR-0059).
 *
 * <p>The key itself is not here. {@code keyHash} is the SHA-256 of the whole key and
 * {@code keyPrefix} is its short public part, which is how a presented key is found and what
 * the owner sees in their list. All times are UTC.
 *
 * <p>A key is never deleted. Revoking sets {@code revokedAt}.
 */
@Entity
@Table(name = "agent_api_key")
public class AgentApiKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, length = 16)
    private String keyPrefix;

    @Column(nullable = false, updatable = false, length = 64)
    private String keyHash;

    @Column(nullable = false, updatable = false)
    private String ownerSubject;

    @Column(nullable = false, updatable = false, length = 100)
    private String name;

    /** Comma separated, in a fixed order. Read it through {@link #scopeSet()}. */
    @Column(nullable = false, updatable = false)
    private String scopes;

    /** This key's own limit. Null means the configured default. */
    @Column(updatable = false)
    private Integer requestsPerMinute;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(updatable = false)
    private LocalDateTime expiresAt;

    private LocalDateTime revokedAt;

    private LocalDateTime lastUsedAt;

    protected AgentApiKey() {
        // JPA only
    }

    public AgentApiKey(String keyPrefix, String keyHash, String ownerSubject, String name, Set<String> scopes,
                       Integer requestsPerMinute, LocalDateTime createdAt, LocalDateTime expiresAt) {
        this.keyPrefix = keyPrefix;
        this.keyHash = keyHash;
        this.ownerSubject = ownerSubject;
        this.name = name;
        this.scopes = scopes.stream().sorted().collect(Collectors.joining(","));
        this.requestsPerMinute = requestsPerMinute;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public Set<String> scopeSet() {
        return Arrays.stream(scopes.split(","))
                .filter(scope -> !scope.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpiredAt(LocalDateTime now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    /** ACTIVE, REVOKED or EXPIRED. Revoked wins when both are true. */
    public String statusAt(LocalDateTime now) {
        if (isRevoked()) {
            return "REVOKED";
        }
        return isExpiredAt(now) ? "EXPIRED" : "ACTIVE";
    }

    void revoke(LocalDateTime when) {
        if (revokedAt == null) {
            revokedAt = when;
        }
    }

    void markUsed(LocalDateTime when) {
        lastUsedAt = when;
    }

    public Long getId() { return id; }
    public String getKeyPrefix() { return keyPrefix; }
    public String getKeyHash() { return keyHash; }
    public String getOwnerSubject() { return ownerSubject; }
    public String getName() { return name; }
    public Integer getRequestsPerMinute() { return requestsPerMinute; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getRevokedAt() { return revokedAt; }
    public LocalDateTime getLastUsedAt() { return lastUsedAt; }
}
