package com.jaycodesx.mortgage.lead.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "mortgage_leads")
public class MortgageLead {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false, updatable = false)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long loanQuoteId;

    @Column(nullable = false)
    private Long borrowerQuoteProfileId;

    @Column(nullable = false)
    private String leadStatus;

    @Column(nullable = false)
    private String leadSource;

    /**
     * The quote option this lead was captured on, and the pricing-service rows that priced it:
     * the product, the terms version and markup version in effect, and the rate sheet. Kept on
     * the lead so a loan officer can see exactly what the borrower was shown, and so the figures
     * can still be explained after any of those rows has been replaced. All null when the
     * refined quote had no product the borrower qualified for.
     */
    @Column
    private Long productId;

    @Column(length = 50)
    private String investorCode;

    @Column(length = 80)
    private String productName;

    /** BORROWER_SELECTED or SUGGESTED. */
    @Column(length = 20)
    private String optionChoice;

    @Column
    private Long productTermsVersionId;

    @Column
    private Long productMarkupVersionId;

    @Column
    private Long rateSheetId;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getLoanQuoteId() {
        return loanQuoteId;
    }

    public void setLoanQuoteId(Long loanQuoteId) {
        this.loanQuoteId = loanQuoteId;
    }

    public Long getBorrowerQuoteProfileId() {
        return borrowerQuoteProfileId;
    }

    public void setBorrowerQuoteProfileId(Long borrowerQuoteProfileId) {
        this.borrowerQuoteProfileId = borrowerQuoteProfileId;
    }

    public String getLeadStatus() {
        return leadStatus;
    }

    public void setLeadStatus(String leadStatus) {
        this.leadStatus = leadStatus;
    }

    public String getLeadSource() {
        return leadSource;
    }

    public void setLeadSource(String leadSource) {
        this.leadSource = leadSource;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getInvestorCode() { return investorCode; }
    public void setInvestorCode(String investorCode) { this.investorCode = investorCode; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getOptionChoice() { return optionChoice; }
    public void setOptionChoice(String optionChoice) { this.optionChoice = optionChoice; }
    public Long getProductTermsVersionId() { return productTermsVersionId; }
    public void setProductTermsVersionId(Long productTermsVersionId) { this.productTermsVersionId = productTermsVersionId; }
    public Long getProductMarkupVersionId() { return productMarkupVersionId; }
    public void setProductMarkupVersionId(Long productMarkupVersionId) { this.productMarkupVersionId = productMarkupVersionId; }
    public Long getRateSheetId() { return rateSheetId; }
    public void setRateSheetId(Long rateSheetId) { this.rateSheetId = rateSheetId; }
}
