package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.dto.InvestorAdminDto;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Manages investor records for the admin console (ADR-0057).
 *
 * <p>An investor's code is its permanent key and cannot be edited. Investors are deactivated,
 * not deleted: rate sheets and products keep referencing them, and a deactivated investor's
 * products simply stop being offered.
 */
@Service
public class InvestorAdminService {

    private final InvestorRepository investorRepository;
    private final PricingProductRepository productRepository;
    private final PricingCacheService pricingCacheService;

    public InvestorAdminService(InvestorRepository investorRepository,
                                PricingProductRepository productRepository,
                                PricingCacheService pricingCacheService) {
        this.investorRepository = investorRepository;
        this.productRepository = productRepository;
        this.pricingCacheService = pricingCacheService;
    }

    @Transactional(readOnly = true)
    public List<InvestorAdminDto> findAll() {
        Map<String, Long> productCounts = productRepository.findAll().stream()
                .collect(Collectors.groupingBy(PricingProduct::getInvestorCode, Collectors.counting()));
        return investorRepository.findAllByOrderByNameAsc().stream()
                .map(investor -> toDto(investor, productCounts.getOrDefault(investor.getCode(), 0L).intValue()))
                .toList();
    }

    @Transactional
    public InvestorAdminDto create(InvestorAdminDto request) {
        List<String> problems = new ArrayList<>();
        String code = request.code() == null ? "" : request.code().trim().toUpperCase();
        if (!code.matches("[A-Z0-9_]{2,50}")) {
            problems.add("code must be 2 to 50 letters, digits or underscores, for example FANNIE_MAE");
        } else if (investorRepository.findByCode(code).isPresent()) {
            problems.add("investor '" + code + "' already exists");
        }
        InvestorType type = parseType(request, problems);
        checkName(request, problems);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid investor: " + String.join("; ", problems));
        }
        Investor saved = investorRepository.save(
                new Investor(code, request.name().trim(), type, request.active() == null || request.active()));
        return toDto(saved, 0);
    }

    @Transactional
    public InvestorAdminDto update(Long id, InvestorAdminDto request) {
        Investor investor = investorRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Investor not found"));
        List<String> problems = new ArrayList<>();
        if (request.code() != null && !request.code().trim().equalsIgnoreCase(investor.getCode())) {
            problems.add("an investor's code cannot change");
        }
        InvestorType type = parseType(request, problems);
        checkName(request, problems);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid investor: " + String.join("; ", problems));
        }
        investor.setName(request.name().trim());
        investor.setInvestorType(type);
        if (request.active() != null) {
            investor.setActive(request.active());
        }
        Investor saved = investorRepository.save(investor);
        // Deactivating an investor takes its products out of live quotes.
        pricingCacheService.evictAll();
        return toDto(saved, (int) productRepository.findAll().stream()
                .filter(product -> saved.getCode().equals(product.getInvestorCode())).count());
    }

    private static void checkName(InvestorAdminDto request, List<String> problems) {
        if (request.name() == null || request.name().isBlank()) {
            problems.add("name is required");
        } else if (request.name().trim().length() > 120) {
            problems.add("name must be 120 characters or fewer");
        }
    }

    private static InvestorType parseType(InvestorAdminDto request, List<String> problems) {
        try {
            return InvestorType.valueOf(request.investorType() == null ? "" : request.investorType().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            problems.add("investorType must be one of " + Arrays.toString(InvestorType.values()));
            return null;
        }
    }

    private static InvestorAdminDto toDto(Investor investor, int productCount) {
        return new InvestorAdminDto(investor.getId(), investor.getCode(), investor.getName(),
                investor.getInvestorType().name(), investor.isActive(), productCount);
    }
}
