package com.jaycodesx.mortgage.pricing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.dto.PricingProductAdminRequestDto;
import com.jaycodesx.mortgage.pricing.dto.PricingProductAdminResponseDto;
import com.jaycodesx.mortgage.pricing.dto.ProductMarkupRequestDto;
import com.jaycodesx.mortgage.pricing.dto.ProductTermsRequestDto;
import com.jaycodesx.mortgage.pricing.dto.ProductTermsVersionDto;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingProductAdminServiceTest {

    private static final LocalDateTime NOW = PricingFixtures.NOW;
    private static final LocalDateTime JAN = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final LocalDateTime JUL = LocalDateTime.of(2026, 7, 1, 0, 0);

    @Mock
    private PricingProductRepository pricingProductRepository;
    @Mock
    private InvestorRepository investorRepository;
    @Mock
    private ProductVersionService productVersionService;
    @Mock
    private PricingCacheService pricingCacheService;

    private PricingProductAdminService service;

    @BeforeEach
    void setUp() {
        service = new PricingProductAdminService(pricingProductRepository, investorRepository, productVersionService,
                pricingCacheService, new ObjectMapper(), PricingFixtures.clockAt(NOW));
        lenient().when(investorRepository.findByCode("WELLS_FARGO"))
                .thenReturn(Optional.of(PricingFixtures.investor("WELLS_FARGO", "Wells Fargo", InvestorType.AGGREGATOR)));
        lenient().when(pricingProductRepository.save(any(PricingProduct.class))).thenAnswer(call -> {
            PricingProduct product = call.getArgument(0);
            if (product.getId() == null) {
                ReflectionTestUtils.setField(product, "id", 50L);
            }
            return product;
        });
    }

    @Test
    void creatingAProductFixesItsIdentityAndWritesItsFirstTermsAndMarkupVersions() {
        when(pricingProductRepository.findByInvestorCodeAndProgramCodeAndTermYears("WELLS_FARGO", "CONVENTIONAL", 20))
                .thenReturn(Optional.empty());

        PricingProductAdminResponseDto created = service.create(new PricingProductAdminRequestDto(
                " wells_fargo ", "conventional", 20, "Wells Fargo Conventional 20 Fixed", new BigDecimal("6.5000"),
                true, termsRequest(null), new BigDecimal("0.2500")));

        assertThat(created.id()).isEqualTo(50L);
        assertThat(created.investorCode()).isEqualTo("WELLS_FARGO");
        assertThat(created.investorName()).isEqualTo("Wells Fargo");
        assertThat(created.programCode()).isEqualTo("CONVENTIONAL");
        assertThat(created.termYears()).isEqualTo(20);
        assertThat(created.productTermId()).isEqualTo("CONVENTIONAL_20");

        ArgumentCaptor<ProductVersionService.TermsInput> terms = ArgumentCaptor.forClass(ProductVersionService.TermsInput.class);
        verify(productVersionService).createTermsVersion(eq(50L), terms.capture());
        assertThat(terms.getValue().minCreditScore()).isEqualTo(660);
        assertThat(terms.getValue().attributes()).containsEntry("maxDebtToIncome", 45);
        ArgumentCaptor<ProductVersionService.MarkupInput> markup = ArgumentCaptor.forClass(ProductVersionService.MarkupInput.class);
        verify(productVersionService).createMarkupVersion(eq(50L), markup.capture());
        assertThat(markup.getValue().markupPoints()).isEqualByComparingTo("0.2500");
        verify(pricingCacheService).evictAll();
    }

    @Test
    void aProductWithNoMarkupGetsNoMarkupVersion() {
        when(pricingProductRepository.findByInvestorCodeAndProgramCodeAndTermYears("WELLS_FARGO", "CONVENTIONAL", 20))
                .thenReturn(Optional.empty());

        service.create(new PricingProductAdminRequestDto("WELLS_FARGO", "CONVENTIONAL", 20, "Wells Fargo Conventional 20 Fixed",
                new BigDecimal("6.5000"), true, termsRequest(null), null));

        verify(productVersionService, never()).createMarkupVersion(any(), any());
    }

    @Test
    void createRejectsAnUnknownInvestorMissingTermsAndADuplicateIdentity() {
        when(investorRepository.findByCode("NOBODY")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new PricingProductAdminRequestDto("NOBODY", "x", 99, " ",
                new BigDecimal("0.0650"), true, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'NOBODY' is not a known investor")
                .hasMessageContaining("programCode must be 2 to 40")
                .hasMessageContaining("termYears must be between 1 and 40")
                .hasMessageContaining("productName is required")
                .hasMessageContaining("baseRate must be a percent from 1 to 25")
                .hasMessageContaining("terms are required");

        when(pricingProductRepository.findByInvestorCodeAndProgramCodeAndTermYears("WELLS_FARGO", "CONVENTIONAL", 30))
                .thenReturn(Optional.of(PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250")));
        assertThatThrownBy(() -> service.create(new PricingProductAdminRequestDto("WELLS_FARGO", "CONVENTIONAL", 30,
                "Another one", new BigDecimal("6.5000"), true, termsRequest(null), null)))
                .hasMessageContaining("WELLS_FARGO already has a CONVENTIONAL 30 year product");
        verify(pricingProductRepository, never()).save(any());
    }

    @Test
    void updateChangesNameBaseRateAndActiveAndEvictsTheCache() {
        PricingProduct product = PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250");
        when(pricingProductRepository.findById(2L)).thenReturn(Optional.of(product));

        PricingProductAdminResponseDto updated = service.update(2L, new PricingProductAdminRequestDto(
                null, null, null, "Wells Fargo Conventional 30 Fixed", new BigDecimal("6.5000"), false, null, null));

        assertThat(updated.productName()).isEqualTo("Wells Fargo Conventional 30 Fixed");
        assertThat(updated.baseRate()).isEqualByComparingTo("6.5000");
        assertThat(updated.active()).isFalse();
        assertThat(product.getInvestorCode()).isEqualTo("WELLS_FARGO");
        verify(pricingCacheService).evictAll();
        verify(productVersionService, never()).createTermsVersion(any(), any());
    }

    @Test
    void updateCannotChangeAProductsIdentity() {
        PricingProduct product = PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250");
        when(pricingProductRepository.findById(2L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> service.update(2L, new PricingProductAdminRequestDto(
                "FANNIE_MAE", "CONVENTIONAL", 30, "Renamed", new BigDecimal("6.5000"), true, null, null)))
                .hasMessageContaining("investor, program and term cannot change");
        assertThatThrownBy(() -> service.update(2L, new PricingProductAdminRequestDto(
                "WELLS_FARGO", "CONVENTIONAL", 15, "Renamed", new BigDecimal("6.5000"), true, null, null)))
                .hasMessageContaining("investor, program and term cannot change");
        verify(pricingProductRepository, never()).save(any());
    }

    @Test
    void updateAndHistoryRejectAnUnknownProduct() {
        when(pricingProductRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(99L, new PricingProductAdminRequestDto(
                null, null, null, "Missing", new BigDecimal("6.1000"), true, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Pricing product not found");
        assertThatThrownBy(() -> service.termsHistory(99L)).hasMessage("Pricing product not found");
        assertThatThrownBy(() -> service.markupHistory(99L)).hasMessage("Pricing product not found");
    }

    @Test
    void theListShowsEachProductWithTheTermsAndMarkupInEffectNow() {
        PricingProduct product = PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250");
        when(pricingProductRepository.findAllByOrderByInvestorCodeAscProgramCodeAscTermYearsAsc()).thenReturn(List.of(product));
        when(investorRepository.findAll())
                .thenReturn(List.of(PricingFixtures.investor("WELLS_FARGO", "Wells Fargo", InvestorType.AGGREGATOR)));
        when(productVersionService.termsHistory(2L)).thenReturn(List.of(
                PricingFixtures.terms(21L, 2L, 1, JAN, JUL, 660, "90.00"),
                PricingFixtures.terms(22L, 2L, 2, JUL, NOW.plusDays(10), 680, "90.00"),
                PricingFixtures.terms(23L, 2L, 3, NOW.plusDays(10), null, 700, "85.00")));
        when(productVersionService.markupHistory(2L)).thenReturn(List.of(
                PricingFixtures.markup(31L, 2L, 1, JAN, null, "0.3750")));

        PricingProductAdminResponseDto row = service.findAll().get(0);

        assertThat(row.investorName()).isEqualTo("Wells Fargo");
        assertThat(row.currentTerms().id()).isEqualTo(22L);
        assertThat(row.currentTerms().status()).isEqualTo("IN_EFFECT");
        assertThat(row.currentTerms().minCreditScore()).isEqualTo(680);
        assertThat(row.currentMarkup().markupPoints()).isEqualByComparingTo("0.3750");
        assertThat(row.termsVersionCount()).isEqualTo(3);
        assertThat(row.markupVersionCount()).isEqualTo(1);
    }

    @Test
    void termsHistoryIsNewestFirstAndResolvesFieldsAnOlderVersionPredates() {
        when(pricingProductRepository.findById(2L))
                .thenReturn(Optional.of(PricingFixtures.product(2L, "WELLS_FARGO", "CONVENTIONAL", 30, "6.6250")));
        when(productVersionService.termsHistory(2L)).thenReturn(List.of(
                PricingFixtures.terms(21L, 2L, 1, JAN, JUL, 660, "90.00"),
                PricingFixtures.terms(22L, 2L, 2, 2, JUL, NOW.plusDays(10), 680, "90.00", "100000.00", "800000.00",
                        "PRIMARY_RESIDENCE", "{\"maxDebtToIncome\":45.00}"),
                PricingFixtures.terms(23L, 2L, 3, 2, NOW.plusDays(10), null, 700, "85.00", "100000.00", "800000.00",
                        "PRIMARY_RESIDENCE", null)));

        List<ProductTermsVersionDto> history = service.termsHistory(2L);

        assertThat(history).extracting(ProductTermsVersionDto::versionNumber).containsExactly(3, 2, 1);
        assertThat(history).extracting(ProductTermsVersionDto::status).containsExactly("SCHEDULED", "IN_EFFECT", "CLOSED");

        ProductTermsVersionDto oldest = history.get(2);
        assertThat(oldest.schemaVersion()).isEqualTo(1);
        assertThat(oldest.fieldsNotInThisVersion()).containsExactly("maxDebtToIncome");
        assertThat(oldest.attributes()).containsEntry("maxDebtToIncome", null);

        ProductTermsVersionDto current = history.get(1);
        assertThat(current.fieldsNotInThisVersion()).isEmpty();
        assertThat(current.attributes()).isEqualTo(Map.of("maxDebtToIncome", 45.00));
    }

    @Test
    void savingChangedTermsOrMarkupGoesThroughTheVersionServiceAsANewVersion() {
        LocalDateTime nextWeek = NOW.plusDays(7);
        when(productVersionService.createTermsVersion(eq(2L), any()))
                .thenReturn(PricingFixtures.terms(24L, 2L, 4, nextWeek, null, 660, "90.00"));
        when(productVersionService.createMarkupVersion(eq(2L), any()))
                .thenReturn(PricingFixtures.markup(32L, 2L, 2, nextWeek, null, "0.5000"));

        assertThat(service.createTermsVersion(2L, termsRequest(nextWeek)).status()).isEqualTo("SCHEDULED");
        assertThat(service.createMarkupVersion(2L, new ProductMarkupRequestDto(nextWeek, "Repricing", new BigDecimal("0.5000")))
                .markupPoints()).isEqualByComparingTo("0.5000");

        ArgumentCaptor<ProductVersionService.TermsInput> terms = ArgumentCaptor.forClass(ProductVersionService.TermsInput.class);
        verify(productVersionService).createTermsVersion(eq(2L), terms.capture());
        assertThat(terms.getValue().effectiveFrom()).isEqualTo(nextWeek);
        verify(pricingProductRepository, never()).save(any());
    }

    private static ProductTermsRequestDto termsRequest(LocalDateTime effectiveFrom) {
        return new ProductTermsRequestDto(effectiveFrom, "Initial terms", 660, new BigDecimal("90.00"),
                new BigDecimal("100000"), new BigDecimal("800000"), List.of("PRIMARY_RESIDENCE", "SECOND_HOME"),
                Map.of("maxDebtToIncome", 45));
    }
}
