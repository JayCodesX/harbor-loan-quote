import { formatCurrency, formatPercent } from '../lib/demoApp'

// The notice shown wherever the example catalog's investor names appear next to numbers.
export const EXAMPLE_DATA_NOTICE =
  "Example data. Investor names are for illustration only. All rates, prices and eligibility rules are invented and are not these companies' actual terms."

const INVESTOR_TYPE_LABELS = {
  AGENCY: 'Agency',
  GOVERNMENT: 'Government',
  AGGREGATOR: 'Aggregator',
  INSTITUTIONAL: 'Institutional investor',
  PORTFOLIO: 'Portfolio lender',
}

function formatPoints(value) {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '--'
  }
  return `${Number(value).toFixed(3)} points`
}

/**
 * One card per loan product the borrower qualifies for, side by side. Each card is one
 * investor's offer, priced from that investor's own rate sheet, with its pros and cons.
 * The engine's suggested option carries a tag and the reason it was suggested.
 *
 * When onSelect is given the borrower can pick the option the lead is captured on.
 */
export default function QuoteOptions({ quote, selectedProductId, onSelect, capturedProductId }) {
  const options = quote?.options ?? []
  const notOffered = quote?.ineligibleProducts ?? []

  if (!quote || (options.length === 0 && notOffered.length === 0)) {
    return null
  }

  return (
    <section className="borrower-v3-card borrower-v3-options" aria-labelledby="quote-options-title">
      <div className="borrower-v3-options-head">
        <h2 id="quote-options-title" className="borrower-v3-panel-title">
          {options.length === 0
            ? 'No loan product fits this scenario'
            : options.length === 1
              ? 'Your loan option'
              : `Your ${options.length} loan options`}
        </h2>
        {options.length > 0 ? (
          <p className="borrower-v3-options-intro">
            One option for each loan product you qualify for. Each is priced from the rate sheet of the investor
            that buys that loan.
          </p>
        ) : (
          <p className="borrower-v3-options-intro">
            Every product for this program and term has a rule this scenario does not meet. The reasons are below.
          </p>
        )}
      </div>

      {options.length > 0 ? (
        <div className="borrower-v3-option-grid">
          {options.map((option) => {
            const isSelected = selectedProductId === option.productId
            const isCaptured = capturedProductId === option.productId
            return (
              <article
                key={option.productId}
                data-testid={`quote-option-${option.investorCode}`}
                className={`borrower-v3-option${option.suggested ? ' borrower-v3-option-suggested' : ''}${isSelected ? ' borrower-v3-option-selected' : ''}`}
              >
                <header className="borrower-v3-option-head">
                  <div>
                    <h3 className="borrower-v3-option-investor">{option.investorName}</h3>
                    <p className="borrower-v3-option-product">
                      {option.productName}
                      {INVESTOR_TYPE_LABELS[option.investorType] ? ` · ${INVESTOR_TYPE_LABELS[option.investorType]}` : ''}
                    </p>
                  </div>
                  <div className="borrower-v3-option-tags">
                    {option.suggested ? <span className="borrower-v3-option-tag">Suggested</span> : null}
                    {isCaptured ? <span className="borrower-v3-option-tag borrower-v3-option-tag-captured">Your choice</span> : null}
                  </div>
                </header>

                {option.suggested && quote.suggestionReason ? (
                  <p className="borrower-v3-option-reason">{quote.suggestionReason}</p>
                ) : null}

                <dl className="borrower-v3-option-figures">
                  <div><dt>Rate</dt><dd>{formatPercent(option.rate)}</dd></div>
                  <div><dt>APR</dt><dd>{formatPercent(option.apr)}</dd></div>
                  <div><dt>Monthly payment</dt><dd>{formatCurrency(option.monthlyPayment)}</dd></div>
                  <div><dt>Cash to close</dt><dd>{formatCurrency(option.cashToClose)}</dd></div>
                </dl>

                <ul className="borrower-v3-option-lines">
                  <li>
                    <span>Investor markup</span>
                    <strong>
                      {Number(option.markupPoints) > 0
                        ? `${formatPoints(option.markupPoints)} (${formatCurrency(option.markupCost)})`
                        : 'None'}
                    </strong>
                  </li>
                  {option.llpaPoints !== null && option.llpaPoints !== undefined ? (
                    <li>
                      <span>Loan-level price adjustments</span>
                      <strong>
                        {Number(option.llpaPoints) === 0
                          ? 'None'
                          : `${formatPoints(option.llpaPoints)} (${formatCurrency(option.llpaCost)})`}
                      </strong>
                    </li>
                  ) : null}
                  <li>
                    <span>Rate source</span>
                    <strong>
                      {option.rateSource === 'RATE_SHEET'
                        ? `${option.investorName} rate sheet #${option.rateSheetId}`
                        : 'Product base rate'}
                    </strong>
                  </li>
                </ul>

                <div className="borrower-v3-option-proscons">
                  <div>
                    <h4>Pros</h4>
                    {option.pros?.length ? (
                      <ul>{option.pros.map((line) => <li key={line}>{line}</li>)}</ul>
                    ) : (
                      <p>Nothing stands out against the other options.</p>
                    )}
                  </div>
                  <div>
                    <h4>Cons</h4>
                    {option.cons?.length ? (
                      <ul>{option.cons.map((line) => <li key={line}>{line}</li>)}</ul>
                    ) : (
                      <p>Nothing stands out against the other options.</p>
                    )}
                  </div>
                </div>

                {onSelect ? (
                  <button
                    type="button"
                    className={`borrower-v3-btn ${isSelected ? 'borrower-v3-btn-primary' : 'borrower-v3-btn-secondary'}`}
                    aria-pressed={isSelected}
                    onClick={() => onSelect(option.productId)}
                  >
                    {isSelected ? 'Selected' : 'Choose this option'}
                  </button>
                ) : null}
              </article>
            )
          })}
        </div>
      ) : null}

      {notOffered.length > 0 ? (
        <div className="borrower-v3-not-offered">
          <h3>Not offered for this scenario</h3>
          <ul>
            {notOffered.map((product) => (
              <li key={product.productId} data-testid={`quote-not-offered-${product.investorCode}`}>
                <strong>{product.productName}</strong>
                {product.reasons?.map((reason) => <span key={reason}> {reason}</span>)}
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      <p className="borrower-v3-example-note">{EXAMPLE_DATA_NOTICE}</p>
    </section>
  )
}
