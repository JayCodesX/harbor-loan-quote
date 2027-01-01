package com.jaycodesx.mortgage.pricing.model;

/**
 * What an investor does with the loans it buys from the originating lender.
 */
public enum InvestorType {
    /** Fannie Mae and Freddie Mac: buy conforming loans and guarantee the securities built from them. */
    AGENCY,
    /** Ginnie Mae: guarantees securities backed by government-insured loans such as FHA and VA. */
    GOVERNMENT,
    /** Buys loans from lenders and resells them, usually to the agencies. */
    AGGREGATOR,
    /** Buys loans to build its own mortgage-backed securities and sell those to other investors. */
    INSTITUTIONAL,
    /** Buys loans and keeps them on its own books. */
    PORTFOLIO,
    /** Carried over from before investors were records; an admin has not classified it yet. */
    UNCLASSIFIED
}
