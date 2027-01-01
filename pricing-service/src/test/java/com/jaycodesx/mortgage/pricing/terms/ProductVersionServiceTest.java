package com.jaycodesx.mortgage.pricing.terms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductMarkupVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductTermsVersionRepository;
import com.jaycodesx.mortgage.pricing.service.PricingCacheService;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService.MarkupInput;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService.TermsInput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductVersionServiceTest {

    private static final long PRODUCT = 9L;
    private static final LocalDateTime NOW = PricingFixtures.NOW;
    private static final LocalDateTime JAN = LocalDateTime.of(2026, 1, 1, 0, 0);

    @Mock
    private ProductTermsVersionRepository termsRepository;
    @Mock
    private ProductMarkupVersionRepository markupRepository;
    @Mock
    private PricingProductRepository productRepository;
    @Mock
    private PricingCacheService pricingCacheService;

    private ProductVersionService service;

    @BeforeEach
    void setUp() {
        service = new ProductVersionService(termsRepository, markupRepository, productRepository,
                pricingCacheService, new ObjectMapper(), PricingFixtures.clockAt(NOW));
        lenient().when(productRepository.existsById(PRODUCT)).thenReturn(true);
        lenient().when(termsRepository.save(any(ProductTermsVersion.class))).then(returnsFirstArg());
        lenient().when(markupRepository.save(any(ProductMarkupVersion.class))).then(returnsFirstArg());
    }

    @Test
    void theFirstTermsVersionIsNumberOneAndStartsNowWhenNoTimeIsGiven() {
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(List.of());

        ProductTermsVersion saved = service.createTermsVersion(PRODUCT, terms(null, Map.of()));

        assertThat(saved.getVersionNumber()).isEqualTo(1);
        assertThat(saved.getEffectiveFrom()).isEqualTo(NOW);
        assertThat(saved.getEffectiveTo()).isNull();
        assertThat(saved.getSchemaVersion()).isEqualTo(TermsAttribute.CURRENT_SCHEMA_VERSION);
        assertThat(saved.getOccupancies()).isEqualTo("PRIMARY_RESIDENCE,SECOND_HOME");
        assertThat(saved.getAttributesJson()).isNull();
    }

    @Test
    void aNewVersionClosesThePreviousOneAtItsOwnStartAndChangesNothingElseOnIt() {
        ProductTermsVersion first = PricingFixtures.terms(1L, PRODUCT, 1, JAN, null, 620, "97.00");
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(new java.util.ArrayList<>(List.of(first)));

        ProductTermsVersion second = service.createTermsVersion(PRODUCT, terms(null, Map.of("maxDebtToIncome", 45)));

        assertThat(second.getVersionNumber()).isEqualTo(2);
        assertThat(second.getEffectiveFrom()).isEqualTo(NOW);
        assertThat(second.getAttributesJson()).isEqualTo("{\"maxDebtToIncome\":45}");
        assertThat(first.getEffectiveTo()).isEqualTo(NOW);
        assertThat(first.getMinCreditScore()).isEqualTo(620);
        assertThat(first.getMaxLtv()).isEqualByComparingTo("97.00");
        assertThat(first.getEffectiveFrom()).isEqualTo(JAN);
    }

    @Test
    void aVersionCanBeDatedInTheFutureAndThePreviousOneStaysInEffectUntilThen() {
        ProductTermsVersion first = PricingFixtures.terms(1L, PRODUCT, 1, JAN, null, 620, "97.00");
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(new java.util.ArrayList<>(List.of(first)));
        LocalDateTime nextMonth = NOW.plusDays(30);

        ProductTermsVersion scheduled = service.createTermsVersion(PRODUCT, terms(nextMonth, Map.of()));

        assertThat(scheduled.getEffectiveFrom()).isEqualTo(nextMonth);
        assertThat(first.getEffectiveTo()).isEqualTo(nextMonth);
        assertThat(first.isInEffectAt(NOW)).isTrue();
        assertThat(scheduled.isInEffectAt(NOW)).isFalse();
        assertThat(scheduled.isInEffectAt(nextMonth)).isTrue();
        assertThat(first.isInEffectAt(nextMonth)).isFalse();
    }

    @Test
    void aVersionCannotStartInThePast() {
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(List.of());

        assertThatThrownBy(() -> service.createTermsVersion(PRODUCT, terms(NOW.minusMinutes(1), Map.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("effectiveFrom cannot be in the past");
        verify(termsRepository, never()).save(any(ProductTermsVersion.class));
        verifyNoInteractions(pricingCacheService);
    }

    @Test
    void aVersionCannotStartAtOrBeforeAVersionThatAlreadyExistsSoWindowsNeverOverlap() {
        ProductTermsVersion current = PricingFixtures.terms(1L, PRODUCT, 1, JAN, NOW.plusDays(30), 620, "97.00");
        ProductTermsVersion scheduled = PricingFixtures.terms(2L, PRODUCT, 2, NOW.plusDays(30), null, 640, "95.00");
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(List.of(current, scheduled));

        assertThatThrownBy(() -> service.createTermsVersion(PRODUCT, terms(NOW.plusDays(10), Map.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("effectiveFrom must be after the latest version");
        assertThatThrownBy(() -> service.createTermsVersion(PRODUCT, terms(NOW.plusDays(30), Map.of())))
                .hasMessageContaining("effectiveFrom must be after the latest version");
        assertThat(current.getEffectiveTo()).isEqualTo(NOW.plusDays(30));
        verify(termsRepository, never()).save(any(ProductTermsVersion.class));
    }

    @Test
    void invalidTermsAreRejectedWithEveryProblemListed() {
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(List.of());
        TermsInput bad = new TermsInput(null, null, 900, new BigDecimal("150"), new BigDecimal("500000"),
                new BigDecimal("100000"), List.of("HOUSEBOAT"), Map.of("maxDebtToIncome", "high", "petsAllowed", true));

        assertThatThrownBy(() -> service.createTermsVersion(PRODUCT, bad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minCreditScore must be between 300 and 850")
                .hasMessageContaining("maxLtv must be a percent")
                .hasMessageContaining("maxLoanAmount must not be below minLoanAmount")
                .hasMessageContaining("occupancy 'HOUSEBOAT' is not one of")
                .hasMessageContaining("maxDebtToIncome must be a decimal value")
                .hasMessageContaining("'petsAllowed' is not a known terms field");
    }

    @Test
    void anUnknownProductIsRejected() {
        when(productRepository.existsById(77L)).thenReturn(false);

        assertThatThrownBy(() -> service.createTermsVersion(77L, terms(null, Map.of())))
                .hasMessage("Pricing product not found");
        assertThatThrownBy(() -> service.createMarkupVersion(77L, new MarkupInput(null, null, new BigDecimal("0.25"))))
                .hasMessage("Pricing product not found");
    }

    @Test
    void writingATermsVersionEvictsThePricingCache() {
        when(termsRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(List.of());

        service.createTermsVersion(PRODUCT, terms(null, Map.of()));

        verify(pricingCacheService).evictAll();
    }

    @Test
    void markupHasItsOwnHistoryAndDoesNotTouchTheTermsHistory() {
        ProductMarkupVersion first = PricingFixtures.markup(1L, PRODUCT, 1, JAN, null, "0.2500");
        when(markupRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(new java.util.ArrayList<>(List.of(first)));

        ProductMarkupVersion second = service.createMarkupVersion(PRODUCT,
                new MarkupInput(null, "Spring repricing", new BigDecimal("0.3750")));

        assertThat(second.getVersionNumber()).isEqualTo(2);
        assertThat(second.getMarkupPoints()).isEqualByComparingTo("0.3750");
        assertThat(second.getReleaseLabel()).isEqualTo("Spring repricing");
        assertThat(first.getEffectiveTo()).isEqualTo(NOW);
        assertThat(first.getMarkupPoints()).isEqualByComparingTo("0.2500");
        verifyNoInteractions(termsRepository);
        verify(pricingCacheService).evictAll();
    }

    @Test
    void markupMustBeBetweenZeroAndFivePointsAndCannotBeBackdated() {
        when(markupRepository.findByProductIdOrderByEffectiveFromAsc(PRODUCT)).thenReturn(List.of());

        assertThatThrownBy(() -> service.createMarkupVersion(PRODUCT, new MarkupInput(null, null, new BigDecimal("-0.125"))))
                .hasMessageContaining("markupPoints must be between 0 and 5");
        assertThatThrownBy(() -> service.createMarkupVersion(PRODUCT, new MarkupInput(null, null, null)))
                .hasMessageContaining("markupPoints is required");
        assertThatThrownBy(() -> service.createMarkupVersion(PRODUCT, new MarkupInput(NOW.minusDays(1), null, new BigDecimal("0.25"))))
                .hasMessageContaining("effectiveFrom cannot be in the past");
    }

    private static TermsInput terms(LocalDateTime effectiveFrom, Map<String, Object> attributes) {
        return new TermsInput(effectiveFrom, "test release", 640, new BigDecimal("95.00"), new BigDecimal("50000"),
                new BigDecimal("800000"), List.of("primary_residence", " SECOND_HOME "), attributes);
    }
}
