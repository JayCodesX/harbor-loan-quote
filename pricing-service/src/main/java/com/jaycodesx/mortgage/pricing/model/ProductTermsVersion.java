package com.jaycodesx.mortgage.pricing.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One version of a product's eligibility terms (ADR-0058).
 *
 * <p>Rows are immutable. Changing a product's terms writes a new row with its own
 * {@code effectiveFrom} and closes the previous row by setting its {@code effectiveTo} to the
 * same instant. That closing write is the only update a row ever receives, the same rule
 * ADR-0019 applies to a rate sheet's status.
 *
 * <p>Fields get added over time. The terms every version has are columns. Anything added later
 * goes in {@code attributesJson}, and {@code schemaVersion} records which set of fields the row
 * was written with. Read a version through {@code ProductTerms}, which gives an older row the
 * documented default for a field it predates.
 */
@Entity
@Table(name = "product_terms_version")
public class ProductTermsVersion implements EffectiveDated {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false, updatable = false)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long productId;

    /** 1 for the product's first version, then 2, 3 and so on in effective order. */
    @Column(nullable = false, updatable = false)
    private Integer versionNumber;

    @Column(nullable = false, updatable = false)
    private Integer schemaVersion;

    /**
     * Optional name for the change this version belongs to. An investor-wide change writes one
     * version per affected product, all with the same label and effective time.
     */
    @Column(updatable = false, length = 120)
    private String releaseLabel;

    @Column(nullable = false, updatable = false)
    private LocalDateTime effectiveFrom;

    /** The only column written after insert: set once, when the next version takes over. */
    @Column
    private LocalDateTime effectiveTo;

    /** Null means the product sets no minimum. */
    @Column(updatable = false)
    private Integer minCreditScore;

    /** Highest loan-to-value the product accepts, as a percent: 97.00 means 97%. */
    @Column(nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal maxLtv;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal minLoanAmount;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal maxLoanAmount;

    /** Comma-separated occupancy codes the product covers, for example {@code PRIMARY_RESIDENCE,SECOND_HOME}. */
    @Column(nullable = false, updatable = false, length = 120)
    private String occupancies;

    /** Fields added after schema version 1, as a JSON object. Null when there are none. */
    @Column(updatable = false, columnDefinition = "TEXT")
    private String attributesJson;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected ProductTermsVersion() {
        // JPA only
    }

    public ProductTermsVersion(Long productId, Integer versionNumber, Integer schemaVersion, String releaseLabel,
                               LocalDateTime effectiveFrom, Integer minCreditScore, BigDecimal maxLtv,
                               BigDecimal minLoanAmount, BigDecimal maxLoanAmount, String occupancies,
                               String attributesJson, LocalDateTime createdAt) {
        this.productId = productId;
        this.versionNumber = versionNumber;
        this.schemaVersion = schemaVersion;
        this.releaseLabel = releaseLabel;
        this.effectiveFrom = effectiveFrom;
        this.minCreditScore = minCreditScore;
        this.maxLtv = maxLtv;
        this.minLoanAmount = minLoanAmount;
        this.maxLoanAmount = maxLoanAmount;
        this.occupancies = occupancies;
        this.attributesJson = attributesJson;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Long getProductId() { return productId; }
    public Integer getVersionNumber() { return versionNumber; }
    public Integer getSchemaVersion() { return schemaVersion; }
    public String getReleaseLabel() { return releaseLabel; }
    @Override
    public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
    @Override
    public LocalDateTime getEffectiveTo() { return effectiveTo; }
    public Integer getMinCreditScore() { return minCreditScore; }
    public BigDecimal getMaxLtv() { return maxLtv; }
    public BigDecimal getMinLoanAmount() { return minLoanAmount; }
    public BigDecimal getMaxLoanAmount() { return maxLoanAmount; }
    public String getOccupancies() { return occupancies; }
    public String getAttributesJson() { return attributesJson; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    /** Closes this version at the instant its replacement takes effect. */
    public void closeAt(LocalDateTime replacementEffectiveFrom) {
        this.effectiveTo = replacementEffectiveFrom;
    }
}
