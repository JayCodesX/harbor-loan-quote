package com.jaycodesx.mortgage.pricing.terms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reading terms versions written with different schema versions. */
class ProductTermsTest {

    private static final LocalDateTime JAN = LocalDateTime.of(2026, 1, 1, 0, 0);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void aVersionWrittenBeforeAFieldExistedReadsAsThatFieldsDefault() {
        ProductTermsVersion schemaOne = PricingFixtures.terms(1L, 9L, 1, 1, JAN, null, 620, "97.00",
                "50000.00", "800000.00", "PRIMARY_RESIDENCE,SECOND_HOME", null);

        ProductTerms terms = ProductTerms.from(schemaOne, objectMapper);

        assertThat(terms.schemaVersion()).isEqualTo(1);
        assertThat(terms.maxDebtToIncome()).as("no limit before schema version 2").isNull();
        assertThat(terms.minCreditScore()).isEqualTo(620);
        assertThat(terms.maxLtv()).isEqualByComparingTo("97.00");
        assertThat(terms.occupancies()).containsExactly("PRIMARY_RESIDENCE", "SECOND_HOME");
    }

    @Test
    void aNewerVersionCarriesTheField() {
        ProductTermsVersion schemaTwo = PricingFixtures.terms(2L, 9L, 2, 2, JAN, null, 620, "97.00",
                "50000.00", "800000.00", "PRIMARY_RESIDENCE", "{\"maxDebtToIncome\":45.00}");

        assertThat(ProductTerms.from(schemaTwo, objectMapper).maxDebtToIncome()).isEqualByComparingTo("45.00");
    }

    @Test
    void aNewerVersionThatLeavesTheFieldOutAlsoGetsTheDefault() {
        ProductTermsVersion schemaTwo = PricingFixtures.terms(2L, 9L, 2, 2, JAN, null, 620, "97.00",
                "50000.00", "800000.00", "PRIMARY_RESIDENCE", null);

        assertThat(ProductTerms.from(schemaTwo, objectMapper).maxDebtToIncome()).isNull();
    }

    @Test
    void aValueStoredUnderAnOlderSchemaVersionIsNotRead() {
        // A schema 1 row should never carry the field. If one does, the schema version wins:
        // the row is read the way every other schema 1 row is.
        ProductTermsVersion odd = PricingFixtures.terms(1L, 9L, 1, 1, JAN, null, 620, "97.00",
                "50000.00", "800000.00", "PRIMARY_RESIDENCE", "{\"maxDebtToIncome\":45.00}");

        assertThat(ProductTerms.from(odd, objectMapper).maxDebtToIncome()).isNull();
    }

    @Test
    void anUnreadableAttributesDocumentIsAnErrorNotASilentDefault() {
        ProductTermsVersion broken = PricingFixtures.terms(7L, 9L, 2, 2, JAN, null, 620, "97.00",
                "50000.00", "800000.00", "PRIMARY_RESIDENCE", "{not json");

        assertThatThrownBy(() -> ProductTerms.from(broken, objectMapper))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Terms version 7");
    }

    @Test
    void theFieldRegistryKnowsWhenEachFieldArrivedAndChecksItsValues() {
        TermsAttribute dti = TermsAttribute.MAX_DEBT_TO_INCOME;

        assertThat(dti.existsIn(1)).isFalse();
        assertThat(dti.existsIn(2)).isTrue();
        assertThat(TermsAttribute.forKey("maxDebtToIncome")).isEqualTo(dti);
        assertThat(TermsAttribute.forKey("somethingElse")).isNull();
        assertThat(dti.problemWith(new BigDecimal("45"))).isNull();
        assertThat(dti.problemWith(45)).isNull();
        assertThat(dti.problemWith("45")).contains("must be a decimal value");
        assertThat(dti.problemWith(0)).contains("greater than 0");
        assertThat(dti.problemWith(101)).contains("at most 100");
    }
}
