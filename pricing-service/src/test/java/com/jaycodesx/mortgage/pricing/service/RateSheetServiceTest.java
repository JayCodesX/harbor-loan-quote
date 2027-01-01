package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.dto.RateSheetEntryRequest;
import com.jaycodesx.mortgage.pricing.messaging.RateChangeEventPublisher;
import com.jaycodesx.mortgage.pricing.messaging.RateSheetActivatedPublisher;
import com.jaycodesx.mortgage.pricing.model.RateSheetEntry;
import com.jaycodesx.mortgage.pricing.model.RateSheetPublication;
import com.jaycodesx.mortgage.pricing.repository.RateSheetEntryRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetPublicationRepository;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateSheetServiceTest {

    @Mock
    private RateSheetPublicationRepository publicationRepository;

    @Mock
    private RateSheetEntryRepository entryRepository;

    @Mock
    private PricingCacheService pricingCacheService;

    @Mock
    private RateSheetActivatedPublisher activatedPublisher;

    @Mock
    private RateChangeEventPublisher rateChangeEventPublisher;

    @Mock
    private InvestorRepository investorRepository;

    @Mock
    private PricingProductRepository productRepository;

    @InjectMocks
    private RateSheetService rateSheetService;

    private static final LocalDateTime EFFECTIVE_AT = LocalDateTime.of(2026, 4, 2, 9, 0);
    private static final LocalDateTime EXPIRES_AT = LocalDateTime.of(2026, 4, 2, 23, 59);

    private static final List<RateSheetEntryRequest> ONE_ROW = List.of(
            new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.5000"), new BigDecimal("0.0000")));

    @BeforeEach
    void fannieMaeBuysConventionalAndFha() {
        lenient().when(investorRepository.findByCode("FANNIE_MAE"))
                .thenReturn(Optional.of(PricingFixtures.investor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY)));
        lenient().when(productRepository.findByInvestorCodeAndActiveTrue("FANNIE_MAE")).thenReturn(List.of(
                PricingFixtures.product(1L, "FANNIE_MAE", "CONVENTIONAL", 30, "6.7500"),
                PricingFixtures.product(2L, "FANNIE_MAE", "FHA", 30, "6.5000")));
    }

    @Test
    void publishRejectsAnUnknownOrInactiveInvestor() {
        when(investorRepository.findByCode("ACME_BANK")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> rateSheetService.publish("acme_bank", EFFECTIVE_AT, EXPIRES_AT, "source", ONE_ROW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("investor 'ACME_BANK' is not a known investor");

        Investor retired = PricingFixtures.investor("OLD_BANK", "Old Bank", InvestorType.PORTFOLIO);
        retired.setActive(false);
        when(investorRepository.findByCode("OLD_BANK")).thenReturn(Optional.of(retired));
        assertThatThrownBy(() -> rateSheetService.publish("OLD_BANK", EFFECTIVE_AT, EXPIRES_AT, "source", ONE_ROW))
                .hasMessageContaining("investor 'OLD_BANK' is not active");

        verify(publicationRepository, never()).save(any());
        verify(pricingCacheService, never()).evictAll();
        verify(activatedPublisher, never()).publish(any());
    }

    @Test
    void publishRejectsRowsForProductsTheInvestorDoesNotBuy() {
        List<RateSheetEntryRequest> entries = List.of(
                new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.5000"), new BigDecimal("0.0000")),
                new RateSheetEntryRequest("JUMBO_30", new BigDecimal("6.7500"), new BigDecimal("0.0000")));

        assertThatThrownBy(() -> rateSheetService.publish("FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT, "source", entries))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("FANNIE_MAE does not buy [JUMBO_30]")
                .hasMessageContaining("its products are [CONVENTIONAL_30, FHA_30]");
        verify(publicationRepository, never()).save(any());
    }

    @Test
    void publishRejectsRatesThatAreNotPercentsAndABackwardsWindow() {
        List<RateSheetEntryRequest> fractions = List.of(
                new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("0.0650"), new BigDecimal("0.0000")));

        assertThatThrownBy(() -> rateSheetService.publish("FANNIE_MAE", EXPIRES_AT, EFFECTIVE_AT, " ", fractions))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rate 0.0650 for CONVENTIONAL_30 must be a percent from 1 up to 10")
                .hasMessageContaining("expiresAt must be after effectiveAt")
                .hasMessageContaining("source is required");
        List<RateSheetEntryRequest> noRows = List.of();
        assertThatThrownBy(() -> rateSheetService.publish("FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT, "source", noRows))
                .hasMessageContaining("at least one rate row is required");
    }

    @Test
    void publishNormalizesTheInvestorCode() {
        when(publicationRepository.findByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(List.of());
        when(publicationRepository.save(any(RateSheetPublication.class))).then(org.mockito.AdditionalAnswers.returnsFirstArg());

        RateSheetPublication saved = rateSheetService.publish(" fannie_mae ", EFFECTIVE_AT, EXPIRES_AT, "source", ONE_ROW);

        assertThat(saved.getInvestorId()).isEqualTo("FANNIE_MAE");
    }

    @Test
    void publishCreatesNewPublicationAndEntries() {
        when(publicationRepository.findByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(List.of());
        RateSheetPublication saved = new RateSheetPublication("FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT,
                "fannie-mae-morning-2026-04-02");
        when(publicationRepository.save(any(RateSheetPublication.class))).thenReturn(saved);

        List<RateSheetEntryRequest> entries = List.of(
                new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("6.7500"), new BigDecimal("-0.5000")),
                new RateSheetEntryRequest("CONVENTIONAL_30", new BigDecimal("7.0000"), new BigDecimal("0.0000")),
                new RateSheetEntryRequest("FHA_30", new BigDecimal("6.5000"), new BigDecimal("0.2500"))
        );

        RateSheetPublication result = rateSheetService.publish(
                "FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT, "fannie-mae-morning-2026-04-02", entries);

        assertThat(result).isEqualTo(saved);
        verify(publicationRepository).save(any(RateSheetPublication.class));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RateSheetEntry>> entryCaptor = ArgumentCaptor.forClass(List.class);
        verify(entryRepository).saveAll(entryCaptor.capture());
        List<RateSheetEntry> savedEntries = entryCaptor.getValue();
        assertThat(savedEntries).hasSize(3);
        assertThat(savedEntries.get(0).getProductTermId()).isEqualTo("CONVENTIONAL_30");
        assertThat(savedEntries.get(0).getRate()).isEqualByComparingTo("6.7500");
        assertThat(savedEntries.get(0).getPrice()).isEqualByComparingTo("-0.5000");
        assertThat(savedEntries.get(2).getProductTermId()).isEqualTo("FHA_30");

        verify(pricingCacheService).evictAll();
        verify(activatedPublisher).publish(saved);
        // Both fan-out paths fire: RabbitMQ (existing) and the Kafka event stream (ADR-0052).
        verify(rateChangeEventPublisher).publish(saved);
    }

    @Test
    void publishSupersedespreviouslyActiveSheet() {
        RateSheetPublication existing = new RateSheetPublication("FANNIE_MAE", EFFECTIVE_AT.minusHours(8),
                EXPIRES_AT.minusHours(8), "fannie-mae-prior-sheet");
        when(publicationRepository.findByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(List.of(existing));
        when(publicationRepository.save(any(RateSheetPublication.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        rateSheetService.publish("FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT,
                "fannie-mae-afternoon-2026-04-02", ONE_ROW);

        assertThat(existing.getStatus()).isEqualTo("SUPERSEDED");
        verify(publicationRepository).saveAll(anyList());
        verify(pricingCacheService).evictAll();
        verify(activatedPublisher).publish(any(RateSheetPublication.class));
    }

    @Test
    void publishDoesNotSupersedeSheetsFromOtherInvestors() {
        when(publicationRepository.findByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(List.of());
        when(publicationRepository.save(any(RateSheetPublication.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        rateSheetService.publish("FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT, "source", ONE_ROW);

        verify(publicationRepository).findByInvestorIdAndStatusOrderByEffectiveAtDesc(eq("FANNIE_MAE"), eq("ACTIVE"));
        verify(publicationRepository, never()).findByInvestorIdAndStatusOrderByEffectiveAtDesc(
                eq("FREDDIE_MAC"), any());
    }

    @Test
    void findActiveReturnsCurrentSheet() {
        RateSheetPublication active = new RateSheetPublication("FANNIE_MAE", EFFECTIVE_AT, EXPIRES_AT, "source");
        when(publicationRepository.findTopByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(Optional.of(active));

        Optional<RateSheetPublication> result = rateSheetService.findActive("FANNIE_MAE");

        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(active);
    }

    @Test
    void findActiveReturnsEmptyWhenNoActiveSheetExists() {
        when(publicationRepository.findTopByInvestorIdAndStatusOrderByEffectiveAtDesc("FANNIE_MAE", "ACTIVE"))
                .thenReturn(Optional.empty());

        assertThat(rateSheetService.findActive("FANNIE_MAE")).isEmpty();
    }

    @Test
    void findByIdReturnsSheetForAudit() {
        RateSheetPublication superseded = new RateSheetPublication("FANNIE_MAE",
                EFFECTIVE_AT.minusDays(1), EXPIRES_AT.minusDays(1), "prior-source");
        when(publicationRepository.findById(42L)).thenReturn(Optional.of(superseded));

        Optional<RateSheetPublication> result = rateSheetService.findById(42L);

        assertThat(result).isPresent();
    }

    @Test
    void findEntriesForSheetDelegatesToRepository() {
        RateSheetEntry entry = new RateSheetEntry(10L, "CONVENTIONAL_30",
                new BigDecimal("7.0000"), new BigDecimal("0.0000"));
        when(entryRepository.findByRateSheetIdOrderByProductTermIdAscRateAsc(10L))
                .thenReturn(List.of(entry));

        List<RateSheetEntry> results = rateSheetService.findEntriesForSheet(10L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getProductTermId()).isEqualTo("CONVENTIONAL_30");
        assertThat(results.get(0).getRate()).isEqualByComparingTo("7.0000");
    }
}
