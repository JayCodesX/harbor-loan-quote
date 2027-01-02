package com.jaycodesx.mortgage.pricing.dto;

import java.math.BigDecimal;

/**
 * A product with the terms and markup in effect right now.
 *
 * @param currentTerms  null when no terms version is in effect; the product is then not offered
 * @param currentMarkup null when the product has no markup in effect
 */
public record PricingProductAdminResponseDto(
        Long id,
        String investorCode,
        String investorName,
        String programCode,
        Integer termYears,
        String productTermId,
        String productName,
        BigDecimal baseRate,
        boolean active,
        ProductTermsVersionDto currentTerms,
        ProductMarkupVersionDto currentMarkup,
        int termsVersionCount,
        int markupVersionCount
) {
}
