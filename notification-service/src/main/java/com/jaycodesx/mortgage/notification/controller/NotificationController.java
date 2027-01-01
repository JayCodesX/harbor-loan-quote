package com.jaycodesx.mortgage.notification.controller;

import com.jaycodesx.mortgage.notification.dto.LoanQuoteNotificationDto;
import com.jaycodesx.mortgage.notification.service.NotificationSnapshotService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Optional;

@RestController
@RequestMapping("/notifications/quotes")
public class NotificationController {

    private final NotificationSnapshotService notificationSnapshotService;

    public NotificationController(NotificationSnapshotService notificationSnapshotService) {
        this.notificationSnapshotService = notificationSnapshotService;
    }

    /**
     * A snapshot is returned only to the browser session that owns the quote. The
     * session arrives as the {@code X-Session-Id} header, or as a {@code sessionId}
     * query parameter because a browser EventSource cannot set headers. A caller
     * with no matching session gets "not found", the same as for a missing quote.
     */
    @GetMapping("/{id}")
    public Mono<ResponseEntity<LoanQuoteNotificationDto>> getQuoteNotification(
            @PathVariable Long id,
            @RequestHeader(value = "X-Session-Id", required = false) String sessionHeader,
            @RequestParam(value = "sessionId", required = false) String sessionParam
    ) {
        String sessionId = sessionHeader != null ? sessionHeader : sessionParam;
        return Mono.just(notificationSnapshotService.find(id)
                .filter(snapshot -> ownedBy(snapshot, sessionId))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build()));
    }

    @GetMapping(path = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<LoanQuoteNotificationDto>> streamQuote(
            @PathVariable Long id,
            @RequestHeader(value = "X-Session-Id", required = false) String sessionHeader,
            @RequestParam(value = "sessionId", required = false) String sessionParam
    ) {
        String sessionId = sessionHeader != null ? sessionHeader : sessionParam;
        return Flux.interval(Duration.ZERO, Duration.ofSeconds(2))
                .map(tick -> notificationSnapshotService.find(id).filter(snapshot -> ownedBy(snapshot, sessionId)))
                .filter(Optional::isPresent)
                .map(Optional::orElseThrow)
                .distinctUntilChanged()
                .takeUntil(snapshot -> !isInFlight(snapshot.processingStatus()))
                .map(snapshot -> ServerSentEvent.<LoanQuoteNotificationDto>builder()
                        .event("quote-notification")
                        .id(String.valueOf(snapshot.id()))
                        .data(snapshot)
                        .build());
    }

    private static boolean ownedBy(LoanQuoteNotificationDto snapshot, String sessionId) {
        return sessionId != null && !sessionId.isBlank() && sessionId.equals(snapshot.sessionId());
    }

    private boolean isInFlight(String processingStatus) {
        return "QUEUED".equalsIgnoreCase(processingStatus)
                || "PROCESSING".equalsIgnoreCase(processingStatus)
                || "PENDING".equalsIgnoreCase(processingStatus);
    }
}
