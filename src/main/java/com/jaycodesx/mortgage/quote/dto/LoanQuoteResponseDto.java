package com.jaycodesx.mortgage.quote.dto;

import com.jaycodesx.mortgage.lead.dto.MortgageLeadResponseDto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * A quote as the borrower sees it.
 *
 * <p>{@code options} is one priced option per loan product the borrower qualifies for, each
 * from its own investor, with {@code suggestedProductId} naming the suggested one and
 * {@code suggestionReason} saying why. {@code estimatedRate}, {@code estimatedApr},
 * {@code estimatedMonthlyPayment} and {@code estimatedCashToClose} repeat the suggested option,
 * so clients written before quotes had options keep working. They are null when no product
 * fits; {@code ineligibleProducts} then says why for each product.
 */
public record LoanQuoteResponseDto(
        Long id,
        String userId,
        String sessionId,
        String processingStatus,
        boolean duplicate,
        String quoteStage,
        String quoteStatus,
        boolean leadCaptured,
        boolean borrowerProfileCaptured,
        BigDecimal homePrice,
        BigDecimal downPayment,
        BigDecimal financedAmount,
        String zipCode,
        String loanProgram,
        String propertyUse,
        Integer termYears,
        BigDecimal estimatedRate,
        BigDecimal estimatedApr,
        BigDecimal estimatedMonthlyPayment,
        BigDecimal estimatedCashToClose,
        String qualificationTier,
        String nextStep,
        MortgageLeadResponseDto lead,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<QuoteOptionDto> options,
        Long suggestedProductId,
        String suggestionReason,
        List<IneligibleProductDto> ineligibleProducts,
        LocalDateTime pricedAt
) {
}
