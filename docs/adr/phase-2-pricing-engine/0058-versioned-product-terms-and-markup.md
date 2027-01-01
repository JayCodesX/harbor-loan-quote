# ADR 0058: Product Terms and Markup Are Versioned by Effective Time

## Status
Accepted

## Date
2026-12-31

## Phase
2: Pricing Engine

---

## Context

With ADR-0057 a product is one investor buying one program at one term, and a quote option is priced under that product's terms. Those terms do not stand still. An investor tightens a credit score floor, raises a loan limit, stops buying investment properties, and announces it with a date it takes effect. Over the years the list of terms also grows: a field that did not exist when a product was set up gets added later.

Three things follow.

- A quote has to be explainable after the fact. If the terms are edited in place, a quote from last month can no longer be checked against the rules it was priced under.
- A change is often announced ahead of time, so it has to be possible to enter it now and have it take effect later.
- An old version must still read correctly after a field has been added that it was written before.

Markup is a separate matter from terms. Terms say who qualifies. Markup is what the investor adds to the price. They change for different reasons and at different times, and a price change should not look like an eligibility change.

ADR-0019 already treats a published rate sheet as immutable and supersedes it with a new one. This decision applies the same idea to a product's terms and to its markup.

---

## Decision

**The product row holds identity only.** Investor, program and term are set when the product is created and never change. The row also keeps a display name, an active flag and the fallback base rate.

**Terms live in immutable version rows.** `product_terms_version` has one row per version of a product's terms, with `effective_from` and `effective_to`. A version is in effect from its `effective_from` up to, but not including, its `effective_to`. A null `effective_to` means it is still open.

**A change is a new version.** Saving changed terms writes a new row and closes the previous one by setting its `effective_to` to the new row's `effective_from`. That closing write is the only update a row ever receives. Nothing else is edited, and nothing is deleted.

**Windows never overlap and never leave a gap.** A new version must start after every version the product already has, and not in the past. It may start in the future, in which case the current version stays in effect until then. Because a version can only be appended after the latest one, what was in effect at any earlier moment never changes.

**Each version records the shape it was written in.** The terms every version has (minimum credit score, maximum loan-to-value, loan amount range, occupancies) are columns. A field added later goes in a typed attributes document on the row, and `schema_version` says which set of fields the row was written with. Each later field is declared once, in `TermsAttribute`, with its type, the schema version that introduced it and the meaning of its absence. A reader resolves a version through `ProductTerms`, which gives an older version the declared default for any field it predates. The first such field is maximum debt-to-income, introduced in schema version 2: a version written before it is read as having no limit.

**A release is a shared label.** Versions belong to a product. When an investor changes several products at once, each affected product gets its own new version, and they share a release label and an effective time.

**Markup has its own history on the product.** `product_markup_version` holds the markup in points with the same rules: immutable rows, `effective_from` and `effective_to`, no overlap, future dating allowed. A markup change does not create a terms version and a terms change does not create a markup version. A product with no markup version in effect has no markup.

**Effective times are UTC.** Every effective time is stored as a UTC date-time without a zone, and the engine reads a UTC clock, so "what is in effect now" does not depend on where a service runs. The admin console takes times in the admin's local zone and converts them before sending.

**Pricing uses what is in effect now and records it.** The engine reads the clock once per quote, takes the terms version and markup version in effect at that moment, and writes both ids on every option along with the rate sheet id. harbor-api stores them with the option and with the lead.

**The cache respects the schedule.** Writing a version evicts the pricing cache. A decision also knows the next moment a scheduled change would alter it (a future-dated version, or a rate sheet starting or expiring) and is never cached past that moment, so a scheduled version takes effect on time without a background job.

---

## Alternatives Considered

### Alternative: Edit terms in place
**Rejected because:** it erases what the rules were. A quote could no longer be checked against the terms that produced it, and a change could not be entered ahead of its effective date.

### Alternative: One investor-wide release row that owns the versions of all its products
**Not chosen because:** most changes touch one product or a few. Versioning per product keeps each product's history independent and lets two products change on different days. The shared release label and effective time already tie an investor-wide change together. A release record can be added later without changing the version rows.

### Alternative: Put markup inside the terms version
**Rejected because:** they are separate things. A price change would create a terms version in which no term changed, and the terms history would stop meaning "the eligibility rules changed here".

### Alternative: A column for every field, added by migration
**Rejected because:** every new field would need a schema change, and an old row could not tell "this field was not set" from "this field did not exist yet". The schema version on the row answers that.

### Alternative: Keep all terms in one JSON document
**Rejected because:** the core terms are the ones every version has and every quote checks. As columns they are typed and constrained by the database.

### Alternative: A scheduled job that activates future-dated versions
**Rejected because:** nothing needs activating. A version is in effect when the clock says so. The only thing a schedule could go stale in is the cache, and capping each cached decision at the next scheduled change handles that exactly.

---

## Consequences

### Positive

- Any past quote option can be traced to the exact terms, markup and rate sheet that priced it, including after all three have been replaced.
- A change can be entered in advance and takes effect at its time.
- Adding a field is one declaration in code. Old versions keep reading correctly without being rewritten.
- The rule is the same for terms, markup and rate sheets: publish a new one, keep the old one.

### Negative

- A mistake in a version cannot be corrected in place. It is superseded by a new version, and the wrong one stays in the history with the window it was in effect.
- A version cannot be backdated, so terms that should have applied from an earlier date cannot be entered as such.
- History grows for as long as a product lives.
- A product with no terms version in effect is not offered. That includes a new product whose only version is dated in the future.
- The default for an absent field is a decision that has to be made and written down each time a field is added.

---

## Follow-up

- Loan-level price adjustments still have a single effective date and an active flag (ADR-0020). They should move to the same version rules.
- An admin view of everything scheduled to change, across products.
- A release record, if investor-wide changes become common enough to need one.
