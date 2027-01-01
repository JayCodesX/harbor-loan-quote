package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.dto.RateSheetEntryRequest;
import com.jaycodesx.mortgage.pricing.messaging.RateChangeEventPublisher;
import com.jaycodesx.mortgage.pricing.messaging.RateSheetActivatedPublisher;
import com.jaycodesx.mortgage.pricing.model.RateSheetEntry;
import com.jaycodesx.mortgage.pricing.model.RateSheetPublication;
import com.jaycodesx.mortgage.pricing.repository.RateSheetEntryRepository;
import com.jaycodesx.mortgage.pricing.repository.RateSheetPublicationRepository;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.Optional;

/**
 * Manages investor-published rate sheets per ADR-0019.
 *
 * <p>Rate sheets are immutable once published. A new investor publication supersedes
 * all currently ACTIVE sheets for the same investor — their status transitions to
 * SUPERSEDED. The previous records are retained permanently; they are never modified
 * beyond this status transition, and never deleted.
 *
 * <p>Every pricing result stores a {@code rate_sheet_id} so any quote can be reproduced
 * exactly, even months after the sheet was superseded. Use {@link #findById(Long)} to
 * retrieve a historical sheet for audit or dispute resolution.
 */
@Service
public class RateSheetService {

    /** Rates are percents. The column holds up to 9.9999. */
    private static final BigDecimal MIN_RATE = BigDecimal.ONE;
    private static final BigDecimal MAX_RATE = BigDecimal.TEN;

    private final RateSheetPublicationRepository publicationRepository;
    private final RateSheetEntryRepository entryRepository;
    private final PricingCacheService pricingCacheService;
    private final RateSheetActivatedPublisher activatedPublisher;
    private final RateChangeEventPublisher rateChangeEventPublisher;
    private final InvestorRepository investorRepository;
    private final PricingProductRepository productRepository;

    public RateSheetService(RateSheetPublicationRepository publicationRepository,
                             RateSheetEntryRepository entryRepository,
                             PricingCacheService pricingCacheService,
                             RateSheetActivatedPublisher activatedPublisher,
                             RateChangeEventPublisher rateChangeEventPublisher,
                             InvestorRepository investorRepository,
                             PricingProductRepository productRepository) {
        this.investorRepository = investorRepository;
        this.productRepository = productRepository;
        this.publicationRepository = publicationRepository;
        this.entryRepository = entryRepository;
        this.pricingCacheService = pricingCacheService;
        this.activatedPublisher = activatedPublisher;
        this.rateChangeEventPublisher = rateChangeEventPublisher;
    }

    /**
     * Publishes a new rate sheet for the given investor.
     *
     * <ol>
     *   <li>All currently ACTIVE sheets for {@code investorId} are transitioned to SUPERSEDED.</li>
     *   <li>A new {@link RateSheetPublication} is created with status ACTIVE.</li>
     *   <li>The provided entries are written as immutable {@link RateSheetEntry} records
     *       referencing the new publication.</li>
     * </ol>
     *
     * <p>The sheet must belong to a known, active investor and may list only products that
     * investor buys. A sheet prices its own investor's products and nothing else (ADR-0057), so
     * a row for any other product could never be used and is rejected as a mistake.
     *
     * @param investorId  the code of the investor publishing the sheet (e.g., "FANNIE_MAE")
     * @param effectiveAt the moment from which this sheet's rates are valid
     * @param expiresAt   the moment after which this sheet's rates are no longer valid
     * @param source      a human-readable identifier for this publication
     * @param entries     the rate/price ladder entries for this sheet
     * @return the newly created and persisted {@link RateSheetPublication}
     * @throws IllegalArgumentException if the investor is unknown or inactive, the window is
     *                                  not valid, or any row is not usable; the message lists
     *                                  every problem
     */
    @Transactional
    public RateSheetPublication publish(String investorId,
                                         LocalDateTime effectiveAt,
                                         LocalDateTime expiresAt,
                                         String source,
                                         List<RateSheetEntryRequest> entries) {
        String investorCode = investorId == null ? "" : investorId.trim().toUpperCase();
        validate(investorCode, effectiveAt, expiresAt, source, entries);
        investorId = investorCode;

        List<RateSheetPublication> active = publicationRepository
                .findByInvestorIdAndStatusOrderByEffectiveAtDesc(investorId, "ACTIVE");
        active.forEach(s -> s.setStatus("SUPERSEDED"));
        publicationRepository.saveAll(active);

        RateSheetPublication publication = new RateSheetPublication(investorId, effectiveAt, expiresAt, source);
        RateSheetPublication saved = publicationRepository.save(publication);

        List<RateSheetEntry> entryEntities = entries.stream()
                .map(e -> new RateSheetEntry(saved.getId(), e.productTermId().trim().toUpperCase(), e.rate(), e.price()))
                .toList();
        entryRepository.saveAll(entryEntities);

        // Cache eviction stays in-process and synchronous: the cache is shared Redis,
        // so one evictAll() clears it for every pricing-service instance. It is
        // deliberately NOT a Kafka consumer (ADR-0052) — that would be async
        // complexity the shared cache does not need.
        pricingCacheService.evictAll();

        // Two fan-out paths, each for its pattern (ADR-0050, ADR-0052):
        //   RabbitMQ  -> existing borrower-notification work-queue flow.
        //   Kafka     -> rate-change event stream for independent consumer groups
        //                (audit here; SSE push in notification-service).
        activatedPublisher.publish(saved);
        rateChangeEventPublisher.publish(saved);

        return saved;
    }

    private void validate(String investorCode, LocalDateTime effectiveAt, LocalDateTime expiresAt,
                          String source, List<RateSheetEntryRequest> entries) {
        List<String> problems = new ArrayList<>();
        Optional<Investor> investor = investorRepository.findByCode(investorCode);
        if (investorCode.isEmpty()) {
            problems.add("investorId is required");
        } else if (investor.isEmpty()) {
            problems.add("investor '" + investorCode + "' is not a known investor");
        } else if (!investor.get().isActive()) {
            problems.add("investor '" + investorCode + "' is not active");
        }
        if (effectiveAt == null || expiresAt == null) {
            problems.add("effectiveAt and expiresAt are required");
        } else if (!expiresAt.isAfter(effectiveAt)) {
            problems.add("expiresAt must be after effectiveAt");
        }
        if (source == null || source.isBlank()) {
            problems.add("source is required");
        }
        if (entries == null || entries.isEmpty()) {
            problems.add("at least one rate row is required");
        } else {
            Set<String> buys = investor.map(found -> productRepository.findByInvestorCodeAndActiveTrue(found.getCode()).stream()
                            .map(PricingProduct::productTermId)
                            .collect(Collectors.toCollection(TreeSet::new)))
                    .orElseGet(TreeSet::new);
            Set<String> notBought = new TreeSet<>();
            for (RateSheetEntryRequest entry : entries) {
                String productTermId = entry.productTermId() == null ? "" : entry.productTermId().trim().toUpperCase();
                if (productTermId.isEmpty()) {
                    problems.add("every row needs a productTermId such as CONVENTIONAL_30");
                } else if (investor.isPresent() && !buys.contains(productTermId)) {
                    notBought.add(productTermId);
                }
                if (entry.rate() == null || entry.rate().compareTo(MIN_RATE) < 0 || entry.rate().compareTo(MAX_RATE) >= 0) {
                    problems.add("rate " + entry.rate() + " for " + productTermId
                            + " must be a percent from 1 up to 10, for example 6.5000");
                }
                if (entry.price() == null) {
                    problems.add("every row needs a price in points");
                }
            }
            if (!notBought.isEmpty()) {
                problems.add(investorCode + " does not buy " + notBought + "; its products are " + buys);
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid rate sheet: " + String.join("; ", problems.stream().distinct().toList()));
        }
    }

    /**
     * Returns the currently ACTIVE rate sheet for the given investor, or empty if none exists.
     * This is the sheet used by the pricing engine for live quote calculations.
     */
    @Transactional(readOnly = true)
    public Optional<RateSheetPublication> findActive(String investorId) {
        return publicationRepository
                .findTopByInvestorIdAndStatusOrderByEffectiveAtDesc(investorId, "ACTIVE");
    }

    /**
     * Returns the rate sheet with the given ID, regardless of status.
     * Used for audit and quote reproducibility — a quote can be re-priced against the
     * exact rate sheet that was active at the time of calculation.
     */
    @Transactional(readOnly = true)
    public Optional<RateSheetPublication> findById(Long id) {
        return publicationRepository.findById(id);
    }

    /**
     * Returns all entries for the given rate sheet, ordered by product/term then rate ascending.
     */
    @Transactional(readOnly = true)
    public List<RateSheetEntry> findEntriesForSheet(Long rateSheetId) {
        return entryRepository.findByRateSheetIdOrderByProductTermIdAscRateAsc(rateSheetId);
    }
}
