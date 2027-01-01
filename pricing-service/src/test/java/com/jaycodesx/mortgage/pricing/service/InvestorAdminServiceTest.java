package com.jaycodesx.mortgage.pricing.service;

import com.jaycodesx.mortgage.pricing.PricingFixtures;
import com.jaycodesx.mortgage.pricing.dto.InvestorAdminDto;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.model.InvestorType;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvestorAdminServiceTest {

    @Mock
    private InvestorRepository investorRepository;
    @Mock
    private PricingProductRepository productRepository;
    @Mock
    private PricingCacheService pricingCacheService;
    @InjectMocks
    private InvestorAdminService service;

    @Test
    void listsInvestorsWithHowManyProductsEachHas() {
        when(investorRepository.findAllByOrderByNameAsc()).thenReturn(List.of(
                PricingFixtures.investor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY),
                PricingFixtures.investor("REGIONAL_BANK", "Regional Bank", InvestorType.PORTFOLIO)));
        when(productRepository.findAll()).thenReturn(List.of(
                PricingFixtures.product(1L, "FANNIE_MAE", "CONVENTIONAL", 30, "6.7500"),
                PricingFixtures.product(2L, "FANNIE_MAE", "CONVENTIONAL", 15, "6.1250")));

        List<InvestorAdminDto> investors = service.findAll();

        assertThat(investors).extracting(InvestorAdminDto::code).containsExactly("FANNIE_MAE", "REGIONAL_BANK");
        assertThat(investors).extracting(InvestorAdminDto::productCount).containsExactly(2, 0);
        assertThat(investors.get(1).investorType()).isEqualTo("PORTFOLIO");
    }

    @Test
    void createsAnInvestorWithANormalizedCode() {
        when(investorRepository.findByCode("CEDAR_BANK")).thenReturn(Optional.empty());
        when(investorRepository.save(any(Investor.class))).then(returnsFirstArg());

        InvestorAdminDto created = service.create(new InvestorAdminDto(null, " cedar_bank ", " Cedar Bank ", "portfolio", null, null));

        assertThat(created.code()).isEqualTo("CEDAR_BANK");
        assertThat(created.name()).isEqualTo("Cedar Bank");
        assertThat(created.investorType()).isEqualTo("PORTFOLIO");
        assertThat(created.active()).isTrue();
    }

    @Test
    void createRejectsABadCodeAnUnknownTypeAMissingNameAndADuplicate() {
        assertThatThrownBy(() -> service.create(new InvestorAdminDto(null, "cedar bank!", "", "HEDGE_FUND", true, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("code must be 2 to 50 letters, digits or underscores")
                .hasMessageContaining("investorType must be one of")
                .hasMessageContaining("name is required");

        when(investorRepository.findByCode("FANNIE_MAE"))
                .thenReturn(Optional.of(PricingFixtures.investor("FANNIE_MAE", "Fannie Mae", InvestorType.AGENCY)));
        assertThatThrownBy(() -> service.create(new InvestorAdminDto(null, "FANNIE_MAE", "Fannie Mae", "AGENCY", true, null)))
                .hasMessageContaining("investor 'FANNIE_MAE' already exists");
        verify(investorRepository, never()).save(any());
    }

    @Test
    void updateChangesNameTypeAndActiveButNeverTheCode() {
        Investor investor = PricingFixtures.investor("REGIONAL_BANK", "Regional Bank", InvestorType.UNCLASSIFIED);
        when(investorRepository.findById(7L)).thenReturn(Optional.of(investor));
        when(investorRepository.save(any(Investor.class))).then(returnsFirstArg());
        when(productRepository.findAll()).thenReturn(List.of());

        InvestorAdminDto updated = service.update(7L, new InvestorAdminDto(7L, "REGIONAL_BANK", "Regional Bank NA", "PORTFOLIO", false, null));

        assertThat(updated.name()).isEqualTo("Regional Bank NA");
        assertThat(updated.investorType()).isEqualTo("PORTFOLIO");
        assertThat(updated.active()).isFalse();
        verify(pricingCacheService).evictAll();

        assertThatThrownBy(() -> service.update(7L, new InvestorAdminDto(7L, "OTHER_CODE", "Regional Bank", "PORTFOLIO", true, null)))
                .hasMessageContaining("an investor's code cannot change");
    }

    @Test
    void updateRejectsAnUnknownInvestor() {
        when(investorRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(99L, new InvestorAdminDto(99L, null, "Nobody", "AGENCY", true, null)))
                .hasMessage("Investor not found");
    }
}
