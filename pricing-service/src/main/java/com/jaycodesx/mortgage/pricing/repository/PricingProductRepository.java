package com.jaycodesx.mortgage.pricing.repository;

import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PricingProductRepository extends JpaRepository<PricingProduct, Long> {

    /** Every active product for a program at a term: one per investor that buys it. */
    List<PricingProduct> findByProgramCodeAndTermYearsAndActiveTrueOrderByInvestorCode(String programCode, Integer termYears);

    List<PricingProduct> findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc(String programCode);

    List<PricingProduct> findByInvestorCodeAndActiveTrue(String investorCode);

    List<PricingProduct> findByActiveTrueOrderByProgramCodeAscTermYearsAscInvestorCodeAsc();

    Optional<PricingProduct> findByInvestorCodeAndProgramCodeAndTermYears(String investorCode, String programCode, Integer termYears);

    List<PricingProduct> findAllByOrderByInvestorCodeAscProgramCodeAscTermYearsAsc();
}
