package com.jaycodesx.mortgage.security;

import com.jaycodesx.mortgage.borrower.controller.BorrowerController;
import com.jaycodesx.mortgage.borrower.model.Borrower;
import com.jaycodesx.mortgage.borrower.service.BorrowerService;
import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import com.jaycodesx.mortgage.shared.controller.LoanController;
import com.jaycodesx.mortgage.shared.model.Loan;
import com.jaycodesx.mortgage.shared.service.LoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Borrower records and loans are staff data. These tests send real HTTP requests through the
 * two controllers and pin who gets in: nobody without a token, nobody with an ordinary user's
 * token, and an admin. The calculators stay public.
 */
class BorrowerAndLoanAccessTest {

    private static final String ADMIN = "Bearer admin-token";
    private static final String ORDINARY_USER = "Bearer user-token";
    private static final String BORROWER_JSON =
            "{\"firstName\":\"Test\",\"lastName\":\"Person\",\"email\":\"test.person@example.com\",\"creditScore\":700}";
    private static final String LOAN_JSON =
            "{\"borrowerId\":1,\"loanAmount\":300000,\"interestRate\":6.5,\"termYears\":30,\"status\":\"PENDING\"}";

    private BorrowerService borrowerService;
    private LoanService loanService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        borrowerService = mock(BorrowerService.class);
        loanService = mock(LoanService.class);
        UserTokenAuthorizationService tokens = mock(UserTokenAuthorizationService.class);
        // No token at all: every check refuses.
        doThrow(new IllegalArgumentException("Missing bearer token")).when(tokens).requireAuthenticatedUser(null);
        doThrow(new IllegalArgumentException("Missing bearer token")).when(tokens).requireAdminUser(null);
        // A valid token for an ordinary registered user: signed in, but not an admin.
        doThrow(new IllegalArgumentException("Admin role required")).when(tokens).requireAdminUser(ORDINARY_USER);

        when(borrowerService.findById(anyLong())).thenReturn(Optional.of(new Borrower(1L, "Test", "Person", "test.person@example.com", 700)));
        when(borrowerService.findAll()).thenReturn(List.of(new Borrower(1L, "Test", "Person", "test.person@example.com", 700)));
        when(borrowerService.createBorrower(any())).thenReturn(new Borrower(2L, "Test", "Person", "test.person@example.com", 700));
        when(loanService.findById(anyLong())).thenReturn(Optional.of(new Loan()));
        when(loanService.createLoan(any())).thenReturn(new Loan());

        mockMvc = MockMvcBuilders.standaloneSetup(
                new BorrowerController(borrowerService, tokens),
                new LoanController(loanService, tokens)
        ).build();
    }

    @Test
    void borrowerRecordsAreNotReadableWithoutSigningIn() throws Exception {
        assertThat(status(get("/borrowers/1"))).isEqualTo(401);
        assertThat(status(get("/borrowers"))).isEqualTo(401);
        verifyNoInteractions(borrowerService);
    }

    @Test
    void anOrdinarySignedInUserCannotReadOrCreateBorrowers() throws Exception {
        assertThat(status(get("/borrowers/1").header("Authorization", ORDINARY_USER))).isEqualTo(403);
        assertThat(status(get("/borrowers").header("Authorization", ORDINARY_USER))).isEqualTo(403);
        assertThat(status(post("/borrowers").header("Authorization", ORDINARY_USER)
                .contentType(MediaType.APPLICATION_JSON).content(BORROWER_JSON))).isEqualTo(403);
        verifyNoInteractions(borrowerService);
    }

    @Test
    void anAdminCanReadAndCreateBorrowers() throws Exception {
        assertThat(status(get("/borrowers/1").header("Authorization", ADMIN))).isEqualTo(200);
        assertThat(status(get("/borrowers").header("Authorization", ADMIN))).isEqualTo(200);
        assertThat(status(post("/borrowers").header("Authorization", ADMIN)
                .contentType(MediaType.APPLICATION_JSON).content(BORROWER_JSON))).isEqualTo(201);
    }

    @Test
    void loansAreNotReadableWithoutSigningIn() throws Exception {
        assertThat(status(get("/loans/1"))).isEqualTo(401);
        assertThat(status(get("/loans/1/amortization"))).isEqualTo(401);
        assertThat(status(post("/loans").contentType(MediaType.APPLICATION_JSON).content(LOAN_JSON))).isEqualTo(401);
        verifyNoInteractions(loanService);
    }

    @Test
    void anOrdinarySignedInUserCannotReadOrCreateLoans() throws Exception {
        assertThat(status(get("/loans/1").header("Authorization", ORDINARY_USER))).isEqualTo(403);
        assertThat(status(get("/loans/1/amortization").header("Authorization", ORDINARY_USER))).isEqualTo(403);
        assertThat(status(post("/loans").header("Authorization", ORDINARY_USER)
                .contentType(MediaType.APPLICATION_JSON).content(LOAN_JSON))).isEqualTo(403);
        verifyNoInteractions(loanService);
    }

    @Test
    void anAdminCanReadAndCreateLoans() throws Exception {
        assertThat(status(get("/loans/1").header("Authorization", ADMIN))).isEqualTo(200);
        assertThat(status(get("/loans/1/amortization").header("Authorization", ADMIN))).isEqualTo(200);
        assertThat(status(post("/loans").header("Authorization", ADMIN)
                .contentType(MediaType.APPLICATION_JSON).content(LOAN_JSON))).isEqualTo(201);
    }

    @Test
    void theCalculatorsStayPublic() throws Exception {
        assertThat(status(get("/loans/mortgage-payment/calculate")
                .param("loanAmount", "450000").param("downPayment", "90000")
                .param("annualInterestRate", "6.5").param("termYears", "30"))).isEqualTo(200);
        assertThat(status(get("/loans/amortization/calculate")
                .param("principal", "350000").param("annualInterestRate", "6.5").param("termYears", "30"))).isEqualTo(200);
    }

    /** Runs the request, following the async dispatch the loan endpoints use, and returns the HTTP status. */
    private int status(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result = mockMvc.perform(asyncDispatch(result)).andReturn();
        }
        return result.getResponse().getStatus();
    }
}
