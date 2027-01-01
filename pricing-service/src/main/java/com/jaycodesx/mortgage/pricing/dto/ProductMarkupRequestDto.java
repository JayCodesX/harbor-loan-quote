package com.jaycodesx.mortgage.pricing.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The markup for a new version.
 *
 * @param effectiveFrom when the version takes effect; leave null to take effect now
 * @param markupPoints  points the investor adds on top of its rate sheet price
 */
public record ProductMarkupRequestDto(
        LocalDateTime effectiveFrom,
        String releaseLabel,
        BigDecimal markupPoints
) {
}
