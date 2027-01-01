package com.jaycodesx.mortgage.pricing.controller;

import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenValidator;
import com.jaycodesx.mortgage.pricing.dto.PricingProductAdminRequestDto;
import com.jaycodesx.mortgage.pricing.dto.PricingProductAdminResponseDto;
import com.jaycodesx.mortgage.pricing.dto.ProductMarkupRequestDto;
import com.jaycodesx.mortgage.pricing.dto.ProductMarkupVersionDto;
import com.jaycodesx.mortgage.pricing.dto.ProductTermsRequestDto;
import com.jaycodesx.mortgage.pricing.dto.ProductTermsVersionDto;
import com.jaycodesx.mortgage.pricing.service.PricingProductAdminService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Admin endpoints for the product catalog.
 *
 * <p>There is no delete. A product is deactivated through an update, and its terms and markup
 * change by posting a new version, so nothing a past quote refers to ever disappears.
 */
@RestController
@RequestMapping("/internal/admin/products")
public class PricingProductAdminController {

    private final PricingProductAdminService pricingProductAdminService;
    private final ServiceTokenValidator serviceTokenValidator;

    public PricingProductAdminController(
            PricingProductAdminService pricingProductAdminService,
            ServiceTokenValidator serviceTokenValidator
    ) {
        this.pricingProductAdminService = pricingProductAdminService;
        this.serviceTokenValidator = serviceTokenValidator;
    }

    @GetMapping
    public ResponseEntity<List<PricingProductAdminResponseDto>> getProducts(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.ok(pricingProductAdminService.findAll());
    }

    @PostMapping
    public ResponseEntity<PricingProductAdminResponseDto> createProduct(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody PricingProductAdminRequestDto request
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(AdminRequests.call(() -> pricingProductAdminService.create(request)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PricingProductAdminResponseDto> updateProduct(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody PricingProductAdminRequestDto request
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.ok(AdminRequests.call(() -> pricingProductAdminService.update(id, request)));
    }

    @GetMapping("/{id}/terms-versions")
    public ResponseEntity<List<ProductTermsVersionDto>> getTermsVersions(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.ok(AdminRequests.call(() -> pricingProductAdminService.termsHistory(id)));
    }

    @PostMapping("/{id}/terms-versions")
    public ResponseEntity<ProductTermsVersionDto> createTermsVersion(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody ProductTermsRequestDto request
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(AdminRequests.call(() -> pricingProductAdminService.createTermsVersion(id, request)));
    }

    @GetMapping("/{id}/markup-versions")
    public ResponseEntity<List<ProductMarkupVersionDto>> getMarkupVersions(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.ok(AdminRequests.call(() -> pricingProductAdminService.markupHistory(id)));
    }

    @PostMapping("/{id}/markup-versions")
    public ResponseEntity<ProductMarkupVersionDto> createMarkupVersion(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody ProductMarkupRequestDto request
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(AdminRequests.call(() -> pricingProductAdminService.createMarkupVersion(id, request)));
    }
}
