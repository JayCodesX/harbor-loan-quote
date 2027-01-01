package com.jaycodesx.mortgage.pricing.repository;

import com.jaycodesx.mortgage.pricing.model.ProductMarkupVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/** Markup versions follow the same write-once, close-once rule as terms versions. */
public interface ProductMarkupVersionRepository extends JpaRepository<ProductMarkupVersion, Long> {

    List<ProductMarkupVersion> findByProductIdOrderByEffectiveFromAsc(Long productId);

    List<ProductMarkupVersion> findByProductIdInOrderByEffectiveFromAsc(Collection<Long> productIds);

    boolean existsByProductId(Long productId);
}
