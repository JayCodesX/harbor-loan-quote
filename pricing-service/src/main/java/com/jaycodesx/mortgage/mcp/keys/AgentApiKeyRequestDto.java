package com.jaycodesx.mortgage.mcp.keys;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * A request to create a key, as harbor-api sends it on behalf of a signed-in user.
 *
 * @param ownerSubject the account the key belongs to, taken by harbor-api from the user's token
 * @param scopes       what the key may do; harbor-api decides which scopes this user may have
 * @param expiresAt    optional UTC expiry
 */
public record AgentApiKeyRequestDto(
        String ownerSubject,
        String name,
        Set<String> scopes,
        Integer requestsPerMinute,
        LocalDateTime expiresAt
) {
}
