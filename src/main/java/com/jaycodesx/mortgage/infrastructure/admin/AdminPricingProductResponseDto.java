package com.jaycodesx.mortgage.infrastructure.admin;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * A pricing product as pricing-service lists it: one investor buying one program at one term,
 * with the terms version and markup version in effect right now.
 *
 * <p>The two version objects are passed through as pricing-service wrote them. harbor-api does
 * not interpret them; the admin console does.
 */
public record AdminPricingProductResponseDto(
        Long id,
        String investorCode,
        String investorName,
        String programCode,
        Integer termYears,
        String productTermId,
        String productName,
        BigDecimal baseRate,
        boolean active,
        JsonNode currentTerms,
        JsonNode currentMarkup,
        int termsVersionCount,
        int markupVersionCount
) {
}
