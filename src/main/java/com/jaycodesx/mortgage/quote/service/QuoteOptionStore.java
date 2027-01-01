package com.jaycodesx.mortgage.quote.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.quote.dto.IneligibleProductDto;
import com.jaycodesx.mortgage.quote.dto.QuoteOptionDto;
import com.jaycodesx.mortgage.quote.model.LoanQuoteOption;
import com.jaycodesx.mortgage.quote.repository.LoanQuoteOptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the options pricing-service returned for a quote.
 *
 * <p>Options are stored as they were priced and read back unchanged. A quote fetched a month
 * later shows the same options, with the same terms version, markup version and rate sheet
 * ids, whatever has happened to the catalog since.
 */
@Service
public class QuoteOptionStore {

    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };
    private static final TypeReference<List<IneligibleProductDto>> INELIGIBLE = new TypeReference<>() {
    };

    private final LoanQuoteOptionRepository repository;
    private final ObjectMapper objectMapper;

    public QuoteOptionStore(LoanQuoteOptionRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** Replaces the options stored for one stage of a quote. Other stages are left alone. */
    @Transactional
    public void replace(Long quoteId, String quoteStage, List<QuoteOptionDto> options) {
        repository.deleteByLoanQuoteIdAndQuoteStage(quoteId, quoteStage);
        repository.flush();
        if (options == null || options.isEmpty()) {
            return;
        }
        List<LoanQuoteOption> rows = new ArrayList<>();
        for (int position = 0; position < options.size(); position++) {
            rows.add(toRow(quoteId, quoteStage, position, options.get(position)));
        }
        repository.saveAll(rows);
    }

    @Transactional(readOnly = true)
    public List<QuoteOptionDto> find(Long quoteId, String quoteStage) {
        return repository.findByLoanQuoteIdAndQuoteStageOrderByPositionAsc(quoteId, quoteStage).stream()
                .map(this::toDto)
                .toList();
    }

    public String writeIneligible(List<IneligibleProductDto> products) {
        if (products == null || products.isEmpty()) {
            return null;
        }
        String json = write(products);
        // The column is sized for the example catalog many times over. If a catalog ever
        // produced more, keep the products that fit rather than fail the quote.
        List<IneligibleProductDto> kept = new ArrayList<>(products);
        while (json.length() > 4000 && kept.size() > 1) {
            kept.remove(kept.size() - 1);
            json = write(kept);
        }
        return json.length() > 4000 ? null : json;
    }

    public List<IneligibleProductDto> readIneligible(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, INELIGIBLE);
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private LoanQuoteOption toRow(Long quoteId, String quoteStage, int position, QuoteOptionDto option) {
        LoanQuoteOption row = new LoanQuoteOption();
        row.setLoanQuoteId(quoteId);
        row.setQuoteStage(quoteStage);
        row.setPosition(position);
        row.setProductId(option.productId());
        row.setInvestorCode(option.investorCode());
        row.setInvestorName(option.investorName());
        row.setInvestorType(option.investorType());
        row.setProgramCode(option.programCode());
        row.setTermYears(option.termYears());
        row.setProductName(option.productName());
        row.setRate(option.rate());
        row.setApr(option.apr());
        row.setMonthlyPayment(option.monthlyPayment());
        row.setCashToClose(option.cashToClose());
        row.setParRate(option.parRate());
        row.setRateSource(option.rateSource());
        row.setRateSourceNote(option.rateSourceNote());
        row.setRateSheetId(option.rateSheetId());
        row.setTermsVersionId(option.termsVersionId());
        row.setTermsVersionNumber(option.termsVersionNumber());
        row.setMarkupVersionId(option.markupVersionId());
        row.setMarkupPoints(option.markupPoints());
        row.setMarkupCost(option.markupCost());
        row.setLlpaPoints(option.llpaPoints());
        row.setLlpaCost(option.llpaCost());
        row.setProsJson(write(option.pros() == null ? List.of() : option.pros()));
        row.setConsJson(write(option.cons() == null ? List.of() : option.cons()));
        row.setSuggested(option.suggested());
        return row;
    }

    private QuoteOptionDto toDto(LoanQuoteOption row) {
        return new QuoteOptionDto(
                row.getProductId(),
                row.getInvestorCode(),
                row.getInvestorName(),
                row.getInvestorType(),
                row.getProgramCode(),
                row.getTermYears(),
                row.getProductName(),
                row.getRate(),
                row.getApr(),
                row.getMonthlyPayment(),
                row.getCashToClose(),
                row.getParRate(),
                row.getRateSource(),
                row.getRateSourceNote(),
                row.getRateSheetId(),
                row.getTermsVersionId(),
                row.getTermsVersionNumber(),
                row.getMarkupVersionId(),
                row.getMarkupPoints(),
                row.getMarkupCost(),
                row.getLlpaPoints(),
                row.getLlpaCost(),
                readStrings(row.getProsJson()),
                readStrings(row.getConsJson()),
                row.isSuggested()
        );
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to store quote option details", ex);
        }
    }

    private List<String> readStrings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRINGS);
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }
}
