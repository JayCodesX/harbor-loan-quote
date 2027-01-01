package com.jaycodesx.mortgage.mcp.keys;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A key as its owner may see it. {@code key} is the key itself and is only ever set on the
 * response to creating it; it is null everywhere else. All times are UTC.
 */
public record AgentApiKeyDto(
        Long id,
        String name,
        String keyPrefix,
        List<String> scopes,
        Integer requestsPerMinute,
        String status,
        LocalDateTime createdAt,
        LocalDateTime expiresAt,
        LocalDateTime revokedAt,
        LocalDateTime lastUsedAt,
        String key
) {
    static AgentApiKeyDto of(AgentApiKey record, LocalDateTime now, String key) {
        return new AgentApiKeyDto(
                record.getId(),
                record.getName(),
                record.getKeyPrefix(),
                record.scopeSet().stream().sorted().toList(),
                record.getRequestsPerMinute(),
                record.statusAt(now),
                record.getCreatedAt(),
                record.getExpiresAt(),
                record.getRevokedAt(),
                record.getLastUsedAt(),
                key);
    }
}
