package com.jaycodesx.mortgage.pricing.dto;

import com.jaycodesx.mortgage.quote.dto.IneligibleProductDto;
import com.jaycodesx.mortgage.quote.dto.QuoteOptionDto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * What pricing-service returns for one quote.
 *
 * <p>{@code options} holds one priced option per product the borrower qualifies for, and
 * {@code suggestedProductId} names the one the engine suggests. The {@code estimated*} fields
 * repeat the suggested option. They are null when no product fits, in which case
 * {@code quoteStatus} is {@code NO_ELIGIBLE_PRODUCT}.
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
        List<QuoteOptionDto> options,
        Long suggestedProductId,
        String suggestionReason,
        List<IneligibleProductDto> ineligibleProducts,
        LocalDateTime pricedAt
) {
}
