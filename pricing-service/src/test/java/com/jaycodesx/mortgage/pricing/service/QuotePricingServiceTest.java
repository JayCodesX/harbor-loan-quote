package com.jaycodesx.mortgage.pricing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.model.PricingAdjustmentRule;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingAdjustmentRuleRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductMarkupVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductTermsVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetRepository;
import com.jaycodesx.mortgage.pricing.service.ParRateResolver.ParRate;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService.QuoteDecision;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.service.PricingScenario;
import com.jaycodesx.mortgage.shared.service.MortgageMathService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * The pricing engine with its lookups mocked: which products are offered, how each is priced,
 * and what is recorded on each option. $400,000 home, $80,000 down: a $320,000 loan at 80%.
 */
@ExtendWith(MockitoExtension.class)
class QuotePricingServiceTest {

    private static final LocalDateTime NOW = PricingFixtures.NOW;
    private static final LocalDateTime JAN = LocalDateTime.of(2026, 1, 1, 0, 0);

    @Mock
    private PricingCacheService pricingCacheService;
    @Mock
    private PricingProductRepository pricingProductRepository;
    @Mock
    private InvestorRepository investorRepository;
    @Mock
    private ProductTermsVersionRepository termsVersionRepository;
    @Mock
    private ProductMarkupVersionRepository markupVersionRepository;
    @Mock
    private RateSheetRepository rateSheetRepository;
    @Mock
    private PricingAdjustmentRuleRepository pricingAdjustmentRuleRepository;
    @Mock
    private ParRateResolver parRateResolver;
    @Mock
    private LlpaEvaluatorService llpaEvaluatorService;

    private final Investor fannie = PricingFixtures.investor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY);
    private final Investor wells = PricingFixtures.investor("WELLS_FARGO", "Wells Fargo", InvestorType.AGGREGATOR);
    private final PricingProduct fannie30 = PricingFixtures.product(1L, "FANNIE_MAE", "CONVENTIONAL", 30, "6.7500");
    private final PricingProduct wells30 = PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250");

    @BeforeEach
    void setUp() {
        lenient().when(pricingCacheService.getPublicDecision(any())).thenReturn(Optional.empty());
        lenient().when(pricingCacheService.getRefinedDecision(any(), any())).thenReturn(Optional.empty());
        lenient().when(investorRepository.findAll()).thenReturn(List.of(fannie, wells));
        lenient().when(pricingAdjustmentRuleRepository.findByRuleTypeAndActiveTrue(any())).thenReturn(List.of());
        lenient().when(rateSheetRepository.findByProgramCodeAndPropertyUseAndActiveTrue(any(), any())).thenReturn(List.of());
        lenient().when(markupVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of());
        lenient().when(parRateResolver.resolve(fannie, fannie30, NOW))
                .thenReturn(new ParRate(new BigDecimal("6.5000"), ParRateResolver.RATE_SHEET, null, 11L, NOW.plusHours(8)));
        lenient().when(parRateResolver.resolve(wells, wells30, NOW))
                .thenReturn(new ParRate(new BigDecimal("6.3750"), ParRateResolver.RATE_SHEET, null, 12L, NOW.plusHours(6)));
    }

    @Test
    void returnsCachedPublicDecisionWhenAvailable() {
        PricingScenario quote = scenario("CONVENTIONAL", 30);
        QuoteDecision cached = PricingFixtures.decision("6.0100", "6.1900", "320000.00", "2520.00", "88400.00", "Market Estimate");
        when(pricingCacheService.getPublicDecision(quote)).thenReturn(Optional.of(cached));

        assertThat(service().pricePublicQuote(quote)).isEqualTo(cached);
        verify(pricingCacheService).getPublicDecision(quote);
        verifyNoMoreInteractions(pricingCacheService);
        verifyNoInteractions(pricingProductRepository, parRateResolver);
    }

    @Test
    void pricesEveryQualifyingProductFromItsOwnInvestorsSheet() {
        offer(fannie30, wells30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00"),
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 660, "90.00")));
        when(markupVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.markup(32L, 2L, 1, JAN, null, "0.3750")));

        QuoteDecision decision = service().pricePublicQuote(scenario("CONVENTIONAL", 30));

        assertThat(decision.options()).extracting(QuoteOption::investorCode)
                .as("best first").containsExactly("WELLS_FARGO", "FANNIE_MAE");
        QuoteOption fannieOption = option(decision, "FANNIE_MAE");
        QuoteOption wellsOption = option(decision, "WELLS_FARGO");

        assertThat(fannieOption.rate()).isEqualByComparingTo("6.5000");
        assertThat(fannieOption.rateSource()).isEqualTo(ParRateResolver.RATE_SHEET);
        assertThat(fannieOption.rateSheetId()).isEqualTo(11L);
        assertThat(fannieOption.termsVersionId()).isEqualTo(21L);
        assertThat(fannieOption.markupVersionId()).isNull();
        assertThat(fannieOption.markupPoints()).isEqualByComparingTo("0");
        assertThat(fannieOption.cashToClose()).isEqualByComparingTo("88400.00");
        assertThat(fannieOption.monthlyPayment()).isEqualByComparingTo("2022.62");

        assertThat(wellsOption.rate()).isEqualByComparingTo("6.3750");
        assertThat(wellsOption.rateSheetId()).isEqualTo(12L);
        assertThat(wellsOption.termsVersionId()).isEqualTo(22L);
        assertThat(wellsOption.markupVersionId()).isEqualTo(32L);
        assertThat(wellsOption.markupPoints()).isEqualByComparingTo("0.3750");
        assertThat(wellsOption.markupCost()).isEqualByComparingTo("1200.00");
        assertThat(wellsOption.cashToClose()).isEqualByComparingTo("89600.00");
        assertThat(wellsOption.investorName()).isEqualTo("Wells Fargo");
        assertThat(wellsOption.investorType()).isEqualTo("AGGREGATOR");
    }

    @Test
    void theSuggestedOptionFillsTheTopLevelFields() {
        offer(fannie30, wells30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00"),
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 660, "90.00")));

        QuoteDecision decision = service().pricePublicQuote(scenario("CONVENTIONAL", 30));

        assertThat(decision.suggestedProductId()).isEqualTo(2L);
        assertThat(decision.suggestionReason()).isEqualTo("Lowest monthly payment of the 2 options.");
        QuoteOption suggested = decision.options().stream().filter(QuoteOption::suggested).findFirst().orElseThrow();
        assertThat(suggested.investorCode()).isEqualTo("WELLS_FARGO");
        assertThat(decision.estimatedRate()).isEqualByComparingTo(suggested.rate());
        assertThat(decision.estimatedApr()).isEqualByComparingTo(suggested.apr());
        assertThat(decision.estimatedMonthlyPayment()).isEqualByComparingTo(suggested.monthlyPayment());
        assertThat(decision.estimatedCashToClose()).isEqualByComparingTo(suggested.cashToClose());
        assertThat(decision.financedAmount()).isEqualByComparingTo("320000.00");
        assertThat(decision.qualificationTier()).isEqualTo("Market Estimate");
        assertThat(decision.pricedAt()).isEqualTo(NOW);
    }

    @Test
    void aProductTheBorrowerDoesNotQualifyForIsReportedWithReasonsAndNeverPriced() {
        offer(fannie30, wells30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00"),
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 660, "75.00")));

        QuoteDecision decision = service().pricePublicQuote(scenario("CONVENTIONAL", 30));

        assertThat(decision.options()).extracting(QuoteOption::investorCode).containsExactly("FANNIE_MAE");
        assertThat(decision.ineligibleProducts()).hasSize(1);
        IneligibleProduct notOffered = decision.ineligibleProducts().get(0);
        assertThat(notOffered.investorCode()).isEqualTo("WELLS_FARGO");
        assertThat(notOffered.termsVersionId()).isEqualTo(22L);
        assertThat(notOffered.reasons()).containsExactly("Loan-to-value 80% is above this product's maximum of 75%.");
        verify(parRateResolver, never()).resolve(eq(wells), any(), any());
    }

    @Test
    void onlyProductsForTheRequestedProgramAndTermAreConsidered() {
        offer(fannie30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00")));

        service().pricePublicQuote(scenario(" conventional ", 30));

        verify(pricingProductRepository).findByProgramCodeAndTermYearsAndActiveTrueOrderByInvestorCode("CONVENTIONAL", 30);
        verifyNoMoreInteractions(pricingProductRepository);
    }

    @Test
    void whenNoProductFitsThereAreNoOptionsAndNoRate() {
        when(pricingProductRepository.findByProgramCodeAndTermYearsAndActiveTrueOrderByInvestorCode("CONVENTIONAL", 20))
                .thenReturn(List.of());

        QuoteDecision decision = service().pricePublicQuote(scenario("CONVENTIONAL", 20));

        assertThat(decision.hasOptions()).isFalse();
        assertThat(decision.options()).isEmpty();
        assertThat(decision.suggestedProductId()).isNull();
        assertThat(decision.estimatedRate()).isNull();
        assertThat(decision.estimatedMonthlyPayment()).isNull();
        assertThat(decision.financedAmount()).isEqualByComparingTo("320000.00");
    }

    @Test
    void aProductOfAnInactiveInvestorOrWithNoTermsInEffectIsNotOffered() {
        offer(fannie30, wells30);
        wells.setActive(false);
        // Fannie's only terms version starts tomorrow.
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, NOW.plusDays(1), null, 620, "97.00"),
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 660, "90.00")));

        QuoteDecision decision = service().pricePublicQuote(scenario("CONVENTIONAL", 30));

        assertThat(decision.options()).isEmpty();
        assertThat(decision.ineligibleProducts()).isEmpty();
        assertThat(decision.validUntil()).as("re-price when the scheduled terms start").isEqualTo(NOW.plusDays(1));
        verifyNoInteractions(parRateResolver);
    }

    @Test
    void anOptionWithNoUsableSheetIsPricedFromTheBaseRateAndSaysSo() {
        offer(fannie30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "83.00")));
        String why = "Fannie Mae has no active rate sheet. Priced from the product's base rate.";
        when(parRateResolver.resolve(fannie, fannie30, NOW))
                .thenReturn(new ParRate(new BigDecimal("6.7500"), ParRateResolver.BASE_RATE, why, null, null));

        QuoteOption option = service().pricePublicQuote(scenario("CONVENTIONAL", 30)).options().get(0);

        assertThat(option.rate()).isEqualByComparingTo("6.7500");
        assertThat(option.rateSource()).isEqualTo(ParRateResolver.BASE_RATE);
        assertThat(option.rateSheetId()).isNull();
        assertThat(option.rateSourceNote()).isEqualTo(why);
        assertThat(option.cons()).contains(why);
    }

    @Test
    void theEnginesAdjustmentRulesStayOnTopOfTheSheetRate() {
        offer(fannie30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00")));
        when(pricingAdjustmentRuleRepository.findByRuleTypeAndActiveTrue("DOWN_PAYMENT"))
                .thenReturn(List.of(rule("GE_20", "-0.2000"), rule("GE_10", "0.0000")));

        QuoteOption option = service().pricePublicQuote(scenario("CONVENTIONAL", 30)).options().get(0);

        assertThat(option.parRate()).isEqualByComparingTo("6.5000");
        assertThat(option.rate()).isEqualByComparingTo("6.3000");
        assertThat(option.apr()).isEqualByComparingTo("6.4800");
        verify(pricingAdjustmentRuleRepository, never()).findByRuleTypeAndActiveTrue("TERM");
    }

    @Test
    void aPublicQuoteDoesNotEvaluateLoanLevelPriceAdjustments() {
        offer(fannie30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00")));

        QuoteOption option = service().pricePublicQuote(scenario("CONVENTIONAL", 30)).options().get(0);

        assertThat(option.llpaPoints()).isNull();
        assertThat(option.llpaCost()).isNull();
        verifyNoInteractions(llpaEvaluatorService);
    }

    @Test
    void aRefinedQuoteAddsEachInvestorsOwnLoanLevelPriceAdjustments() {
        offer(fannie30, wells30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00"),
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 660, "90.00")));
        when(llpaEvaluatorService.evaluate(any())).thenAnswer(call -> {
            LlpaScenario asked = call.getArgument(0);
            return "FANNIE_MAE".equals(asked.investorId()) ? new BigDecimal("0.7500") : new BigDecimal("0.2500");
        });

        QuoteDecision decision = service().priceRefinedQuote(scenario("CONVENTIONAL", 30), profile(700));

        QuoteOption fannieOption = option(decision, "FANNIE_MAE");
        QuoteOption wellsOption = option(decision, "WELLS_FARGO");
        assertThat(fannieOption.llpaPoints()).isEqualByComparingTo("0.7500");
        assertThat(fannieOption.llpaCost()).isEqualByComparingTo("2400.00");
        assertThat(fannieOption.cashToClose()).isEqualByComparingTo("90800.00");
        assertThat(wellsOption.llpaPoints()).isEqualByComparingTo("0.2500");
        assertThat(wellsOption.llpaCost()).isEqualByComparingTo("800.00");

        ArgumentCaptor<LlpaScenario> asked = ArgumentCaptor.forClass(LlpaScenario.class);
        verify(llpaEvaluatorService, org.mockito.Mockito.times(2)).evaluate(asked.capture());
        assertThat(asked.getAllValues()).extracting(LlpaScenario::investorId).containsExactly("FANNIE_MAE", "WELLS_FARGO");
        assertThat(asked.getAllValues()).allSatisfy(scenario -> {
            assertThat(scenario.creditScore()).isEqualTo(700);
            assertThat(scenario.ltv()).isEqualByComparingTo("80.00");
            assertThat(scenario.productType()).isEqualTo("CONVENTIONAL");
            assertThat(scenario.occupancy()).isEqualTo("PRIMARY_RESIDENCE");
        });
        assertThat(decision.qualificationTier()).isEqualTo("Prime");
    }

    @Test
    void aRefinedQuoteChecksCreditScoreAndDebtToIncomeAgainstTheTerms() {
        offer(fannie30, wells30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 2, 2, JAN, null, 620, "97.00", "50000.00", "800000.00",
                        PricingFixtures.ALL_OCCUPANCIES, "{\"maxDebtToIncome\":5.00}"),
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 720, "90.00")));
        lenient().when(llpaEvaluatorService.evaluate(any())).thenReturn(BigDecimal.ZERO);

        // Income 145,000 a year and 1,100 a month of debts is a 9.10% ratio.
        QuoteDecision decision = service().priceRefinedQuote(scenario("CONVENTIONAL", 30), profile(700));

        assertThat(decision.options()).isEmpty();
        assertThat(decision.ineligibleProducts()).extracting(product -> product.reasons().get(0)).containsExactly(
                "Debt-to-income 9.1% is above this product's maximum of 5%.",
                "Credit score 700 is below this product's minimum of 720.");
    }

    @Test
    void theTermsVersionInEffectAtPricingTimeIsTheOneUsedAndRecorded() {
        offer(fannie30);
        LocalDateTime switchover = NOW.plusDays(15);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, switchover, 620, "97.00"),
                PricingFixtures.terms(23L, 1L, 2, switchover, null, 620, "75.00")));

        QuoteDecision before = service().pricePublicQuote(scenario("CONVENTIONAL", 30));

        assertThat(before.options()).hasSize(1);
        assertThat(before.options().get(0).termsVersionId()).isEqualTo(21L);
        assertThat(before.options().get(0).termsVersionNumber()).isEqualTo(1);
        assertThat(before.validUntil()).as("sheet expiry comes first").isEqualTo(NOW.plusHours(8));

        LocalDateTime later = switchover.plusMinutes(1);
        QuotePricingService afterSwitchover = service(later);
        QuoteDecision after = afterSwitchover.pricePublicQuote(scenario("CONVENTIONAL", 30));

        assertThat(after.options()).as("80% loan-to-value no longer fits the 75% limit").isEmpty();
        assertThat(after.ineligibleProducts().get(0).termsVersionId()).isEqualTo(23L);
    }

    @Test
    void theMarkupVersionInEffectAtPricingTimeIsTheOneUsedAndRecorded() {
        offer(wells30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(22L, 2L, 1, JAN, null, 660, "90.00")));
        LocalDateTime repricing = NOW.plusHours(2);
        when(markupVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.markup(32L, 2L, 1, JAN, repricing, "0.3750"),
                PricingFixtures.markup(33L, 2L, 2, repricing, null, "0.5000")));

        QuoteDecision decision = service().pricePublicQuote(scenario("CONVENTIONAL", 30));

        QuoteOption option = decision.options().get(0);
        assertThat(option.markupVersionId()).isEqualTo(32L);
        assertThat(option.markupCost()).isEqualByComparingTo("1200.00");
        assertThat(option.termsVersionId()).as("a markup change is not a terms change").isEqualTo(22L);
        assertThat(decision.validUntil()).as("the scheduled markup comes before the sheet's expiry").isEqualTo(repricing);
    }

    @Test
    void aComputedDecisionIsCached() {
        offer(fannie30);
        when(termsVersionRepository.findByProductIdInOrderByEffectiveFromAsc(anyCollection())).thenReturn(List.of(
                PricingFixtures.terms(21L, 1L, 1, JAN, null, 620, "97.00")));
        lenient().when(llpaEvaluatorService.evaluate(any())).thenReturn(BigDecimal.ZERO);
        PricingScenario quote = scenario("CONVENTIONAL", 30);
        QuoteRefinementRequestDto profile = profile(760);

        QuoteDecision publicDecision = service().pricePublicQuote(quote);
        QuoteDecision refinedDecision = service().priceRefinedQuote(quote, profile);

        verify(pricingCacheService).cachePublicDecision(quote, publicDecision);
        verify(pricingCacheService).cacheRefinedDecision(quote, profile, refinedDecision);
        assertThat(refinedDecision.qualificationTier()).isEqualTo("Prime+");
    }

    private static QuoteOption option(QuoteDecision decision, String investorCode) {
        return decision.options().stream().filter(option -> option.investorCode().equals(investorCode))
                .findFirst().orElseThrow();
    }

    private QuotePricingService service() {
        return service(NOW);
    }

    private QuotePricingService service(LocalDateTime at) {
        if (!at.equals(NOW)) {
            lenient().when(parRateResolver.resolve(any(), any(), eq(at)))
                    .thenReturn(new ParRate(new BigDecimal("6.5000"), ParRateResolver.RATE_SHEET, null, 11L, null));
        }
        return new QuotePricingService(new MortgageMathService(), pricingCacheService, pricingProductRepository,
                investorRepository, termsVersionRepository, markupVersionRepository, rateSheetRepository,
                pricingAdjustmentRuleRepository, parRateResolver, llpaEvaluatorService, new ObjectMapper(),
                PricingFixtures.clockAt(at));
    }

    private void offer(PricingProduct... products) {
        when(pricingProductRepository.findByProgramCodeAndTermYearsAndActiveTrueOrderByInvestorCode("CONVENTIONAL", 30))
                .thenReturn(List.of(products));
    }

    private static PricingScenario scenario(String program, int termYears) {
        return new PricingScenario(5L, new BigDecimal("400000.00"), new BigDecimal("80000.00"), "89101",
                program, "PRIMARY_RESIDENCE", termYears);
    }

    private static QuoteRefinementRequestDto profile(int creditScore) {
        return new QuoteRefinementRequestDto("Jay", "Banks", "jay@jaycodesx.dev", "555-111-0101",
                new BigDecimal("145000.00"), new BigDecimal("1100.00"), creditScore,
                new BigDecimal("50000.00"), false, false);
    }

    private static PricingAdjustmentRule rule(String key, String adjustment) {
        PricingAdjustmentRule rule = new PricingAdjustmentRule();
        rule.setRuleType("DOWN_PAYMENT");
        rule.setRuleKey(key);
        rule.setAdjustment(new BigDecimal(adjustment));
        rule.setActive(true);
        return rule;
    }
}
