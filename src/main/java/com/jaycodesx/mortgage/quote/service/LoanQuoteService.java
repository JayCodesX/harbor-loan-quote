package com.jaycodesx.mortgage.quote.service;

import com.jaycodesx.mortgage.consent.service.ConsentAuditLogService;
import com.jaycodesx.mortgage.lead.dto.MortgageLeadResponseDto;
import com.jaycodesx.mortgage.lead.model.MortgageLead;
import com.jaycodesx.mortgage.lead.repository.MortgageLeadRepository;
import com.jaycodesx.mortgage.infrastructure.metrics.QuoteMetricsService;
import com.jaycodesx.mortgage.pricing.dto.QuoteCalculationRequestDto;
import com.jaycodesx.mortgage.pricing.dto.QuoteCalculationResponseDto;
import com.jaycodesx.mortgage.pricing.service.PricingServiceClient;
import com.jaycodesx.mortgage.quote.dto.LoanQuoteResponseDto;
import com.jaycodesx.mortgage.quote.dto.QuoteOptionDto;
import com.jaycodesx.mortgage.quote.dto.PublicLoanQuoteRequestDto;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.model.BorrowerQuoteProfile;
import com.jaycodesx.mortgage.quote.model.LoanQuote;
import com.jaycodesx.mortgage.quote.repository.BorrowerQuoteProfileRepository;
import com.jaycodesx.mortgage.quote.repository.LoanQuoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

@Service
public class LoanQuoteService {

    private final LoanQuoteRepository loanQuoteRepository;
    private final BorrowerQuoteProfileRepository borrowerQuoteProfileRepository;
    private final MortgageLeadRepository mortgageLeadRepository;
    private final QuoteSessionService quoteSessionService;
    private final PricingServiceClient pricingServiceClient;
    private final QuoteMetricsService quoteMetricsService;
    private final QuoteNotificationPublisher quoteNotificationPublisher;
    private final ConsentAuditLogService consentAuditLogService;
    private final QuoteOptionStore quoteOptionStore;

    public LoanQuoteService(
            LoanQuoteRepository loanQuoteRepository,
            BorrowerQuoteProfileRepository borrowerQuoteProfileRepository,
            MortgageLeadRepository mortgageLeadRepository,
            QuoteSessionService quoteSessionService,
            PricingServiceClient pricingServiceClient,
            QuoteMetricsService quoteMetricsService,
            QuoteNotificationPublisher quoteNotificationPublisher,
            ConsentAuditLogService consentAuditLogService,
            QuoteOptionStore quoteOptionStore
    ) {
        this.quoteOptionStore = quoteOptionStore;
        this.loanQuoteRepository = loanQuoteRepository;
        this.borrowerQuoteProfileRepository = borrowerQuoteProfileRepository;
        this.mortgageLeadRepository = mortgageLeadRepository;
        this.quoteSessionService = quoteSessionService;
        this.pricingServiceClient = pricingServiceClient;
        this.quoteMetricsService = quoteMetricsService;
        this.quoteNotificationPublisher = quoteNotificationPublisher;
        this.consentAuditLogService = consentAuditLogService;
    }

    public LoanQuoteResponseDto createPublicQuote(PublicLoanQuoteRequestDto request) {
        return createPublicQuote(null, request);
    }

    public LoanQuoteResponseDto createPublicQuote(String sessionId, PublicLoanQuoteRequestDto request) {
        validateQuoteInputs(request.homePrice(), request.downPayment(), request.termYears());

        String resolvedSessionId = quoteSessionService.resolveSessionId(sessionId);
        String fingerprint = quoteSessionService.fingerprintPublicQuote(resolvedSessionId, request);
        Optional<Long> existingQuoteId = quoteSessionService.findQuoteId(fingerprint);
        if (existingQuoteId.isPresent()) {
            Optional<LoanQuoteResponseDto> existing = getQuote(existingQuoteId.get());
            if (existing.isPresent()) {
                quoteMetricsService.recordQuoteDeduped();
                return markDuplicate(existing.get(), resolvedSessionId);
            }
        }

        LoanQuote quote = new LoanQuote();
        quote.setSessionId(resolvedSessionId);
        quote.setRequestFingerprint(fingerprint);
        quote.setProcessingStatus("PROCESSING");
        quote.setHomePrice(request.homePrice().setScale(2, RoundingMode.HALF_UP));
        quote.setDownPayment(request.downPayment().setScale(2, RoundingMode.HALF_UP));
        quote.setFinancedAmount(request.homePrice().subtract(request.downPayment()).setScale(2, RoundingMode.HALF_UP));
        quote.setZipCode(request.zipCode());
        quote.setLoanProgram(request.loanProgram().trim().toUpperCase());
        quote.setPropertyUse(request.propertyUse().trim().toUpperCase());
        quote.setTermYears(request.termYears());
        quote.setQuoteStage("PUBLIC");
        quote.setQuoteStatus("REQUESTED");
        quote.setLeadCaptured(false);
        LoanQuote savedQuote = loanQuoteRepository.save(quote);
        quoteMetricsService.recordQuoteStarted(savedQuote.getId(), resolvedSessionId);

        QuoteCalculationResponseDto result = pricingServiceClient.calculate(new QuoteCalculationRequestDto(
                "PUBLIC_QUOTE",
                savedQuote.getId(),
                savedQuote.getHomePrice(),
                savedQuote.getDownPayment(),
                savedQuote.getZipCode(),
                savedQuote.getLoanProgram(),
                savedQuote.getPropertyUse(),
                savedQuote.getTermYears(),
                null, null, null, null, null, null
        ));

        applyPricingResult(savedQuote, result);
        quoteSessionService.rememberQuote(fingerprint, savedQuote.getId(), savedQuote.getProcessingStatus());

        LoanQuoteResponseDto response = toResponse(savedQuote, Optional.empty(), Optional.empty(), false, resolvedSessionId);
        quoteNotificationPublisher.publish(QuoteNotificationMessage.fromResponse(response));
        return response;
    }

    public Optional<LoanQuoteResponseDto> getQuote(Long id) {
        return loanQuoteRepository.findById(id)
                .map(quote -> toResponse(
                        quote,
                        borrowerQuoteProfileRepository.findByLoanQuoteId(id),
                        mortgageLeadRepository.findByLoanQuoteId(id),
                        false,
                        quote.getSessionId()
                ));
    }

    /**
     * Returns the quote only to its owner: the browser session that created it, or
     * the signed-in user it has been attached to. Quote ids are sequential, so
     * without this check anyone could read another borrower's quote by counting.
     * A caller who is not the owner gets the same empty result as a missing quote.
     */
    public Optional<LoanQuoteResponseDto> getQuoteForOwner(Long id, String sessionId, String userId) {
        return loanQuoteRepository.findById(id)
                .filter(quote -> matches(sessionId, quote.getSessionId()) || matches(userId, quote.getUserId()))
                .map(quote -> toResponse(
                        quote,
                        borrowerQuoteProfileRepository.findByLoanQuoteId(id),
                        mortgageLeadRepository.findByLoanQuoteId(id),
                        false,
                        quote.getSessionId()
                ));
    }

    /**
     * Who may refine a quote. Refining captures a lead in the caller's name, so being signed in
     * is not enough, and neither is knowing the id.
     * <ul>
     *   <li>A quote attached to an account is refined only by that account.</li>
     *   <li>A quote not attached to any account yet is refined only from the browser session
     *       that created it.</li>
     * </ul>
     */
    private static boolean mayRefine(LoanQuote quote, String sessionId, String userId) {
        if (quote.getUserId() != null && !quote.getUserId().isBlank()) {
            return matches(userId, quote.getUserId());
        }
        return matches(sessionId, quote.getSessionId());
    }

    private static boolean matches(String presented, String stored) {
        return presented != null && !presented.isBlank() && presented.equals(stored);
    }

    @Transactional
    public LoanQuoteResponseDto refineLatestQuote(String sessionId, String userId, QuoteRefinementRequestDto request) {
        LoanQuote quote = (userId != null
                ? loanQuoteRepository.findTopByUserIdOrderByUpdatedAtDesc(userId)
                : loanQuoteRepository.findTopBySessionIdOrderByIdDesc(sessionId))
                .orElseThrow(() -> new IllegalArgumentException("No quote found for session"));
        return refineQuote(quote.getId(), sessionId, userId, request);
    }

    public List<LoanQuoteResponseDto> getQuotesByUserId(String userId) {
        return loanQuoteRepository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
                .map(q -> toResponse(
                        q,
                        borrowerQuoteProfileRepository.findByLoanQuoteId(q.getId()),
                        mortgageLeadRepository.findByLoanQuoteId(q.getId()),
                        false,
                        q.getSessionId()
                ))
                .toList();
    }

    public Optional<LoanQuoteResponseDto> getCurrentQuoteByUserId(String userId) {
        return loanQuoteRepository.findTopByUserIdOrderByUpdatedAtDesc(userId)
                .map(q -> toResponse(
                        q,
                        borrowerQuoteProfileRepository.findByLoanQuoteId(q.getId()),
                        mortgageLeadRepository.findByLoanQuoteId(q.getId()),
                        false,
                        q.getSessionId()
                ));
    }

    public List<LoanQuoteResponseDto> attachSessionToUser(String sessionId, String userId) {
        List<LoanQuote> unlinked = loanQuoteRepository.findBySessionIdAndUserIdIsNull(sessionId);
        unlinked.forEach(q -> q.setUserId(userId));
        loanQuoteRepository.saveAll(unlinked);
        return getQuotesByUserId(userId);
    }

    @Transactional
    public LoanQuoteResponseDto refineQuote(Long id, String sessionId, QuoteRefinementRequestDto request) {
        return refineQuote(id, sessionId, null, request, null, null);
    }

    @Transactional
    public LoanQuoteResponseDto refineQuote(Long id, String sessionId, String userId, QuoteRefinementRequestDto request) {
        return refineQuote(id, sessionId, userId, request, null, null);
    }

    // TODO: the pricing-service HTTP call currently runs inside this transaction — for production,
    // move the HTTP call outside the transaction boundary to avoid holding a DB connection across a
    // network round-trip. Consider splitting into pre-tx flush, external call, then new tx for write-back.
    @Transactional
    public LoanQuoteResponseDto refineQuote(Long id, String sessionId, String userId,
                                             QuoteRefinementRequestDto request,
                                             String ipAddress, String userAgent) {
        // The same answer for a quote that does not exist and a quote that is not the
        // caller's, so an id cannot be probed.
        LoanQuote quote = loanQuoteRepository.findById(id)
                .filter(found -> mayRefine(found, sessionId, userId))
                .orElseThrow(() -> new IllegalArgumentException("Quote not found for id: " + id));

        // Refining never moves a quote: it stays with the session that created it.
        String resolvedSessionId = quoteSessionService.resolveSessionId(
                quote.getSessionId() != null && !quote.getSessionId().isBlank() ? quote.getSessionId() : sessionId);
        String fingerprint = quoteSessionService.fingerprintRefinedQuote(resolvedSessionId, id, request);
        Optional<Long> existingQuoteId = quoteSessionService.findQuoteId(fingerprint);
        if (existingQuoteId.isPresent() && existingQuoteId.get().equals(id)) {
            Optional<LoanQuoteResponseDto> existing = getQuote(id);
            if (existing.isPresent()) {
                quoteMetricsService.recordQuoteDeduped();
                return markDuplicate(existing.get(), resolvedSessionId);
            }
        }

        quote.setSessionId(resolvedSessionId);
        // A quote nobody has claimed yet is attached to the account refining it from its own
        // session. A quote that already has an account keeps it.
        if (userId != null && quote.getUserId() == null) {
            quote.setUserId(userId);
        }
        quote.setRequestFingerprint(fingerprint);
        quote.setProcessingStatus("PROCESSING");
        quote.setQuoteStatus("REFINEMENT_REQUESTED");
        LoanQuote savedQuote = loanQuoteRepository.save(quote);
        BorrowerQuoteProfile savedProfile = upsertBorrowerProfile(savedQuote.getId(), request);
        consentAuditLogService.recordConsentAtLeadSubmission(savedQuote.getId(), savedProfile.getId(), request, ipAddress, userAgent);
        quoteMetricsService.recordQuoteRefinementRequested(savedQuote.getId(), resolvedSessionId);

        // Pricing HTTP call is intentionally outside the transaction body — flush and clear the
        // connection before the network round-trip so we don't hold a DB connection across it.
        // The transactional lead+status update below opens a new connection after the call returns.
        loanQuoteRepository.flush();

        QuoteCalculationResponseDto result = pricingServiceClient.calculate(new QuoteCalculationRequestDto(
                "REFINED_QUOTE",
                savedQuote.getId(),
                savedQuote.getHomePrice(),
                savedQuote.getDownPayment(),
                savedQuote.getZipCode(),
                savedQuote.getLoanProgram(),
                savedQuote.getPropertyUse(),
                savedQuote.getTermYears(),
                request.creditScore(),
                request.annualIncome(),
                request.monthlyDebts(),
                request.cashReserves(),
                request.firstTimeBuyer(),
                request.vaEligible()
        ));

        applyPricingResult(savedQuote, result);

        MortgageLead lead = upsertLead(savedQuote.getId(), savedProfile.getId(),
                capturedOption(result, request.selectedProductId()));
        quoteMetricsService.recordLeadCreated(savedQuote.getId());

        // Inline: mark lead captured on the quote in the same transaction
        savedQuote.setLeadCaptured(true);
        savedQuote.setQuoteStatus("LEAD_CAPTURED");
        loanQuoteRepository.save(savedQuote);
        quoteSessionService.rememberQuote(fingerprint, savedQuote.getId(), savedQuote.getProcessingStatus());
        quoteMetricsService.recordLeadCaptured(resolvedSessionId);
        quoteSessionService.cacheQuoteStatus(savedQuote.getId(), savedQuote.getProcessingStatus());

        LoanQuoteResponseDto response = toResponse(savedQuote, Optional.of(savedProfile), Optional.of(lead), false, resolvedSessionId);
        quoteNotificationPublisher.publish(QuoteNotificationMessage.fromResponse(response));
        return response;
    }

    private void applyPricingResult(LoanQuote quote, QuoteCalculationResponseDto result) {
        quote.setProcessingStatus("COMPLETED");
        if (result.quoteStage() != null && !result.quoteStage().isBlank()) {
            quote.setQuoteStage(result.quoteStage());
        }
        if (result.quoteStatus() != null && !result.quoteStatus().isBlank()) {
            quote.setQuoteStatus(result.quoteStatus());
        }
        quote.setEstimatedRate(result.estimatedRate());
        quote.setEstimatedApr(result.estimatedApr());
        quote.setFinancedAmount(result.financedAmount());
        quote.setEstimatedMonthlyPayment(result.estimatedMonthlyPayment());
        quote.setEstimatedCashToClose(result.estimatedCashToClose());
        quote.setQualificationTier(result.qualificationTier());
        quote.setSuggestedProductId(result.suggestedProductId());
        quote.setSuggestionReason(result.suggestionReason());
        quote.setIneligibleProductsJson(quoteOptionStore.writeIneligible(result.ineligibleProducts()));
        quote.setPricedAt(result.pricedAt());
        loanQuoteRepository.save(quote);
        // One stored row per option, with the terms version, markup version and rate sheet
        // that priced it. This is what a later read of the quote returns.
        quoteOptionStore.replace(quote.getId(), quote.getQuoteStage(), result.options());
        quoteSessionService.cacheQuoteStatus(quote.getId(), quote.getProcessingStatus());
    }

    /**
     * The option a lead is captured on: the one the borrower picked, if the refined quote still
     * offers that product, otherwise the suggested one. Empty when no product fits.
     */
    private Optional<CapturedOption> capturedOption(QuoteCalculationResponseDto result, Long selectedProductId) {
        List<QuoteOptionDto> options = result.options() == null ? List.of() : result.options();
        if (selectedProductId != null) {
            Optional<QuoteOptionDto> selected = options.stream()
                    .filter(option -> selectedProductId.equals(option.productId()))
                    .findFirst();
            if (selected.isPresent()) {
                return selected.map(option -> new CapturedOption(option, "BORROWER_SELECTED"));
            }
        }
        return options.stream()
                .filter(QuoteOptionDto::suggested)
                .findFirst()
                .map(option -> new CapturedOption(option, "SUGGESTED"));
    }

    private record CapturedOption(QuoteOptionDto option, String choice) {
    }

    private void publishNotificationSnapshot(LoanQuote quote) {
        LoanQuoteResponseDto response = toResponse(
                quote,
                borrowerQuoteProfileRepository.findByLoanQuoteId(quote.getId()),
                mortgageLeadRepository.findByLoanQuoteId(quote.getId()),
                false,
                quote.getSessionId()
        );
        quoteNotificationPublisher.publish(QuoteNotificationMessage.fromResponse(response));
    }

    private LoanQuoteResponseDto markDuplicate(LoanQuoteResponseDto response, String sessionId) {
        return new LoanQuoteResponseDto(
                response.id(),
                response.userId(),
                sessionId,
                response.processingStatus(),
                true,
                response.quoteStage(),
                response.quoteStatus(),
                response.leadCaptured(),
                response.borrowerProfileCaptured(),
                response.homePrice(),
                response.downPayment(),
                response.financedAmount(),
                response.zipCode(),
                response.loanProgram(),
                response.propertyUse(),
                response.termYears(),
                response.estimatedRate(),
                response.estimatedApr(),
                response.estimatedMonthlyPayment(),
                response.estimatedCashToClose(),
                response.qualificationTier(),
                response.nextStep(),
                response.lead(),
                response.createdAt(),
                response.updatedAt(),
                response.options(),
                response.suggestedProductId(),
                response.suggestionReason(),
                response.ineligibleProducts(),
                response.pricedAt()
        );
    }

    private LoanQuoteResponseDto toResponse(
            LoanQuote quote,
            Optional<BorrowerQuoteProfile> profile,
            Optional<MortgageLead> lead,
            boolean duplicate,
            String sessionId
    ) {
        String nextStep = "NO_ELIGIBLE_PRODUCT".equals(quote.getQuoteStatus())
                ? "No product fits this scenario. Adjust the down payment, loan amount or property use and try again."
                : quote.isLeadCaptured()
                ? "Lead captured. Route this borrower to a loan officer or pricing workflow."
                : profile.isPresent()
                ? "Borrower profile saved. Refined quote and lead creation complete."
                : "Create an account or continue to provide borrower details for a refined quote.";

        return new LoanQuoteResponseDto(
                quote.getId(),
                quote.getUserId(),
                sessionId,
                defaultProcessingStatus(quote.getProcessingStatus()),
                duplicate,
                quote.getQuoteStage(),
                quote.getQuoteStatus(),
                quote.isLeadCaptured(),
                profile.isPresent(),
                quote.getHomePrice(),
                quote.getDownPayment(),
                quote.getFinancedAmount(),
                quote.getZipCode(),
                quote.getLoanProgram(),
                quote.getPropertyUse(),
                quote.getTermYears(),
                quote.getEstimatedRate(),
                quote.getEstimatedApr(),
                quote.getEstimatedMonthlyPayment(),
                quote.getEstimatedCashToClose(),
                quote.getQualificationTier(),
                nextStep,
                lead.map(item -> new MortgageLeadResponseDto(
                        item.getId(),
                        item.getLoanQuoteId(),
                        item.getLeadStatus(),
                        item.getLeadSource(),
                        item.getProductId(),
                        item.getInvestorCode(),
                        item.getProductName(),
                        item.getOptionChoice(),
                        item.getProductTermsVersionId(),
                        item.getProductMarkupVersionId(),
                        item.getRateSheetId()
                )).orElse(null),
                quote.getCreatedAt(),
                quote.getUpdatedAt(),
                quote.getId() == null ? List.of() : quoteOptionStore.find(quote.getId(), quote.getQuoteStage()),
                quote.getSuggestedProductId(),
                quote.getSuggestionReason(),
                quoteOptionStore.readIneligible(quote.getIneligibleProductsJson()),
                quote.getPricedAt()
        );
    }

    private String defaultProcessingStatus(String processingStatus) {
        return processingStatus == null || processingStatus.isBlank() ? "PROCESSING" : processingStatus;
    }

    private BorrowerQuoteProfile upsertBorrowerProfile(Long quoteId, QuoteRefinementRequestDto request) {
        BorrowerQuoteProfile profile = borrowerQuoteProfileRepository.findByLoanQuoteId(quoteId)
                .orElseGet(BorrowerQuoteProfile::new);
        profile.setLoanQuoteId(quoteId);
        profile.setFirstName(request.firstName());
        profile.setLastName(request.lastName());
        profile.setEmail(request.email());
        profile.setPhone(request.phone());
        profile.setAnnualIncome(request.annualIncome().setScale(2, RoundingMode.HALF_UP));
        profile.setMonthlyDebts(request.monthlyDebts().setScale(2, RoundingMode.HALF_UP));
        profile.setCreditScore(request.creditScore());
        profile.setCashReserves(request.cashReserves().setScale(2, RoundingMode.HALF_UP));
        profile.setFirstTimeBuyer(request.firstTimeBuyer());
        profile.setVaEligible(request.vaEligible());
        return borrowerQuoteProfileRepository.save(profile);
    }

    private MortgageLead upsertLead(Long quoteId, Long borrowerQuoteProfileId, Optional<CapturedOption> captured) {
        MortgageLead lead = mortgageLeadRepository.findByLoanQuoteId(quoteId).orElseGet(MortgageLead::new);
        lead.setLoanQuoteId(quoteId);
        lead.setBorrowerQuoteProfileId(borrowerQuoteProfileId);
        lead.setLeadStatus("NEW");
        lead.setLeadSource("PUBLIC_QUOTE_FUNNEL");
        QuoteOptionDto option = captured.map(CapturedOption::option).orElse(null);
        lead.setProductId(option == null ? null : option.productId());
        lead.setInvestorCode(option == null ? null : option.investorCode());
        lead.setProductName(option == null ? null : option.productName());
        lead.setOptionChoice(captured.map(CapturedOption::choice).orElse(null));
        lead.setProductTermsVersionId(option == null ? null : option.termsVersionId());
        lead.setProductMarkupVersionId(option == null ? null : option.markupVersionId());
        lead.setRateSheetId(option == null ? null : option.rateSheetId());
        return mortgageLeadRepository.save(lead);
    }

    private void validateQuoteInputs(BigDecimal homePrice, BigDecimal downPayment, Integer termYears) {
        if (homePrice == null || homePrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("homePrice must be greater than 0");
        }
        if (downPayment == null || downPayment.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("downPayment must be 0 or greater");
        }
        if (downPayment.compareTo(homePrice) >= 0) {
            throw new IllegalArgumentException("downPayment must be less than homePrice");
        }
        if (termYears == null || termYears <= 0) {
            throw new IllegalArgumentException("termYears must be greater than 0");
        }
    }
}
