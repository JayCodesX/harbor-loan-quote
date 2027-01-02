package com.jaycodesx.mortgage.pricing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.pricing.dto.PricingProductAdminRequestDto;
import com.jaycodesx.mortgage.pricing.dto.PricingProductAdminResponseDto;
import com.jaycodesx.mortgage.pricing.dto.ProductMarkupRequestDto;
import com.jaycodesx.mortgage.pricing.dto.ProductMarkupVersionDto;
import com.jaycodesx.mortgage.pricing.dto.ProductTermsRequestDto;
import com.jaycodesx.mortgage.pricing.dto.ProductTermsVersionDto;
import com.jaycodesx.mortgage.pricing.model.EffectiveDated;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.terms.ProductTerms;
import com.jaycodesx.mortgage.pricing.terms.ProductVersionService;
import com.jaycodesx.mortgage.pricing.terms.TermsAttribute;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The admin console's view of the product catalog.
 *
 * <p>A product's identity (investor, program, term) is fixed at creation. Its name, base rate
 * and active flag are edited in place. Its terms and its markup are never edited: saving a
 * change writes a new version through {@link ProductVersionService}. Products are deactivated,
 * not deleted, so every past quote can still name the product that priced it.
 */
@Service
public class PricingProductAdminService {

    private final PricingProductRepository pricingProductRepository;
    private final InvestorRepository investorRepository;
    private final ProductVersionService productVersionService;
    private final PricingCacheService pricingCacheService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PricingProductAdminService(PricingProductRepository pricingProductRepository,
                                      InvestorRepository investorRepository,
                                      ProductVersionService productVersionService,
                                      PricingCacheService pricingCacheService,
                                      ObjectMapper objectMapper,
                                      Clock clock) {
        this.pricingProductRepository = pricingProductRepository;
        this.investorRepository = investorRepository;
        this.productVersionService = productVersionService;
        this.pricingCacheService = pricingCacheService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PricingProductAdminResponseDto> findAll() {
        Map<String, Investor> investors = investorRepository.findAll().stream()
                .collect(Collectors.toMap(Investor::getCode, Function.identity()));
        return pricingProductRepository.findAllByOrderByInvestorCodeAscProgramCodeAscTermYearsAsc().stream()
                .map(product -> toResponse(product, investors.get(product.getInvestorCode())))
                .toList();
    }

    @Transactional
    public PricingProductAdminResponseDto create(PricingProductAdminRequestDto request) {
        List<String> problems = new ArrayList<>();
        String investorCode = normalize(request.investorCode());
        String programCode = normalize(request.programCode());
        Investor investor = investorRepository.findByCode(investorCode).orElse(null);
        if (investor == null) {
            problems.add("investorCode '" + investorCode + "' is not a known investor");
        }
        if (programCode.isEmpty() || !programCode.matches("[A-Z0-9_]{2,40}")) {
            problems.add("programCode must be 2 to 40 letters, digits or underscores");
        }
        if (request.termYears() == null || request.termYears() < 1 || request.termYears() > 40) {
            problems.add("termYears must be between 1 and 40");
        }
        problems.addAll(editableProblems(request));
        if (request.terms() == null) {
            problems.add("terms are required: a product cannot be offered without eligibility terms");
        }
        if (problems.isEmpty() && pricingProductRepository
                .findByInvestorCodeAndProgramCodeAndTermYears(investorCode, programCode, request.termYears()).isPresent()) {
            problems.add(investorCode + " already has a " + programCode + " " + request.termYears() + " year product");
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid product: " + String.join("; ", problems));
        }

        PricingProduct product = new PricingProduct();
        product.setInvestorCode(investorCode);
        product.setProgramCode(programCode);
        product.setTermYears(request.termYears());
        product.setProductName(request.productName().trim());
        product.setBaseRate(request.baseRate());
        product.setActive(request.active() == null || request.active());
        PricingProduct saved = pricingProductRepository.save(product);

        productVersionService.createTermsVersion(saved.getId(), toInput(request.terms()));
        if (request.markupPoints() != null && request.markupPoints().signum() > 0) {
            productVersionService.createMarkupVersion(saved.getId(),
                    new ProductVersionService.MarkupInput(null, "Initial markup", request.markupPoints()));
        }
        pricingCacheService.evictAll();
        return toResponse(saved, investor);
    }

    @Transactional
    public PricingProductAdminResponseDto update(Long id, PricingProductAdminRequestDto request) {
        PricingProduct product = requireProduct(id);
        List<String> problems = new ArrayList<>(editableProblems(request));
        if (request.investorCode() != null && !normalize(request.investorCode()).equals(product.getInvestorCode())
                || request.programCode() != null && !normalize(request.programCode()).equals(product.getProgramCode())
                || request.termYears() != null && !request.termYears().equals(product.getTermYears())) {
            problems.add("a product's investor, program and term cannot change; create a new product");
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid product: " + String.join("; ", problems));
        }
        product.setProductName(request.productName().trim());
        product.setBaseRate(request.baseRate());
        if (request.active() != null) {
            product.setActive(request.active());
        }
        PricingProduct saved = pricingProductRepository.save(product);
        // The base rate and the active flag both feed live pricing.
        pricingCacheService.evictAll();
        return toResponse(saved, investorRepository.findByCode(saved.getInvestorCode()).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<ProductTermsVersionDto> termsHistory(Long productId) {
        requireProduct(productId);
        LocalDateTime now = LocalDateTime.now(clock);
        return productVersionService.termsHistory(productId).stream()
                .sorted(Comparator.comparing(ProductTermsVersion::getEffectiveFrom).reversed())
                .map(version -> toDto(version, now))
                .toList();
    }

    @Transactional
    public ProductTermsVersionDto createTermsVersion(Long productId, ProductTermsRequestDto request) {
        return toDto(productVersionService.createTermsVersion(productId, toInput(request)), LocalDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public List<ProductMarkupVersionDto> markupHistory(Long productId) {
        requireProduct(productId);
        LocalDateTime now = LocalDateTime.now(clock);
        return productVersionService.markupHistory(productId).stream()
                .sorted(Comparator.comparing(ProductMarkupVersion::getEffectiveFrom).reversed())
                .map(version -> toDto(version, now))
                .toList();
    }

    @Transactional
    public ProductMarkupVersionDto createMarkupVersion(Long productId, ProductMarkupRequestDto request) {
        return toDto(productVersionService.createMarkupVersion(productId,
                        new ProductVersionService.MarkupInput(request.effectiveFrom(), request.releaseLabel(), request.markupPoints())),
                LocalDateTime.now(clock));
    }

    private PricingProduct requireProduct(Long id) {
        return pricingProductRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Pricing product not found"));
    }

    private List<String> editableProblems(PricingProductAdminRequestDto request) {
        List<String> problems = new ArrayList<>();
        if (request.productName() == null || request.productName().isBlank()) {
            problems.add("productName is required");
        } else if (request.productName().trim().length() > 80) {
            problems.add("productName must be 80 characters or fewer");
        }
        if (request.baseRate() == null || request.baseRate().compareTo(BigDecimal.ONE) < 0
                || request.baseRate().compareTo(new BigDecimal("25")) > 0) {
            problems.add("baseRate must be a percent from 1 to 25, for example 6.5000");
        }
        return problems;
    }

    private ProductVersionService.TermsInput toInput(ProductTermsRequestDto terms) {
        if (terms == null) {
            throw new IllegalArgumentException("Invalid product terms: terms are required");
        }
        return new ProductVersionService.TermsInput(terms.effectiveFrom(), terms.releaseLabel(),
                terms.minCreditScore(), terms.maxLtv(), terms.minLoanAmount(), terms.maxLoanAmount(),
                terms.occupancies(), terms.attributes());
    }

    private PricingProductAdminResponseDto toResponse(PricingProduct product, Investor investor) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<ProductTermsVersion> terms = productVersionService.termsHistory(product.getId());
        List<ProductMarkupVersion> markup = productVersionService.markupHistory(product.getId());
        return new PricingProductAdminResponseDto(
                product.getId(),
                product.getInvestorCode(),
                investor == null ? product.getInvestorCode() : investor.getName(),
                product.getProgramCode(),
                product.getTermYears(),
                product.productTermId(),
                product.getProductName(),
                product.getBaseRate(),
                product.isActive(),
                ProductVersionService.inEffect(terms, now).map(version -> toDto(version, now)).orElse(null),
                ProductVersionService.inEffect(markup, now).map(version -> toDto(version, now)).orElse(null),
                terms.size(),
                markup.size()
        );
    }

    private ProductTermsVersionDto toDto(ProductTermsVersion version, LocalDateTime now) {
        ProductTerms resolved = ProductTerms.from(version, objectMapper);
        Map<String, Object> stored = ProductTerms.readAttributes(version, objectMapper);
        Map<String, Object> attributes = new LinkedHashMap<>();
        List<String> notInThisVersion = new ArrayList<>();
        for (TermsAttribute attribute : TermsAttribute.values()) {
            if (attribute.existsIn(version.getSchemaVersion())) {
                Object value = stored.get(attribute.key());
                attributes.put(attribute.key(), value != null ? value : attribute.defaultValue());
            } else {
                attributes.put(attribute.key(), attribute.defaultValue());
                notInThisVersion.add(attribute.key());
            }
        }
        return new ProductTermsVersionDto(
                version.getId(),
                version.getProductId(),
                version.getVersionNumber(),
                version.getSchemaVersion(),
                version.getReleaseLabel(),
                version.getEffectiveFrom(),
                version.getEffectiveTo(),
                status(version, now),
                resolved.minCreditScore(),
                resolved.maxLtv(),
                resolved.minLoanAmount(),
                resolved.maxLoanAmount(),
                resolved.occupancies(),
                attributes,
                notInThisVersion,
                version.getCreatedAt()
        );
    }

    private ProductMarkupVersionDto toDto(ProductMarkupVersion version, LocalDateTime now) {
        return new ProductMarkupVersionDto(
                version.getId(),
                version.getProductId(),
                version.getVersionNumber(),
                version.getReleaseLabel(),
                version.getEffectiveFrom(),
                version.getEffectiveTo(),
                status(version, now),
                version.getMarkupPoints(),
                version.getCreatedAt()
        );
    }

    static String status(EffectiveDated version, LocalDateTime now) {
        if (now.isBefore(version.getEffectiveFrom())) {
            return "SCHEDULED";
        }
        return version.isInEffectAt(now) ? "IN_EFFECT" : "CLOSED";
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }
}
