package com.jaycodesx.mortgage.quote.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * One priced option of a quote, exactly as pricing-service returned it.
 *
 * <p>A quote has one row per product the borrower qualified for, per stage: the public
 * estimate's options are kept when the quote is refined, and the refined options are stored
 * beside them. Re-pricing the same stage replaces that stage's rows.
 *
 * <p>{@code termsVersionId}, {@code markupVersionId} and {@code rateSheetId} are ids in
 * pricing-service. Those rows are never deleted there, so a stored option can always be traced
 * back to the terms, markup and rate sheet that produced it.
 */
@Entity
@Table(name = "loan_quote_options", indexes = {
        @Index(name = "idx_loan_quote_options_quote_stage", columnList = "loanQuoteId, quoteStage")
})
public class LoanQuoteOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false, updatable = false)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long loanQuoteId;

    @Column(nullable = false, updatable = false, length = 20)
    private String quoteStage;

    /** Order in which pricing-service returned the option. */
    @Column(nullable = false, updatable = false)
    private Integer position;

    @Column(nullable = false, updatable = false)
    private Long productId;

    @Column(nullable = false, updatable = false, length = 50)
    private String investorCode;

    @Column(nullable = false, updatable = false, length = 120)
    private String investorName;

    @Column(updatable = false, length = 30)
    private String investorType;

    @Column(nullable = false, updatable = false, length = 40)
    private String programCode;

    @Column(nullable = false, updatable = false)
    private Integer termYears;

    @Column(nullable = false, updatable = false, length = 80)
    private String productName;

    @Column(nullable = false, updatable = false, precision = 7, scale = 4)
    private BigDecimal rate;

    @Column(nullable = false, updatable = false, precision = 7, scale = 4)
    private BigDecimal apr;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal monthlyPayment;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal cashToClose;

    @Column(updatable = false, precision = 7, scale = 4)
    private BigDecimal parRate;

    @Column(nullable = false, updatable = false, length = 20)
    private String rateSource;

    @Column(updatable = false, length = 400)
    private String rateSourceNote;

    @Column(updatable = false)
    private Long rateSheetId;

    @Column(updatable = false)
    private Long termsVersionId;

    @Column(updatable = false)
    private Integer termsVersionNumber;

    @Column(updatable = false)
    private Long markupVersionId;

    @Column(updatable = false, precision = 7, scale = 4)
    private BigDecimal markupPoints;

    @Column(updatable = false, precision = 19, scale = 2)
    private BigDecimal markupCost;

    @Column(updatable = false, precision = 7, scale = 4)
    private BigDecimal llpaPoints;

    @Column(updatable = false, precision = 19, scale = 2)
    private BigDecimal llpaCost;

    /** The option's pros, as a JSON array of sentences. */
    @Column(updatable = false, length = 2000)
    private String prosJson;

    /** The option's cons, as a JSON array of sentences. */
    @Column(updatable = false, length = 2000)
    private String consJson;

    @Column(nullable = false, updatable = false)
    private boolean suggested;

    public Long getId() { return id; }
    public Long getLoanQuoteId() { return loanQuoteId; }
    public void setLoanQuoteId(Long loanQuoteId) { this.loanQuoteId = loanQuoteId; }
    public String getQuoteStage() { return quoteStage; }
    public void setQuoteStage(String quoteStage) { this.quoteStage = quoteStage; }
    public Integer getPosition() { return position; }
    public void setPosition(Integer position) { this.position = position; }
    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getInvestorCode() { return investorCode; }
    public void setInvestorCode(String investorCode) { this.investorCode = investorCode; }
    public String getInvestorName() { return investorName; }
    public void setInvestorName(String investorName) { this.investorName = investorName; }
    public String getInvestorType() { return investorType; }
    public void setInvestorType(String investorType) { this.investorType = investorType; }
    public String getProgramCode() { return programCode; }
    public void setProgramCode(String programCode) { this.programCode = programCode; }
    public Integer getTermYears() { return termYears; }
    public void setTermYears(Integer termYears) { this.termYears = termYears; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public BigDecimal getRate() { return rate; }
    public void setRate(BigDecimal rate) { this.rate = rate; }
    public BigDecimal getApr() { return apr; }
    public void setApr(BigDecimal apr) { this.apr = apr; }
    public BigDecimal getMonthlyPayment() { return monthlyPayment; }
    public void setMonthlyPayment(BigDecimal monthlyPayment) { this.monthlyPayment = monthlyPayment; }
    public BigDecimal getCashToClose() { return cashToClose; }
    public void setCashToClose(BigDecimal cashToClose) { this.cashToClose = cashToClose; }
    public BigDecimal getParRate() { return parRate; }
    public void setParRate(BigDecimal parRate) { this.parRate = parRate; }
    public String getRateSource() { return rateSource; }
    public void setRateSource(String rateSource) { this.rateSource = rateSource; }
    public String getRateSourceNote() { return rateSourceNote; }
    public void setRateSourceNote(String rateSourceNote) { this.rateSourceNote = rateSourceNote; }
    public Long getRateSheetId() { return rateSheetId; }
    public void setRateSheetId(Long rateSheetId) { this.rateSheetId = rateSheetId; }
    public Long getTermsVersionId() { return termsVersionId; }
    public void setTermsVersionId(Long termsVersionId) { this.termsVersionId = termsVersionId; }
    public Integer getTermsVersionNumber() { return termsVersionNumber; }
    public void setTermsVersionNumber(Integer termsVersionNumber) { this.termsVersionNumber = termsVersionNumber; }
    public Long getMarkupVersionId() { return markupVersionId; }
    public void setMarkupVersionId(Long markupVersionId) { this.markupVersionId = markupVersionId; }
    public BigDecimal getMarkupPoints() { return markupPoints; }
    public void setMarkupPoints(BigDecimal markupPoints) { this.markupPoints = markupPoints; }
    public BigDecimal getMarkupCost() { return markupCost; }
    public void setMarkupCost(BigDecimal markupCost) { this.markupCost = markupCost; }
    public BigDecimal getLlpaPoints() { return llpaPoints; }
    public void setLlpaPoints(BigDecimal llpaPoints) { this.llpaPoints = llpaPoints; }
    public BigDecimal getLlpaCost() { return llpaCost; }
    public void setLlpaCost(BigDecimal llpaCost) { this.llpaCost = llpaCost; }
    public String getProsJson() { return prosJson; }
    public void setProsJson(String prosJson) { this.prosJson = prosJson; }
    public String getConsJson() { return consJson; }
    public void setConsJson(String consJson) { this.consJson = consJson; }
    public boolean isSuggested() { return suggested; }
    public void setSuggested(boolean suggested) { this.suggested = suggested; }
}
