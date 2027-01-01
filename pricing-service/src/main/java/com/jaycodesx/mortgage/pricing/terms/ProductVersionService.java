package com.jaycodesx.mortgage.pricing.terms;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.model.EffectiveDated;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductMarkupVersionRepository;
import com.jaycodesx.mortgage.pricing.repository.ProductTermsVersionRepository;
import com.jaycodesx.mortgage.pricing.service.PricingCacheService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads and writes the two version histories a product has: its terms and its markup (ADR-0058).
 *
 * <p>Both histories follow the same rules.
 * <ul>
 *   <li>A version is in effect from its {@code effectiveFrom} up to, but not including, its
 *       {@code effectiveTo}.</li>
 *   <li>A change is a new version. Nothing is edited in place.</li>
 *   <li>A new version starts after every version the product already has, and not in the past,
 *       so what was in effect at any earlier moment never changes. It may start in the future.</li>
 *   <li>Writing a version closes the one before it at the same instant, so windows never
 *       overlap and never leave a gap.</li>
 * </ul>
 */
@Service
public class ProductVersionService {

    public static final List<String> KNOWN_OCCUPANCIES = List.of("PRIMARY_RESIDENCE", "SECOND_HOME", "INVESTMENT");

    private final ProductTermsVersionRepository termsRepository;
    private final ProductMarkupVersionRepository markupRepository;
    private final PricingProductRepository productRepository;
    private final PricingCacheService pricingCacheService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ProductVersionService(ProductTermsVersionRepository termsRepository,
                                 ProductMarkupVersionRepository markupRepository,
                                 PricingProductRepository productRepository,
                                 PricingCacheService pricingCacheService,
                                 ObjectMapper objectMapper,
                                 Clock clock) {
        this.termsRepository = termsRepository;
        this.markupRepository = markupRepository;
        this.productRepository = productRepository;
        this.pricingCacheService = pricingCacheService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** The version whose window contains {@code at}, if any. */
    public static <V extends EffectiveDated> Optional<V> inEffect(List<V> versions, LocalDateTime at) {
        return versions.stream().filter(version -> version.isInEffectAt(at)).findFirst();
    }

    /** When the next version after {@code at} starts, if one is already scheduled. */
    public static <V extends EffectiveDated> Optional<LocalDateTime> nextStartAfter(List<V> versions, LocalDateTime at) {
        return versions.stream()
                .map(EffectiveDated::getEffectiveFrom)
                .filter(start -> start.isAfter(at))
                .min(Comparator.naturalOrder());
    }

    @Transactional(readOnly = true)
    public Optional<ProductTermsVersion> termsInEffect(Long productId, LocalDateTime at) {
        return inEffect(termsRepository.findByProductIdOrderByEffectiveFromAsc(productId), at);
    }

    @Transactional(readOnly = true)
    public Optional<ProductMarkupVersion> markupInEffect(Long productId, LocalDateTime at) {
        return inEffect(markupRepository.findByProductIdOrderByEffectiveFromAsc(productId), at);
    }

    @Transactional(readOnly = true)
    public List<ProductTermsVersion> termsHistory(Long productId) {
        return termsRepository.findByProductIdOrderByEffectiveFromAsc(productId);
    }

    @Transactional(readOnly = true)
    public List<ProductMarkupVersion> markupHistory(Long productId) {
        return markupRepository.findByProductIdOrderByEffectiveFromAsc(productId);
    }

    /**
     * Writes a new terms version for the product and closes the one before it.
     *
     * @throws IllegalArgumentException if the product is unknown, the terms are not valid, or the
     *                                  effective time is in the past or not after the latest version
     */
    @Transactional
    public ProductTermsVersion createTermsVersion(Long productId, TermsInput input) {
        requireProduct(productId);
        List<String> problems = new ArrayList<>(input.problems());
        List<ProductTermsVersion> history = termsRepository.findByProductIdOrderByEffectiveFromAsc(productId);
        LocalDateTime now = now();
        LocalDateTime effectiveFrom = resolveEffectiveFrom(input.effectiveFrom(), now, history, problems);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid product terms: " + String.join("; ", problems));
        }

        closePrevious(history, effectiveFrom);
        termsRepository.saveAll(history);

        ProductTermsVersion saved = termsRepository.save(new ProductTermsVersion(
                productId,
                history.size() + 1,
                TermsAttribute.CURRENT_SCHEMA_VERSION,
                blankToNull(input.releaseLabel()),
                effectiveFrom,
                input.minCreditScore(),
                input.maxLtv(),
                input.minLoanAmount(),
                input.maxLoanAmount(),
                String.join(",", input.normalizedOccupancies()),
                writeAttributes(input.attributes()),
                now
        ));
        // Terms decide which products a quote can offer. Clear cached decisions now; a version
        // dated in the future is also covered when it arrives, because a decision is never
        // cached past the next scheduled change (see QuotePricingService).
        pricingCacheService.evictAll();
        return saved;
    }

    /**
     * Writes a new markup version for the product and closes the one before it.
     *
     * @throws IllegalArgumentException if the product is unknown, the markup is not valid, or the
     *                                  effective time is in the past or not after the latest version
     */
    @Transactional
    public ProductMarkupVersion createMarkupVersion(Long productId, MarkupInput input) {
        requireProduct(productId);
        List<String> problems = new ArrayList<>();
        if (input.markupPoints() == null) {
            problems.add("markupPoints is required");
        } else if (input.markupPoints().signum() < 0 || input.markupPoints().compareTo(new BigDecimal("5")) > 0) {
            problems.add("markupPoints must be between 0 and 5");
        }
        List<ProductMarkupVersion> history = markupRepository.findByProductIdOrderByEffectiveFromAsc(productId);
        LocalDateTime now = now();
        LocalDateTime effectiveFrom = resolveEffectiveFrom(input.effectiveFrom(), now, history, problems);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid product markup: " + String.join("; ", problems));
        }

        closePrevious(history, effectiveFrom);
        markupRepository.saveAll(history);

        ProductMarkupVersion saved = markupRepository.save(new ProductMarkupVersion(
                productId,
                history.size() + 1,
                blankToNull(input.releaseLabel()),
                effectiveFrom,
                input.markupPoints(),
                now
        ));
        pricingCacheService.evictAll();
        return saved;
    }

    private void requireProduct(Long productId) {
        if (!productRepository.existsById(productId)) {
            throw new IllegalArgumentException("Pricing product not found");
        }
    }

    private LocalDateTime now() {
        // The database keeps microseconds. Truncate here so a stored time reads back equal.
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private <V extends EffectiveDated> LocalDateTime resolveEffectiveFrom(LocalDateTime requested, LocalDateTime now,
                                                                         List<V> history, List<String> problems) {
        LocalDateTime effectiveFrom = requested == null ? now : requested.truncatedTo(ChronoUnit.MICROS);
        if (effectiveFrom.isBefore(now)) {
            problems.add("effectiveFrom cannot be in the past; leave it empty to take effect now");
        }
        if (!history.isEmpty()) {
            LocalDateTime latestStart = history.get(history.size() - 1).getEffectiveFrom();
            if (!effectiveFrom.isAfter(latestStart)) {
                problems.add("effectiveFrom must be after the latest version, which starts " + latestStart);
            }
        }
        return effectiveFrom;
    }

    private <V extends EffectiveDated> void closePrevious(List<V> history, LocalDateTime effectiveFrom) {
        if (history.isEmpty()) {
            return;
        }
        V previous = history.get(history.size() - 1);
        if (previous instanceof ProductTermsVersion terms) {
            terms.closeAt(effectiveFrom);
        } else if (previous instanceof ProductMarkupVersion markup) {
            markup.closeAt(effectiveFrom);
        }
    }

    private String writeAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return null;
        }
        Map<String, Object> ordered = new LinkedHashMap<>();
        for (TermsAttribute attribute : TermsAttribute.values()) {
            Object value = attributes.get(attribute.key());
            if (value != null) {
                ordered.put(attribute.key(), value);
            }
        }
        if (ordered.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(ordered);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to write the terms attributes document", ex);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * The terms for a new version.
     *
     * @param effectiveFrom when the version takes effect; null means now
     * @param attributes    fields beyond the core columns, keyed as {@link TermsAttribute#key()}
     */
    public record TermsInput(
            LocalDateTime effectiveFrom,
            String releaseLabel,
            Integer minCreditScore,
            BigDecimal maxLtv,
            BigDecimal minLoanAmount,
            BigDecimal maxLoanAmount,
            List<String> occupancies,
            Map<String, Object> attributes
    ) {

        List<String> normalizedOccupancies() {
            if (occupancies == null) {
                return List.of();
            }
            return occupancies.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .map(value -> value.trim().toUpperCase())
                    .distinct()
                    .toList();
        }

        List<String> problems() {
            List<String> problems = new ArrayList<>();
            if (minCreditScore != null && (minCreditScore < 300 || minCreditScore > 850)) {
                problems.add("minCreditScore must be between 300 and 850");
            }
            if (maxLtv == null || maxLtv.signum() <= 0 || maxLtv.compareTo(new BigDecimal("125")) > 0) {
                problems.add("maxLtv must be a percent greater than 0 and at most 125");
            }
            if (minLoanAmount == null || minLoanAmount.signum() < 0) {
                problems.add("minLoanAmount must be 0 or more");
            }
            if (maxLoanAmount == null || maxLoanAmount.signum() <= 0) {
                problems.add("maxLoanAmount must be greater than 0");
            } else if (minLoanAmount != null && maxLoanAmount.compareTo(minLoanAmount) < 0) {
                problems.add("maxLoanAmount must not be below minLoanAmount");
            }
            List<String> normalized = normalizedOccupancies();
            if (normalized.isEmpty()) {
                problems.add("occupancies must name at least one of " + KNOWN_OCCUPANCIES);
            }
            normalized.stream()
                    .filter(value -> !KNOWN_OCCUPANCIES.contains(value))
                    .forEach(value -> problems.add("occupancy '" + value + "' is not one of " + KNOWN_OCCUPANCIES));
            if (attributes != null) {
                attributes.forEach((key, value) -> {
                    TermsAttribute attribute = TermsAttribute.forKey(key);
                    if (attribute == null) {
                        problems.add("'" + key + "' is not a known terms field");
                        return;
                    }
                    String problem = attribute.problemWith(value);
                    if (problem != null) {
                        problems.add(problem);
                    }
                });
            }
            return problems;
        }
    }

    /**
     * The markup for a new version.
     *
     * @param effectiveFrom when the version takes effect; null means now
     */
    public record MarkupInput(
            LocalDateTime effectiveFrom,
            String releaseLabel,
            BigDecimal markupPoints
    ) {
    }
}
