package com.jaycodesx.mortgage.pricing;

import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.service.QuoteOption;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService.QuoteDecision;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/** Builders for the catalog objects the pricing tests share. All figures are made up. */
public final class PricingFixtures {

    public static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 31, 10, 0);
    public static final String ALL_OCCUPANCIES = "PRIMARY_RESIDENCE,SECOND_HOME,INVESTMENT";

    private PricingFixtures() {
    }

    public static Clock clockAt(LocalDateTime time) {
        ZoneId zone = ZoneId.systemDefault();
        return Clock.fixed(time.atZone(zone).toInstant(), zone);
    }

    public static Investor investor(String code, String name, InvestorType type) {
        return new Investor(code, name, type, true);
    }

    public static PricingProduct product(long id, String investorCode, String programCode, int termYears, String baseRate) {
        PricingProduct product = new PricingProduct();
        ReflectionTestUtils.setField(product, "id", id);
        product.setInvestorCode(investorCode);
        product.setProgramCode(programCode);
        product.setTermYears(termYears);
        product.setProductName(investorCode + " " + programCode + " " + termYears);
        product.setBaseRate(new BigDecimal(baseRate));
        product.setActive(true);
        return product;
    }

    /** A terms version with the core fields only (schema version 1). */
    public static ProductTermsVersion terms(long id, long productId, int versionNumber, LocalDateTime from,
                                            LocalDateTime to, Integer minCreditScore, String maxLtv) {
        return terms(id, productId, versionNumber, 1, from, to, minCreditScore, maxLtv,
                "50000.00", "800000.00", ALL_OCCUPANCIES, null);
    }

    public static ProductTermsVersion terms(long id, long productId, int versionNumber, int schemaVersion,
                                            LocalDateTime from, LocalDateTime to, Integer minCreditScore,
                                            String maxLtv, String minLoan, String maxLoan, String occupancies,
                                            String attributesJson) {
        ProductTermsVersion version = new ProductTermsVersion(productId, versionNumber, schemaVersion,
                "test release", from, minCreditScore, new BigDecimal(maxLtv), new BigDecimal(minLoan),
                new BigDecimal(maxLoan), occupancies, attributesJson, from);
        ReflectionTestUtils.setField(version, "id", id);
        if (to != null) {
            version.closeAt(to);
        }
        return version;
    }

    public static ProductMarkupVersion markup(long id, long productId, int versionNumber, LocalDateTime from,
                                              LocalDateTime to, String points) {
        ProductMarkupVersion version = new ProductMarkupVersion(productId, versionNumber, "test markup", from,
                new BigDecimal(points), from);
        ReflectionTestUtils.setField(version, "id", id);
        if (to != null) {
            version.closeAt(to);
        }
        return version;
    }

    /** A decision with one suggested option, for tests that only care about the top-level figures. */
    public static QuoteDecision decision(String rate, String apr, String financed, String payment, String cash, String tier) {
        QuoteOption option = option(1L, "FANNIE_MAE", rate, payment, cash, "0.0000", null, true);
        return new QuoteDecision(new BigDecimal(rate), new BigDecimal(apr), new BigDecimal(financed),
                new BigDecimal(payment), new BigDecimal(cash), tier, List.of(option), 1L,
                "It is the only product this scenario qualifies for.", List.of(), NOW, null);
    }

    public static QuoteOption option(long productId, String investorCode, String rate, String payment, String cash,
                                     String markupPoints, String llpaPoints, boolean suggested) {
        BigDecimal loan = new BigDecimal("320000.00");
        BigDecimal markup = new BigDecimal(markupPoints);
        BigDecimal llpa = llpaPoints == null ? null : new BigDecimal(llpaPoints);
        return new QuoteOption(productId, investorCode, investorCode + " name", "AGENCY", "CONVENTIONAL", 30,
                investorCode + " Conventional 30", new BigDecimal(rate), new BigDecimal(rate).add(new BigDecimal("0.18")),
                new BigDecimal(payment), new BigDecimal(cash), new BigDecimal(rate), "RATE_SHEET", null, 100L + productId,
                200L + productId, 1, markup.signum() > 0 ? 300L + productId : null, markup,
                loan.multiply(markup).divide(new BigDecimal("100")).setScale(2, java.math.RoundingMode.HALF_UP),
                llpa, llpa == null ? null : loan.multiply(llpa).divide(new BigDecimal("100")).setScale(2, java.math.RoundingMode.HALF_UP),
                List.of(), List.of(), suggested);
    }
}
