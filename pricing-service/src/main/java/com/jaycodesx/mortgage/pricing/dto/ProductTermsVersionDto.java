package com.jaycodesx.mortgage.pricing.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * One terms version, with every known field resolved.
 *
 * @param status               SCHEDULED, IN_EFFECT or CLOSED at the time of the request
 * @param attributes           every field beyond the core terms, with the value this version is
 *                             read as having; null means the field's "not set" default
 * @param fieldsNotInThisVersion fields this version was written before and therefore takes the
 *                             default for
 */
public record ProductTermsVersionDto(
        Long id,
        Long productId,
        Integer versionNumber,
        Integer schemaVersion,
        String releaseLabel,
        LocalDateTime effectiveFrom,
        LocalDateTime effectiveTo,
        String status,
        Integer minCreditScore,
        BigDecimal maxLtv,
        BigDecimal minLoanAmount,
        BigDecimal maxLoanAmount,
        List<String> occupancies,
        Map<String, Object> attributes,
        List<String> fieldsNotInThisVersion,
        LocalDateTime createdAt
) {
}
