package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.service.ProductEligibility.Scenario;
import com.jaycodesx.mortgage.pricing.terms.ProductTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProductEligibilityTest {

    private static final ProductTerms TERMS = new ProductTerms(1L, 1, 2, 660, new BigDecimal("90.00"),
            new BigDecimal("100000.00"), new BigDecimal("800000.00"),
            List.of("PRIMARY_RESIDENCE", "SECOND_HOME"), new BigDecimal("45.00"));

    @Test
    void scenarioInsideEveryLimitQualifies() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("320000", "80.00", "PRIMARY_RESIDENCE", 700, "30.00")))
                .isEmpty();
    }

    @Test
    void valuesExactlyOnALimitQualify() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("100000", "90.00", "SECOND_HOME", 660, "45.00")))
                .isEmpty();
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("800000", "90.00", "SECOND_HOME", 660, "45.00")))
                .isEmpty();
    }

    @Test
    void creditScoreBelowTheMinimumIsAReason() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("320000", "80.00", "PRIMARY_RESIDENCE", 659, "30.00")))
                .containsExactly("Credit score 659 is below this product's minimum of 660.");
    }

    @Test
    void loanToValueAboveTheMaximumIsAReason() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("320000", "90.01", "PRIMARY_RESIDENCE", 700, "30.00")))
                .containsExactly("Loan-to-value 90.01% is above this product's maximum of 90%.");
    }

    @Test
    void loanAmountOutsideTheRangeIsAReason() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("99999.99", "80.00", "PRIMARY_RESIDENCE", 700, "30.00")))
                .containsExactly("Loan amount $99,999.99 is below this product's minimum of $100,000.");
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("800000.01", "80.00", "PRIMARY_RESIDENCE", 700, "30.00")))
                .containsExactly("Loan amount $800,000.01 is above this product's maximum of $800,000.");
    }

    @Test
    void occupancyTheProductDoesNotCoverIsAReason() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("320000", "80.00", "investment", 700, "30.00")))
                .containsExactly("This product does not cover investment properties.");
    }

    @Test
    void debtToIncomeAboveTheMaximumIsAReason() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("320000", "80.00", "PRIMARY_RESIDENCE", 700, "45.01")))
                .containsExactly("Debt-to-income 45.01% is above this product's maximum of 45%.");
    }

    @Test
    void everyFailedRuleIsReported() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("50000", "97.00", "INVESTMENT", 600, "50.00")))
                .hasSize(5);
    }

    @Test
    void publicQuoteHasNoCreditScoreOrDebtToIncomeSoThoseRulesAreNotCheckedYet() {
        assertThat(ProductEligibility.reasonsNotEligible(TERMS, scenario("320000", "80.00", "PRIMARY_RESIDENCE", null, null)))
                .isEmpty();
    }

    @Test
    void termsWithNoMinimumScoreOrDebtToIncomeLimitAcceptAnyValue() {
        ProductTerms open = new ProductTerms(1L, 1, 1, null, new BigDecimal("97.00"), new BigDecimal("0.00"),
                new BigDecimal("800000.00"), List.of("PRIMARY_RESIDENCE"), null);

        assertThat(ProductEligibility.reasonsNotEligible(open, scenario("320000", "80.00", "PRIMARY_RESIDENCE", 400, "70.00")))
                .isEmpty();
    }

    private static Scenario scenario(String loan, String ltv, String occupancy, Integer creditScore, String dti) {
        return new Scenario(new BigDecimal(loan), new BigDecimal(ltv), occupancy, creditScore,
                dti == null ? null : new BigDecimal(dti));
    }
}
