package com.jaycodesx.mortgage.mcp;

import com.jaycodesx.mortgage.mcp.MortgagePricingTools.LoanProgramSummary;
import com.jaycodesx.mortgage.mcp.MortgagePricingTools.RateQuoteResult;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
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

    private MortgagePricingTools tools;

    @BeforeEach
    void setUp() {
        tools = new MortgagePricingTools(pricingService, productRepository);
        PricingProduct conventional = product("CONVENTIONAL", "Conventional 30 Fixed", "6.2500");
        PricingProduct fha = product("FHA", "FHA 30 Fixed", "6.0500");
        lenient().when(productRepository.findByProgramCodeAndActiveTrue("CONVENTIONAL")).thenReturn(Optional.of(conventional));
        lenient().when(productRepository.findByProgramCodeAndActiveTrue("FHA")).thenReturn(Optional.of(fha));
        lenient().when(productRepository.findByActiveTrueOrderByProgramCode()).thenReturn(List.of(conventional, fha));
    }

    @Test
    void validQuoteIsPricedByTheEngineAndMappedToTheAgentResult() {
        when(pricingService.pricePublicQuote(any())).thenReturn(decision());

        RateQuoteResult result = tools.getRateQuote(PRICE, DOWN, "89101", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30);

        assertThat(result.estimatedRate()).isEqualByComparingTo("6.0500");
        assertThat(result.estimatedMonthlyPayment()).isEqualByComparingTo("2411.08");
        assertThat(result.qualificationTier()).isEqualTo("Market Estimate");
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
        when(productRepository.findByProgramCodeAndActiveTrue("NOPE")).thenReturn(Optional.empty());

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
        when(productRepository.findByProgramCodeAndActiveTrue("NOPE")).thenReturn(Optional.empty());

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
    void listLoanProgramsReturnsOnlyAgentFacingFields() {
        List<LoanProgramSummary> programs = tools.listLoanPrograms();

        assertThat(programs).extracting(LoanProgramSummary::programCode).containsExactly("CONVENTIONAL", "FHA");
        assertThat(programs.get(0).productName()).isEqualTo("Conventional 30 Fixed");
        assertThat(programs.get(0).baseRate()).isEqualByComparingTo("6.2500");
    }

    @Test
    void programDetailsLookupIgnoresCaseAndReturnsNullWhenUnknown() {
        when(productRepository.findByProgramCodeAndActiveTrue("JUMBO")).thenReturn(Optional.empty());

        assertThat(tools.getLoanProgramDetails(" fha ").programCode()).isEqualTo("FHA");
        assertThat(tools.getLoanProgramDetails("jumbo")).isNull();
    }

    private static QuoteDecision decision() {
        return new QuoteDecision(
                new BigDecimal("6.0500"),
                new BigDecimal("6.2300"),
                new BigDecimal("400000.00"),
                new BigDecimal("2411.08"),
                new BigDecimal("110500.00"),
                "Market Estimate");
    }

    private static PricingProduct product(String code, String name, String baseRate) {
        PricingProduct product = mock(PricingProduct.class);
        lenient().when(product.getProgramCode()).thenReturn(code);
        lenient().when(product.getProductName()).thenReturn(name);
        lenient().when(product.getBaseRate()).thenReturn(new BigDecimal(baseRate));
        return product;
    }
}
