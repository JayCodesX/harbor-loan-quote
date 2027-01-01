package com.jaycodesx.mortgage.pricing.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * A loan product: one investor buying one program at one term (ADR-0057).
 *
 * <p>The row holds identity. Investor, program and term are set when the product is created
 * and never change. The product's eligibility terms and its markup are not here: each has its
 * own version history ({@link ProductTermsVersion}, {@link ProductMarkupVersion}), so a change
 * to either is a new dated row and a past quote can still be explained.
 *
 * <p>{@code baseRate} is the fallback used when the investor has no usable rate sheet row for
 * this product. Every quote option records the rate it was priced at and where that rate came
 * from.
 */
@Entity
@Table(name = "pricing_products")
public class PricingProduct {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, length = 50)
    private String investorCode;

    @Column(nullable = false, updatable = false, length = 40)
    private String programCode;

    @Column(nullable = false, updatable = false)
    private Integer termYears;

    @Column(nullable = false, length = 80)
    private String productName;

    @Column(nullable = false, precision = 7, scale = 4)
    private BigDecimal baseRate;

    @Column(nullable = false)
    private boolean active;

    public Long getId() { return id; }
    public String getInvestorCode() { return investorCode; }
    public void setInvestorCode(String investorCode) { this.investorCode = investorCode; }
    public String getProgramCode() { return programCode; }
    public void setProgramCode(String programCode) { this.programCode = programCode; }
    public Integer getTermYears() { return termYears; }
    public void setTermYears(Integer termYears) { this.termYears = termYears; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public BigDecimal getBaseRate() { return baseRate; }
    public void setBaseRate(BigDecimal baseRate) { this.baseRate = baseRate; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    /** The key a rate sheet row uses for this product, for example {@code CONVENTIONAL_30}. */
    public String productTermId() {
        return programCode + "_" + termYears;
    }
}
