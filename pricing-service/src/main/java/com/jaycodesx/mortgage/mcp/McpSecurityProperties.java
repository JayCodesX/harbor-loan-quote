package com.jaycodesx.mortgage.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the agent-facing MCP boundary (ADR-0053, ADR-0059).
 *
 * <p>There are no keys here. Each account holder creates their own, and they are stored hashed
 * in the database. These properties only switch the gateway and set the default rate limit.
 *
 * <p>Bound from {@code harbor.mcp.*} in application.yml via constructor binding.
 *
 * @param enabled           whether {@link McpGatewayFilter} guards the MCP paths. On unless it
 *                          is explicitly set to false.
 * @param requestsPerMinute the per-key limit for a key that does not carry its own
 */
@ConfigurationProperties(prefix = "harbor.mcp")
public record McpSecurityProperties(
        Boolean enabled,
        int requestsPerMinute
) {
    public McpSecurityProperties {
        if (enabled == null) {
            enabled = Boolean.TRUE;
        }
        if (requestsPerMinute <= 0) {
            requestsPerMinute = 60;
        }
    }
}
