package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.RateSheetEntry;
import com.jaycodesx.mortgage.pricing.model.RateSheetPublication;
import com.jaycodesx.mortgage.pricing.repository.RateSheetEntryRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetPublicationRepository;
import com.jaycodesx.mortgage.pricing.service.ParRateResolver.ParRate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParRateResolverTest {

    private static final LocalDateTime NOW = PricingFixtures.NOW;
    private static final long SHEET_ID = 41L;

    @Mock
    private RateSheetPublicationRepository publicationRepository;
    @Mock
    private RateSheetEntryRepository entryRepository;

    private final Investor fannie = PricingFixtures.investor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY);
    private final PricingProduct product = PricingFixtures.product(1L, "FANNIE_MAE", "CONVENTIONAL", 30, "6.7500");

    @Test
    void usesTheRowPricedAtZeroPoints() {
        activeSheet(NOW.minusHours(1), NOW.plusHours(8));
        ladder(row("6.2500", "1.0000"), row("6.3750", "0.5000"), row("6.5000", "0.0000"), row("6.6250", "-0.5000"));

        ParRate par = resolver().resolve(fannie, product, NOW);

        assertThat(par.rate()).isEqualByComparingTo("6.5000");
        assertThat(par.source()).isEqualTo(ParRateResolver.RATE_SHEET);
        assertThat(par.rateSheetId()).isEqualTo(SHEET_ID);
        assertThat(par.note()).isNull();
        assertThat(par.changesAt()).isEqualTo(NOW.plusHours(8));
    }

    @Test
    void withNoExactZeroRowItUsesTheRowClosestToPar() {
        activeSheet(NOW.minusHours(1), NOW.plusHours(8));
        ladder(row("6.3750", "0.6250"), row("6.5000", "0.1250"), row("6.6250", "-0.3750"));

        assertThat(resolver().resolve(fannie, product, NOW).rate()).isEqualByComparingTo("6.5000");
    }

    @Test
    void whenTwoRowsAreEquallyCloseToParTheLowerRateWins() {
        activeSheet(NOW.minusHours(1), NOW.plusHours(8));
        ladder(row("6.5000", "0.2500"), row("6.6250", "-0.2500"));

        assertThat(resolver().resolve(fannie, product, NOW).rate()).isEqualByComparingTo("6.5000");
    }

    @Test
    void anotherInvestorsSheetIsNeverConsulted() {
        // Freddie Mac could have an active sheet with a better rate. It is not looked at:
        // the only sheet asked for is the one belonging to the product's own investor.
        when(publicationRepository.findTopByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(Optional.empty());

        ParRate par = resolver().resolve(fannie, product, NOW);

        assertThat(par.source()).isEqualTo(ParRateResolver.BASE_RATE);
        verify(publicationRepository).findTopByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE");
        verifyNoMoreInteractions(publicationRepository);
    }

    @Test
    void fallsBackToTheBaseRateWhenTheInvestorHasNoActiveSheet() {
        when(publicationRepository.findTopByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(Optional.empty());

        ParRate par = resolver().resolve(fannie, product, NOW);

        assertThat(par.rate()).isEqualByComparingTo("6.7500");
        assertThat(par.source()).isEqualTo(ParRateResolver.BASE_RATE);
        assertThat(par.rateSheetId()).isNull();
        assertThat(par.note()).isEqualTo("Fannie Mae has no active rate sheet. Priced from the product's base rate.");
        verifyNoInteractions(entryRepository);
    }

    @Test
    void fallsBackWhenTheSheetHasExpired() {
        activeSheet(NOW.minusDays(2), NOW.minusSeconds(1));

        ParRate par = resolver().resolve(fannie, product, NOW);

        assertThat(par.source()).isEqualTo(ParRateResolver.BASE_RATE);
        assertThat(par.note()).contains("latest rate sheet expired");
        verifyNoInteractions(entryRepository);
    }

    @Test
    void aSheetIsExpiredAtTheExactInstantItExpires() {
        activeSheet(NOW.minusDays(1), NOW);

        assertThat(resolver().resolve(fannie, product, NOW).source()).isEqualTo(ParRateResolver.BASE_RATE);
    }

    @Test
    void fallsBackUntilAFutureSheetTakesEffectAndSaysWhenThatIs() {
        activeSheet(NOW.plusHours(2), NOW.plusHours(10));

        ParRate par = resolver().resolve(fannie, product, NOW);

        assertThat(par.source()).isEqualTo(ParRateResolver.BASE_RATE);
        assertThat(par.note()).contains("does not take effect until");
        assertThat(par.changesAt()).isEqualTo(NOW.plusHours(2));
    }

    @Test
    void fallsBackWhenTheSheetHasNoRowForTheProduct() {
        activeSheet(NOW.minusHours(1), NOW.plusHours(8));
        when(entryRepository.findByRateSheetIdAndProductTermIdOrderByRateAsc(SHEET_ID, "CONVENTIONAL_30"))
                .thenReturn(List.of());

        ParRate par = resolver().resolve(fannie, product, NOW);

        assertThat(par.source()).isEqualTo(ParRateResolver.BASE_RATE);
        assertThat(par.rate()).isEqualByComparingTo("6.7500");
        assertThat(par.note()).isEqualTo(
                "Fannie Mae's rate sheet has no row for CONVENTIONAL_30. Priced from the product's base rate.");
    }

    private ParRateResolver resolver() {
        return new ParRateResolver(publicationRepository, entryRepository);
    }

    private void activeSheet(LocalDateTime effectiveAt, LocalDateTime expiresAt) {
        RateSheetPublication sheet = new RateSheetPublication("FANNIE_MAE", effectiveAt, expiresAt, "test sheet");
        ReflectionTestUtils.setField(sheet, "id", SHEET_ID);
        when(publicationRepository.findTopByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(Optional.of(sheet));
    }

    private void ladder(RateSheetEntry... rows) {
        when(entryRepository.findByRateSheetIdAndProductTermIdOrderByRateAsc(SHEET_ID, "CONVENTIONAL_30"))
                .thenReturn(List.of(rows));
    }

    private static RateSheetEntry row(String rate, String price) {
        return new RateSheetEntry(SHEET_ID, "CONVENTIONAL_30", new BigDecimal(rate), new BigDecimal(price));
    }
}
