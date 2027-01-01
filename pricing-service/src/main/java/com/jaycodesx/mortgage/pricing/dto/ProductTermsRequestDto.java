package com.jaycodesx.mortgage.pricing.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The terms for a new version of a product.
 *
 * @param effectiveFrom when the version takes effect; leave null to take effect now
 * @param releaseLabel  optional name shared by every version written for the same change
 * @param attributes    fields beyond the core terms, for example {@code {"maxDebtToIncome": 45}}
 */
public record ProductTermsRequestDto(
        LocalDateTime effectiveFrom,
        String releaseLabel,
        Integer minCreditScore,
        BigDecimal maxLtv,
        BigDecimal minLoanAmount,
        BigDecimal maxLoanAmount,
        List<String> occupancies,
        Map<String, Object> attributes
) {
}
