package com.jaycodesx.mortgage.pricing.service;

import java.math.BigDecimal;
import java.util.List;

/**
 * One priced product in a quote: what the borrower would get from one investor.
 *
 * <p>An option carries its own audit trail. {@code termsVersionId}, {@code markupVersionId} and
 * {@code rateSheetId} name the exact rows that produced it, so the numbers can be explained
 * later even after the terms, the markup or the sheet have been replaced.
 *
 * @param parRate        the rate before the engine's adjustment rules: the par row of the
 *                       investor's sheet, or the product's base rate
 * @param rateSource     {@link ParRateResolver#RATE_SHEET} or {@link ParRateResolver#BASE_RATE}
 * @param rateSourceNote why the base rate was used; null when the rate came from a sheet
 * @param rateSheetId    the sheet that supplied the rate; null when the base rate was used
 * @param markupVersionId the markup version in effect; null when the product has no markup
 * @param markupPoints   the investor's markup in points; zero when there is none
 * @param markupCost     the markup in dollars on this loan, included in {@code cashToClose}
 * @param llpaPoints     the investor's loan-level price adjustments in points; null on a public
 *                       quote, which has no credit score to evaluate them with
 * @param llpaCost       those adjustments in dollars on this loan, included in {@code cashToClose}
 */
public record QuoteOption(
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

    QuoteOption withAdvice(List<String> pros, List<String> cons, boolean suggested) {
        return new QuoteOption(productId, investorCode, investorName, investorType, programCode, termYears,
                productName, rate, apr, monthlyPayment, cashToClose, parRate, rateSource, rateSourceNote,
                rateSheetId, termsVersionId, termsVersionNumber, markupVersionId, markupPoints, markupCost,
                llpaPoints, llpaCost, List.copyOf(pros), List.copyOf(cons), suggested);
    }
}
