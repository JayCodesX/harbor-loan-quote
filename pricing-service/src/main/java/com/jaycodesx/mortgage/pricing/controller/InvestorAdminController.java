package com.jaycodesx.mortgage.pricing.controller;

import com.jaycodesx.mortgage.infrastructure.security.ServiceTokenValidator;
import com.jaycodesx.mortgage.pricing.dto.InvestorAdminDto;
import com.jaycodesx.mortgage.pricing.service.InvestorAdminService;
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

@RestController
@RequestMapping("/internal/admin/investors")
public class InvestorAdminController {

    private final InvestorAdminService investorAdminService;
    private final ServiceTokenValidator serviceTokenValidator;

    public InvestorAdminController(InvestorAdminService investorAdminService,
                                   ServiceTokenValidator serviceTokenValidator) {
        this.investorAdminService = investorAdminService;
        this.serviceTokenValidator = serviceTokenValidator;
    }

    @GetMapping
    public ResponseEntity<List<InvestorAdminDto>> getInvestors(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.ok(investorAdminService.findAll());
    }

    @PostMapping
    public ResponseEntity<InvestorAdminDto> createInvestor(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody InvestorAdminDto request
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(AdminRequests.call(() -> investorAdminService.create(request)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<InvestorAdminDto> updateInvestor(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id,
            @RequestBody InvestorAdminDto request
    ) {
        serviceTokenValidator.validatePricingTokenHeader(authorizationHeader);
        return ResponseEntity.ok(AdminRequests.call(() -> investorAdminService.update(id, request)));
    }
}
