package com.jaycodesx.mortgage.pricing.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Whoever buys a loan from the originating lender (ADR-0057).
 *
 * <p>That is Fannie Mae, Freddie Mac and Ginnie Mae, and it is also any other lender or
 * institution that buys loans to resell them, to build its own mortgage-backed securities, or
 * to keep. Each loan product belongs to exactly one investor, and that investor's rate sheet is
 * the one that prices it.
 *
 * <p>{@code code} is the stable key that rate sheets, loan-level price adjustments and products
 * reference. It never changes once set; the name and type can.
 */
@Entity
@Table(name = "investor")
public class Investor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private InvestorType investorType;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Investor() {
        // JPA only
    }

    public Investor(String code, String name, InvestorType investorType, boolean active) {
        this.code = code;
        this.name = name;
        this.investorType = investorType;
        this.active = active;
    }

    @PrePersist
    void onInsert() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(ZoneOffset.UTC);
        }
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public InvestorType getInvestorType() { return investorType; }
    public void setInvestorType(InvestorType investorType) { this.investorType = investorType; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
