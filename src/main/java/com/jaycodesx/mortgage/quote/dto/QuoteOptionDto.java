package com.jaycodesx.mortgage.quote.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * One priced product in a quote: what the borrower would get from one investor.
 *
 * <p>{@code termsVersionId}, {@code markupVersionId} and {@code rateSheetId} name the exact
 * pricing-service rows that produced the option, so its numbers can be explained later even
 * after the terms, the markup or the rate sheet have been replaced.
 *
 * @param rateSource     RATE_SHEET when the rate came from the investor's own active sheet,
 *                       BASE_RATE when it fell back to the product's base rate
 * @param rateSourceNote why the base rate was used; null when the rate came from a sheet
 * @param markupPoints   the investor's markup in points; its dollar amount is in {@code markupCost}
 *                       and is part of {@code cashToClose}
 * @param llpaPoints     the investor's loan-level price adjustments in points; null on a public
 *                       quote, which has no credit score to evaluate them with
 */
public record QuoteOptionDto(
        Long productId,
        String investorCode,
        String investorName,
        String investorType,
        String programCode,
        Integer termYears,
        String productName,
        BigDecimal rate,
        BigDecimal apr,
        BigDecimal monthlyPayment,
        BigDecimal cashToClose,
        BigDecimal parRate,
        String rateSource,
        String rateSourceNote,
        Long rateSheetId,
        Long termsVersionId,
        Integer termsVersionNumber,
        Long markupVersionId,
        BigDecimal markupPoints,
        BigDecimal markupCost,
        BigDecimal llpaPoints,
        BigDecimal llpaCost,
        List<String> pros,
        List<String> cons,
        boolean suggested
) {
}
