package com.jaycodesx.mortgage.quote.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record QuoteRefinementRequestDto(
        @NotBlank String firstName,
        @NotBlank String lastName,
        @NotBlank @Email String email,
        @NotBlank String phone,
        @NotNull @Positive BigDecimal annualIncome,
        @NotNull @Min(0) BigDecimal monthlyDebts,
        @NotNull @Min(300) @Max(850) Integer creditScore,
        @NotNull @Min(0) BigDecimal cashReserves,
        @NotNull Boolean firstTimeBuyer,
        @NotNull Boolean vaEligible,
        // Consent fields — captured at the moment of lead submission for TCPA compliance
        @NotNull Boolean tcpaConsent,
        Boolean emailOptIn,
        @NotNull Boolean leadShareConsent,
        @NotBlank String consentLanguage,
        // The option the borrower picked on the quote screen. Optional: when it is missing, or
        // the borrower no longer qualifies for that product once the profile is applied, the
        // lead is captured on the suggested option.
        Long selectedProductId
) {

    /** For callers that do not pick an option: the lead is captured on the suggested one. */
    public QuoteRefinementRequestDto(String firstName, String lastName, String email, String phone,
                                     BigDecimal annualIncome, BigDecimal monthlyDebts, Integer creditScore,
                                     BigDecimal cashReserves, Boolean firstTimeBuyer, Boolean vaEligible,
                                     Boolean tcpaConsent, Boolean emailOptIn, Boolean leadShareConsent,
                                     String consentLanguage) {
        this(firstName, lastName, email, phone, annualIncome, monthlyDebts, creditScore, cashReserves,
                firstTimeBuyer, vaEligible, tcpaConsent, emailOptIn, leadShareConsent, consentLanguage, null);
    }
}
