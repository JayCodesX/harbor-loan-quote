package com.jaycodesx.mortgage.infrastructure.config;

import com.jaycodesx.mortgage.borrower.model.Borrower;
import com.jaycodesx.mortgage.borrower.repository.BorrowerRepository;
import com.jaycodesx.mortgage.quote.dto.LoanQuoteResponseDto;
import com.jaycodesx.mortgage.quote.dto.PublicLoanQuoteRequestDto;
import com.jaycodesx.mortgage.quote.dto.QuoteRefinementRequestDto;
import com.jaycodesx.mortgage.quote.repository.LoanQuoteRepository;
import com.jaycodesx.mortgage.quote.service.LoanQuoteService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Configuration
public class DataSeeder {

    @Bean
    @ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
    CommandLineRunner seedData(
            LoanQuoteRepository loanQuoteRepository,
            LoanQuoteService loanQuoteService
    ) {
        return args -> seedQuotes(loanQuoteRepository, loanQuoteService);
    }

    @Bean
    @ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
    CommandLineRunner seedBorrowers(BorrowerRepository borrowerRepository) {
        return args -> {
            if (borrowerRepository.count() > 0) {
                return;
            }
            List<Borrower> borrowers = List.of(
                    createBorrower("Jay", "Carter", "jay.carter@jaycodesx.dev", randomInt(620, 810)),
                    createBorrower("Jay", "Miller", "jay.miller@jaycodesx.dev", randomInt(600, 790)),
                    createBorrower("Jay", "Nguyen", "jay.nguyen@jaycodesx.dev", randomInt(640, 830)),
                    createBorrower("Jay", "Patel", "jay.patel@jaycodesx.dev", randomInt(610, 800))
            );
            borrowerRepository.saveAll(borrowers);
        };
    }

    private Borrower createBorrower(String firstName, String lastName, String email, int creditScore) {
        Borrower borrower = new Borrower();
        borrower.setFirstName(firstName);
        borrower.setLastName(lastName);
        borrower.setEmail(email);
        borrower.setCreditScore(creditScore);
        return borrower;
    }

    private void seedQuotes(LoanQuoteRepository loanQuoteRepository, LoanQuoteService loanQuoteService) {
        if (loanQuoteRepository.count() > 0) {
            return;
        }

        LoanQuoteResponseDto quoteOne = loanQuoteService.createPublicQuote(new PublicLoanQuoteRequestDto(
                randomCurrency(320000, 580000),
                randomCurrency(25000, 120000),
                "60614",
                "CONVENTIONAL",
                "PRIMARY_RESIDENCE",
                30
        ));

        // Refined from the session that created the quote, the same rule a borrower is held to.
        loanQuoteService.refineQuote(quoteOne.id(), quoteOne.sessionId(), new QuoteRefinementRequestDto(
                "Jay",
                "Harper",
                "jay.harper@jaycodesx.dev",
                "555-111-0101",
                randomCurrency(98000, 150000),
                randomCurrency(600, 1800),
                randomInt(690, 790),
                randomCurrency(18000, 42000),
                true,
                false,
                true,
                true,
                true,
                "I agree to be contacted by Harbor Mortgage and its lending partners."
        ));

        loanQuoteService.createPublicQuote(new PublicLoanQuoteRequestDto(
                randomCurrency(250000, 430000),
                randomCurrency(12000, 60000),
                "30309",
                "FHA",
                "PRIMARY_RESIDENCE",
                30
        ));

        LoanQuoteResponseDto quoteThree = loanQuoteService.createPublicQuote(new PublicLoanQuoteRequestDto(
                randomCurrency(450000, 760000),
                randomCurrency(40000, 180000),
                "75205",
                "JUMBO",
                "SECOND_HOME",
                30
        ));

        loanQuoteService.refineQuote(quoteThree.id(), quoteThree.sessionId(), new QuoteRefinementRequestDto(
                "Jay",
                "Monroe",
                "jay.monroe@jaycodesx.dev",
                "555-111-0103",
                randomCurrency(160000, 245000),
                randomCurrency(1200, 2800),
                randomInt(720, 820),
                randomCurrency(40000, 95000),
                false,
                false,
                true,
                null,
                true,
                "I agree to be contacted by Harbor Mortgage and its lending partners."
        ));
    }

    private int randomInt(int minInclusive, int maxInclusive) {
        return ThreadLocalRandom.current().nextInt(minInclusive, maxInclusive + 1);
    }

    private BigDecimal randomCurrency(int minInclusive, int maxInclusive) {
        int amount = randomInt(minInclusive, maxInclusive);
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal randomRate(double minInclusive, double maxInclusive) {
        double raw = ThreadLocalRandom.current().nextDouble(minInclusive, maxInclusive);
        return BigDecimal.valueOf(raw).setScale(4, RoundingMode.HALF_UP);
    }
}
