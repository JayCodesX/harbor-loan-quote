package com.jaycodesx.mortgage.lead.dto;

/**
 * A captured lead and the quote option it was captured on.
 *
 * <p>The option fields are null when the refined quote had no product the borrower qualified
 * for. {@code optionChoice} is BORROWER_SELECTED when the borrower picked the option on the
 * quote screen and SUGGESTED when the lead was captured on the engine's suggestion.
 */
public record MortgageLeadResponseDto(
        Long id,
        Long loanQuoteId,
        String leadStatus,
        String leadSource,
        Long productId,
        String investorCode,
        String productName,
        String optionChoice,
        Long productTermsVersionId,
        Long productMarkupVersionId,
        Long rateSheetId
) {

    public MortgageLeadResponseDto(Long id, Long loanQuoteId, String leadStatus, String leadSource) {
        this(id, loanQuoteId, leadStatus, leadSource, null, null, null, null, null, null, null);
    }
}
