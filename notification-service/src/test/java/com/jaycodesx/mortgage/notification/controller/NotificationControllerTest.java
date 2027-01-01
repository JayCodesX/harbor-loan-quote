package com.jaycodesx.mortgage.notification.controller;

import com.jaycodesx.mortgage.notification.dto.LoanQuoteNotificationDto;
import com.jaycodesx.mortgage.notification.service.NotificationSnapshotService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    @Mock
    private NotificationSnapshotService notificationSnapshotService;

    @InjectMocks
    private NotificationController notificationController;

    @Test
    void returnsSnapshotWhenPresent() {
        LoanQuoteNotificationDto snapshot = new LoanQuoteNotificationDto(
                3L, "session-3", "COMPLETED", false, "PUBLIC", "ESTIMATED", false, false,
                new BigDecimal("450000.00"), new BigDecimal("90000.00"), new BigDecimal("360000.00"),
                "60614", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30, new BigDecimal("6.1000"),
                new BigDecimal("6.2800"), new BigDecimal("2200.00"), new BigDecimal("99500.00"),
                "Prime", "Next step", null
        );
        when(notificationSnapshotService.find(3L)).thenReturn(Optional.of(snapshot));

        ResponseEntity<LoanQuoteNotificationDto> response = notificationController.getQuoteNotification(3L, "session-3", null).block();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(snapshot);

        // A browser EventSource cannot set headers, so the query parameter is accepted too.
        assertThat(notificationController.getQuoteNotification(3L, null, "session-3").block().getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void hidesSnapshotFromACallerWhoDoesNotOwnTheQuote() {
        when(notificationSnapshotService.find(3L)).thenReturn(Optional.of(snapshot("session-3", "COMPLETED")));

        assertThat(notificationController.getQuoteNotification(3L, "someone-else", null).block().getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notificationController.getQuoteNotification(3L, null, null).block().getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notificationController.getQuoteNotification(3L, " ", null).block().getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void streamsTheSnapshotOnlyToItsOwner() {
        when(notificationSnapshotService.find(3L)).thenReturn(Optional.of(snapshot("session-3", "COMPLETED")));

        assertThat(notificationController.streamQuote(3L, null, "session-3").blockFirst(Duration.ofSeconds(5)).data().sessionId())
                .isEqualTo("session-3");
        assertThat(notificationController.streamQuote(3L, null, "someone-else").take(Duration.ofMillis(2500)).collectList().block())
                .isEmpty();
    }

    private static LoanQuoteNotificationDto snapshot(String sessionId, String processingStatus) {
        return new LoanQuoteNotificationDto(
                3L, sessionId, processingStatus, false, "PUBLIC", "ESTIMATED", false, false,
                new BigDecimal("450000.00"), new BigDecimal("90000.00"), new BigDecimal("360000.00"),
                "60614", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30, new BigDecimal("6.1000"),
                new BigDecimal("6.2800"), new BigDecimal("2200.00"), new BigDecimal("99500.00"),
                "Prime", "Next step", null
        );
    }
}
