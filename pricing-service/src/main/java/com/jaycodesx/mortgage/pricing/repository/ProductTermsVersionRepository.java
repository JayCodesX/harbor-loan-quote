package com.jaycodesx.mortgage.pricing.repository;

import com.jaycodesx.mortgage.pricing.model.ProductTermsVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * Terms versions are written once and closed once. Nothing here deletes: a version that priced
 * a quote has to stay readable for as long as the quote does.
 */
public interface ProductTermsVersionRepository extends JpaRepository<ProductTermsVersion, Long> {

    List<ProductTermsVersion> findByProductIdOrderByEffectiveFromAsc(Long productId);

    List<ProductTermsVersion> findByProductIdInOrderByEffectiveFromAsc(Collection<Long> productIds);

    boolean existsByProductId(Long productId);
}
