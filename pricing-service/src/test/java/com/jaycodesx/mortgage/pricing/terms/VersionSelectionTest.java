package com.jaycodesx.mortgage.pricing.terms;

import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which version is in effect at a given moment. Three versions of one product:
 * v1 from January, v2 from July, v3 scheduled for next February.
 */
class VersionSelectionTest {

    private static final LocalDateTime JAN = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final LocalDateTime JUL = LocalDateTime.of(2026, 7, 1, 0, 0);
    private static final LocalDateTime NEXT_FEB = LocalDateTime.of(2027, 2, 1, 0, 0);

    private final List<ProductTermsVersion> history = List.of(
            PricingFixtures.terms(1L, 9L, 1, JAN, JUL, 620, "97.00"),
            PricingFixtures.terms(2L, 9L, 2, JUL, NEXT_FEB, 640, "95.00"),
            PricingFixtures.terms(3L, 9L, 3, NEXT_FEB, null, 660, "90.00"));

    @Test
    void beforeTheFirstVersionStartsNothingIsInEffect() {
        assertThat(ProductVersionService.inEffect(history, JAN.minusSeconds(1))).isEmpty();
    }

    @Test
    void insideAWindowThatVersionIsInEffect() {
        assertThat(ProductVersionService.inEffect(history, LocalDateTime.of(2026, 3, 15, 12, 0)))
                .map(ProductTermsVersion::getVersionNumber).contains(1);
        assertThat(ProductVersionService.inEffect(history, LocalDateTime.of(2026, 12, 31, 10, 0)))
                .map(ProductTermsVersion::getVersionNumber).contains(2);
    }

    @Test
    void aVersionStartsAtItsEffectiveFromAndThePreviousOneStopsAtTheSameInstant() {
        assertThat(ProductVersionService.inEffect(history, JUL.minusNanos(1000)))
                .map(ProductTermsVersion::getVersionNumber).contains(1);
        assertThat(ProductVersionService.inEffect(history, JUL))
                .map(ProductTermsVersion::getVersionNumber).contains(2);
    }

    @Test
    void afterAWindowClosesTheNextVersionIsInEffect() {
        assertThat(ProductVersionService.inEffect(history, NEXT_FEB.plusDays(30)))
                .map(ProductTermsVersion::getVersionNumber).contains(3);
    }

    @Test
    void aFutureDatedVersionIsNotInEffectUntilItsTimeArrives() {
        LocalDateTime today = LocalDateTime.of(2026, 12, 31, 10, 0);

        assertThat(ProductVersionService.inEffect(history, today))
                .map(ProductTermsVersion::getVersionNumber).contains(2);
        assertThat(ProductVersionService.nextStartAfter(history, today)).contains(NEXT_FEB);
        assertThat(ProductVersionService.inEffect(history, NEXT_FEB))
                .map(ProductTermsVersion::getVersionNumber).contains(3);
    }

    @Test
    void noMomentHasTwoVersionsInEffect() {
        for (LocalDateTime at = JAN.minusDays(10); at.isBefore(NEXT_FEB.plusDays(10)); at = at.plusHours(6)) {
            LocalDateTime moment = at;
            assertThat(history.stream().filter(version -> version.isInEffectAt(moment)).count())
                    .as("versions in effect at %s", moment)
                    .isLessThanOrEqualTo(1);
        }
        for (LocalDateTime boundary : List.of(JAN, JUL, NEXT_FEB)) {
            assertThat(history.stream().filter(version -> version.isInEffectAt(boundary)).count()).isEqualTo(1);
        }
    }

    @Test
    void nothingIsScheduledAfterTheLastVersion() {
        assertThat(ProductVersionService.nextStartAfter(history, NEXT_FEB)).isEmpty();
    }

    @Test
    void markupVersionsFollowTheSameRule() {
        List<ProductMarkupVersion> markup = List.of(
                PricingFixtures.markup(1L, 9L, 1, JAN, JUL, "0.2500"),
                PricingFixtures.markup(2L, 9L, 2, JUL, null, "0.3750"));

        assertThat(ProductVersionService.inEffect(markup, JUL.minusSeconds(1)))
                .map(ProductMarkupVersion::getMarkupPoints).get().isEqualTo(new java.math.BigDecimal("0.2500"));
        assertThat(ProductVersionService.inEffect(markup, JUL))
                .map(ProductMarkupVersion::getMarkupPoints).get().isEqualTo(new java.math.BigDecimal("0.3750"));
        assertThat(ProductVersionService.inEffect(markup, JAN.minusDays(1))).isEmpty();
    }
}
