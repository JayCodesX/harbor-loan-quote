package com.jaycodesx.mortgage.mcp;

import com.jaycodesx.mortgage.pricing.model.PricingProduct;
import com.jaycodesx.mortgage.pricing.model.Investor;
import com.jaycodesx.mortgage.pricing.repository.InvestorRepository;
import com.jaycodesx.mortgage.pricing.repository.PricingProductRepository;
import com.jaycodesx.mortgage.pricing.service.QuoteOption;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService;
import com.jaycodesx.mortgage.pricing.service.QuotePricingService.QuoteDecision;
import com.jaycodesx.mortgage.quote.service.PricingScenario;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * MCP tools exposing Harbor's mortgage pricing engine to AI agents.
 *
 * Each @Tool method becomes a discoverable, typed capability that any
 * MCP-compatible agent can call. The method is a THIN ADAPTER: it takes the
 * flat arguments an LLM can produce, maps them onto our existing domain type
 * (PricingScenario), delegates to the real business logic (QuotePricingService),
 * and shapes the result back into a clean, agent-friendly record.
 *
 * We do NOT reimplement pricing here. All the real work still lives in
 * QuotePricingService.pricePublicQuote(...). This class only translates.
 *
 * It does validate. The pricing engine trusts its callers: harbor-api checks a
 * quote request before it calls pricing-service, so the engine itself will price
 * a negative home price or an unknown program without complaint. An agent calls
 * these tools directly, so the same checks have to run here, at the agent
 * boundary. A rejected call throws IllegalArgumentException with every problem
 * in one message, which the agent receives as a tool error it can read and fix.
 */
@Service
public class MortgagePricingTools {

    private final QuotePricingService pricingService;
    private final PricingProductRepository productRepository;
    private final InvestorRepository investorRepository;

    public MortgagePricingTools(QuotePricingService pricingService,
                                PricingProductRepository productRepository,
                                InvestorRepository investorRepository) {
        this.pricingService = pricingService;
        this.productRepository = productRepository;
        this.investorRepository = investorRepository;
    }

    /**
     * The @Tool annotation is the contract. Spring AI reads the method
     * signature + these descriptions and generates a JSON schema that the
     * MCP server advertises. The agent's LLM reads that schema to decide
     * when and how to call this tool. The description text is what the LLM
     * "sees", so it is written for the model, not for a human reader.
     */
    @Tool(description = """
            Get an estimated mortgage rate quote (a public market estimate, no personal
            credit data required) for a given property purchase and loan scenario.
            Returns one priced option per loan product the scenario qualifies for. Each
            option names the investor that buys the loan and gives that investor's rate,
            APR, monthly payment, cash to close, markup, and plain pros and cons. One
            option is marked suggested, with the reason. The top-level rate, APR, payment
            and cash to close repeat the suggested option. If no product fits, options is
            empty and notOffered lists each product with the reason. Use this when a user
            asks what rate or payment they might get for a home purchase. All six
            arguments are required. Invalid arguments return an error that lists each
            problem.""")
    public RateQuoteResult getRateQuote(
            @ToolParam(description = "Home purchase price in US dollars, e.g. 500000")
            BigDecimal homePrice,

            @ToolParam(description = "Down payment in US dollars, e.g. 100000")
            BigDecimal downPayment,

            @ToolParam(description = "5-digit property ZIP code, e.g. 89101")
            String zipCode,

            @ToolParam(description = "Loan program code of an active program, e.g. CONVENTIONAL, FHA, or VA. "
                    + "Call listLoanPrograms for the current list")
            String loanProgram,

            @ToolParam(description = "Property use: one of PRIMARY_RESIDENCE, SECOND_HOME, INVESTMENT")
            String propertyUse,

            @ToolParam(description = "Loan term in years. It must be a term the program is offered at, "
                    + "typically 15 or 30. Call listLoanPrograms for the terms on offer")
            Integer termYears
    ) {
        String program = normalize(loanProgram);
        String use = PROPERTY_USE_ALIASES.getOrDefault(normalize(propertyUse), normalize(propertyUse));
        String zip = zipCode == null ? "" : zipCode.trim();
        validate(homePrice, downPayment, zip, program, use, termYears);

        // Map the agent's flat arguments onto our existing domain record.
        // quoteId is null: this is an anonymous public estimate, not tied to a saved quote.
        PricingScenario scenario = new PricingScenario(
                null, homePrice, downPayment, zip, program, use, termYears);

        // Delegate to the REAL pricing engine (unchanged, still cached, still tested).
        QuoteDecision decision = pricingService.pricePublicQuote(scenario);

        // Shape the internal decision into a clean, agent-facing result.
        QuoteOption suggested = decision.options().stream().filter(QuoteOption::suggested).findFirst().orElse(null);
        return new RateQuoteResult(
                decision.estimatedRate(),
                decision.estimatedApr(),
                decision.estimatedMonthlyPayment(),
                decision.estimatedCashToClose(),
                decision.qualificationTier(),
                decision.options().stream().map(MortgagePricingTools::toOption).toList(),
                suggested == null ? null : suggested.investorCode(),
                decision.suggestionReason(),
                decision.ineligibleProducts().stream()
                        .map(product -> new NotOffered(product.investorCode(), product.investorName(),
                                product.productName(), product.reasons()))
                        .toList(),
                // As text. Left as a date-time object it reached the agent as an array of numbers.
                decision.pricedAt() == null ? null : decision.pricedAt().toString());
    }

    /**
     * A discovery tool. Before an agent can quote intelligently it needs to know
     * which loan programs the lender actually offers. Rather than hard-coding the
     * enum values into the getRateQuote description (which would go stale), this
     * tool returns the live catalog straight from the pricing_products table, so
     * the agent's knowledge of available programs tracks the data, not a comment.
     *
     * Note there are NO @ToolParam arguments: the agent calls this with an empty
     * argument object. Spring AI still advertises it in tools/list with an empty
     * input schema.
     */
    @Tool(description = """
            List the mortgage loan products Harbor currently offers. Each product is one
            investor buying one loan program at one term, so a program such as
            CONVENTIONAL appears once per investor and term. Each entry gives the program
            code, the term in years, the investor, the display name, and the product's
            fallback base rate. Call this first when you need to know which programs and
            terms are available before quoting, or when a user asks what loan options
            exist. These entries do not include eligibility limits such as loan size,
            down payment or credit score. To find out whether a scenario qualifies,
            call getRateQuote, which gives the reason for each product that does not
            fit.""")
    public List<LoanProgramSummary> listLoanPrograms() {
        Map<String, String> investorNames = investorNames();
        return productRepository.findByActiveTrueOrderByProgramCodeAscTermYearsAscInvestorCodeAsc().stream()
                .map(product -> toSummary(product, investorNames))
                .toList();
    }

    /**
     * The single-item counterpart to listLoanPrograms. An agent that already knows
     * a program code (e.g. the user said "the FHA one") can look up just that
     * program's details without pulling the whole catalog.
     *
     * This shows a second tool shape: a tool that can fail to find its target. We
     * return a nullable result rather than throwing, because a clean "not found"
     * is something the LLM can reason about and relay, whereas an exception surfaces
     * to the agent as an opaque tool error.
     */
    @Tool(description = """
            Get the products offered under one mortgage loan program code (for example
            CONVENTIONAL, FHA, or VA): one entry per investor and term, each with the
            program code, term, investor, display name, and fallback base rate. Returns
            an empty list if no active product has that code. Use listLoanPrograms first
            if you do not know the exact code. These entries do not include eligibility
            limits such as loan size, down payment or credit score. To find out whether
            a scenario qualifies, call getRateQuote, which gives the reason for each
            product that does not fit.""")
    public List<LoanProgramSummary> getLoanProgramDetails(
            @ToolParam(description = "The loan program code, e.g. CONVENTIONAL, FHA, or VA")
            String programCode
    ) {
        Map<String, String> investorNames = investorNames();
        return productRepository.findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc(normalize(programCode)).stream()
                .map(product -> toSummary(product, investorNames))
                .toList();
    }

    private static final Pattern ZIP_CODE = Pattern.compile("\\d{5}");
    private static final int MAX_TERM_YEARS = 40;
    private static final List<String> PROPERTY_USES = List.of("PRIMARY_RESIDENCE", "SECOND_HOME", "INVESTMENT");

    /** Shorthand an agent is likely to send, mapped to the values the engine prices on. */
    private static final Map<String, String> PROPERTY_USE_ALIASES = Map.of(
            "PRIMARY", "PRIMARY_RESIDENCE",
            "SECONDARY", "SECOND_HOME",
            "INVESTMENT_PROPERTY", "INVESTMENT");

    /**
     * The same rules harbor-api applies to a public quote request, plus one the
     * engine leaves to its callers: the program must be an active one and must be
     * offered at the requested term. The engine answers an unknown program or term
     * with an empty list of options, which tells an agent nothing about what to ask
     * for instead, so the mistake is named here with the choices that do exist.
     */
    private void validate(BigDecimal homePrice, BigDecimal downPayment, String zip,
                          String program, String use, Integer termYears) {
        List<String> problems = new ArrayList<>();
        if (homePrice == null || homePrice.signum() <= 0) {
            problems.add("homePrice must be greater than 0");
        }
        if (downPayment == null || downPayment.signum() < 0) {
            problems.add("downPayment must be 0 or more");
        } else if (homePrice != null && homePrice.signum() > 0 && downPayment.compareTo(homePrice) >= 0) {
            problems.add("downPayment must be less than homePrice");
        }
        if (!ZIP_CODE.matcher(zip).matches()) {
            problems.add("zipCode must be 5 digits");
        }
        boolean termInRange = termYears != null && termYears >= 1 && termYears <= MAX_TERM_YEARS;
        if (program.isEmpty()) {
            problems.add("loanProgram is required");
        } else {
            List<PricingProduct> offered = productRepository
                    .findByProgramCodeAndActiveTrueOrderByTermYearsAscInvestorCodeAsc(program);
            if (offered.isEmpty()) {
                List<String> active = productRepository.findByActiveTrueOrderByProgramCodeAscTermYearsAscInvestorCodeAsc().stream()
                        .map(PricingProduct::getProgramCode)
                        .distinct()
                        .toList();
                problems.add("loanProgram '" + program + "' is not an active program; active programs: " + active);
            } else if (termInRange && offered.stream().noneMatch(product -> termYears.equals(product.getTermYears()))) {
                List<Integer> terms = offered.stream().map(PricingProduct::getTermYears).distinct().toList();
                problems.add("loanProgram '" + program + "' is not offered at " + termYears
                        + " years; terms on offer: " + terms);
            }
        }
        if (!PROPERTY_USES.contains(use)) {
            problems.add("propertyUse must be one of " + PROPERTY_USES);
        }
        if (!termInRange) {
            problems.add("termYears must be between 1 and " + MAX_TERM_YEARS);
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid quote request: " + String.join("; ", problems));
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private Map<String, String> investorNames() {
        return investorRepository.findAll().stream()
                .collect(Collectors.toMap(Investor::getCode, Investor::getName));
    }

    private static LoanProgramSummary toSummary(PricingProduct product, Map<String, String> investorNames) {
        return new LoanProgramSummary(
                product.getProgramCode(),
                product.getProductName(),
                product.getBaseRate(),
                product.getTermYears(),
                product.getInvestorCode(),
                investorNames.getOrDefault(product.getInvestorCode(), product.getInvestorCode()));
    }

    private static RateQuoteOption toOption(QuoteOption option) {
        return new RateQuoteOption(
                option.investorCode(),
                option.investorName(),
                option.investorType(),
                option.productName(),
                option.rate(),
                option.apr(),
                option.monthlyPayment(),
                option.cashToClose(),
                option.markupPoints(),
                option.markupCost(),
                option.rateSource(),
                option.rateSheetId(),
                option.termsVersionId(),
                option.markupVersionId(),
                option.pros(),
                option.cons(),
                option.suggested());
    }

    /**
     * Catalog-facing result shape for the two program tools. Kept separate from
     * PricingProduct (the JPA entity) so the agent contract never exposes internal
     * columns like the primary key or the active flag — only what an agent needs.
     */
    public record LoanProgramSummary(
            String programCode,
            String productName,
            BigDecimal baseRate,
            Integer termYears,
            String investorCode,
            String investorName
    ) {
    }

    /**
     * One priced product in a quote. {@code rateSource} is RATE_SHEET when the rate came from
     * the investor's own active sheet and BASE_RATE when it fell back to the product's base
     * rate. {@code rateSheetId}, {@code termsVersionId} and {@code markupVersionId} name the
     * rows that produced the option.
     */
    public record RateQuoteOption(
            String investorCode,
            String investorName,
            String investorType,
            String productName,
            BigDecimal rate,
            BigDecimal apr,
            BigDecimal monthlyPayment,
            BigDecimal cashToClose,
            BigDecimal markupPoints,
            BigDecimal markupCost,
            String rateSource,
            Long rateSheetId,
            Long termsVersionId,
            Long markupVersionId,
            List<String> pros,
            List<String> cons,
            boolean suggested
    ) {
    }

    /** A product for the requested program and term that this scenario does not qualify for. */
    public record NotOffered(
            String investorCode,
            String investorName,
            String productName,
            List<String> reasons
    ) {
    }

    /**
     * The tool's return shape. Spring AI serializes this record to JSON and
     * includes its structure in the tool schema, so the agent knows exactly
     * what fields come back. A dedicated record (rather than returning the
     * internal QuoteDecision) keeps the agent contract decoupled from internals.
     */
    public record RateQuoteResult(
            BigDecimal estimatedRate,
            BigDecimal estimatedApr,
            BigDecimal estimatedMonthlyPayment,
            BigDecimal estimatedCashToClose,
            String qualificationTier,
            List<RateQuoteOption> options,
            String suggestedInvestor,
            String suggestionReason,
            List<NotOffered> notOffered,
            String pricedAt
    ) {
    }
}
