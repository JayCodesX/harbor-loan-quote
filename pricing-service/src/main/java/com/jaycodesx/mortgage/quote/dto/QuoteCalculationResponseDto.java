package com.jaycodesx.mortgage.quote.dto;

import com.jaycodesx.mortgage.pricing.service.IneligibleProduct;
import com.jaycodesx.mortgage.pricing.service.QuoteOption;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The priced quote returned to harbor-api.
 *
 * <p>{@code options} holds one priced option per product the borrower qualifies for, and
 * {@code suggestedProductId} names the one the engine suggests. The {@code estimated*} fields
 * repeat the suggested option's figures so callers that predate options keep working; they are
 * null when no product fits, in which case {@code quoteStatus} is {@code NO_ELIGIBLE_PRODUCT}
 * and {@code ineligibleProducts} says why.
 */
public record QuoteCalculationResponseDto(
        Long quoteId,
        String quoteStage,
        String quoteStatus,
        BigDecimal estimatedRate,
        BigDecimal estimatedApr,
        BigDecimal financedAmount,
        BigDecimal estimatedMonthlyPayment,
        BigDecimal estimatedCashToClose,
        String qualificationTier,
        List<QuoteOption> options,
        Long suggestedProductId,
        String suggestionReason,
        List<IneligibleProduct> ineligibleProducts,
        LocalDateTime pricedAt
) {
}
