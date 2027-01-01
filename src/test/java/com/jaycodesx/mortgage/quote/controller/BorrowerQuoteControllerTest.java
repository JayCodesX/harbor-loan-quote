package com.jaycodesx.mortgage.quote.controller;

import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import com.jaycodesx.mortgage.quote.dto.LoanQuoteResponseDto;
import com.jaycodesx.mortgage.quote.service.LoanQuoteService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Being signed in is not enough to read a quote by id: it has to be the caller's own.
 */
@ExtendWith(MockitoExtension.class)
class BorrowerQuoteControllerTest {

    @Mock
    private LoanQuoteService loanQuoteService;
    @Mock
    private UserTokenAuthorizationService userTokenAuthorizationService;

    @InjectMocks
    private BorrowerQuoteController borrowerQuoteController;

    @Test
    void ownerCanReadTheirQuote() {
        when(userTokenAuthorizationService.extractSubject("Bearer owner")).thenReturn("owner@example.com");
        when(loanQuoteService.getQuoteForOwner(7L, null, "owner@example.com")).thenReturn(Optional.of(quote()));

        assertThat(borrowerQuoteController.getQuote(7L, "Bearer owner").block().getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void anotherSignedInUserGetsNotFound() {
        when(userTokenAuthorizationService.extractSubject("Bearer other")).thenReturn("other@example.com");
        when(loanQuoteService.getQuoteForOwner(7L, null, "other@example.com")).thenReturn(Optional.empty());

        assertThat(borrowerQuoteController.getQuote(7L, "Bearer other").block().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(loanQuoteService, never()).getQuote(any());
    }

    @Test
    void aMissingTokenIsUnauthorized() {
        when(userTokenAuthorizationService.extractSubject(null)).thenThrow(new IllegalArgumentException("Missing bearer token"));

        assertThat(borrowerQuoteController.getQuote(7L, null).block().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static LoanQuoteResponseDto quote() {
        return new LoanQuoteResponseDto(
                7L, "owner@example.com", "session-7", "COMPLETED", false, "PUBLIC", "ESTIMATED", false, false,
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "89101", "CONVENTIONAL",
                "PRIMARY_RESIDENCE", 30, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                "Market Estimate", "next", null, null, null,
                java.util.List.of(), null, null, java.util.List.of(), null
        );
    }
}
