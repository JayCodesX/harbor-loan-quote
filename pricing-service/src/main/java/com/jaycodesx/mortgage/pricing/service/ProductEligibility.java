package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.terms.ProductTerms;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Checks a loan scenario against one version of a product's terms.
 *
 * <p>Pure rules, no lookups: the same terms and the same scenario always give the same answer,
 * and every "no" comes with the reason.
 */
public final class ProductEligibility {

    private static final Map<String, String> OCCUPANCY_WORDS = Map.of(
            "PRIMARY_RESIDENCE", "primary residences",
            "SECOND_HOME", "second homes",
            "INVESTMENT", "investment properties");

    private ProductEligibility() {
    }

    /**
     * What is known about the loan when eligibility is checked.
     *
     * @param ltv         loan-to-value as a percent
     * @param creditScore null on a public quote; the credit score rule is then not checked yet
     * @param debtToIncome the borrower's monthly debts over monthly income as a percent, the ratio
     *                    the engine's debt-to-income rules already use; null on a public quote
     */
    public record Scenario(
            BigDecimal loanAmount,
            BigDecimal ltv,
            String occupancy,
            Integer creditScore,
            BigDecimal debtToIncome
    ) {
    }

    /** Why the scenario does not qualify under these terms. Empty means it qualifies. */
    public static List<String> reasonsNotEligible(ProductTerms terms, Scenario scenario) {
        List<String> reasons = new ArrayList<>();

        if (scenario.loanAmount().compareTo(terms.minLoanAmount()) < 0) {
            reasons.add("Loan amount " + dollars(scenario.loanAmount()) + " is below this product's minimum of "
                    + dollars(terms.minLoanAmount()) + ".");
        }
        if (scenario.loanAmount().compareTo(terms.maxLoanAmount()) > 0) {
            reasons.add("Loan amount " + dollars(scenario.loanAmount()) + " is above this product's maximum of "
                    + dollars(terms.maxLoanAmount()) + ".");
        }
        if (scenario.ltv().compareTo(terms.maxLtv()) > 0) {
            reasons.add("Loan-to-value " + percent(scenario.ltv()) + " is above this product's maximum of "
                    + percent(terms.maxLtv()) + ".");
        }
        String occupancy = scenario.occupancy() == null ? "" : scenario.occupancy().trim().toUpperCase();
        if (!terms.occupancies().contains(occupancy)) {
            reasons.add("This product does not cover "
                    + OCCUPANCY_WORDS.getOrDefault(occupancy, "this property use") + ".");
        }
        if (scenario.creditScore() != null && terms.minCreditScore() != null
                && scenario.creditScore() < terms.minCreditScore()) {
            reasons.add("Credit score " + scenario.creditScore() + " is below this product's minimum of "
                    + terms.minCreditScore() + ".");
        }
        if (scenario.debtToIncome() != null && terms.maxDebtToIncome() != null
                && scenario.debtToIncome().compareTo(terms.maxDebtToIncome()) > 0) {
            reasons.add("Debt-to-income " + percent(scenario.debtToIncome()) + " is above this product's maximum of "
                    + percent(terms.maxDebtToIncome()) + ".");
        }
        return reasons;
    }

    public static String dollars(BigDecimal amount) {
        NumberFormat format = NumberFormat.getCurrencyInstance(Locale.US);
        BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
        if (rounded.stripTrailingZeros().scale() <= 0) {
            format.setMaximumFractionDigits(0);
        }
        return format.format(rounded);
    }

    public static String percent(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }
}
