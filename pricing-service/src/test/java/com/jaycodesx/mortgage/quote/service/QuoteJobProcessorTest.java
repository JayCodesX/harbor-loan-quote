package com.jaycodesx.mortgage.quote.service;

import com.jaycodesx.mortgage.infrastructure.metrics.QuoteMetricsService;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.service.IneligibleProduct;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService;
import com.jaycodesx.mortgage.quote.dto.QuoteCalculationRequestDto;
import com.jaycodesx.mortgage.quote.dto.QuoteCalculationResponseDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuoteJobProcessorTest {

    @Mock
    private QuotePricingService quotePricingService;

    @Mock
    private QuoteMetricsService quoteMetricsService;

    @InjectMocks
    private QuoteJobProcessor quoteJobProcessor;

    @Test
    void calculatesPublicQuote() {
        QuotePricingService.QuoteDecision decision = PricingFixtures.decision("6.0500", "6.2300", "360000.00", "2178.44", "99450.00", "Market Estimate");
        when(quotePricingService.pricePublicQuote(any())).thenReturn(decision);

        QuoteCalculationRequestDto request = new QuoteCalculationRequestDto(
                "PUBLIC_QUOTE", 5L,
                new BigDecimal("450000.00"), new BigDecimal("90000.00"),
                "60614", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30,
                null, null, null, null, null, null
        );

        QuoteCalculationResponseDto result = quoteJobProcessor.calculate(request);

        assertThat(result.quoteId()).isEqualTo(5L);
        assertThat(result.quoteStage()).isEqualTo("PUBLIC");
        assertThat(result.quoteStatus()).isEqualTo("ESTIMATED");
        assertThat(result.estimatedRate()).isEqualByComparingTo("6.0500");
        assertThat(result.qualificationTier()).isEqualTo("Market Estimate");
        assertThat(result.options()).isEqualTo(decision.options());
        assertThat(result.suggestedProductId()).isEqualTo(decision.suggestedProductId());
        assertThat(result.suggestionReason()).isEqualTo(decision.suggestionReason());
        assertThat(result.pricedAt()).isEqualTo(decision.pricedAt());
        verify(quoteMetricsService).recordQuoteCompleted(5L);
    }

    @Test
    void aQuoteNoProductFitsIsReportedAsSuchWithTheReasons() {
        IneligibleProduct notOffered = new IneligibleProduct(2L, "WELLS_FARGO", "Wells Fargo",
                "Wells Fargo Conventional 30 Fixed", 22L, List.of("Loan-to-value 97% is above this product's maximum of 90%."));
        QuotePricingService.QuoteDecision decision = new QuotePricingService.QuoteDecision(
                null, null, new BigDecimal("436500.00"), null, null, "Market Estimate",
                List.of(), null, null, List.of(notOffered), PricingFixtures.NOW, null);
        when(quotePricingService.pricePublicQuote(any())).thenReturn(decision);

        QuoteCalculationResponseDto result = quoteJobProcessor.calculate(new QuoteCalculationRequestDto(
                "PUBLIC_QUOTE", 6L,
                new BigDecimal("450000.00"), new BigDecimal("13500.00"),
                "60614", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30,
                null, null, null, null, null, null));

        assertThat(result.quoteStatus()).isEqualTo("NO_ELIGIBLE_PRODUCT");
        assertThat(result.estimatedRate()).isNull();
        assertThat(result.options()).isEmpty();
        assertThat(result.ineligibleProducts()).containsExactly(notOffered);
    }

    @Test
    void calculatesRefinedQuote() {
        QuotePricingService.QuoteDecision decision = PricingFixtures.decision("5.9500", "6.1300", "360000.00", "2145.00", "99500.00", "Prime");
        when(quotePricingService.priceRefinedQuote(any(), any())).thenReturn(decision);

        QuoteCalculationRequestDto request = new QuoteCalculationRequestDto(
                "REFINED_QUOTE", 5L,
                new BigDecimal("450000.00"), new BigDecimal("90000.00"),
                "60614", "CONVENTIONAL", "PRIMARY_RESIDENCE", 30,
                740, new BigDecimal("120000.00"), new BigDecimal("900.00"),
                new BigDecimal("30000.00"), true, false
        );

        QuoteCalculationResponseDto result = quoteJobProcessor.calculate(request);

        assertThat(result.quoteId()).isEqualTo(5L);
        assertThat(result.quoteStage()).isEqualTo("REFINED");
        assertThat(result.quoteStatus()).isEqualTo("LEAD_READY");
        assertThat(result.estimatedRate()).isEqualByComparingTo("5.9500");
        assertThat(result.qualificationTier()).isEqualTo("Prime");
        verify(quoteMetricsService).recordQuoteCompleted(5L);
    }
}
