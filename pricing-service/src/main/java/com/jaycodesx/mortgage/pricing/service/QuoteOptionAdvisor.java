package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.terms.ProductTerms;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.jaycodesx.mortgage.pricing.service.ProductEligibility.dollars;
import static com.jaycodesx.mortgage.pricing.service.ProductEligibility.percent;

/**
 * Writes the pros and cons for each option and picks the one to suggest (ADR-0057).
 *
 * <p>Everything here is a fixed rule over the numbers already on the options. Nothing is
 * generated, so the same options always produce the same words and every sentence can be traced
 * to a figure.
 *
 * <p>The suggestion rule: the lowest monthly payment wins. A tie goes to the lower cash to
 * close, and a tie on both goes to the investor code that sorts first, so the result never
 * depends on query order.
 */
public final class QuoteOptionAdvisor {

    /** Credit score this far above the minimum is called out as room to spare. */
    static final int COMFORTABLE_SCORE_MARGIN = 40;
    /** Credit score closer than this to the minimum is called out as tight. */
    static final int TIGHT_SCORE_MARGIN = 20;
    /** Loan-to-value this many points inside the limit is called out as room to spare. */
    static final BigDecimal COMFORTABLE_LTV_MARGIN = new BigDecimal("5");
    /** Loan-to-value closer than this to the limit is called out as tight. */
    static final BigDecimal TIGHT_LTV_MARGIN = new BigDecimal("2");

    private static final Comparator<QuoteOption> BEST_FIRST = Comparator
            .comparing(QuoteOption::monthlyPayment)
            .thenComparing(QuoteOption::cashToClose)
            .thenComparing(QuoteOption::investorCode);

    private QuoteOptionAdvisor() {
    }

    /** A priced option together with the terms and borrower facts its headroom is measured against. */
    public record Candidate(QuoteOption option, ProductTerms terms, BigDecimal ltv, Integer creditScore) {
    }

    public record Advice(List<QuoteOption> options, Long suggestedProductId, String suggestionReason) {
    }

    public static Advice advise(List<Candidate> candidates) {
        if (candidates.isEmpty()) {
            return new Advice(List.of(), null, null);
        }
        List<QuoteOption> priced = candidates.stream().map(Candidate::option).toList();
        QuoteOption suggested = priced.stream().min(BEST_FIRST).orElseThrow();

        BigDecimal lowestPayment = priced.stream().map(QuoteOption::monthlyPayment).min(Comparator.naturalOrder()).orElseThrow();
        BigDecimal lowestCash = priced.stream().map(QuoteOption::cashToClose).min(Comparator.naturalOrder()).orElseThrow();
        boolean paymentsDiffer = priced.stream().anyMatch(option -> option.monthlyPayment().compareTo(lowestPayment) != 0);
        boolean cashDiffers = priced.stream().anyMatch(option -> option.cashToClose().compareTo(lowestCash) != 0);
        boolean anyMarkup = priced.stream().anyMatch(option -> option.markupPoints().signum() > 0);
        boolean anyLlpa = priced.stream().anyMatch(option -> option.llpaPoints() != null && option.llpaPoints().signum() != 0);
        int count = priced.size();

        List<QuoteOption> advised = new ArrayList<>();
        for (Candidate candidate : candidates) {
            QuoteOption option = candidate.option();
            List<String> pros = new ArrayList<>();
            List<String> cons = new ArrayList<>();

            if (count > 1 && paymentsDiffer) {
                if (option.monthlyPayment().compareTo(lowestPayment) == 0) {
                    pros.add("Lowest rate and monthly payment of the " + count + " options.");
                } else {
                    cons.add("Monthly payment is " + dollars(option.monthlyPayment().subtract(lowestPayment))
                            + " higher than the lowest option.");
                }
            }
            if (count > 1 && cashDiffers) {
                if (option.cashToClose().compareTo(lowestCash) == 0) {
                    pros.add("Lowest cash to close of the " + count + " options.");
                } else {
                    cons.add("Cash to close is " + dollars(option.cashToClose().subtract(lowestCash))
                            + " higher than the lowest option.");
                }
            }

            if (option.markupPoints().signum() > 0) {
                cons.add("Investor markup of " + points(option.markupPoints()) + " adds "
                        + dollars(option.markupCost()) + " to cash to close.");
            } else if (anyMarkup) {
                pros.add("No investor markup.");
            }

            if (option.llpaPoints() != null) {
                if (option.llpaPoints().signum() > 0) {
                    cons.add("Loan-level price adjustments of " + points(option.llpaPoints()) + " add "
                            + dollars(option.llpaCost()) + " to cash to close for this credit score and loan-to-value.");
                } else if (option.llpaPoints().signum() < 0) {
                    pros.add("Loan-level price adjustments give a credit of " + dollars(option.llpaCost().negate())
                            + " toward cash to close for this credit score and loan-to-value.");
                } else if (anyLlpa) {
                    pros.add("No loan-level price adjustments for this credit score and loan-to-value.");
                }
            }

            addHeadroom(candidate, pros, cons);

            if (ParRateResolver.BASE_RATE.equals(option.rateSource()) && option.rateSourceNote() != null) {
                cons.add(option.rateSourceNote());
            }

            advised.add(option.withAdvice(pros, cons, option.productId().equals(suggested.productId())));
        }

        // Best first: the suggested option leads, and the rest follow in the order the
        // suggestion rule would have picked them.
        advised.sort(BEST_FIRST);
        return new Advice(List.copyOf(advised), suggested.productId(), reason(suggested, priced));
    }

    private static void addHeadroom(Candidate candidate, List<String> pros, List<String> cons) {
        ProductTerms terms = candidate.terms();
        if (candidate.creditScore() != null && terms.minCreditScore() != null) {
            int margin = candidate.creditScore() - terms.minCreditScore();
            if (margin >= COMFORTABLE_SCORE_MARGIN) {
                pros.add("Credit score is " + margin + " points above this product's minimum of "
                        + terms.minCreditScore() + ".");
            } else if (margin < TIGHT_SCORE_MARGIN) {
                cons.add("Credit score is only " + margin + " points above this product's minimum of "
                        + terms.minCreditScore() + ".");
            }
        }
        BigDecimal ltvMargin = terms.maxLtv().subtract(candidate.ltv());
        if (ltvMargin.compareTo(COMFORTABLE_LTV_MARGIN) >= 0) {
            pros.add("Loan-to-value of " + percent(candidate.ltv()) + " is well inside this product's "
                    + percent(terms.maxLtv()) + " limit.");
        } else if (ltvMargin.compareTo(TIGHT_LTV_MARGIN) < 0) {
            cons.add("Loan-to-value of " + percent(candidate.ltv()) + " is close to this product's "
                    + percent(terms.maxLtv()) + " limit.");
        }
    }

    private static String reason(QuoteOption suggested, List<QuoteOption> priced) {
        if (priced.size() == 1) {
            return "It is the only product this scenario qualifies for.";
        }
        List<QuoteOption> samePayment = priced.stream()
                .filter(option -> option.monthlyPayment().compareTo(suggested.monthlyPayment()) == 0)
                .toList();
        if (samePayment.size() == 1) {
            return "Lowest monthly payment of the " + priced.size() + " options.";
        }
        long sameCash = samePayment.stream()
                .filter(option -> option.cashToClose().compareTo(suggested.cashToClose()) == 0)
                .count();
        if (sameCash == 1) {
            return "Ties for the lowest monthly payment and has the lower cash to close.";
        }
        return "Ties for the lowest monthly payment and cash to close.";
    }

    static String points(BigDecimal value) {
        return value.setScale(3, RoundingMode.HALF_UP).toPlainString() + " points";
    }
}
