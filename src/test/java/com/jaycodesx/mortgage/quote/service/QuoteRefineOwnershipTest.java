package com.jaycodesx.mortgage.quote.service;

import com.jaycodesx.mortgage.consent.service.ConsentAuditLogService;
import com.jaycodesx.mortgage.infrastructure.metrics.QuoteMetricsService;
import com.jaycodesx.mortgage.lead.model.MortgageLead;
import com.jaycodesx.mortgage.lead.repository.MortgageLeadRepository;
import com.jaycodesx.mortgage.pricing.dto.QuoteCalculationRequestDto;
import com.jaycodesx.mortgage.pricing.dto.QuoteCalculationResponseDto;
import com.jaycodesx.mortgage.pricing.service.PricingServiceClient;
import com.jaycodesx.mortgage.quote.dto.LoanQuoteResponseDto;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.model.BorrowerQuoteProfile;
import com.jaycodesx.mortgage.quote.model.LoanQuote;
import com.jaycodesx.mortgage.quote.repository.BorrowerQuoteProfileRepository;
import com.jaycodesx.mortgage.quote.repository.LoanQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Who may refine a quote. Refining captures a lead in the caller's name, so it has the same
 * owner rule as reading: the browser session that created the quote, or the account it is
 * attached to. Quote ids are sequential, so knowing an id must never be enough.
 */
@ExtendWith(MockitoExtension.class)
class QuoteRefineOwnershipTest {

    private static final long QUOTE = 5L;
    private static final String OWNER_SESSION = "owner-session";
    private static final String OWNER = "owner@example.com";
    private static final String ATTACKER = "attacker@example.com";

    @Mock
    private LoanQuoteRepository loanQuoteRepository;
    @Mock
    private BorrowerQuoteProfileRepository borrowerQuoteProfileRepository;
    @Mock
    private MortgageLeadRepository mortgageLeadRepository;
    @Mock
    private QuoteSessionService quoteSessionService;
    @Mock
    private PricingServiceClient pricingServiceClient;
    @Mock
    private QuoteMetricsService quoteMetricsService;
    @Mock
    private QuoteNotificationPublisher quoteNotificationPublisher;
    @Mock
    private ConsentAuditLogService consentAuditLogService;
    @Mock
    private QuoteOptionStore quoteOptionStore;
    @InjectMocks
    private LoanQuoteService loanQuoteService;

    private LoanQuote quote;

    @BeforeEach
    void setUp() {
        quote = new LoanQuote();
        ReflectionTestUtils.setField(quote, "id", QUOTE);
        quote.setSessionId(OWNER_SESSION);
        quote.setProcessingStatus("COMPLETED");
        quote.setHomePrice(new BigDecimal("450000.00"));
        quote.setDownPayment(new BigDecimal("90000.00"));
        quote.setFinancedAmount(new BigDecimal("360000.00"));
        quote.setZipCode("60614");
        quote.setLoanProgram("CONVENTIONAL");
        quote.setPropertyUse("PRIMARY_RESIDENCE");
        quote.setTermYears(30);
        quote.setQuoteStage("PUBLIC");
        quote.setQuoteStatus("ESTIMATED");

        lenient().when(loanQuoteRepository.findById(QUOTE)).thenReturn(Optional.of(quote));
        lenient().when(loanQuoteRepository.save(any(LoanQuote.class))).then(returnsFirstArg());
        lenient().when(quoteSessionService.resolveSessionId(any())).then(returnsFirstArg());
        lenient().when(quoteSessionService.fingerprintRefinedQuote(any(), any(), any())).thenReturn("fp");
        lenient().when(quoteSessionService.findQuoteId(any())).thenReturn(Optional.empty());
        lenient().when(borrowerQuoteProfileRepository.findByLoanQuoteId(QUOTE)).thenReturn(Optional.empty());
        lenient().when(borrowerQuoteProfileRepository.save(any(BorrowerQuoteProfile.class))).thenAnswer(call -> {
            BorrowerQuoteProfile profile = call.getArgument(0);
            ReflectionTestUtils.setField(profile, "id", 8L);
            return profile;
        });
        lenient().when(mortgageLeadRepository.findByLoanQuoteId(QUOTE)).thenReturn(Optional.empty());
        lenient().when(mortgageLeadRepository.save(any(MortgageLead.class))).then(returnsFirstArg());
        lenient().when(pricingServiceClient.calculate(any(QuoteCalculationRequestDto.class))).thenReturn(
                new QuoteCalculationResponseDto(QUOTE, "REFINED", "LEAD_READY", new BigDecimal("5.9500"),
                        new BigDecimal("6.1300"), new BigDecimal("360000.00"), new BigDecimal("2145.00"),
                        new BigDecimal("99500.00"), "Prime",
                        java.util.List.of(), null, null, java.util.List.of(), null));
    }

    @Test
    void aSignedInUserCannotRefineAQuoteFromAnotherSession() {
        assertThatThrownBy(() -> loanQuoteService.refineQuote(QUOTE, "attacker-session", ATTACKER, refinement()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Quote not found for id: 5");

        assertNothingHappened();
    }

    @Test
    void aSignedInUserCannotRefineAQuoteByIdWithNoSessionAtAll() {
        assertThatThrownBy(() -> loanQuoteService.refineQuote(QUOTE, null, ATTACKER, refinement()))
                .hasMessage("Quote not found for id: 5");
        assertThatThrownBy(() -> loanQuoteService.refineQuote(QUOTE, " ", ATTACKER, refinement()))
                .hasMessage("Quote not found for id: 5");

        assertNothingHappened();
    }

    @Test
    void aQuoteAttachedToAnAccountCanOnlyBeRefinedByThatAccount() {
        quote.setUserId(OWNER);

        // Not even from the owner's own browser session: once a quote belongs to an account,
        // only that account refines it.
        assertThatThrownBy(() -> loanQuoteService.refineQuote(QUOTE, OWNER_SESSION, ATTACKER, refinement()))
                .hasMessage("Quote not found for id: 5");
        assertThatThrownBy(() -> loanQuoteService.refineQuote(QUOTE, "attacker-session", ATTACKER, refinement()))
                .hasMessage("Quote not found for id: 5");

        assertNothingHappened();
        assertThat(quote.getUserId()).isEqualTo(OWNER);
    }

    @Test
    void aRefusedRefineLooksTheSameAsAQuoteThatDoesNotExist() {
        lenient().when(loanQuoteRepository.findById(404L)).thenReturn(Optional.empty());

        String missing = messageOf(() -> loanQuoteService.refineQuote(404L, "attacker-session", ATTACKER, refinement()));
        String notYours = messageOf(() -> loanQuoteService.refineQuote(QUOTE, "attacker-session", ATTACKER, refinement()));

        assertThat(notYours).isEqualTo(missing.replace("404", "5"));
    }

    @Test
    void theSessionThatCreatedAQuoteCanRefineItAndTheQuoteIsAttachedToThatAccount() {
        LoanQuoteResponseDto refined = loanQuoteService.refineQuote(QUOTE, OWNER_SESSION, OWNER, refinement());

        assertThat(refined.quoteStatus()).isEqualTo("LEAD_CAPTURED");
        assertThat(quote.getUserId()).isEqualTo(OWNER);
        assertThat(quote.getSessionId()).isEqualTo(OWNER_SESSION);
    }

    @Test
    void theOwningAccountCanRefineFromAnotherDeviceAndOwnershipDoesNotMove() {
        quote.setUserId(OWNER);

        LoanQuoteResponseDto refined = loanQuoteService.refineQuote(QUOTE, "owners-phone-session", OWNER, refinement());

        assertThat(refined.quoteStatus()).isEqualTo("LEAD_CAPTURED");
        assertThat(quote.getUserId()).isEqualTo(OWNER);
        assertThat(quote.getSessionId()).as("the session that created the quote keeps it").isEqualTo(OWNER_SESSION);
    }

    private void assertNothingHappened() {
        verify(loanQuoteRepository, never()).save(any(LoanQuote.class));
        verifyNoInteractions(pricingServiceClient, mortgageLeadRepository, borrowerQuoteProfileRepository, consentAuditLogService);
        assertThat(quote.getSessionId()).isEqualTo(OWNER_SESSION);
        assertThat(quote.getQuoteStatus()).isEqualTo("ESTIMATED");
        assertThat(quote.isLeadCaptured()).isFalse();
    }

    private static String messageOf(Runnable call) {
        try {
            call.run();
            return "no exception";
        } catch (IllegalArgumentException ex) {
            return ex.getMessage();
        }
    }

    private static QuoteRefinementRequestDto refinement() {
        return new QuoteRefinementRequestDto("Test", "Person", "test.person@example.com", "555-0100",
                new BigDecimal("140000.00"), new BigDecimal("900.00"), 760, new BigDecimal("45000.00"), true, false,
                true, true, true, "I agree to be contacted.");
    }
}
