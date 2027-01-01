package com.jaycodesx.mortgage.borrower.controller;

import com.jaycodesx.mortgage.borrower.dto.BorrowerCreateRequestDto;
import com.jaycodesx.mortgage.borrower.model.Borrower;
import com.jaycodesx.mortgage.borrower.service.BorrowerService;
import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.function.Supplier;

@RestController
@RequestMapping("/borrowers")
public class BorrowerController {

    private final BorrowerService borrowerService;
    private final UserTokenAuthorizationService userTokenAuthorizationService;

    public BorrowerController(
            BorrowerService borrowerService,
            UserTokenAuthorizationService userTokenAuthorizationService
    ) {
        this.borrowerService = borrowerService;
        this.userTokenAuthorizationService = userTokenAuthorizationService;
    }

    @PostMapping
    public ResponseEntity<?> createBorrower(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @Valid @RequestBody BorrowerCreateRequestDto request
    ) {
        return staffOnly(authorizationHeader,
                () -> ResponseEntity.status(HttpStatus.CREATED).body(borrowerService.createBorrower(request)));
    }

    @GetMapping
    public ResponseEntity<?> listBorrowers(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader
    ) {
        return staffOnly(authorizationHeader, () -> ResponseEntity.ok(borrowerService.findAll()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getBorrowerById(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @PathVariable Long id
    ) {
        return staffOnly(authorizationHeader, () -> borrowerService.findById(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build()));
    }

    /**
     * Borrower records hold names, emails and credit scores, and their ids are sequential. They
     * are staff data: every endpoint here needs an admin token. No token or a bad one is 401,
     * a valid token without the admin role is 403, and the service is not touched in either case.
     */
    private ResponseEntity<?> staffOnly(String authorizationHeader, Supplier<ResponseEntity<?>> action) {
        try {
            userTokenAuthorizationService.requireAdminUser(authorizationHeader);
        } catch (IllegalArgumentException ex) {
            HttpStatus status = "Admin role required".equals(ex.getMessage()) ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED;
            return ResponseEntity.status(status).body(ex.getMessage());
        }
        return action.get();
    }
}
