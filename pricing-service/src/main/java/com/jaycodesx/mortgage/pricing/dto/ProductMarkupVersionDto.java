package com.jaycodesx.mortgage.pricing.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One markup version. {@code status} is SCHEDULED, IN_EFFECT or CLOSED at the time of the request. */
public record ProductMarkupVersionDto(
        Long id,
        Long productId,
        Integer versionNumber,
        String releaseLabel,
        LocalDateTime effectiveFrom,
        LocalDateTime effectiveTo,
        String status,
        BigDecimal markupPoints,
        LocalDateTime createdAt
) {
}
