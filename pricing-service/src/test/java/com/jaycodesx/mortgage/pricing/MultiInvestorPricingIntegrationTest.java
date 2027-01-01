package com.jaycodesx.mortgage.pricing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.infrastructure.config.PricingDataSeeder;
import com.jaycodesx.mortgage.pricing.dto.RateSheetEntryRequest;
import com.jaycodesx.mortgage.pricing.messaging.RateChangeEventPublisher;
import com.jaycodesx.mortgage.pricing.messaging.RateSheetActivatedPublisher;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.model.RateSheetEntry;
import com.jaycodesx.mortgage.pricing.model.RateSheetPublication;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductTermsVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetEntryRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetPublicationRepository;
import com.jaycodesx.mortgage.pricing.service.IneligibleProduct;
import com.jaycodesx.mortgage.pricing.service.LlpaEvaluatorService;
import com.jaycodesx.mortgage.pricing.service.ParRateResolver;
import com.jaycodesx.mortgage.pricing.service.PricingCacheService;
import com.jaycodesx.mortgage.pricing.service.QuoteOption;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService.QuoteDecision;
import com.jaycodesx.mortgage.pricing.service.RateSheetService;
import com.jaycodesx.mortgage.pricing.terms.ProductTerms;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService.MarkupInput;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService.TermsInput;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.service.PricingScenario;
import com.jaycodesx.mortgage.shared.service.MortgageMathService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

/**
 * The multi-investor pricing model against a real MySQL database: the Flyway migrations, the
 * example catalog from the seeder, and the real queries.
 *
 * <p>The Redis cache and the message publishers are mocked, so every pricing call here is a
 * cache miss and runs the engine.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({QuotePricingService.class, ParRateResolver.class, LlpaEvaluatorService.class, RateSheetService.class,
        ProductVersionService.class, MortgageMathService.class, PricingDataSeeder.class,
        MultiInvestorPricingIntegrationTest.TestBeans.class})
class MultiInvestorPricingIntegrationTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 31, 10, 0);

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @TestConfiguration
    static class TestBeans {
        @Bean
        MovableClock clock() {
            return new MovableClock(START);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }

    /** A clock the test can move forward, so a future-dated version can be reached. */
    static class MovableClock extends Clock {
        private final ZoneId zone = ZoneId.systemDefault();
        private LocalDateTime now;

        MovableClock(LocalDateTime now) {
            this.now = now;
        }

        void set(LocalDateTime time) {
            this.now = time;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.atZone(zone).toInstant();
        }
    }

    @MockitoBean
    PricingCacheService pricingCacheService;
    @MockitoBean
    RateSheetActivatedPublisher rateSheetActivatedPublisher;
    @MockitoBean
    RateChangeEventPublisher rateChangeEventPublisher;

    @Autowired
    PricingDataSeeder seeder;
    @Autowired
    QuotePricingService pricing;
    @Autowired
    RateSheetService rateSheetService;
    @Autowired
    ProductVersionService versions;
    @Autowired
    PricingProductRepository products;
    @Autowired
    ProductTermsVersionRepository termsVersions;
    @Autowired
    RateSheetPublicationRepository publications;
    @Autowired
    RateSheetEntryRepository entries;
    @Autowired
    MovableClock clock;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    EntityManager entityManager;

    @BeforeEach
    void seedExampleCatalog() {
        clock.set(START);
        seeder.run();
        entityManager.flush();
        clearInvocations(pricingCacheService);
    }

    @Test
    void aConventional30QuoteOffersOneOptionPerQualifyingInvestorEachFromItsOwnSheet() {
        QuoteDecision decision = pricing.pricePublicQuote(conventional30());

        // Best first: lowest payment, then lowest cash to close (Fannie Mae has no markup, BB&T does).
        assertThat(decision.options()).extracting(QuoteOption::investorCode)
                .containsExactly("WELLS_FARGO", "FANNIE_MAE", "BBT", "FREDDIE_MAC", "JPM");
        assertThat(decision.options()).allSatisfy(option -> {
            assertThat(option.rateSource()).isEqualTo(ParRateResolver.RATE_SHEET);
            RateSheetPublication sheet = publications.findById(option.rateSheetId()).orElseThrow();
            assertThat(sheet.getInvestorId()).as("the sheet that priced %s", option.productName())
                    .isEqualTo(option.investorCode());
            assertThat(option.termsVersionId()).isNotNull();
        });
        // Starter par rates, less the 0.20 adjustment for 20% down.
        assertThat(rates(decision)).containsExactlyInAnyOrderEntriesOf(Map.of(
                "FANNIE_MAE", new BigDecimal("6.3000"),
                "FREDDIE_MAC", new BigDecimal("6.4250"),
                "WELLS_FARGO", new BigDecimal("6.1750"),
                "BBT", new BigDecimal("6.3000"),
                "JPM", new BigDecimal("6.5500")));
        assertThat(decision.suggestedProductId()).isEqualTo(byInvestor(decision).get("WELLS_FARGO").productId());
        assertThat(decision.estimatedRate()).isEqualByComparingTo("6.1750");
    }

    @Test
    void publishingOneInvestorsSheetChangesThatInvestorsOptionAndNoOther() {
        Map<String, QuoteOption> before = byInvestor(pricing.pricePublicQuote(conventional30()));

        RateSheetPublication published = rateSheetService.publish("FREDDIE_MAC", START, START.plusDays(1),
                "freddie-mac-afternoon", List.of(
                        new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.2500"), new BigDecimal("0.5000")),
                        new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.3750"), new BigDecimal("0.0000")),
                        new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.5000"), new BigDecimal("-0.5000")),
                        new RateSheetEntryRequest("CONVENTIONAL_15", new BigDecimal("5.7500"), new BigDecimal("0.0000"))));
        entityManager.flush();

        Map<String, QuoteOption> after = byInvestor(pricing.pricePublicQuote(conventional30()));

        QuoteOption freddieBefore = before.get("FREDDIE_MAC");
        QuoteOption freddieAfter = after.get("FREDDIE_MAC");
        assertThat(freddieBefore.rate()).isEqualByComparingTo("6.4250");
        assertThat(freddieAfter.rate()).isEqualByComparingTo("6.1750");
        assertThat(freddieAfter.rateSheetId()).isEqualTo(published.getId()).isNotEqualTo(freddieBefore.rateSheetId());
        assertThat(freddieAfter.monthlyPayment()).isLessThan(freddieBefore.monthlyPayment());

        assertThat(after.keySet()).isEqualTo(before.keySet());
        for (String investor : List.of("FANNIE_MAE", "WELLS_FARGO", "BBT", "JPM")) {
            QuoteOption was = before.get(investor);
            QuoteOption is = after.get(investor);
            assertThat(is.rate()).as("%s rate", investor).isEqualByComparingTo(was.rate());
            assertThat(is.monthlyPayment()).as("%s payment", investor).isEqualByComparingTo(was.monthlyPayment());
            assertThat(is.cashToClose()).as("%s cash to close", investor).isEqualByComparingTo(was.cashToClose());
            assertThat(is.rateSheetId()).as("%s rate sheet", investor).isEqualTo(was.rateSheetId());
            assertThat(is.termsVersionId()).isEqualTo(was.termsVersionId());
            assertThat(is.markupVersionId()).isEqualTo(was.markupVersionId());
        }
        verify(pricingCacheService, atLeastOnce()).evictAll();
    }

    @Test
    void theSupersededSheetIsKeptAndItsRowsStillRead() {
        QuoteOption before = byInvestor(pricing.pricePublicQuote(conventional30())).get("FANNIE_MAE");

        rateSheetService.publish("FANNIE_MAE", START, START.plusDays(1), "fannie-mae-morning", List.of(
                new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.3750"), new BigDecimal("0.0000"))));
        entityManager.flush();
        entityManager.clear();

        RateSheetPublication old = publications.findById(before.rateSheetId()).orElseThrow();
        assertThat(old.getStatus()).isEqualTo("SUPERSEDED");
        assertThat(entries.findByRateSheetIdAndProductTermIdOrderByRateAsc(old.getId(), "CONVENTIONAL_30"))
                .filteredOn(row -> row.getPrice().signum() == 0)
                .extracting(RateSheetEntry::getRate).singleElement()
                .satisfies(rate -> assertThat(rate).isEqualByComparingTo("6.5000"));
    }

    @Test
    void aSheetCanOnlyBePublishedForAKnownInvestorAndOnlyForProductsThatInvestorBuys() {
        List<RateSheetEntryRequest> jumbo = List.of(
                new RateSheetEntryRequest("JUMBO_30", new BigDecimal("6.7500"), new BigDecimal("0.0000")));

        assertThatThrownBy(() -> rateSheetService.publish("FANNIE_MAE", START, START.plusDays(1), "wrong-product", jumbo))
                .hasMessageContaining("FANNIE_MAE does not buy [JUMBO_30]");
        assertThatThrownBy(() -> rateSheetService.publish("FNMA", START, START.plusDays(1), "old-spelling", jumbo))
                .hasMessageContaining("investor 'FNMA' is not a known investor");
        // The database refuses it too, whatever the caller.
        assertThatThrownBy(() -> {
            publications.save(new RateSheetPublication("NOT_AN_INVESTOR", START, START.plusDays(1), "direct"));
            entityManager.flush();
        }).isInstanceOfAny(DataIntegrityViolationException.class, jakarta.persistence.PersistenceException.class);
    }

    @Test
    void everyStarterSheetListsOnlyProductsItsOwnInvestorBuys() {
        for (RateSheetPublication sheet : publications.findAll()) {
            List<String> buys = products.findByInvestorCodeAndActiveTrue(sheet.getInvestorId()).stream()
                    .map(PricingProduct::productTermId).toList();
            assertThat(entries.findByRateSheetIdOrderByProductTermIdAscRateAsc(sheet.getId()))
                    .as("rows on %s's sheet", sheet.getInvestorId())
                    .isNotEmpty()
                    .allSatisfy(row -> assertThat(buys).contains(row.getProductTermId()));
        }
        assertThat(publications.findAll()).extracting(RateSheetPublication::getInvestorId).containsExactlyInAnyOrder(
                "FANNIE_MAE", "FREDDIE_MAC", "GINNIE_MAE", "WELLS_FARGO", "BBT", "JPM", "REGIONAL_BANK");
    }

    @Test
    void theCatalogHoldsAProductWithTwoTermsVersionsAndAFieldOnlyTheNewerOneHas() {
        PricingProduct fannie30 = product("FANNIE_MAE", "CONVENTIONAL", 30);
        List<ProductTermsVersion> history = termsVersions.findByProductIdOrderByEffectiveFromAsc(fannie30.getId());

        assertThat(history).hasSize(2);
        ProductTermsVersion first = history.get(0);
        ProductTermsVersion second = history.get(1);
        assertThat(first.getEffectiveTo()).isEqualTo(second.getEffectiveFrom());
        assertThat(second.getEffectiveTo()).isNull();
        assertThat(first.getSchemaVersion()).isEqualTo(1);
        assertThat(second.getSchemaVersion()).isEqualTo(2);
        assertThat(ProductTerms.from(first, objectMapper).maxDebtToIncome()).as("field added after version 1").isNull();
        assertThat(ProductTerms.from(second, objectMapper).maxDebtToIncome()).isEqualByComparingTo("45.00");
        // The 15 year product changed in the same release.
        assertThat(termsVersions.findByProductIdOrderByEffectiveFromAsc(product("FANNIE_MAE", "CONVENTIONAL", 15).getId()))
                .extracting(ProductTermsVersion::getReleaseLabel)
                .containsExactly("Initial terms", second.getReleaseLabel());
    }

    @Test
    void aQuotePricedBeforeANewTermsVersionTakesEffectStillReportsTheOldVersion() {
        PricingProduct fannie30 = product("FANNIE_MAE", "CONVENTIONAL", 30);
        QuoteOption pricedEarlier = byInvestor(pricing.pricePublicQuote(conventional30())).get("FANNIE_MAE");
        Long oldVersionId = pricedEarlier.termsVersionId();

        // Tighter terms, scheduled two hours out: 80% loan-to-value will no longer fit.
        LocalDateTime switchover = START.plusHours(2);
        ProductTermsVersion tighter = versions.createTermsVersion(fannie30.getId(), new TermsInput(switchover,
                "Fannie Mae tightening", 620, new BigDecimal("75.00"), new BigDecimal("50000"), new BigDecimal("800000"),
                List.of("PRIMARY_RESIDENCE"), Map.of("maxDebtToIncome", 43)));
        entityManager.flush();
        entityManager.clear();

        // Still before the switchover: the product is offered under the old version.
        clock.set(switchover.minusSeconds(1));
        QuoteDecision justBefore = pricing.pricePublicQuote(conventional30());
        assertThat(byInvestor(justBefore).get("FANNIE_MAE").termsVersionId()).isEqualTo(oldVersionId);
        assertThat(justBefore.validUntil()).as("the decision knows when it goes stale").isEqualTo(switchover);

        // From the switchover on, the new version decides, and this borrower no longer fits.
        clock.set(switchover);
        QuoteDecision atSwitchover = pricing.pricePublicQuote(conventional30());
        assertThat(byInvestor(atSwitchover)).doesNotContainKey("FANNIE_MAE");
        IneligibleProduct notOffered = atSwitchover.ineligibleProducts().stream()
                .filter(product -> product.investorCode().equals("FANNIE_MAE")).findFirst().orElseThrow();
        assertThat(notOffered.termsVersionId()).isEqualTo(tighter.getId());
        assertThat(notOffered.reasons()).containsExactly(
                "Loan-to-value 80% is above this product's maximum of 75%.");

        // The earlier quote's record is untouched: its version row still holds the terms it was
        // priced under, and is only marked as having ended at the switchover.
        assertThat(pricedEarlier.termsVersionId()).isEqualTo(oldVersionId);
        ProductTermsVersion old = termsVersions.findById(oldVersionId).orElseThrow();
        assertThat(old.getMaxLtv()).isEqualByComparingTo("97.00");
        assertThat(old.getOccupancies()).isEqualTo("PRIMARY_RESIDENCE,SECOND_HOME,INVESTMENT");
        assertThat(old.getEffectiveTo()).isEqualTo(switchover);
        assertThat(ProductTerms.from(old, objectMapper).maxDebtToIncome()).isEqualByComparingTo("45.00");
    }

    @Test
    void aNewMarkupVersionChangesTheCostFromItsEffectiveTimeAndLeavesTheTermsVersionAlone() {
        PricingProduct wells30 = product("WELLS_FARGO", "CONVENTIONAL", 30);
        QuoteOption before = byInvestor(pricing.pricePublicQuote(conventional30())).get("WELLS_FARGO");
        assertThat(before.markupPoints()).isEqualByComparingTo("0.3750");
        assertThat(before.markupCost()).isEqualByComparingTo("1200.00");

        LocalDateTime repricing = START.plusHours(1);
        ProductMarkupVersion higher = versions.createMarkupVersion(wells30.getId(),
                new MarkupInput(repricing, "Wells Fargo repricing", new BigDecimal("0.5000")));
        entityManager.flush();
        entityManager.clear();

        assertThat(byInvestor(pricing.pricePublicQuote(conventional30())).get("WELLS_FARGO").markupVersionId())
                .isEqualTo(before.markupVersionId());

        clock.set(repricing);
        QuoteOption after = byInvestor(pricing.pricePublicQuote(conventional30())).get("WELLS_FARGO");
        assertThat(after.markupVersionId()).isEqualTo(higher.getId());
        assertThat(after.markupCost()).isEqualByComparingTo("1600.00");
        assertThat(after.cashToClose().subtract(before.cashToClose())).isEqualByComparingTo("400.00");
        assertThat(after.rate()).isEqualByComparingTo(before.rate());
        assertThat(after.termsVersionId()).isEqualTo(before.termsVersionId());
        assertThat(termsVersions.findByProductIdOrderByEffectiveFromAsc(wells30.getId())).hasSize(1);
    }

    @Test
    void aRefinedQuoteAppliesEachInvestorsOwnPriceAdjustmentsAndTheNewerDebtToIncomeField() {
        // 742 score at 80%: Fannie Mae 0.125 + 0.125 points, Wells Fargo 0.150 + 0.125.
        QuoteDecision decision = pricing.priceRefinedQuote(conventional30(), profile(742, "145000", "1100"));
        Map<String, QuoteOption> options = byInvestor(decision);

        assertThat(options.get("FANNIE_MAE").llpaPoints()).isEqualByComparingTo("0.2500");
        assertThat(options.get("FANNIE_MAE").llpaCost()).isEqualByComparingTo("800.00");
        assertThat(options.get("WELLS_FARGO").llpaPoints()).isEqualByComparingTo("0.2750");
        assertThat(options.get("WELLS_FARGO").cashToClose()).isEqualByComparingTo("90480.00");

        // 60,000 a year with 2,400 a month of debts is 48%: over the 45% that only the newer
        // Fannie Mae version sets. Products whose terms predate the field set no limit.
        QuoteDecision stretched = pricing.priceRefinedQuote(conventional30(), profile(742, "60000", "2400"));
        assertThat(byInvestor(stretched)).doesNotContainKey("FANNIE_MAE").containsKey("FREDDIE_MAC");
        assertThat(stretched.ineligibleProducts()).filteredOn(product -> product.investorCode().equals("FANNIE_MAE"))
                .singleElement()
                .satisfies(product -> assertThat(product.reasons())
                        .containsExactly("Debt-to-income 48% is above this product's maximum of 45%."));
    }

    @Test
    void aJumboLoanIsOfferedOnlyByTheInvestorsThatBuyJumbo() {
        QuoteDecision jumbo = pricing.pricePublicQuote(new PricingScenario(2L, new BigDecimal("1500000.00"),
                new BigDecimal("450000.00"), "89101", "JUMBO", "PRIMARY_RESIDENCE", 30));

        assertThat(jumbo.options()).extracting(QuoteOption::investorCode).containsExactly("REGIONAL_BANK", "JPM");

        QuoteDecision tooSmall = pricing.pricePublicQuote(new PricingScenario(3L, new BigDecimal("400000.00"),
                new BigDecimal("80000.00"), "89101", "JUMBO", "PRIMARY_RESIDENCE", 30));
        assertThat(tooSmall.options()).isEmpty();
        assertThat(tooSmall.ineligibleProducts()).extracting(IneligibleProduct::investorCode)
                .containsExactly("JPM", "REGIONAL_BANK");
    }

    @Test
    void seedingTwiceAddsNothing() {
        long productCount = products.count();
        long versionCount = termsVersions.count();
        long sheetCount = publications.count();

        seeder.run();
        entityManager.flush();

        assertThat(products.count()).isEqualTo(productCount).isEqualTo(14);
        assertThat(termsVersions.count()).isEqualTo(versionCount).isEqualTo(16);
        assertThat(publications.count()).isEqualTo(sheetCount).isEqualTo(7);
    }

    private static PricingScenario conventional30() {
        return new PricingScenario(1L, new BigDecimal("400000.00"), new BigDecimal("80000.00"), "89101",
                "CONVENTIONAL", "PRIMARY_RESIDENCE", 30);
    }

    private static QuoteRefinementRequestDto profile(int creditScore, String annualIncome, String monthlyDebts) {
        return new QuoteRefinementRequestDto("Test", "Borrower", "test@example.com", "555-0100",
                new BigDecimal(annualIncome), new BigDecimal(monthlyDebts), creditScore,
                new BigDecimal("40000"), false, false);
    }

    private PricingProduct product(String investor, String program, int term) {
        return products.findByInvestorCodeAndProgramCodeAndTermYears(investor, program, term).orElseThrow();
    }

    private static Map<String, QuoteOption> byInvestor(QuoteDecision decision) {
        return decision.options().stream().collect(Collectors.toMap(QuoteOption::investorCode, Function.identity()));
    }

    private static Map<String, BigDecimal> rates(QuoteDecision decision) {
        return decision.options().stream().collect(Collectors.toMap(QuoteOption::investorCode, QuoteOption::rate));
    }
}
