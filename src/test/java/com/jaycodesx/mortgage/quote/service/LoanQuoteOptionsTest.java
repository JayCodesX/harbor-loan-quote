package com.jaycodesx.mortgage.quote.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.consent.service.ConsentAuditLogService;
import com.jaycodesx.mortgage.infrastructure.metrics.QuoteMetricsService;
import com.jaycodesx.mortgage.lead.dto.MortgageLeadResponseDto;
import com.jaycodesx.mortgage.lead.model.MortgageLead;
import com.jaycodesx.mortgage.lead.repository.MortgageLeadRepository;
import com.jaycodesx.mortgage.pricing.dto.QuoteCalculationRequestDto;
import com.jaycodesx.mortgage.pricing.dto.QuoteCalculationResponseDto;
import com.jaycodesx.mortgage.pricing.service.PricingServiceClient;
import com.jaycodesx.mortgage.quote.dto.IneligibleProductDto;
import com.jaycodesx.mortgage.quote.dto.LoanQuoteResponseDto;
import com.jaycodesx.mortgage.quote.dto.PublicLoanQuoteRequestDto;
import com.jaycodesx.mortgage.quote.dto.QuoteOptionDto;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.model.BorrowerQuoteProfile;
import com.jaycodesx.mortgage.quote.model.LoanQuote;
import com.jaycodesx.mortgage.quote.model.LoanQuoteOption;
import com.jaycodesx.mortgage.quote.repository.BorrowerQuoteProfileRepository;
import com.jaycodesx.mortgage.quote.repository.LoanQuoteOptionRepository;
import com.jaycodesx.mortgage.quote.repository.LoanQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * What harbor-api does with the options pricing-service returns: keeps every one, fills the
 * top-level figures from the suggested one, and records on the lead which option it was
 * captured on. The option table is a list in memory; everything else is mocked.
 */
@ExtendWith(MockitoExtension.class)
class LoanQuoteOptionsTest {

    private static final long QUOTE = 5L;
    private static final LocalDateTime PRICED_AT = LocalDateTime.of(2026, 12, 31, 10, 0);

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
    private LoanQuoteOptionRepository optionRepository;

    private final List<LoanQuoteOption> optionTable = new ArrayList<>();
    private final List<LoanQuote> savedQuotes = new ArrayList<>();
    private MortgageLead savedLead;
    private LoanQuoteService service;

    @BeforeEach
    void setUp() {
        QuoteOptionStore store = new QuoteOptionStore(optionRepository, new ObjectMapper());
        service = new LoanQuoteService(loanQuoteRepository, borrowerQuoteProfileRepository, mortgageLeadRepository,
                quoteSessionService, pricingServiceClient, quoteMetricsService, quoteNotificationPublisher,
                consentAuditLogService, store);

        lenient().doAnswer(call -> {
            long quoteId = call.getArgument(0);
            String stage = call.getArgument(1);
            optionTable.removeIf(row -> row.getLoanQuoteId() == quoteId && row.getQuoteStage().equals(stage));
            return null;
        }).when(optionRepository).deleteByLoanQuoteIdAndQuoteStage(anyLong(), anyString());
        lenient().when(optionRepository.saveAll(anyList())).thenAnswer(call -> {
            List<LoanQuoteOption> rows = call.getArgument(0);
            optionTable.addAll(rows);
            return rows;
        });
        lenient().when(optionRepository.findByLoanQuoteIdAndQuoteStageOrderByPositionAsc(anyLong(), anyString()))
                .thenAnswer(call -> optionTable.stream()
                        .filter(row -> row.getLoanQuoteId().equals(call.getArgument(0)) && row.getQuoteStage().equals(call.getArgument(1)))
                        .sorted(Comparator.comparing(LoanQuoteOption::getPosition))
                        .toList());

        lenient().when(quoteSessionService.resolveSessionId(any())).thenReturn("session-5");
        lenient().when(quoteSessionService.fingerprintPublicQuote(any(), any())).thenReturn("fp-public");
        lenient().when(quoteSessionService.fingerprintRefinedQuote(any(), any(), any())).thenReturn("fp-refined");
        lenient().when(quoteSessionService.findQuoteId(any())).thenReturn(Optional.empty());
        lenient().when(loanQuoteRepository.save(any(LoanQuote.class))).thenAnswer(call -> {
            LoanQuote quote = call.getArgument(0);
            if (quote.getId() == null) {
                ReflectionTestUtils.setField(quote, "id", QUOTE);
            }
            savedQuotes.add(quote);
            return quote;
        });
        lenient().when(borrowerQuoteProfileRepository.findByLoanQuoteId(QUOTE)).thenReturn(Optional.empty());
        lenient().when(borrowerQuoteProfileRepository.save(any(BorrowerQuoteProfile.class))).thenAnswer(call -> {
            BorrowerQuoteProfile profile = call.getArgument(0);
            ReflectionTestUtils.setField(profile, "id", 8L);
            return profile;
        });
        lenient().when(mortgageLeadRepository.findByLoanQuoteId(QUOTE)).thenAnswer(call -> Optional.ofNullable(savedLead));
        lenient().when(mortgageLeadRepository.save(any(MortgageLead.class))).thenAnswer(call -> {
            savedLead = call.getArgument(0);
            return savedLead;
        });
    }

    @Test
    void aPublicQuoteReturnsEveryOptionAndFillsTheTopLevelFieldsFromTheSuggestedOne() {
        when(pricingServiceClient.calculate(any(QuoteCalculationRequestDto.class)))
                .thenReturn(priced("PUBLIC", "ESTIMATED", fannie(false), wells(true)));

        LoanQuoteResponseDto quote = service.createPublicQuote("session-5", publicRequest());

        assertThat(quote.options()).extracting(QuoteOptionDto::investorCode).containsExactly("FANNIE_MAE", "WELLS_FARGO");
        assertThat(quote.suggestedProductId()).isEqualTo(2L);
        assertThat(quote.suggestionReason()).isEqualTo("Lowest monthly payment of the 2 options.");
        assertThat(quote.pricedAt()).isEqualTo(PRICED_AT);
        QuoteOptionDto suggested = quote.options().get(1);
        assertThat(suggested.suggested()).isTrue();
        assertThat(quote.estimatedRate()).isEqualByComparingTo(suggested.rate());
        assertThat(quote.estimatedApr()).isEqualByComparingTo(suggested.apr());
        assertThat(quote.estimatedMonthlyPayment()).isEqualByComparingTo(suggested.monthlyPayment());
        assertThat(quote.estimatedCashToClose()).isEqualByComparingTo(suggested.cashToClose());
        assertThat(quote.ineligibleProducts()).extracting(IneligibleProductDto::investorCode).containsExactly("JPM");
    }

    @Test
    void storedOptionsKeepTheVersionAndRateSheetIdsAndAreWhatALaterReadReturns() {
        when(pricingServiceClient.calculate(any(QuoteCalculationRequestDto.class)))
                .thenReturn(priced("PUBLIC", "ESTIMATED", fannie(false), wells(true)));
        LoanQuoteResponseDto created = service.createPublicQuote("session-5", publicRequest());

        LoanQuote stored = savedQuotes.get(savedQuotes.size() - 1);
        when(loanQuoteRepository.findById(QUOTE)).thenReturn(Optional.of(stored));
        LoanQuoteResponseDto readLater = service.getQuote(QUOTE).orElseThrow();

        assertThat(readLater.options()).isEqualTo(created.options());
        QuoteOptionDto wells = readLater.options().get(1);
        assertThat(wells.termsVersionId()).isEqualTo(22L);
        assertThat(wells.termsVersionNumber()).isEqualTo(1);
        assertThat(wells.markupVersionId()).isEqualTo(32L);
        assertThat(wells.rateSheetId()).isEqualTo(12L);
        assertThat(wells.rateSource()).isEqualTo("RATE_SHEET");
        assertThat(wells.markupCost()).isEqualByComparingTo("1200.00");
        assertThat(wells.cons()).containsExactly("Investor markup of 0.375 points adds $1,200 to cash to close.");
        assertThat(readLater.suggestedProductId()).isEqualTo(2L);
        assertThat(readLater.ineligibleProducts().get(0).reasons())
                .containsExactly("Loan-to-value 85% is above this product's maximum of 80%.");
    }

    @Test
    void refiningKeepsThePublicOptionsAndStoresTheRefinedOnesBesideThem() {
        when(pricingServiceClient.calculate(any(QuoteCalculationRequestDto.class)))
                .thenReturn(priced("PUBLIC", "ESTIMATED", fannie(false), wells(true)))
                .thenReturn(priced("REFINED", "LEAD_READY", fannie(true)));
        service.createPublicQuote("session-5", publicRequest());
        when(loanQuoteRepository.findById(QUOTE)).thenReturn(Optional.of(savedQuotes.get(savedQuotes.size() - 1)));

        LoanQuoteResponseDto refined = service.refineQuote(QUOTE, "session-5", refinement(null));

        assertThat(refined.quoteStage()).isEqualTo("REFINED");
        assertThat(refined.options()).extracting(QuoteOptionDto::investorCode).containsExactly("FANNIE_MAE");
        assertThat(optionTable).filteredOn(row -> row.getQuoteStage().equals("PUBLIC")).hasSize(2);
        assertThat(optionTable).filteredOn(row -> row.getQuoteStage().equals("REFINED")).hasSize(1);
    }

    @Test
    void theLeadIsCapturedOnTheOptionTheBorrowerPicked() {
        LoanQuoteResponseDto refined = refineWith(2L, fannie(true), wells(false));

        MortgageLeadResponseDto lead = refined.lead();
        assertThat(lead.productId()).isEqualTo(2L);
        assertThat(lead.investorCode()).isEqualTo("WELLS_FARGO");
        assertThat(lead.productName()).isEqualTo("Wells Fargo Conventional 30 Fixed");
        assertThat(lead.optionChoice()).isEqualTo("BORROWER_SELECTED");
        assertThat(lead.productTermsVersionId()).isEqualTo(22L);
        assertThat(lead.productMarkupVersionId()).isEqualTo(32L);
        assertThat(lead.rateSheetId()).isEqualTo(12L);
        assertThat(savedLead.getProductTermsVersionId()).isEqualTo(22L);
        assertThat(savedLead.getRateSheetId()).isEqualTo(12L);
        // The top-level figures still follow the suggested option.
        assertThat(refined.estimatedRate()).isEqualByComparingTo("6.3000");
    }

    @Test
    void withNoPickTheLeadIsCapturedOnTheSuggestedOption() {
        LoanQuoteResponseDto refined = refineWith(null, fannie(true), wells(false));

        assertThat(refined.lead().productId()).isEqualTo(1L);
        assertThat(refined.lead().investorCode()).isEqualTo("FANNIE_MAE");
        assertThat(refined.lead().optionChoice()).isEqualTo("SUGGESTED");
        assertThat(refined.lead().productTermsVersionId()).isEqualTo(21L);
        assertThat(refined.lead().productMarkupVersionId()).isNull();
        assertThat(refined.lead().rateSheetId()).isEqualTo(11L);
    }

    @Test
    void aPickTheRefinedQuoteNoLongerOffersFallsBackToTheSuggestedOption() {
        LoanQuoteResponseDto refined = refineWith(2L, fannie(true));

        assertThat(refined.lead().productId()).isEqualTo(1L);
        assertThat(refined.lead().optionChoice()).isEqualTo("SUGGESTED");
    }

    @Test
    void whenNoProductFitsTheLeadIsStillCapturedWithNoOption() {
        LoanQuoteResponseDto refined = refineWith(2L);

        assertThat(refined.options()).isEmpty();
        assertThat(refined.estimatedRate()).isNull();
        assertThat(refined.leadCaptured()).isTrue();
        assertThat(refined.lead().productId()).isNull();
        assertThat(refined.lead().optionChoice()).isNull();
        assertThat(refined.lead().rateSheetId()).isNull();
        assertThat(refined.ineligibleProducts()).hasSize(1);
    }

    @Test
    void aPublicQuoteNoProductFitsSaysSoInsteadOfShowingARate() {
        when(pricingServiceClient.calculate(any(QuoteCalculationRequestDto.class)))
                .thenReturn(priced("PUBLIC", "NO_ELIGIBLE_PRODUCT"));

        LoanQuoteResponseDto quote = service.createPublicQuote("session-5", publicRequest());

        assertThat(quote.quoteStatus()).isEqualTo("NO_ELIGIBLE_PRODUCT");
        assertThat(quote.options()).isEmpty();
        assertThat(quote.estimatedRate()).isNull();
        assertThat(quote.estimatedMonthlyPayment()).isNull();
        assertThat(quote.nextStep()).startsWith("No product fits this scenario.");
    }

    private LoanQuoteResponseDto refineWith(Long selectedProductId, QuoteOptionDto... refinedOptions) {
        when(pricingServiceClient.calculate(any(QuoteCalculationRequestDto.class)))
                .thenReturn(priced("PUBLIC", "ESTIMATED", fannie(false), wells(true)))
                .thenReturn(priced("REFINED", refinedOptions.length == 0 ? "NO_ELIGIBLE_PRODUCT" : "LEAD_READY", refinedOptions));
        service.createPublicQuote("session-5", publicRequest());
        when(loanQuoteRepository.findById(QUOTE)).thenReturn(Optional.of(savedQuotes.get(savedQuotes.size() - 1)));
        return service.refineQuote(QUOTE, "session-5", refinement(selectedProductId));
    }

    private static QuoteCalculationResponseDto priced(String stage, String status, QuoteOptionDto... options) {
        QuoteOptionDto suggested = List.of(options).stream().filter(QuoteOptionDto::suggested).findFirst().orElse(null);
        return new QuoteCalculationResponseDto(
                QUOTE, stage, status,
                suggested == null ? null : suggested.rate(),
                suggested == null ? null : suggested.apr(),
                new BigDecimal("320000.00"),
                suggested == null ? null : suggested.monthlyPayment(),
                suggested == null ? null : suggested.cashToClose(),
                "Market Estimate",
                List.of(options),
                suggested == null ? null : suggested.productId(),
                suggested == null ? null : "Lowest monthly payment of the " + options.length + " options.",
                List.of(new IneligibleProductDto(5L, "JPM", "JPM", "JPM Conventional 30 Fixed", 25L,
                        List.of("Loan-to-value 85% is above this product's maximum of 80%."))),
                PRICED_AT);
    }

    private static QuoteOptionDto fannie(boolean suggested) {
        return new QuoteOptionDto(1L, "FANNIE_MAE", "Fannie Mae", "AGENCY", "CONVENTIONAL", 30,
                "Fannie Mae Conventional 30 Fixed", new BigDecimal("6.3000"), new BigDecimal("6.4800"),
                new BigDecimal("1980.73"), new BigDecimal("88400.00"), new BigDecimal("6.5000"), "RATE_SHEET", null,
                11L, 21L, 2, null, new BigDecimal("0.0000"), new BigDecimal("0.00"), null, null,
                List.of("No investor markup."), List.of(), suggested);
    }

    private static QuoteOptionDto wells(boolean suggested) {
        return new QuoteOptionDto(2L, "WELLS_FARGO", "Wells Fargo", "AGGREGATOR", "CONVENTIONAL", 30,
                "Wells Fargo Conventional 30 Fixed", new BigDecimal("6.1750"), new BigDecimal("6.3550"),
                new BigDecimal("1954.74"), new BigDecimal("89600.00"), new BigDecimal("6.3750"), "RATE_SHEET", null,
                12L, 22L, 1, 32L, new BigDecimal("0.3750"), new BigDecimal("1200.00"), null, null,
                List.of("Lowest rate and monthly payment of the 2 options."),
                List.of("Investor markup of 0.375 points adds $1,200 to cash to close."), suggested);
    }

    private static PublicLoanQuoteRequestDto publicRequest() {
        return new PublicLoanQuoteRequestDto(new BigDecimal("400000.00"), new BigDecimal("80000.00"), "89101",
                "CONVENTIONAL", "PRIMARY_RESIDENCE", 30);
    }

    private static QuoteRefinementRequestDto refinement(Long selectedProductId) {
        return new QuoteRefinementRequestDto("Jay", "Stone", "jay@jaycodesx.dev", "555-111-0101",
                new BigDecimal("140000.00"), new BigDecimal("900.00"), 760, new BigDecimal("45000.00"), true, false,
                true, true, true, "I agree to be contacted by Harbor Mortgage and its partners.", selectedProductId);
    }
}
