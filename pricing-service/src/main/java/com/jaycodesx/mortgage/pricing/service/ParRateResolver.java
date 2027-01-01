package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.RateSheetEntry;
import com.jaycodesx.mortgage.pricing.model.RateSheetPublication;
import com.jaycodesx.mortgage.pricing.repository.RateSheetEntryRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetPublicationRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Finds the rate a product starts from: the par row of its own investor's rate sheet (ADR-0057).
 *
 * <p>Rate sheets never compete with each other. A product is priced from the sheet of the
 * investor that buys it and from no other. The sheet has to be the investor's ACTIVE one, in
 * effect and not expired at the moment of pricing. The par row is the row priced at zero
 * points; if the ladder has no exact zero, the row closest to zero is used, and the lower rate
 * wins a tie.
 *
 * <p>When the investor has no usable sheet, or the sheet has no row for the product, the
 * product's base rate is used and the result says why.
 */
@Service
public class ParRateResolver {

    public static final String RATE_SHEET = "RATE_SHEET";
    public static final String BASE_RATE = "BASE_RATE";

    private static final String ACTIVE = "ACTIVE";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a");

    private final RateSheetPublicationRepository publicationRepository;
    private final RateSheetEntryRepository entryRepository;

    public ParRateResolver(RateSheetPublicationRepository publicationRepository,
                           RateSheetEntryRepository entryRepository) {
        this.publicationRepository = publicationRepository;
        this.entryRepository = entryRepository;
    }

    /**
     * @param rate        the starting rate, as a percent
     * @param source      {@link #RATE_SHEET} or {@link #BASE_RATE}
     * @param note        why the base rate was used; null when the rate came from a sheet
     * @param rateSheetId the sheet that supplied the rate; null when the base rate was used
     * @param changesAt   the next moment this answer can change on its own: the sheet's expiry,
     *                    or the start of a sheet that is not in effect yet; null if none is known
     */
    public record ParRate(BigDecimal rate, String source, String note, Long rateSheetId, LocalDateTime changesAt) {
    }

    public ParRate resolve(Investor investor, PricingProduct product, LocalDateTime at) {
        Optional<RateSheetPublication> active = publicationRepository
                .findTopByInvestorIdAndStatusOrderByEffectiveAtDesc(investor.getCode(), ACTIVE);
        if (active.isEmpty()) {
            return baseRate(product, investor.getName() + " has no active rate sheet.", null);
        }
        RateSheetPublication sheet = active.get();
        if (at.isBefore(sheet.getEffectiveAt())) {
            return baseRate(product, investor.getName() + "'s rate sheet does not take effect until "
                    + sheet.getEffectiveAt().format(WHEN) + ".", sheet.getEffectiveAt());
        }
        if (!at.isBefore(sheet.getExpiresAt())) {
            return baseRate(product, investor.getName() + "'s latest rate sheet expired on "
                    + sheet.getExpiresAt().format(WHEN) + ".", null);
        }

        List<RateSheetEntry> ladder = entryRepository
                .findByRateSheetIdAndProductTermIdOrderByRateAsc(sheet.getId(), product.productTermId());
        Optional<RateSheetEntry> par = parRow(ladder);
        if (par.isEmpty()) {
            return baseRate(product, investor.getName() + "'s rate sheet has no row for "
                    + product.productTermId() + ".", sheet.getExpiresAt());
        }
        return new ParRate(par.get().getRate().setScale(4, RoundingMode.HALF_UP),
                RATE_SHEET, null, sheet.getId(), sheet.getExpiresAt());
    }

    /** The row priced closest to zero points. On a tie, the lower rate. */
    static Optional<RateSheetEntry> parRow(List<RateSheetEntry> ladder) {
        return ladder.stream()
                .min(Comparator.comparing((RateSheetEntry row) -> row.getPrice().abs())
                        .thenComparing(RateSheetEntry::getRate));
    }

    private ParRate baseRate(PricingProduct product, String why, LocalDateTime changesAt) {
        return new ParRate(product.getBaseRate().setScale(4, RoundingMode.HALF_UP),
                BASE_RATE, why + " Priced from the product's base rate.", null, changesAt);
    }
}
