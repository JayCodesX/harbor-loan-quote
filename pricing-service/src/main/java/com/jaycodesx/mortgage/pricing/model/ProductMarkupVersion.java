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
 * One version of the markup an investor adds to a product (ADR-0058).
 *
 * <p>The markup is in points, on top of the investor's own rate sheet price. It is a fixed rule
 * for the product: every borrower who gets this product gets the same markup.
 *
 * <p>Markup is versioned on the product, separately from the product's terms. The two histories
 * move independently and follow the same rules: immutable rows, windows that never overlap,
 * and the previous row closed at the instant the next one starts.
 */
@Entity
@Table(name = "product_markup_version")
public class ProductMarkupVersion implements EffectiveDated {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false, updatable = false)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long productId;

    @Column(nullable = false, updatable = false)
    private Integer versionNumber;

    @Column(updatable = false, length = 120)
    private String releaseLabel;

    @Column(nullable = false, updatable = false)
    private LocalDateTime effectiveFrom;

    /** The only column written after insert: set once, when the next version takes over. */
    @Column
    private LocalDateTime effectiveTo;

    /** Points added to the product's price. 0.2500 is a quarter of a point. */
    @Column(nullable = false, updatable = false, precision = 7, scale = 4)
    private BigDecimal markupPoints;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected ProductMarkupVersion() {
        // JPA only
    }

    public ProductMarkupVersion(Long productId, Integer versionNumber, String releaseLabel,
                                LocalDateTime effectiveFrom, BigDecimal markupPoints, LocalDateTime createdAt) {
        this.productId = productId;
        this.versionNumber = versionNumber;
        this.releaseLabel = releaseLabel;
        this.effectiveFrom = effectiveFrom;
        this.markupPoints = markupPoints;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Long getProductId() { return productId; }
    public Integer getVersionNumber() { return versionNumber; }
    public String getReleaseLabel() { return releaseLabel; }
    @Override
    public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
    @Override
    public LocalDateTime getEffectiveTo() { return effectiveTo; }
    public BigDecimal getMarkupPoints() { return markupPoints; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    /** Closes this version at the instant its replacement takes effect. */
    public void closeAt(LocalDateTime replacementEffectiveFrom) {
        this.effectiveTo = replacementEffectiveFrom;
    }
}
