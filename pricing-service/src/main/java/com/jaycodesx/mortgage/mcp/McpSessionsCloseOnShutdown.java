package com.jaycodesx.mortgage.mcp;

import io.modelcontextprotocol.server.transport.WebMvcStreamableServerTransportProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.context.WebServerGracefulShutdownLifecycle;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Ends the agents' MCP sessions when the service is told to stop (ADR-0060).
 *
 * <p>An agent may hold a listening stream open for as long as it is connected. The web server's
 * graceful shutdown waits for open requests to finish, and such a stream never finishes by
 * itself, so without this every stop or deploy with one agent connected sat out the whole
 * shutdown timeout. Closing the sessions first lets the server stop as soon as real work is done.
 * A connected agent sees its session end and opens a new one against the next instance.
 *
 * <p>Lifecycle beans stop from the highest phase down. This one sits one step above the web
 * server's graceful shutdown, so it runs just before the server starts waiting.
 */
@Component
public class McpSessionsCloseOnShutdown implements SmartLifecycle {

    static final int PHASE = WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE + 1;
    private static final Duration LIMIT = Duration.ofSeconds(5);
    private static final Logger log = LoggerFactory.getLogger(McpSessionsCloseOnShutdown.class);

    private final ObjectProvider<WebMvcStreamableServerTransportProvider> transport;
    private volatile boolean running;

    public McpSessionsCloseOnShutdown(ObjectProvider<WebMvcStreamableServerTransportProvider> transport) {
        this.transport = transport;
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        transport.ifAvailable(provider -> {
            try {
                provider.closeGracefully().block(LIMIT);
                log.info("MCP sessions closed ahead of shutdown.");
            } catch (RuntimeException e) {
                // Shutdown goes on either way. The web server's own timeout is the backstop.
                log.warn("MCP sessions did not close cleanly ahead of shutdown: {}", e.toString());
            }
        });
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }
}
