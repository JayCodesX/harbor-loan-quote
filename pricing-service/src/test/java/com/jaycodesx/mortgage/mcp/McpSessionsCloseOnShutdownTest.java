package com.jaycodesx.mortgage.mcp;

import io.modelcontextprotocol.server.transport.WebMvcStreamableServerTransportProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.web.context.WebServerGracefulShutdownLifecycle;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class McpSessionsCloseOnShutdownTest {

    @Test
    void itStopsBeforeTheWebServerStartsWaitingForOpenRequests() {
        // Lifecycle beans stop from the highest phase down.
        assertThat(new McpSessionsCloseOnShutdown(provider(null)).getPhase())
                .isGreaterThan(WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE);
    }

    @Test
    void stoppingClosesTheAgentsSessions() {
        WebMvcStreamableServerTransportProvider transport = mock(WebMvcStreamableServerTransportProvider.class);
        when(transport.closeGracefully()).thenReturn(Mono.empty());
        McpSessionsCloseOnShutdown lifecycle = new McpSessionsCloseOnShutdown(provider(transport));
        lifecycle.start();

        lifecycle.stop();

        verify(transport).closeGracefully();
        assertThat(lifecycle.isRunning()).isFalse();
    }

    @Test
    void aFailureToCloseDoesNotStopTheShutdown() {
        WebMvcStreamableServerTransportProvider transport = mock(WebMvcStreamableServerTransportProvider.class);
        when(transport.closeGracefully()).thenReturn(Mono.error(new IllegalStateException("already closed")));
        McpSessionsCloseOnShutdown lifecycle = new McpSessionsCloseOnShutdown(provider(transport));

        assertThatCode(lifecycle::stop).doesNotThrowAnyException();
    }

    @Test
    void withNoMcpTransportThereIsNothingToDo() {
        assertThatCode(new McpSessionsCloseOnShutdown(provider(null))::stop).doesNotThrowAnyException();
    }

    private static ObjectProvider<WebMvcStreamableServerTransportProvider> provider(
            WebMvcStreamableServerTransportProvider transport) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory(
                transport == null ? Map.of() : Map.of("transport", transport));
        return beans.getBeanProvider(WebMvcStreamableServerTransportProvider.class);
    }
}
