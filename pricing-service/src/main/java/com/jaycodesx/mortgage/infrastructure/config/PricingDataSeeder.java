package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.model.LlpaAdjustment;
import com.jaycodesx.mortgage.pricing.model.PricingAdjustmentRule;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.model.RateSheet;
import com.jaycodesx.mortgage.pricing.model.RateSheetEntry;
import com.jaycodesx.mortgage.pricing.model.RateSheetPublication;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.LlpaAdjustmentRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingAdjustmentRuleRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductMarkupVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductTermsVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetEntryRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetPublicationRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetRepository;
import com.jaycodesx.mortgage.pricing.terms.TermsAttribute;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds the example catalog Harbor ships with.
 *
 * <p><strong>Example data. Investor names are for illustration only. All rates, prices and
 * eligibility rules are invented and are not these companies' actual terms.</strong>
 *
 * <p>Nothing here is taken from any investor's real rate sheet, guideline or pricing matrix.
 * The loan limits, credit score floors, markups and price adjustments are made-up round numbers
 * chosen so the demo shows options that differ from each other.
 *
 * <p>Seeding is additive and safe to run on every start: each investor, product, first terms
 * version, first markup version and starter rate sheet is written only when it is missing.
 * Set {@code app.seed.enabled=false} to run with an empty catalog.
 */
@Component
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class PricingDataSeeder implements CommandLineRunner {

    /** When every example product's first terms version takes effect. */
    static final LocalDateTime INITIAL_TERMS_FROM = LocalDateTime.of(2026, 1, 1, 0, 0);
    /** When the example second terms version, the one that adds a newer field, takes effect. */
    static final LocalDateTime UPDATED_TERMS_FROM = LocalDateTime.of(2026, 7, 1, 0, 0);
    static final String UPDATED_TERMS_LABEL = "Fannie Mae July 2026 eligibility update";
    /** Starter sheets stay usable this long so a fresh stack prices from sheets, not base rates. */
    static final int STARTER_SHEET_DAYS = 180;

    private static final String ALL_OCCUPANCIES = "PRIMARY_RESIDENCE,SECOND_HOME,INVESTMENT";
    private static final String PRIMARY_AND_SECOND = "PRIMARY_RESIDENCE,SECOND_HOME";
    private static final String PRIMARY_ONLY = "PRIMARY_RESIDENCE";

    /** Invented dividing line between a conforming loan and a jumbo loan in this example catalog. */
    private static final String CONFORMING_MAX = "800000.00";
    private static final String JUMBO_MIN = "800000.01";

    private record ExampleInvestor(String code, String name, InvestorType type) {
    }

    /**
     * @param baseRate      fallback rate when the investor has no usable sheet
     * @param starterPar    par rate on the investor's starter sheet
     * @param markupPoints  null for no markup
     */
    private record ExampleProduct(String investorCode, String programCode, int termYears, String name,
                                  String baseRate, String starterPar, Integer minCreditScore, String maxLtv,
                                  String minLoan, String maxLoan, String occupancies, String markupPoints) {
        String productTermId() {
            return programCode + "_" + termYears;
        }
    }

    private static final List<ExampleInvestor> INVESTORS = List.of(
            new ExampleInvestor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY),
            new ExampleInvestor("FREDDIE_MAC", "Freddie Mac", InvestorType.AGENCY),
            new ExampleInvestor("GINNIE_MAE", "Ginnie Mae", InvestorType.GOVERNMENT),
            new ExampleInvestor("WELLS_FARGO", "Wells Fargo", InvestorType.AGGREGATOR),
            new ExampleInvestor("BBT", "BB&T", InvestorType.AGGREGATOR),
            new ExampleInvestor("JPM", "JPM", InvestorType.INSTITUTIONAL),
            new ExampleInvestor("REGIONAL_BANK", "Regional Bank", InvestorType.PORTFOLIO)
    );

    private static final List<ExampleProduct> PRODUCTS = List.of(
            new ExampleProduct("FANNIE_MAE", "CONVENTIONAL", 30, "Fannie Mae Conventional 30 Fixed",
                    "6.7500", "6.5000", 620, "97.00", "50000.00", CONFORMING_MAX, ALL_OCCUPANCIES, null),
            new ExampleProduct("FANNIE_MAE", "CONVENTIONAL", 15, "Fannie Mae Conventional 15 Fixed",
                    "6.1250", "5.8750", 620, "97.00", "50000.00", CONFORMING_MAX, ALL_OCCUPANCIES, null),
            new ExampleProduct("FREDDIE_MAC", "CONVENTIONAL", 30, "Freddie Mac Conventional 30 Fixed",
                    "6.8750", "6.6250", 620, "95.00", "50000.00", CONFORMING_MAX, ALL_OCCUPANCIES, null),
            new ExampleProduct("FREDDIE_MAC", "CONVENTIONAL", 15, "Freddie Mac Conventional 15 Fixed",
                    "6.2500", "6.0000", 620, "95.00", "50000.00", CONFORMING_MAX, ALL_OCCUPANCIES, null),
            new ExampleProduct("GINNIE_MAE", "FHA", 30, "Ginnie Mae FHA 30 Fixed",
                    "6.5000", "6.2500", 580, "96.50", "50000.00", "550000.00", PRIMARY_ONLY, null),
            new ExampleProduct("GINNIE_MAE", "VA", 30, "Ginnie Mae VA 30 Fixed",
                    "6.3750", "6.1250", 600, "100.00", "50000.00", CONFORMING_MAX, PRIMARY_ONLY, null),
            new ExampleProduct("WELLS_FARGO", "CONVENTIONAL", 30, "Wells Fargo Conventional 30 Fixed",
                    "6.6250", "6.3750", 660, "90.00", "100000.00", CONFORMING_MAX, PRIMARY_AND_SECOND, "0.3750"),
            new ExampleProduct("WELLS_FARGO", "CONVENTIONAL", 15, "Wells Fargo Conventional 15 Fixed",
                    "6.0000", "5.7500", 660, "90.00", "100000.00", CONFORMING_MAX, PRIMARY_AND_SECOND, "0.3750"),
            new ExampleProduct("WELLS_FARGO", "FHA", 30, "Wells Fargo FHA 30 Fixed",
                    "6.3750", "6.1250", 620, "96.50", "75000.00", "550000.00", PRIMARY_ONLY, "0.2500"),
            new ExampleProduct("BBT", "CONVENTIONAL", 30, "BB&T Conventional 30 Fixed",
                    "6.7500", "6.5000", 640, "95.00", "75000.00", CONFORMING_MAX, PRIMARY_AND_SECOND, "0.2500"),
            new ExampleProduct("BBT", "VA", 30, "BB&T VA 30 Fixed",
                    "6.2500", "6.0000", 620, "100.00", "75000.00", CONFORMING_MAX, PRIMARY_ONLY, "0.2500"),
            new ExampleProduct("JPM", "JUMBO", 30, "JPM Jumbo 30 Fixed",
                    "7.0000", "6.7500", 700, "80.00", JUMBO_MIN, "3000000.00", PRIMARY_AND_SECOND, "0.1250"),
            new ExampleProduct("JPM", "CONVENTIONAL", 30, "JPM Conventional 30 Fixed",
                    "7.0000", "6.7500", 700, "80.00", "150000.00", CONFORMING_MAX, ALL_OCCUPANCIES, "0.1250"),
            new ExampleProduct("REGIONAL_BANK", "JUMBO", 30, "Regional Bank Jumbo 30 Fixed",
                    "6.8750", "6.6250", 740, "75.00", JUMBO_MIN, "2000000.00", PRIMARY_ONLY, "0.5000")
    );

    private final InvestorRepository investorRepository;
    private final PricingProductRepository pricingProductRepository;
    private final ProductTermsVersionRepository termsVersionRepository;
    private final ProductMarkupVersionRepository markupVersionRepository;
    private final RateSheetPublicationRepository publicationRepository;
    private final RateSheetEntryRepository entryRepository;
    private final RateSheetRepository rateSheetRepository;
    private final PricingAdjustmentRuleRepository pricingAdjustmentRuleRepository;
    private final LlpaAdjustmentRepository llpaAdjustmentRepository;
    private final Clock clock;

    public PricingDataSeeder(
            InvestorRepository investorRepository,
            PricingProductRepository pricingProductRepository,
            ProductTermsVersionRepository termsVersionRepository,
            ProductMarkupVersionRepository markupVersionRepository,
            RateSheetPublicationRepository publicationRepository,
            RateSheetEntryRepository entryRepository,
            RateSheetRepository rateSheetRepository,
            PricingAdjustmentRuleRepository pricingAdjustmentRuleRepository,
            LlpaAdjustmentRepository llpaAdjustmentRepository,
            Clock clock
    ) {
        this.investorRepository = investorRepository;
        this.pricingProductRepository = pricingProductRepository;
        this.termsVersionRepository = termsVersionRepository;
        this.markupVersionRepository = markupVersionRepository;
        this.publicationRepository = publicationRepository;
        this.entryRepository = entryRepository;
        this.rateSheetRepository = rateSheetRepository;
        this.pricingAdjustmentRuleRepository = pricingAdjustmentRuleRepository;
        this.llpaAdjustmentRepository = llpaAdjustmentRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(String... args) {
        seedInvestors();
        seedProducts();
        seedStarterRateSheets();
        seedLlpaAdjustments();
        if (rateSheetRepository.count() == 0) {
            rateSheetRepository.saveAll(List.of(
                    zipAdjustment("CONVENTIONAL", "PRIMARY_RESIDENCE", "606", "0.0200"),
                    zipAdjustment("CONVENTIONAL", "PRIMARY_RESIDENCE", "941", "0.0800"),
                    zipAdjustment("FHA", "PRIMARY_RESIDENCE", "606", "0.0100"),
                    zipAdjustment("VA", "PRIMARY_RESIDENCE", "606", "-0.0200"),
                    zipAdjustment("JUMBO", "PRIMARY_RESIDENCE", "941", "0.1200")
            ));
        }
        if (pricingAdjustmentRuleRepository.count() == 0) {
            // No TERM rule: the term is part of the product, which has its own sheet rows.
            pricingAdjustmentRuleRepository.saveAll(List.of(
                    rule("DOWN_PAYMENT", "GE_20", "-0.2000"),
                    rule("DOWN_PAYMENT", "GE_10", "0.0000"),
                    rule("DOWN_PAYMENT", "GE_5", "0.1800"),
                    rule("DOWN_PAYMENT", "LT_5", "0.3200"),
                    rule("CREDIT_SCORE", "GE_760", "-0.3500"),
                    rule("CREDIT_SCORE", "GE_720", "-0.1500"),
                    rule("CREDIT_SCORE", "GE_680", "0.0500"),
                    rule("CREDIT_SCORE", "GE_640", "0.2200"),
                    rule("CREDIT_SCORE", "LT_640", "0.4500"),
                    rule("DTI", "GT_43", "0.2500"),
                    rule("DTI", "GT_36", "0.1200"),
                    rule("DTI", "LT_28", "-0.1000"),
                    rule("FLAG", "FIRST_TIME_BUYER", "-0.0500"),
                    rule("FLAG", "VA_ELIGIBLE", "-0.1000")
            ));
        }
    }

    /** Adds each example investor, or names one the V5 migration carried over as a bare code. */
    private void seedInvestors() {
        for (ExampleInvestor example : INVESTORS) {
            Investor existing = investorRepository.findByCode(example.code()).orElse(null);
            if (existing == null) {
                investorRepository.save(new Investor(example.code(), example.name(), example.type(), true));
            } else if (existing.getInvestorType() == InvestorType.UNCLASSIFIED) {
                existing.setName(example.name());
                existing.setInvestorType(example.type());
                investorRepository.save(existing);
            }
        }
    }

    private void seedProducts() {
        for (ExampleProduct example : PRODUCTS) {
            PricingProduct product = pricingProductRepository
                    .findByInvestorCodeAndProgramCodeAndTermYears(example.investorCode(), example.programCode(), example.termYears())
                    .orElseGet(() -> {
                        PricingProduct created = new PricingProduct();
                        created.setInvestorCode(example.investorCode());
                        created.setProgramCode(example.programCode());
                        created.setTermYears(example.termYears());
                        created.setProductName(example.name());
                        created.setBaseRate(new BigDecimal(example.baseRate()));
                        created.setActive(true);
                        return pricingProductRepository.save(created);
                    });
            if (!termsVersionRepository.existsByProductId(product.getId())) {
                seedTerms(product, example);
            }
            if (example.markupPoints() != null && !markupVersionRepository.existsByProductId(product.getId())) {
                markupVersionRepository.save(new ProductMarkupVersion(product.getId(), 1, "Initial markup",
                        INITIAL_TERMS_FROM, new BigDecimal(example.markupPoints()), INITIAL_TERMS_FROM));
            }
        }
    }

    /**
     * Every product starts with one terms version written with the core fields only. The two
     * Fannie Mae conventional products also get a second version under one release label. It
     * adds a maximum debt-to-income, a field the first version was written before, so the
     * catalog always holds an example of a newer field next to a version that predates it.
     */
    private void seedTerms(PricingProduct product, ExampleProduct example) {
        ProductTermsVersion first = termsVersion(product, example, 1, TermsAttribute.CORE_SCHEMA_VERSION,
                "Initial terms", INITIAL_TERMS_FROM, null);
        boolean hasUpdate = "FANNIE_MAE".equals(example.investorCode()) && "CONVENTIONAL".equals(example.programCode());
        if (hasUpdate) {
            first.closeAt(UPDATED_TERMS_FROM);
        }
        termsVersionRepository.save(first);
        if (hasUpdate) {
            termsVersionRepository.save(termsVersion(product, example, 2, TermsAttribute.CURRENT_SCHEMA_VERSION,
                    UPDATED_TERMS_LABEL, UPDATED_TERMS_FROM, "{\"maxDebtToIncome\":45.00}"));
        }
    }

    private ProductTermsVersion termsVersion(PricingProduct product, ExampleProduct example, int versionNumber,
                                             int schemaVersion, String label, LocalDateTime effectiveFrom,
                                             String attributesJson) {
        return new ProductTermsVersion(product.getId(), versionNumber, schemaVersion, label, effectiveFrom,
                example.minCreditScore(), new BigDecimal(example.maxLtv()), new BigDecimal(example.minLoan()),
                new BigDecimal(example.maxLoan()), example.occupancies(), attributesJson, effectiveFrom);
    }

    /**
     * Gives each example investor that has never published a sheet a starter sheet, so a fresh
     * stack prices from rate sheets straight away. Written directly, not through
     * RateSheetService, so start-up does not send a rate-change alert per investor.
     */
    private void seedStarterRateSheets() {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        for (ExampleInvestor investor : INVESTORS) {
            if (publicationRepository.existsByInvestorId(investor.code())) {
                continue;
            }
            RateSheetPublication sheet = publicationRepository.save(new RateSheetPublication(
                    investor.code(), now, now.plusDays(STARTER_SHEET_DAYS), "seed: example starter sheet"));
            List<RateSheetEntry> rows = new ArrayList<>();
            for (ExampleProduct product : PRODUCTS) {
                if (product.investorCode().equals(investor.code())) {
                    rows.addAll(ladder(sheet.getId(), product.productTermId(), new BigDecimal(product.starterPar())));
                }
            }
            entryRepository.saveAll(rows);
        }
    }

    /**
     * Five rows around par. A lower rate costs points (positive price); a higher rate earns a
     * lender credit (negative price). The par row is priced at zero.
     */
    private static List<RateSheetEntry> ladder(Long sheetId, String productTermId, BigDecimal par) {
        BigDecimal step = new BigDecimal("0.1250");
        return List.of(
                new RateSheetEntry(sheetId, productTermId, par.subtract(step.multiply(BigDecimal.valueOf(2))), new BigDecimal("1.0000")),
                new RateSheetEntry(sheetId, productTermId, par.subtract(step), new BigDecimal("0.5000")),
                new RateSheetEntry(sheetId, productTermId, par, new BigDecimal("0.0000")),
                new RateSheetEntry(sheetId, productTermId, par.add(step), new BigDecimal("-0.5000")),
                new RateSheetEntry(sheetId, productTermId, par.add(step.multiply(BigDecimal.valueOf(2))), new BigDecimal("-1.0000"))
        );
    }

    /**
     * Invented loan-level price adjustments, one small grid per investor that prices
     * conventional or jumbo loans. Each investor's steps differ a little so the same borrower
     * costs a different amount with each. Ginnie Mae has none in this example.
     */
    private void seedLlpaAdjustments() {
        seedLlpaGrid("FANNIE_MAE", "0.1250", "0.1250", "1.0000", "2.0000");
        seedLlpaGrid("FREDDIE_MAC", "0.1000", "0.1500", "1.1250", "2.1250");
        seedLlpaGrid("WELLS_FARGO", "0.1500", "0.1250", "1.2500", null);
        seedLlpaGrid("BBT", "0.1250", "0.1000", "1.0000", null);
        seedLlpaGrid("JPM", "0.2000", "0.2500", "1.5000", "2.5000");
        seedLlpaGrid("REGIONAL_BANK", "0.2500", "0.2500", null, null);
    }

    private void seedLlpaGrid(String investor, String creditStep, String ltvStep, String secondHome, String investment) {
        if (!llpaAdjustmentRepository.findByInvestorIdAndActiveTrue(investor).isEmpty()) {
            return;
        }
        BigDecimal credit = new BigDecimal(creditStep);
        BigDecimal ltv = new BigDecimal(ltvStep);
        List<LlpaAdjustment> rows = new ArrayList<>(List.of(
                llpa(investor, "CREDIT_SCORE", "{\"min\": 740, \"max\": 759}", credit),
                llpa(investor, "CREDIT_SCORE", "{\"min\": 720, \"max\": 739}", times(credit, 2)),
                llpa(investor, "CREDIT_SCORE", "{\"min\": 700, \"max\": 719}", times(credit, 3)),
                llpa(investor, "CREDIT_SCORE", "{\"min\": 680, \"max\": 699}", times(credit, 4)),
                llpa(investor, "CREDIT_SCORE", "{\"min\": 660, \"max\": 679}", times(credit, 5)),
                llpa(investor, "CREDIT_SCORE", "{\"min\": 640, \"max\": 659}", times(credit, 6)),
                llpa(investor, "CREDIT_SCORE", "{\"max\": 639}", times(credit, 8)),
                llpa(investor, "LTV", "{\"max\": 60}", ltv.negate()),
                llpa(investor, "LTV", "{\"min\": 75.01, \"max\": 80}", ltv),
                llpa(investor, "LTV", "{\"min\": 80.01, \"max\": 85}", times(ltv, 2)),
                llpa(investor, "LTV", "{\"min\": 85.01, \"max\": 90}", times(ltv, 3)),
                llpa(investor, "LTV", "{\"min\": 90.01, \"max\": 95}", times(ltv, 4)),
                llpa(investor, "LTV", "{\"min\": 95.01}", times(ltv, 5))
        ));
        if (secondHome != null) {
            rows.add(llpa(investor, "OCCUPANCY", "{\"equals\": \"SECOND_HOME\"}", new BigDecimal(secondHome)));
        }
        if (investment != null) {
            rows.add(llpa(investor, "OCCUPANCY", "{\"equals\": \"INVESTMENT\"}", new BigDecimal(investment)));
        }
        llpaAdjustmentRepository.saveAll(rows);
    }

    private static BigDecimal times(BigDecimal step, int count) {
        return step.multiply(BigDecimal.valueOf(count));
    }

    private LlpaAdjustment llpa(String investorId, String category, String conditionJson, BigDecimal priceAdjustment) {
        LlpaAdjustment adj = new LlpaAdjustment();
        adj.setInvestorId(investorId);
        adj.setProductType(null);
        adj.setAdjustmentCategory(category);
        adj.setConditionJson(conditionJson);
        adj.setPriceAdjustment(priceAdjustment);
        adj.setEffectiveAt(INITIAL_TERMS_FROM);
        adj.setActive(true);
        return adj;
    }

    private RateSheet zipAdjustment(String code, String propertyUse, String zipPrefix, String adjustment) {
        RateSheet sheet = new RateSheet();
        sheet.setProgramCode(code);
        sheet.setPropertyUse(propertyUse);
        sheet.setZipPrefix(zipPrefix);
        sheet.setZipAdjustment(new BigDecimal(adjustment));
        sheet.setActive(true);
        return sheet;
    }

    private PricingAdjustmentRule rule(String type, String key, String adjustment) {
        PricingAdjustmentRule rule = new PricingAdjustmentRule();
        rule.setRuleType(type);
        rule.setRuleKey(key);
        rule.setAdjustment(new BigDecimal(adjustment));
        rule.setActive(true);
        return rule;
    }
}
