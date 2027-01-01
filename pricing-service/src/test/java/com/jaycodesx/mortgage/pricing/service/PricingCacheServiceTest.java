package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.service.PricingScenario;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingCacheServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Test
    void returnsCachedPublicDecisionWhenPresent() throws Exception {
        PricingScenario quote = buildQuote();
        QuotePricingService.QuoteDecision decision = PricingFixtures.decision("6.0200", "6.2000", "420000.00", "2523.52", "116025.00", "Market Estimate");
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(any())).thenReturn(mapper().writeValueAsString(decision));

        PricingCacheService service = new PricingCacheService(redisTemplate, mapper(), PricingFixtures.clockAt(PricingFixtures.NOW));
        Optional<QuotePricingService.QuoteDecision> result = service.getPublicDecision(quote);

        assertThat(result).contains(decision);
    }

    @Test
    void cachesRefinedDecisionWithTtl() throws Exception {
        PricingScenario quote = buildQuote();
        QuoteRefinementRequestDto request = new QuoteRefinementRequestDto(
                "Jay", "Stone", "jay@jaycodesx.dev", "555-111-0101",
                new BigDecimal("130000.00"), new BigDecimal("900.00"), 740,
                new BigDecimal("25000.00"), true, false
        );
        QuotePricingService.QuoteDecision decision = PricingFixtures.decision("5.9500", "6.1300", "420000.00", "2499.16", "116025.00", "Prime");
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        PricingCacheService service = new PricingCacheService(redisTemplate, mapper(), PricingFixtures.clockAt(PricingFixtures.NOW));
        service.cacheRefinedDecision(quote, request, decision);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(key.capture(), payload.capture(), eq(Duration.ofMinutes(5)));
        assertThat(key.getValue()).startsWith("pricing:v2:refined:");
        assertThat(mapper().readValue(payload.getValue(), QuotePricingService.QuoteDecision.class)).isEqualTo(decision);
    }

    @Test
    void aDecisionIsNeverCachedPastTheNextScheduledChange() {
        QuotePricingService.QuoteDecision base = PricingFixtures.decision("6.0200", "6.2000", "420000.00", "2523.52", "116025.00", "Market Estimate");
        PricingCacheService service = new PricingCacheService(redisTemplate, mapper(), PricingFixtures.clockAt(PricingFixtures.NOW));

        assertThat(service.ttlFor(base, Duration.ofMinutes(10))).isEqualTo(Duration.ofMinutes(10));
        assertThat(service.ttlFor(validUntil(base, PricingFixtures.NOW.plusHours(3)), Duration.ofMinutes(10)))
                .isEqualTo(Duration.ofMinutes(10));
        assertThat(service.ttlFor(validUntil(base, PricingFixtures.NOW.plusSeconds(90)), Duration.ofMinutes(10)))
                .isEqualTo(Duration.ofSeconds(90));
    }

    @Test
    void aDecisionThatIsAlreadyDueToChangeIsNotCachedAtAll() {
        QuotePricingService.QuoteDecision stale = validUntil(
                PricingFixtures.decision("6.0200", "6.2000", "420000.00", "2523.52", "116025.00", "Market Estimate"),
                PricingFixtures.NOW);
        PricingCacheService service = new PricingCacheService(redisTemplate, mapper(), PricingFixtures.clockAt(PricingFixtures.NOW));

        service.cachePublicDecision(buildQuote(), stale);

        verifyNoInteractions(redisTemplate);
    }

    private static QuotePricingService.QuoteDecision validUntil(QuotePricingService.QuoteDecision decision, LocalDateTime validUntil) {
        return new QuotePricingService.QuoteDecision(decision.estimatedRate(), decision.estimatedApr(),
                decision.financedAmount(), decision.estimatedMonthlyPayment(), decision.estimatedCashToClose(),
                decision.qualificationTier(), decision.options(), decision.suggestedProductId(),
                decision.suggestionReason(), decision.ineligibleProducts(), decision.pricedAt(), validUntil);
    }

    private static ObjectMapper mapper() {
        return new ObjectMapper().findAndRegisterModules();
    }

    @Test
    void evictAll_deletesAllPricingKeys() {
        Set<String> keys = Set.of("pricing:v2:public:abc123", "pricing:v2:refined:def456");
        when(redisTemplate.keys("pricing:*")).thenReturn(keys);
        when(redisTemplate.delete(anyCollection())).thenReturn(2L);

        PricingCacheService service = new PricingCacheService(redisTemplate, mapper(), PricingFixtures.clockAt(PricingFixtures.NOW));
        long evicted = service.evictAll();

        assertThat(evicted).isEqualTo(2L);
        verify(redisTemplate).delete(keys);
    }

    @Test
    void evictAll_returnsZero_whenNoCachedKeys() {
        when(redisTemplate.keys("pricing:*")).thenReturn(Set.of());

        PricingCacheService service = new PricingCacheService(redisTemplate, mapper(), PricingFixtures.clockAt(PricingFixtures.NOW));
        long evicted = service.evictAll();

        assertThat(evicted).isZero();
    }

    private PricingScenario buildQuote() {
        return new PricingScenario(
                5L,
                new BigDecimal("525000.00"),
                new BigDecimal("105000.00"),
                "98101",
                "CONVENTIONAL",
                "PRIMARY_RESIDENCE",
                30
        );
    }
}
