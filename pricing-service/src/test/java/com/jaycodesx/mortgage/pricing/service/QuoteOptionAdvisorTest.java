package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.service.QuoteOptionAdvisor.Advice;
import com.jaycodesx.mortgage.pricing.service.QuoteOptionAdvisor.Candidate;
import com.jaycodesx.mortgage.pricing.terms.ProductTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QuoteOptionAdvisorTest {

    private static final BigDecimal LTV_80 = new BigDecimal("80.00");

    @Test
    void suggestsTheLowestMonthlyPaymentAndSaysSo() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "97.00", null),
                candidate(option(2, "WELLS_FARGO", "6.3750", "1996.38", "89600.00", "0.3750", null), 660, "90.00", null)));

        assertThat(advice.suggestedProductId()).isEqualTo(2L);
        assertThat(advice.suggestionReason()).isEqualTo("Lowest monthly payment of the 2 options.");
        assertThat(advice.options()).filteredOn(QuoteOption::suggested).extracting(QuoteOption::investorCode)
                .containsExactly("WELLS_FARGO");
    }

    @Test
    void aTieOnPaymentGoesToTheLowerCashToClose() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "BBT", "6.5000", "2022.62", "89200.00", "0.2500", null), 640, "95.00", null),
                candidate(option(2, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "97.00", null)));

        assertThat(advice.suggestedProductId()).isEqualTo(2L);
        assertThat(advice.suggestionReason()).isEqualTo("Ties for the lowest monthly payment and has the lower cash to close.");
    }

    @Test
    void aTieOnBothIsBrokenByInvestorCodeSoTheResultIsStable() {
        List<Candidate> candidates = List.of(
                candidate(option(1, "FREDDIE_MAC", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "95.00", null),
                candidate(option(2, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "97.00", null));

        assertThat(QuoteOptionAdvisor.advise(candidates).suggestedProductId()).isEqualTo(2L);
        assertThat(QuoteOptionAdvisor.advise(List.of(candidates.get(1), candidates.get(0))).suggestedProductId()).isEqualTo(2L);
        assertThat(QuoteOptionAdvisor.advise(candidates).suggestionReason())
                .isEqualTo("Ties for the lowest monthly payment and cash to close.");
    }

    @Test
    void aSingleOptionIsSuggestedAsTheOnlyFit() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "GINNIE_MAE", "6.2500", "1970.30", "88400.00", "0.0000", null), 580, "96.50", null)));

        assertThat(advice.suggestedProductId()).isEqualTo(1L);
        assertThat(advice.suggestionReason()).isEqualTo("It is the only product this scenario qualifies for.");
        assertThat(advice.options().get(0).pros()).noneMatch(line -> line.contains("of the 1 options"));
    }

    @Test
    void noOptionsMeansNoSuggestion() {
        Advice advice = QuoteOptionAdvisor.advise(List.of());

        assertThat(advice.options()).isEmpty();
        assertThat(advice.suggestedProductId()).isNull();
        assertThat(advice.suggestionReason()).isNull();
    }

    @Test
    void prosAndConsCompareRatePaymentAndCashToClose() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "97.00", null),
                candidate(option(2, "WELLS_FARGO", "6.3750", "1996.38", "89600.00", "0.3750", null), 660, "90.00", null)));

        QuoteOption fannie = option(advice, "FANNIE_MAE");
        QuoteOption wells = option(advice, "WELLS_FARGO");
        assertThat(advice.options()).extracting(QuoteOption::investorCode)
                .as("the suggested option leads").containsExactly("WELLS_FARGO", "FANNIE_MAE");

        assertThat(wells.pros()).contains("Lowest rate and monthly payment of the 2 options.");
        assertThat(wells.cons()).contains(
                "Cash to close is $1,200 higher than the lowest option.",
                "Investor markup of 0.375 points adds $1,200 to cash to close.");
        assertThat(fannie.pros()).contains("Lowest cash to close of the 2 options.", "No investor markup.");
        assertThat(fannie.cons()).contains("Monthly payment is $26.24 higher than the lowest option.");
    }

    @Test
    void identicalOptionsGetNoComparisonLines() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "82.00", null),
                candidate(option(2, "FREDDIE_MAC", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "82.00", null)));

        assertThat(advice.options()).allSatisfy(option -> {
            assertThat(option.pros()).isEmpty();
            assertThat(option.cons()).isEmpty();
        });
    }

    @Test
    void loanLevelPriceAdjustmentsAppearOnARefinedQuote() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "90800.00", "0.0000", "0.7500"), 620, "97.00", 700),
                candidate(option(2, "FREDDIE_MAC", "6.5000", "2022.62", "87600.00", "0.0000", "-0.2500"), 620, "95.00", 700),
                candidate(option(3, "GINNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", "0.0000"), 620, "95.00", 700)));

        assertThat(option(advice, "FANNIE_MAE").cons()).contains(
                "Loan-level price adjustments of 0.750 points add $2,400 to cash to close for this credit score and loan-to-value.");
        assertThat(option(advice, "FREDDIE_MAC").pros()).contains(
                "Loan-level price adjustments give a credit of $800 toward cash to close for this credit score and loan-to-value.");
        assertThat(option(advice, "GINNIE_MAE").pros()).contains(
                "No loan-level price adjustments for this credit score and loan-to-value.");
    }

    @Test
    void publicQuoteSaysNothingAboutLoanLevelPriceAdjustmentsOrCreditHeadroom() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", null), 620, "97.00", null)));

        assertThat(advice.options().get(0).pros()).noneMatch(line -> line.contains("Loan-level") || line.contains("Credit score"));
        assertThat(advice.options().get(0).cons()).noneMatch(line -> line.contains("Loan-level") || line.contains("Credit score"));
    }

    @Test
    void eligibilityHeadroomIsAProWhenComfortableAndAConWhenTight() {
        Advice roomy = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", "0.0000"), 620, "97.00", 742)));
        assertThat(roomy.options().get(0).pros()).contains(
                "Credit score is 122 points above this product's minimum of 620.",
                "Loan-to-value of 80% is well inside this product's 97% limit.");

        Advice tight = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "JPM", "6.7500", "2075.51", "88800.00", "0.1250", "0.0000"), 730, "81.00", 742)));
        assertThat(tight.options().get(0).cons()).contains(
                "Credit score is only 12 points above this product's minimum of 730.",
                "Loan-to-value of 80% is close to this product's 81% limit.");
    }

    @Test
    void headroomInTheMiddleIsNotMentioned() {
        Advice advice = QuoteOptionAdvisor.advise(List.of(
                candidate(option(1, "FANNIE_MAE", "6.5000", "2022.62", "88400.00", "0.0000", "0.0000"), 712, "83.00", 742)));

        assertThat(advice.options().get(0).pros()).isEmpty();
        assertThat(advice.options().get(0).cons()).isEmpty();
    }

    @Test
    void anOptionPricedFromTheBaseRateSaysWhy() {
        QuoteOption priced = option(1, "FANNIE_MAE", "6.7500", "2075.51", "88400.00", "0.0000", null);
        QuoteOption fallback = new QuoteOption(priced.productId(), priced.investorCode(), priced.investorName(),
                priced.investorType(), priced.programCode(), priced.termYears(), priced.productName(), priced.rate(),
                priced.apr(), priced.monthlyPayment(), priced.cashToClose(), priced.parRate(), ParRateResolver.BASE_RATE,
                "Fannie Mae has no active rate sheet. Priced from the product's base rate.", null,
                priced.termsVersionId(), priced.termsVersionNumber(), priced.markupVersionId(), priced.markupPoints(),
                priced.markupCost(), priced.llpaPoints(), priced.llpaCost(), List.of(), List.of(), false);

        Advice advice = QuoteOptionAdvisor.advise(List.of(candidate(fallback, 620, "83.00", null)));

        assertThat(advice.options().get(0).cons())
                .containsExactly("Fannie Mae has no active rate sheet. Priced from the product's base rate.");
    }

    private static QuoteOption option(Advice advice, String investorCode) {
        return advice.options().stream().filter(option -> option.investorCode().equals(investorCode))
                .findFirst().orElseThrow();
    }

    private static QuoteOption option(long productId, String investor, String rate, String payment, String cash,
                                      String markupPoints, String llpaPoints) {
        return PricingFixtures.option(productId, investor, rate, payment, cash, markupPoints, llpaPoints, false);
    }

    private static Candidate candidate(QuoteOption option, Integer minCreditScore, String maxLtv, Integer creditScore) {
        ProductTerms terms = new ProductTerms(option.termsVersionId(), 1, 1, minCreditScore, new BigDecimal(maxLtv),
                new BigDecimal("50000.00"), new BigDecimal("800000.00"), List.of("PRIMARY_RESIDENCE"), null);
        return new Candidate(option, terms, LTV_80, creditScore);
    }
}
