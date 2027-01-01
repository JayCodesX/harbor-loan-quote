package com.jaycodesx.mortgage.mcp;

import com.jaycodesx.mortgage.mcp.MortgagePricingTools.LoanProgramSummary;
import com.jaycodesx.mortgage.mcp.MortgagePricingTools.RateQuoteResult;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.mcp.MortgagePricingTools.RateQuoteOption;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.service.IneligibleProduct;
import com.jaycodesx.mortgage.pricing.service.QuoteOption;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService.QuoteDecision;
import com.jaycodesx.mortgage.quote.service.PricingScenario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The MCP tools are the one place an outside caller reaches the pricing engine
 * without going through harbor-api's request validation, so these tests pin the
 * agent boundary: a valid call reaches the engine with normalized arguments, and
 * an invalid one never reaches it at all.
 */
@ExtendWith(MockitoExtension.class)
class MortgagePricingToolsTest {

    private static final BigDecimal PRICE = new BigDecimal("500000");
    private static final BigDecimal DOWN = new BigDecimal("100000");

    @Mock
    private QuotePricingService pricingService;
    @Mock
    private PricingProductRepository productRepository;
    @Mock
    private InvestorRepository investorRepository;

    private MortgagePricingTools tools;

    @BeforeEach
    void setUp() {
        tools = new MortgagePricingTools(pricingService, productRepository, investorRepository);
        PricingProduct fannie30 = PricingFixtures.product(1L, "FANNIE_MAE", "CONVENTIONAL", 30, "6.7500");
        PricingProduct wells30 = PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250");
        PricingProduct ginnieFha30 = PricingFixtures.product(3L, "GINNIE_MAE", "FHA", 30, "6.5000");
        PricingProduct ginnieFha15 = PricingFixtures.product(4L, "GINNIE_MAE", "FHA", 15, "6.0000");
        lenient().when(productRepository.findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc("CONVENTIONAL"))
                .thenReturn(List.of(fannie30, wells30));
        lenient().when(productRepository.findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc("FHA"))
                .thenReturn(List.of(ginnieFha15, ginnieFha30));
        lenient().when(productRepository.findByActiveTrueOrderByProgramCodeAscTermYearsAscInvestorCodeAsc())
                .thenReturn(List.of(fannie30, wells30, ginnieFha15, ginnieFha30));
        lenient().when(investorRepository.findAll()).thenReturn(List.of(
                PricingFixtures.investor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY),
                PricingFixtures.investor("WELLS_FARGO", "Wells Fargo", InvestorType.AGGREGATOR),
                PricingFixtures.investor("GINNIE_MAE", "Ginnie Mae", InvestorType.GOVERNMENT)));
    }

    @Test
    void validQuoteIsPricedByTheEngineAndMappedToTheAgentResult() {
        when(pricingService.pricePublicQuote(any())).thenReturn(decision());

        RateQuoteResult result = tools.getRateQuote(PRICE, DOWN, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30);

        assertThat(result.estimatedRate()).isEqualByComparingTo("6.1750");
        assertThat(result.estimatedMonthlyPayment()).isEqualByComparingTo("2443.42");
        assertThat(result.qualificationTier()).isEqualTo("Market Estimate");
    }

    @Test
    void theResultCarriesOneOptionPerProductAndNamesTheSuggestedOne() {
        when(pricingService.pricePublicQuote(any())).thenReturn(decision());

        RateQuoteResult result = tools.getRateQuote(PRICE, DOWN, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30);

        assertThat(result.options()).extracting(RateQuoteOption::investorCode).containsExactly("FANNIE_MAE", "WELLS_FARGO");
        assertThat(result.suggestedInvestor()).isEqualTo("WELLS_FARGO");
        assertThat(result.suggestionReason()).isEqualTo("Lowest monthly payment of the 2 options.");
        RateQuoteOption wells = result.options().get(1);
        assertThat(wells.suggested()).isTrue();
        assertThat(wells.rate()).isEqualByComparingTo(result.estimatedRate());
        assertThat(wells.monthlyPayment()).isEqualByComparingTo(result.estimatedMonthlyPayment());
        assertThat(wells.cashToClose()).isEqualByComparingTo(result.estimatedCashToClose());
        assertThat(wells.markupPoints()).isEqualByComparingTo("0.3750");
        assertThat(wells.rateSource()).isEqualTo("RATE_SHEET");
        assertThat(wells.rateSheetId()).isEqualTo(102L);
        assertThat(wells.termsVersionId()).isEqualTo(202L);
        assertThat(wells.markupVersionId()).isEqualTo(302L);
        assertThat(result.options().get(0).suggested()).isFalse();
        assertThat(result.notOffered()).singleElement().satisfies(product -> {
            assertThat(product.investorCode()).isEqualTo("JPM");
            assertThat(product.reasons()).containsExactly("Credit score 680 is below this product's minimum of 700.");
        });
    }

    @Test
    void aQuoteNoProductFitsReturnsNoOptionsAndTheReasonsNotAnError() {
        when(pricingService.pricePublicQuote(any())).thenReturn(new QuoteDecision(null, null, new BigDecimal("400000.00"),
                null, null, "Market Estimate", List.of(), null, null,
                List.of(new IneligibleProduct(1L, "FANNIE_MAE", "Fannie Mae", "Fannie Mae Conventional 30 Fixed", 201L,
                        List.of("This product does not cover investment properties."))),
                PricingFixtures.NOW, null));

        RateQuoteResult result = tools.getRateQuote(PRICE, DOWN, "89101", "CONVENTIONAL", "INVESTMENT", 30);

        assertThat(result.options()).isEmpty();
        assertThat(result.estimatedRate()).isNull();
        assertThat(result.suggestedInvestor()).isNull();
        assertThat(result.notOffered().get(0).reasons()).containsExactly("This product does not cover investment properties.");
    }

    @Test
    void aTermTheProgramIsNotOfferedAtIsRejectedAndTheErrorNamesTheTermsOnOffer() {
        assertThatThrownBy(() -> tools.getRateQuote(PRICE, DOWN, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loanProgram 'CONVENTIONAL' is not offered at 20 years; terms on offer: [30]");
        assertThatThrownBy(() -> tools.getRateQuote(PRICE, DOWN, "89101", "FHA", "PRIMARY_RESIDENCE", 20))
                .hasMessageContaining("terms on offer: [15, 30]");
        verifyNoInteractions(pricingService);
    }

    @Test
    void argumentsAreNormalizedBeforeTheyReachTheEngine() {
        when(pricingService.pricePublicQuote(any())).thenReturn(decision());

        tools.getRateQuote(PRICE, DOWN, " 89101 ", " conventional ", "primary", 30);

        ArgumentCaptor<PricingScenario> scenario = ArgumentCaptor.forClass(PricingScenario.class);
        verify(pricingService).pricePublicQuote(scenario.capture());
        assertThat(scenario.getValue().zipCode()).isEqualTo("89101");
        assertThat(scenario.getValue().loanProgram()).isEqualTo("CONVENTIONAL");
        // "PRIMARY" is shorthand; the engine's rate sheets are keyed on PRIMARY_RESIDENCE.
        assertThat(scenario.getValue().propertyUse()).isEqualTo("PRIMARY_RESIDENCE");
        assertThat(scenario.getValue().quoteId()).isNull();
    }

    @Test
    void secondaryIsAcceptedAsSecondHome() {
        when(pricingService.pricePublicQuote(any())).thenReturn(decision());

        tools.getRateQuote(PRICE, DOWN, "89101", "FHA", "SECONDARY", 15);

        ArgumentCaptor<PricingScenario> scenario = ArgumentCaptor.forClass(PricingScenario.class);
        verify(pricingService).pricePublicQuote(scenario.capture());
        assertThat(scenario.getValue().propertyUse()).isEqualTo("SECOND_HOME");
    }

    @Test
    void negativeHomePriceIsRejectedBeforePricing() {
        assertThatThrownBy(() -> tools.getRateQuote(new BigDecimal("-1"), DOWN, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("homePrice must be greater than 0");
        verifyNoInteractions(pricingService);
    }

    @Test
    void downPaymentAtOrAboveThePriceIsRejected() {
        assertThatThrownBy(() -> tools.getRateQuote(new BigDecimal("100000"), new BigDecimal("900000"), "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("downPayment must be less than homePrice");
        assertThatThrownBy(() -> tools.getRateQuote(PRICE, PRICE, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30))
                .hasMessageContaining("downPayment must be less than homePrice");
        verifyNoInteractions(pricingService);
    }

    @Test
    void unknownProgramIsRejectedAndTheErrorNamesTheActiveOnes() {
        when(productRepository.findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc("NOPE")).thenReturn(List.of());

        assertThatThrownBy(() -> tools.getRateQuote(PRICE, DOWN, "89101", "NOPE", "PRIMARY_RESIDENCE", 30))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'NOPE' is not an active program")
                .hasMessageContaining("CONVENTIONAL")
                .hasMessageContaining("FHA");
        verifyNoInteractions(pricingService);
    }

    @Test
    void missingArgumentsGetAReadableErrorNotANullPointer() {
        assertThatThrownBy(() -> tools.getRateQuote(PRICE, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("downPayment must be 0 or more")
                .hasMessageContaining("zipCode must be 5 digits")
                .hasMessageContaining("loanProgram is required")
                .hasMessageContaining("propertyUse must be one of")
                .hasMessageContaining("termYears must be between 1 and 40");
        verifyNoInteractions(pricingService);
    }

    @Test
    void everyProblemIsReportedInOneError() {
        when(productRepository.findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc("NOPE")).thenReturn(List.of());

        assertThatThrownBy(() -> tools.getRateQuote(new BigDecimal("-1"), DOWN, "abc", "NOPE", "X", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("homePrice must be greater than 0")
                .hasMessageContaining("zipCode must be 5 digits")
                .hasMessageContaining("is not an active program")
                .hasMessageContaining("propertyUse must be one of")
                .hasMessageContaining("termYears must be between 1 and 40");
        verifyNoInteractions(pricingService);
    }

    @Test
    void termLongerThanFortyYearsIsRejected() {
        assertThatThrownBy(() -> tools.getRateQuote(PRICE, DOWN, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 41))
                .hasMessageContaining("termYears must be between 1 and 40");
        verifyNoInteractions(pricingService);
    }

    @Test
    void listLoanProgramsReturnsOneEntryPerInvestorAndTerm() {
        List<LoanProgramSummary> programs = tools.listLoanPrograms();

        assertThat(programs).extracting(LoanProgramSummary::programCode)
                .containsExactly("CONVENTIONAL", "CONVENTIONAL", "FHA", "FHA");
        assertThat(programs).extracting(LoanProgramSummary::investorName)
                .containsExactly("Fannie Mae", "Wells Fargo", "Ginnie Mae", "Ginnie Mae");
        assertThat(programs).extracting(LoanProgramSummary::termYears).containsExactly(30, 30, 15, 30);
        assertThat(programs.get(0).baseRate()).isEqualByComparingTo("6.7500");
        assertThat(programs.get(0).investorCode()).isEqualTo("FANNIE_MAE");
    }

    @Test
    void programDetailsLookupIgnoresCaseAndReturnsAnEmptyListWhenUnknown() {
        when(productRepository.findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc("JUMBO")).thenReturn(List.of());

        assertThat(tools.getLoanProgramDetails(" fha ")).extracting(LoanProgramSummary::termYears).containsExactly(15, 30);
        assertThat(tools.getLoanProgramDetails("jumbo")).isEmpty();
    }

    /** Fannie Mae at 6.30% and Wells Fargo at 6.175% with a markup; Wells Fargo is suggested. */
    private static QuoteDecision decision() {
        QuoteOption fannie = PricingFixtures.option(1L, "FANNIE_MAE", "6.3000", "2475.93", "110500.00", "0.0000", null, false);
        QuoteOption wells = PricingFixtures.option(2L, "WELLS_FARGO", "6.1750", "2443.42", "112000.00", "0.3750", null, true);
        return new QuoteDecision(
                wells.rate(),
                wells.apr(),
                new BigDecimal("400000.00"),
                wells.monthlyPayment(),
                wells.cashToClose(),
                "Market Estimate",
                List.of(fannie, wells),
                2L,
                "Lowest monthly payment of the 2 options.",
                List.of(new IneligibleProduct(5L, "JPM", "JPM", "JPM Conventional 30 Fixed", 205L,
                        List.of("Credit score 680 is below this product's minimum of 700."))),
                PricingFixtures.NOW,
                null);
    }
}
