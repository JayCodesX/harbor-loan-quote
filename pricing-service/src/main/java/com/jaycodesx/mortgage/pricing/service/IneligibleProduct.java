package com.jaycodesx.mortgage.pricing.service;

import java.util.List;

/**
 * A product that matched the requested program and term but that this borrower does not
 * qualify for, with the reasons in plain words.
 */
public record IneligibleProduct(
        Long productId,
        String investorCode,
        String investorName,
        String productName,
        Long termsVersionId,
        List<String> reasons
) {
}
