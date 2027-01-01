package com.jaycodesx.mortgage.pricing.terms;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A terms version as the pricing engine reads it: every field resolved, whatever schema version
 * the row was written with (ADR-0058).
 *
 * <p>Core terms come from the row's columns. A field added later comes from the attributes
 * document when the row's schema version has it, and otherwise takes the default declared on
 * {@link TermsAttribute}. Code that uses terms never has to ask how old a version is.
 *
 * @param maxDebtToIncome highest debt-to-income accepted, as a percent; null means no limit
 */
public record ProductTerms(
        Long versionId,
        Integer versionNumber,
        Integer schemaVersion,
        Integer minCreditScore,
        BigDecimal maxLtv,
        BigDecimal minLoanAmount,
        BigDecimal maxLoanAmount,
        List<String> occupancies,
        BigDecimal maxDebtToIncome
) {

    private static final TypeReference<LinkedHashMap<String, Object>> ATTRIBUTES = new TypeReference<>() {
    };

    public static ProductTerms from(ProductTermsVersion version, ObjectMapper objectMapper) {
        Map<String, Object> attributes = readAttributes(version, objectMapper);
        return new ProductTerms(
                version.getId(),
                version.getVersionNumber(),
                version.getSchemaVersion(),
                version.getMinCreditScore(),
                version.getMaxLtv(),
                version.getMinLoanAmount(),
                version.getMaxLoanAmount(),
                parseOccupancies(version.getOccupancies()),
                decimal(resolve(TermsAttribute.MAX_DEBT_TO_INCOME, version.getSchemaVersion(), attributes))
        );
    }

    /**
     * The value a version has for one field: what it stored, or the field's default when the
     * version predates the field or left it out.
     */
    static Object resolve(TermsAttribute attribute, int schemaVersion, Map<String, Object> attributes) {
        if (!attribute.existsIn(schemaVersion)) {
            return attribute.defaultValue();
        }
        Object stored = attributes.get(attribute.key());
        return stored != null ? stored : attribute.defaultValue();
    }

    public static Map<String, Object> readAttributes(ProductTermsVersion version, ObjectMapper objectMapper) {
        String json = version.getAttributesJson();
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, ATTRIBUTES);
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Terms version " + version.getId() + " has an attributes document that cannot be read", ex);
        }
    }

    public static List<String> parseOccupancies(String occupancies) {
        if (occupancies == null || occupancies.isBlank()) {
            return List.of();
        }
        return Arrays.stream(occupancies.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(String::toUpperCase)
                .toList();
    }

    private static BigDecimal decimal(Object value) {
        return value == null ? null : new BigDecimal(value.toString());
    }
}
