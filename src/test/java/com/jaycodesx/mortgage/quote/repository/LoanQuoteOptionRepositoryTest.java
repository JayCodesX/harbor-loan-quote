package com.jaycodesx.mortgage.quote.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaycodesx.mortgage.quote.dto.QuoteOptionDto;
import com.jaycodesx.mortgage.quote.service.QuoteOptionStore;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Quote options against a real MySQL table. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class LoanQuoteOptionRepositoryTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @Autowired
    private LoanQuoteOptionRepository repository;
    @Autowired
    private EntityManager entityManager;

    @Test
    void anOptionReadsBackExactlyAsItWasPriced() {
        QuoteOptionStore store = new QuoteOptionStore(repository, new ObjectMapper());
        QuoteOptionDto fannie = option(1L, "FANNIE_MAE", "6.3000", 11L, 21L, null, null, false);
        QuoteOptionDto wells = option(2L, "WELLS_FARGO", "6.1750", 12L, 22L, 32L, "0.2750", true);

        store.replace(40L, "REFINED", List.of(fannie, wells));
        entityManager.flush();
        entityManager.clear();

        assertThat(store.find(40L, "REFINED")).containsExactly(fannie, wells);
        assertThat(store.find(40L, "PUBLIC")).isEmpty();
        assertThat(store.find(41L, "REFINED")).isEmpty();
    }

    @Test
    void repricingOneStageReplacesThatStagesOptionsAndLeavesTheOtherStageAlone() {
        QuoteOptionStore store = new QuoteOptionStore(repository, new ObjectMapper());
        store.replace(40L, "PUBLIC", List.of(option(1L, "FANNIE_MAE", "6.3000", 11L, 21L, null, null, true)));
        store.replace(40L, "REFINED", List.of(option(1L, "FANNIE_MAE", "6.0500", 11L, 21L, null, "0.2500", true)));

        // The refined stage is priced again after Fannie Mae published a new sheet and new terms.
        store.replace(40L, "REFINED", List.of(
                option(1L, "FANNIE_MAE", "5.9250", 15L, 24L, null, "0.2500", false),
                option(2L, "WELLS_FARGO", "5.8000", 12L, 22L, 32L, "0.2750", true)));
        entityManager.flush();
        entityManager.clear();

        assertThat(store.find(40L, "REFINED")).extracting(QuoteOptionDto::rateSheetId).containsExactly(15L, 12L);
        assertThat(store.find(40L, "REFINED")).extracting(QuoteOptionDto::termsVersionId).containsExactly(24L, 22L);
        QuoteOptionDto publicOption = store.find(40L, "PUBLIC").get(0);
        assertThat(publicOption.rate()).isEqualByComparingTo("6.3000");
        assertThat(publicOption.rateSheetId()).as("the public estimate still names the sheet that priced it").isEqualTo(11L);
        assertThat(publicOption.termsVersionId()).isEqualTo(21L);
        assertThat(repository.findByLoanQuoteIdOrderByQuoteStageAscPositionAsc(40L)).hasSize(3);
    }

    private static QuoteOptionDto option(long productId, String investor, String rate, Long rateSheetId,
                                         Long termsVersionId, Long markupVersionId, String llpaPoints, boolean suggested) {
        return new QuoteOptionDto(productId, investor, investor + " name", "AGENCY", "CONVENTIONAL", 30,
                investor + " Conventional 30 Fixed", new BigDecimal(rate), new BigDecimal(rate).add(new BigDecimal("0.1800")),
                new BigDecimal("1980.73"), new BigDecimal("88400.00"), new BigDecimal("6.5000"), "RATE_SHEET", null,
                rateSheetId, termsVersionId, 1, markupVersionId,
                markupVersionId == null ? new BigDecimal("0.0000") : new BigDecimal("0.3750"),
                markupVersionId == null ? new BigDecimal("0.00") : new BigDecimal("1200.00"),
                llpaPoints == null ? null : new BigDecimal(llpaPoints),
                llpaPoints == null ? null : new BigDecimal("880.00"),
                List.of("Lowest cash to close of the 2 options.", "No investor markup."),
                List.of("Monthly payment is $25.99 higher than the lowest option."), suggested);
    }
}
