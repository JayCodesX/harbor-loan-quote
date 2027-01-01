package com.jaycodesx.mortgage.quote.repository;

import com.jaycodesx.mortgage.quote.model.LoanQuoteOption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LoanQuoteOptionRepository extends JpaRepository<LoanQuoteOption, Long> {

    List<LoanQuoteOption> findByLoanQuoteIdAndQuoteStageOrderByPositionAsc(Long loanQuoteId, String quoteStage);

    List<LoanQuoteOption> findByLoanQuoteIdOrderByQuoteStageAscPositionAsc(Long loanQuoteId);

    void deleteByLoanQuoteIdAndQuoteStage(Long loanQuoteId, String quoteStage);
}
