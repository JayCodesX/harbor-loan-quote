package com.jaycodesx.mortgage.pricing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.PricingAdjustmentRule;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.model.RateSheet;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingAdjustmentRuleRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductMarkupVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductTermsVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetRepository;
import com.jaycodesx.mortgage.pricing.terms.ProductTerms;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.service.PricingScenario;
import com.jaycodesx.mortgage.shared.service.MortgageMathService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Prices a quote the way a lender does (ADR-0057): every product the borrower qualifies for,
 * each from its own investor.
 *
 * <ol>
 *   <li>Find the active products for the requested program and term. There is one per investor
 *       that buys that program at that term.</li>
 *   <li>For each, take the terms version in effect right now and check the borrower against it.
 *       A product the borrower does not qualify for is reported with the reasons, not priced.</li>
 *   <li>Price each qualifying product from the par row of its own investor's active rate sheet,
 *       with the engine's adjustment rules on top. One investor's sheet never prices another
 *       investor's product.</li>
 *   <li>Add the investor's markup from the markup version in effect, and on a refined quote the
 *       investor's loan-level price adjustments. Both are points on the loan amount and go into
 *       cash to close; the rate stays at par.</li>
 *   <li>Write the pros and cons and suggest one option.</li>
 * </ol>
 *
 * <p>Each option records the terms version, the markup version and the rate sheet that produced
 * it.
 */
@Service
public class QuotePricingService {

    private static final Logger log = LoggerFactory.getLogger(QuotePricingService.class);

    private static final BigDecimal ZERO_RATE = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
    private static final BigDecimal RATE_FLOOR = new BigDecimal("4.7500");
    private static final BigDecimal APR_SPREAD = new BigDecimal("0.1800");
    private static final BigDecimal CLOSING_COST_SHARE = new BigDecimal("0.0210");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final MortgageMathService mortgageMathService;
    private final PricingCacheService pricingCacheService;
    private final PricingProductRepository pricingProductRepository;
    private final InvestorRepository investorRepository;
    private final ProductTermsVersionRepository termsVersionRepository;
    private final ProductMarkupVersionRepository markupVersionRepository;
    private final RateSheetRepository rateSheetRepository;
    private final PricingAdjustmentRuleRepository pricingAdjustmentRuleRepository;
    private final ParRateResolver parRateResolver;
    private final LlpaEvaluatorService llpaEvaluatorService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public QuotePricingService(
            MortgageMathService mortgageMathService,
            PricingCacheService pricingCacheService,
            PricingProductRepository pricingProductRepository,
            InvestorRepository investorRepository,
            ProductTermsVersionRepository termsVersionRepository,
            ProductMarkupVersionRepository markupVersionRepository,
            RateSheetRepository rateSheetRepository,
            PricingAdjustmentRuleRepository pricingAdjustmentRuleRepository,
            ParRateResolver parRateResolver,
            LlpaEvaluatorService llpaEvaluatorService,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.mortgageMathService = mortgageMathService;
        this.pricingCacheService = pricingCacheService;
        this.pricingProductRepository = pricingProductRepository;
        this.investorRepository = investorRepository;
        this.termsVersionRepository = termsVersionRepository;
        this.markupVersionRepository = markupVersionRepository;
        this.rateSheetRepository = rateSheetRepository;
        this.pricingAdjustmentRuleRepository = pricingAdjustmentRuleRepository;
        this.parRateResolver = parRateResolver;
        this.llpaEvaluatorService = llpaEvaluatorService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public QuoteDecision pricePublicQuote(PricingScenario quote) {
        Optional<QuoteDecision> cachedDecision = pricingCacheService.getPublicDecision(quote);
        if (cachedDecision.isPresent()) {
            log.info("Reused cached public pricing decision for zip={} program={} termYears={}",
                    quote.zipCode(), quote.loanProgram(), quote.termYears());
            return cachedDecision.get();
        }

        QuoteDecision decision = price(quote, null, "Market Estimate");
        pricingCacheService.cachePublicDecision(quote, decision);
        return decision;
    }

    public QuoteDecision priceRefinedQuote(PricingScenario quote, QuoteRefinementRequestDto profile) {
        Optional<QuoteDecision> cachedDecision = pricingCacheService.getRefinedDecision(quote, profile);
        if (cachedDecision.isPresent()) {
            log.info("Reused cached refined pricing decision for quoteId={} creditScore={}",
                    quote.quoteId(), profile.creditScore());
            return cachedDecision.get();
        }

        QuoteDecision decision = price(quote, profile,
                qualificationTier(profile.creditScore(), profile.annualIncome(), profile.monthlyDebts()));
        pricingCacheService.cacheRefinedDecision(quote, profile, decision);
        return decision;
    }

    private QuoteDecision price(PricingScenario quote, QuoteRefinementRequestDto profile, String tier) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String program = normalize(quote.loanProgram());
        BigDecimal financedAmount = quote.homePrice().subtract(quote.downPayment()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal ltv = financedAmount.multiply(HUNDRED).divide(quote.homePrice(), 2, RoundingMode.HALF_UP);
        Integer creditScore = profile == null ? null : profile.creditScore();
        BigDecimal debtToIncome = profile == null ? null
                : debtRatio(profile.annualIncome(), profile.monthlyDebts()).multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP);
        ProductEligibility.Scenario eligibilityScenario = new ProductEligibility.Scenario(
                financedAmount, ltv, quote.propertyUse(), creditScore, debtToIncome);

        List<PricingProduct> products = pricingProductRepository
                .findByProgramCodeAndTermYearsAndActiveTrueOrderByInvestorCode(program, quote.termYears());
        Map<String, Investor> investors = investorRepository.findAll().stream()
                .collect(Collectors.toMap(Investor::getCode, Function.identity()));
        List<Long> productIds = products.stream().map(PricingProduct::getId).toList();
        Map<Long, List<ProductTermsVersion>> termsByProduct = productIds.isEmpty() ? Map.of()
                : termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductTermsVersion::getProductId));
        Map<Long, List<ProductMarkupVersion>> markupByProduct = productIds.isEmpty() ? Map.of()
                : markupVersionRepository.findByProductIdInOrderByEffectiveFromAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductMarkupVersion::getProductId));

        // The adjustment rules look at the borrower and the property, not at the investor, so
        // they are the same for every option in this quote.
        BigDecimal ruleAdjustment = adjustForDownPayment(quote.homePrice(), quote.downPayment())
                .add(adjustForZip(program, quote.propertyUse(), quote.zipCode()));
        if (profile != null) {
            ruleAdjustment = ruleAdjustment
                    .add(adjustForCreditScore(profile.creditScore()))
                    .add(adjustForDebtRatio(profile.annualIncome(), profile.monthlyDebts()))
                    .add(adjustForBorrowerFlags(program, profile.firstTimeBuyer(), profile.vaEligible()));
        }

        List<QuoteOptionAdvisor.Candidate> candidates = new ArrayList<>();
        List<IneligibleProduct> ineligible = new ArrayList<>();
        List<LocalDateTime> changePoints = new ArrayList<>();

        for (PricingProduct product : products) {
            Investor investor = investors.get(product.getInvestorCode());
            if (investor == null || !investor.isActive()) {
                continue;
            }
            List<ProductTermsVersion> termsHistory = termsByProduct.getOrDefault(product.getId(), List.of());
            List<ProductMarkupVersion> markupHistory = markupByProduct.getOrDefault(product.getId(), List.of());
            ProductVersionService.nextStartAfter(termsHistory, now).ifPresent(changePoints::add);
            ProductVersionService.nextStartAfter(markupHistory, now).ifPresent(changePoints::add);

            Optional<ProductTermsVersion> termsVersion = ProductVersionService.inEffect(termsHistory, now);
            if (termsVersion.isEmpty()) {
                // No terms in effect means nothing to check the borrower against, so the
                // product cannot be offered yet.
                continue;
            }
            ProductTerms terms = ProductTerms.from(termsVersion.get(), objectMapper);
            List<String> reasons = ProductEligibility.reasonsNotEligible(terms, eligibilityScenario);
            if (!reasons.isEmpty()) {
                ineligible.add(new IneligibleProduct(product.getId(), investor.getCode(), investor.getName(),
                        product.getProductName(), terms.versionId(), List.copyOf(reasons)));
                continue;
            }

            ParRateResolver.ParRate par = parRateResolver.resolve(investor, product, now);
            if (par.changesAt() != null) {
                changePoints.add(par.changesAt());
            }
            Optional<ProductMarkupVersion> markupVersion = ProductVersionService.inEffect(markupHistory, now);
            BigDecimal markupPoints = markupVersion.map(ProductMarkupVersion::getMarkupPoints)
                    .orElse(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
            BigDecimal llpaPoints = profile == null ? null
                    : llpaEvaluatorService.evaluate(new LlpaScenario(investor.getCode(), program, creditScore, ltv,
                    normalize(quote.propertyUse()), "PURCHASE", null)).setScale(4, RoundingMode.HALF_UP);

            candidates.add(new QuoteOptionAdvisor.Candidate(
                    buildOption(quote, product, investor, terms, par, ruleAdjustment, financedAmount,
                            markupVersion.map(ProductMarkupVersion::getId).orElse(null), markupPoints, llpaPoints),
                    terms, ltv, creditScore));
        }

        QuoteOptionAdvisor.Advice advice = QuoteOptionAdvisor.advise(candidates);
        QuoteOption suggested = advice.options().stream().filter(QuoteOption::suggested).findFirst().orElse(null);
        LocalDateTime validUntil = changePoints.stream().filter(Objects::nonNull).filter(point -> point.isAfter(now))
                .min(Comparator.naturalOrder()).orElse(null);

        return new QuoteDecision(
                suggested == null ? null : suggested.rate(),
                suggested == null ? null : suggested.apr(),
                financedAmount,
                suggested == null ? null : suggested.monthlyPayment(),
                suggested == null ? null : suggested.cashToClose(),
                tier,
                advice.options(),
                advice.suggestedProductId(),
                advice.suggestionReason(),
                List.copyOf(ineligible),
                now,
                validUntil
        );
    }

    private QuoteOption buildOption(PricingScenario quote, PricingProduct product, Investor investor,
                                    ProductTerms terms, ParRateResolver.ParRate par, BigDecimal ruleAdjustment,
                                    BigDecimal financedAmount, Long markupVersionId, BigDecimal markupPoints,
                                    BigDecimal llpaPoints) {
        BigDecimal rate = par.rate().add(ruleAdjustment).max(RATE_FLOOR).setScale(4, RoundingMode.HALF_UP);
        BigDecimal apr = rate.add(APR_SPREAD).setScale(4, RoundingMode.HALF_UP);
        BigDecimal monthlyPayment = mortgageMathService.calculateMonthlyPayment(
                financedAmount, rate, product.getTermYears() * 12);
        BigDecimal markupCost = pointsToDollars(markupPoints, financedAmount);
        BigDecimal llpaCost = llpaPoints == null ? null : pointsToDollars(llpaPoints, financedAmount);
        BigDecimal cashToClose = quote.downPayment()
                .add(quote.homePrice().multiply(CLOSING_COST_SHARE))
                .add(markupCost)
                .add(llpaCost == null ? BigDecimal.ZERO : llpaCost)
                .setScale(2, RoundingMode.HALF_UP);

        return new QuoteOption(
                product.getId(),
                investor.getCode(),
                investor.getName(),
                investor.getInvestorType().name(),
                product.getProgramCode(),
                product.getTermYears(),
                product.getProductName(),
                rate,
                apr,
                monthlyPayment,
                cashToClose,
                par.rate(),
                par.source(),
                par.note(),
                par.rateSheetId(),
                terms.versionId(),
                terms.versionNumber(),
                markupVersionId,
                markupPoints,
                markupCost,
                llpaPoints,
                llpaCost,
                List.of(),
                List.of(),
                false
        );
    }

    private static BigDecimal pointsToDollars(BigDecimal points, BigDecimal loanAmount) {
        return loanAmount.multiply(points).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal adjustForDownPayment(BigDecimal homePrice, BigDecimal downPayment) {
        BigDecimal ratio = downPayment.divide(homePrice, 4, RoundingMode.HALF_UP);
        if (ratio.compareTo(new BigDecimal("0.20")) >= 0) {
            return adjustment("DOWN_PAYMENT", "GE_20");
        }
        if (ratio.compareTo(new BigDecimal("0.10")) >= 0) {
            return adjustment("DOWN_PAYMENT", "GE_10");
        }
        if (ratio.compareTo(new BigDecimal("0.05")) >= 0) {
            return adjustment("DOWN_PAYMENT", "GE_5");
        }
        return adjustment("DOWN_PAYMENT", "LT_5");
    }

    private BigDecimal adjustForZip(String normalizedProgram, String propertyUse, String zipCode) {
        String normalizedPropertyUse = normalize(propertyUse);
        String zip = zipCode == null ? "" : zipCode.trim();

        return rateSheetRepository.findByProgramCodeAndPropertyUseAndActiveTrue(normalizedProgram, normalizedPropertyUse).stream()
                .filter(sheet -> zip.startsWith(sheet.getZipPrefix()))
                .max(Comparator.comparingInt(sheet -> sheet.getZipPrefix().length()))
                .map(RateSheet::getZipAdjustment)
                .orElse(ZERO_RATE);
    }

    private BigDecimal adjustForCreditScore(Integer creditScore) {
        if (creditScore >= 760) {
            return adjustment("CREDIT_SCORE", "GE_760");
        }
        if (creditScore >= 720) {
            return adjustment("CREDIT_SCORE", "GE_720");
        }
        if (creditScore >= 680) {
            return adjustment("CREDIT_SCORE", "GE_680");
        }
        if (creditScore >= 640) {
            return adjustment("CREDIT_SCORE", "GE_640");
        }
        return adjustment("CREDIT_SCORE", "LT_640");
    }

    private BigDecimal adjustForDebtRatio(BigDecimal annualIncome, BigDecimal monthlyDebts) {
        BigDecimal ratio = debtRatio(annualIncome, monthlyDebts);
        if (ratio.compareTo(new BigDecimal("0.43")) > 0) {
            return adjustment("DTI", "GT_43");
        }
        if (ratio.compareTo(new BigDecimal("0.36")) > 0) {
            return adjustment("DTI", "GT_36");
        }
        if (ratio.compareTo(new BigDecimal("0.28")) < 0) {
            return adjustment("DTI", "LT_28");
        }
        return ZERO_RATE;
    }

    private BigDecimal adjustForBorrowerFlags(String normalizedProgram, Boolean firstTimeBuyer, Boolean vaEligible) {
        BigDecimal adjustment = ZERO_RATE;
        if (Boolean.TRUE.equals(firstTimeBuyer)) {
            adjustment = adjustment.add(adjustment("FLAG", "FIRST_TIME_BUYER"));
        }
        if ("VA".equals(normalizedProgram) && Boolean.TRUE.equals(vaEligible)) {
            adjustment = adjustment.add(adjustment("FLAG", "VA_ELIGIBLE"));
        }
        return adjustment;
    }

    private BigDecimal adjustment(String ruleType, String ruleKey) {
        return pricingAdjustmentRuleRepository.findByRuleTypeAndActiveTrue(ruleType).stream()
                .filter(rule -> ruleKey.equals(rule.getRuleKey()))
                .map(PricingAdjustmentRule::getAdjustment)
                .findFirst()
                .orElse(ZERO_RATE);
    }

    /** Monthly debts over monthly income, as a fraction. The engine's one definition of debt-to-income. */
    private static BigDecimal debtRatio(BigDecimal annualIncome, BigDecimal monthlyDebts) {
        BigDecimal monthlyIncome = annualIncome.divide(BigDecimal.valueOf(12), 4, RoundingMode.HALF_UP);
        return monthlyDebts.divide(monthlyIncome, 4, RoundingMode.HALF_UP);
    }

    private String qualificationTier(Integer creditScore, BigDecimal annualIncome, BigDecimal monthlyDebts) {
        BigDecimal dti = debtRatio(annualIncome, monthlyDebts);
        if (creditScore >= 760 && dti.compareTo(new BigDecimal("0.33")) <= 0) {
            return "Prime+";
        }
        if (creditScore >= 700 && dti.compareTo(new BigDecimal("0.40")) <= 0) {
            return "Prime";
        }
        if (creditScore >= 640) {
            return "Near Prime";
        }
        return "Expanded Criteria";
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    /**
     * The result of pricing one quote.
     *
     * <p>The first six fields are the suggested option's figures, kept at the top level so
     * callers written before quotes had options keep working. They are null, apart from
     * {@code financedAmount} and {@code qualificationTier}, when no product fits.
     *
     * @param options            every product the borrower qualifies for, priced
     * @param suggestedProductId the option the engine suggests; null when there are no options
     * @param ineligibleProducts products for this program and term the borrower does not qualify for
     * @param pricedAt           the moment the versions and sheets were read
     * @param validUntil         the next moment a scheduled change (a future-dated version, a
     *                           sheet starting or expiring) would alter this decision; null if
     *                           none is scheduled. The cache never keeps a decision past it.
     */
    public record QuoteDecision(
            BigDecimal estimatedRate,
            BigDecimal estimatedApr,
            BigDecimal financedAmount,
            BigDecimal estimatedMonthlyPayment,
            BigDecimal estimatedCashToClose,
            String qualificationTier,
            List<QuoteOption> options,
            Long suggestedProductId,
            String suggestionReason,
            List<IneligibleProduct> ineligibleProducts,
            LocalDateTime pricedAt,
            LocalDateTime validUntil
    ) {
        public boolean hasOptions() {
            return options != null && !options.isEmpty();
        }
    }
}
