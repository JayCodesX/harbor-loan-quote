package com.jaycodesx.mortgage.pricing.dto;

import java.math.BigDecimal;

/**
 * A product as the admin console writes it.
 *
 * <p>On create, {@code investorCode}, {@code programCode} and {@code termYears} fix the
 * product's identity and {@code terms} becomes its first terms version. {@code markupPoints},
 * when above zero, becomes its first markup version.
 *
 * <p>On update only {@code productName}, {@code baseRate} and {@code active} are read. Identity
 * cannot change, and terms and markup change through their own version endpoints.
 */
public record PricingProductAdminRequestDto(
        String investorCode,
        String programCode,
        Integer termYears,
        String productName,
        BigDecimal baseRate,
        Boolean active,
        ProductTermsRequestDto terms,
        BigDecimal markupPoints
) {
}
