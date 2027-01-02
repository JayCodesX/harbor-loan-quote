package com.jaycodesx.mortgage.pricing.model;

import java.time.LocalDateTime;

/**
 * A version row that is in effect for a window of time.
 *
 * <p>The window is {@code [effectiveFrom, effectiveTo)}: it includes the instant it starts and
 * excludes the instant it ends, so the version that replaces it starts exactly where it stops
 * and the two never overlap. A null {@code effectiveTo} means the version is still open.
 */
public interface EffectiveDated {

    LocalDateTime getEffectiveFrom();

    LocalDateTime getEffectiveTo();

    default boolean isInEffectAt(LocalDateTime at) {
        return !at.isBefore(getEffectiveFrom())
                && (getEffectiveTo() == null || at.isBefore(getEffectiveTo()));
    }
}
