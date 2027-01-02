package com.jaycodesx.mortgage.quote.dto;

import java.util.List;

/**
 * A product for the requested program and term that this borrower does not qualify for, with
 * the reasons in plain words.
 */
public record IneligibleProductDto(
        Long productId,
        String investorCode,
        String investorName,
        String productName,
        Long termsVersionId,
        List<String> reasons
) {
}
