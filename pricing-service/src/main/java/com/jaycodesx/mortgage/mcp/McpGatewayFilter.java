package com.jaycodesx.mortgage.mcp;

import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyEvent.Type;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService.Caller;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The boundary in front of the agent-facing MCP endpoints (ADR-0053, ADR-0059).
 *
 * <p>It guards only the MCP transport, which is the one Streamable HTTP endpoint {@code /mcp}
 * (and anything below it). Everything else in pricing-service has its own service-token check
 * and is not touched here.
 *
 * <p>Every request is checked, in this order:
 * <ol>
 *   <li><b>Who is calling.</b> The request must carry an account holder's API key, in
 *       {@code X-API-Key} or as {@code Authorization: Bearer}. A key that is missing, unknown,
 *       revoked or expired gets the same 401.</li>
 *   <li><b>What the key may do.</b> The key needs the {@code pricing:read} scope, or 403.</li>
 *   <li><b>How often.</b> Each key has its own token bucket. Over the limit gets 429 without
 *       reaching the database or the pricing engine.</li>
 * </ol>
 *
 * <p>Every MCP message is its own HTTP request, and so are opening the listening stream (GET)
 * and ending the session (DELETE). All of them come through here, so a key that is revoked stops
 * working on the next message even if the agent's session is still open. Who is calling is
 * always taken from the key on the request, never from the session id.
 *
 * <p>The buckets are held in memory, which is correct for one instance. Several instances would
 * move them to a shared store; ADR-0053 notes that as future work.
 *
 * <p>Nothing here logs a key or any part of what a caller sent in its place.
 */
@Component
public class McpGatewayFilter extends OncePerRequestFilter {

    /** Request attribute holding the {@link Caller} once the key has been accepted. */
    public static final String CALLER_ATTRIBUTE = "harbor.mcp.caller";

    static final String API_KEY_HEADER = "X-API-Key";
    static final String SESSION_HEADER = "Mcp-Session-Id";
    static final String MCP_ENDPOINT = "/mcp";
    private static final String BEARER = "Bearer ";
    private static final int SC_TOO_MANY_REQUESTS = 429;
    private static final Logger log = LoggerFactory.getLogger(McpGatewayFilter.class);

    private final McpSecurityProperties properties;
    private final AgentApiKeyService apiKeys;
    private final ConcurrentHashMap<Long, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong refusedUnknown = new AtomicLong();

    public McpGatewayFilter(McpSecurityProperties properties, AgentApiKeyService apiKeys) {
        this.properties = properties;
        this.apiKeys = apiKeys;
        if (!properties.enabled()) {
            log.warn("MCP gateway is switched off: the MCP endpoints accept requests with no API key.");
        }
    }

    /** Guard only the MCP transport, and nothing at all when the gateway is switched off. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.enabled()) {
            return true;
        }
        String path = request.getRequestURI();
        return !(path.equals(MCP_ENDPOINT) || path.startsWith(MCP_ENDPOINT + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // 1. Who is calling.
        Optional<Caller> authenticated = apiKeys.authenticate(presentedKey(request));
        if (authenticated.isEmpty()) {
            long refused = refusedUnknown.incrementAndGet();
            if (refused == 1 || refused % 100 == 0) {
                log.warn("MCP gateway has refused {} request(s) with a missing or invalid API key.", refused);
            }
            response.setHeader("WWW-Authenticate", "Bearer");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid API key");
            return;
        }
        Caller caller = authenticated.get();

        // 2. What the key may do. Every tool behind this gateway today is a pricing tool.
        if (!caller.hasScope(AgentApiKeyService.SCOPE_PRICING_READ)) {
            apiKeys.recordOccasionally(caller.keyId(), Type.REFUSED_SCOPE, AgentApiKeyService.SCOPE_PRICING_READ);
            response.sendError(HttpServletResponse.SC_FORBIDDEN,
                    "This API key does not have the " + AgentApiKeyService.SCOPE_PRICING_READ + " scope");
            return;
        }

        // 3. How often. tryConsume does not block: it takes a token or reports there is none.
        Bucket bucket = buckets.computeIfAbsent(caller.keyId(), id -> newBucket(caller));
        if (!bucket.tryConsume(1)) {
            apiKeys.recordOccasionally(caller.keyId(), Type.RATE_LIMITED, null);
            response.setStatus(SC_TOO_MANY_REQUESTS);
            response.setContentType("text/plain");
            response.getWriter().write("Rate limit exceeded. Try again shortly.");
            return;
        }

        // The request that opens a session is the only POST that has no session id yet.
        if ("POST".equals(request.getMethod()) && request.getHeader(SESSION_HEADER) == null) {
            apiKeys.record(caller.keyId(), Type.SESSION_OPENED, null);
        }
        request.setAttribute(CALLER_ATTRIBUTE, caller);
        chain.doFilter(request, response);
    }

    /** The key from {@code X-API-Key}, or from {@code Authorization: Bearer}. Null if neither. */
    private static String presentedKey(HttpServletRequest request) {
        String header = request.getHeader(API_KEY_HEADER);
        if (header != null && !header.isBlank()) {
            return header.trim();
        }
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return authorization.substring(BEARER.length()).trim();
        }
        return null;
    }

    private Bucket newBucket(Caller caller) {
        int perMinute = caller.requestsPerMinute() != null ? caller.requestsPerMinute() : properties.requestsPerMinute();
        Bandwidth limit = Bandwidth.builder()
                .capacity(perMinute)
                .refillGreedy(perMinute, Duration.ofMinutes(1))
                .build();
        return Bucket.builder().addLimit(limit).build();
    }
}
