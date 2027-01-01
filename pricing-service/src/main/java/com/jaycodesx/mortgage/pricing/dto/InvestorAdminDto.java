package com.jaycodesx.mortgage.pricing.dto;

/**
 * An investor as the admin console reads and writes it.
 *
 * <p>{@code code} is set on create and ignored on update: it is the key rate sheets and
 * products reference, so it never changes. {@code id} and {@code productCount} are response
 * fields.
 */
public record InvestorAdminDto(
        Long id,
        String code,
        String name,
        String investorType,
        Boolean active,
        Integer productCount
) {
}
