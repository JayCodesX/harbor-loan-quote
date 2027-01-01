import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'

class EventSourceMock {
  addEventListener() {}
  removeEventListener() {}
  close() {}
}

// URL-based mock so initial useEffect fetches (legalPolicies, locationOptions, etc.)
// don't consume mocks intended for specific API operations.
function mockFetch(routes = {}) {
  return vi.fn((url) => {
    for (const [pattern, payload] of Object.entries(routes)) {
      if (url.includes(pattern)) {
        return Promise.resolve({
          ok: true,
          status: 200,
          json: async () => payload,
          // callApi reads the body via response.text() (to tolerate empty 202/204
          // bodies), so the mock must serve the payload as text too — matching real fetch.
          text: async () => (payload == null ? '' : JSON.stringify(payload)),
        })
      }
    }
    return Promise.resolve({ ok: false, status: 404, json: async () => null, text: async () => '' })
  })
}

// A public quote with two priced options and one product the scenario does not qualify for.
function quoteWithOptions() {
  return {
    id: 17,
    sessionId: 'test-session-id',
    processingStatus: 'COMPLETED',
    quoteStage: 'PUBLIC',
    quoteStatus: 'ESTIMATED',
    estimatedRate: 6.175,
    estimatedMonthlyPayment: 1954.74,
    estimatedCashToClose: 89600,
    suggestedProductId: 2,
    suggestionReason: 'Lowest monthly payment of the 2 options.',
    options: [
      {
        productId: 1,
        investorCode: 'FANNIE_MAE',
        investorName: 'Fannie Mae',
        investorType: 'AGENCY',
        productName: 'Fannie Mae Conventional 30 Fixed',
        rate: 6.3,
        apr: 6.48,
        monthlyPayment: 1980.73,
        cashToClose: 88400,
        rateSource: 'RATE_SHEET',
        rateSheetId: 11,
        termsVersionId: 21,
        markupVersionId: null,
        markupPoints: 0,
        markupCost: 0,
        llpaPoints: null,
        llpaCost: null,
        pros: ['Lowest cash to close of the 2 options.', 'No investor markup.'],
        cons: ['Monthly payment is $25.99 higher than the lowest option.'],
        suggested: false,
      },
      {
        productId: 2,
        investorCode: 'WELLS_FARGO',
        investorName: 'Wells Fargo',
        investorType: 'AGGREGATOR',
        productName: 'Wells Fargo Conventional 30 Fixed',
        rate: 6.175,
        apr: 6.355,
        monthlyPayment: 1954.74,
        cashToClose: 89600,
        rateSource: 'RATE_SHEET',
        rateSheetId: 12,
        termsVersionId: 22,
        markupVersionId: 32,
        markupPoints: 0.375,
        markupCost: 1200,
        llpaPoints: null,
        llpaCost: null,
        pros: ['Lowest rate and monthly payment of the 2 options.'],
        cons: [
          'Cash to close is $1,200 higher than the lowest option.',
          'Investor markup of 0.375 points adds $1,200 to cash to close.',
        ],
        suggested: true,
      },
    ],
    ineligibleProducts: [
      {
        productId: 5,
        investorCode: 'JPM',
        investorName: 'JPM',
        productName: 'JPM Conventional 30 Fixed',
        termsVersionId: 25,
        reasons: ["Loan-to-value 88.57% is above this product's maximum of 80%."],
      },
    ],
  }
}

describe('Borrower demo app', () => {
  beforeEach(() => {
    vi.stubGlobal('EventSource', EventSourceMock)
    vi.stubGlobal('crypto', { randomUUID: () => 'test-session-id' })
    window.localStorage.clear()
    window.sessionStorage.clear()
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
  })

  it('loads the borrower-facing quote home by default', () => {
    vi.stubGlobal('fetch', mockFetch())
    render(<App />)

    expect(screen.getByText('Get a credible home loan quote before filling out a long mortgage form.')).toBeInTheDocument()
    expect(screen.getByText('See an estimate in under a minute')).toBeInTheDocument()
    expect(screen.queryByText('Quote funnel')).not.toBeInTheDocument()
    expect(screen.queryByText('Workspace')).not.toBeInTheDocument()
    expect(screen.queryByText('API Docs')).not.toBeInTheDocument()
  })

  it('submits a public quote from the home experience', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/loan-quotes/public': {
        id: 17,
        sessionId: 'test-session-id',
        processingStatus: 'COMPLETED',
        quoteStage: 'PUBLIC',
        quoteStatus: 'PENDING_PRICING',
        estimatedMonthlyPayment: 2841,
        duplicate: false,
      },
    }))

    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'See result' }))

    await waitFor(() => expect(screen.getByText('Initial quote result')).toBeInTheDocument())
    expect(screen.getByText('Confidence is moderate. Add borrower details to tighten lender + agent fit.')).toBeInTheDocument()
  })

  it('shows one option per investor side by side with pros, cons and a suggested tag', async () => {
    vi.stubGlobal('fetch', mockFetch({ '/loan-quotes/public': quoteWithOptions() }))

    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: 'See result' }))

    await waitFor(() => expect(screen.getByText('Your 2 loan options')).toBeInTheDocument())
    const fannie = within(screen.getByTestId('quote-option-FANNIE_MAE'))
    const wells = within(screen.getByTestId('quote-option-WELLS_FARGO'))

    expect(fannie.getByText('Fannie Mae')).toBeInTheDocument()
    expect(fannie.getByText('6.3%')).toBeInTheDocument()
    expect(fannie.getByText('$88,400.00')).toBeInTheDocument()
    expect(fannie.getByText('No investor markup.')).toBeInTheDocument()
    expect(fannie.getByText('Monthly payment is $25.99 higher than the lowest option.')).toBeInTheDocument()
    expect(fannie.getByText('Fannie Mae rate sheet #11')).toBeInTheDocument()
    expect(fannie.queryByText('Suggested')).not.toBeInTheDocument()

    expect(wells.getByText('Wells Fargo')).toBeInTheDocument()
    expect(wells.getByText('Suggested')).toBeInTheDocument()
    expect(wells.getByText('Lowest monthly payment of the 2 options.')).toBeInTheDocument()
    expect(wells.getByText('0.375 points ($1,200.00)')).toBeInTheDocument()
    expect(wells.getByText('Investor markup of 0.375 points adds $1,200 to cash to close.')).toBeInTheDocument()

    // The headline payment is the suggested option's.
    expect(screen.getByText('Estimated monthly payment on the suggested option:', { exact: false })).toBeInTheDocument()
    expect(screen.getAllByText('$1,954.74').length).toBeGreaterThan(0)

    expect(within(screen.getByTestId('quote-not-offered-JPM'))
      .getByText("Loan-to-value 88.57% is above this product's maximum of 80%.", { exact: false })).toBeInTheDocument()
    expect(screen.getByText(/^Example data\. Investor names are for illustration only\./)).toBeInTheDocument()
  })

  it('starts with the suggested option selected and lets the borrower choose another', async () => {
    vi.stubGlobal('fetch', mockFetch({ '/loan-quotes/public': quoteWithOptions() }))

    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: 'See result' }))
    await waitFor(() => expect(screen.getByText('Your 2 loan options')).toBeInTheDocument())

    const fannie = within(screen.getByTestId('quote-option-FANNIE_MAE'))
    const wells = within(screen.getByTestId('quote-option-WELLS_FARGO'))
    expect(wells.getByRole('button', { name: 'Selected' })).toHaveAttribute('aria-pressed', 'true')

    fireEvent.click(fannie.getByRole('button', { name: 'Choose this option' }))

    expect(fannie.getByRole('button', { name: 'Selected' })).toHaveAttribute('aria-pressed', 'true')
    expect(wells.getByRole('button', { name: 'Choose this option' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('says so when an option was priced from the base rate instead of a rate sheet', async () => {
    const quote = quoteWithOptions()
    quote.options[0] = {
      ...quote.options[0],
      rateSource: 'BASE_RATE',
      rateSheetId: null,
      cons: ["Fannie Mae has no active rate sheet. Priced from the product's base rate."],
    }
    vi.stubGlobal('fetch', mockFetch({ '/loan-quotes/public': quote }))

    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: 'See result' }))
    await waitFor(() => expect(screen.getByText('Your 2 loan options')).toBeInTheDocument())

    const fannie = within(screen.getByTestId('quote-option-FANNIE_MAE'))
    expect(fannie.getByText('Product base rate')).toBeInTheDocument()
    expect(fannie.getByText("Fannie Mae has no active rate sheet. Priced from the product's base rate.")).toBeInTheDocument()
  })

  it('explains why when no loan product fits instead of showing a rate', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/loan-quotes/public': {
        id: 19,
        processingStatus: 'COMPLETED',
        quoteStage: 'PUBLIC',
        quoteStatus: 'NO_ELIGIBLE_PRODUCT',
        estimatedMonthlyPayment: null,
        options: [],
        suggestedProductId: null,
        ineligibleProducts: [
          {
            productId: 12,
            investorCode: 'JPM',
            investorName: 'JPM',
            productName: 'JPM Jumbo 30 Fixed',
            termsVersionId: 12,
            reasons: ["Loan amount $465,000 is below this product's minimum of $800,000.01."],
          },
        ],
      },
    }))

    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: 'See result' }))

    await waitFor(() => expect(screen.getAllByText('No loan product fits this scenario').length).toBe(2))
    expect(screen.getByText("Loan amount $465,000 is below this product's minimum of $800,000.01.", { exact: false })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Refine quote' })).not.toBeInTheDocument()
    expect(screen.queryByText('Initial quote result')).not.toBeInTheDocument()
  })

  it('routes unauthenticated users to sign in when they try to refine a quote', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/loan-quotes/public': {
        id: 17,
        processingStatus: 'COMPLETED',
        quoteStatus: 'PENDING_PRICING',
        estimatedMonthlyPayment: 2841,
      },
    }))

    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'See result' }))
    await waitFor(() => expect(screen.getByText('Initial quote result')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: 'Refine quote' }))
    expect(screen.getByText('Save and refine your quote')).toBeInTheDocument()
  })

  it('signs in and reflects authenticated state in the navigation', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/auth/login': {
        accessToken: 'token-123',
        tokenType: 'Bearer',
        expiresIn: 900,
        email: 'borrower@example.com',
        role: 'BORROWER',
      },
    }))

    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }))

    fireEvent.change(screen.getByPlaceholderText('Email'), {
      target: { name: 'email', value: 'borrower@example.com' },
    })
    fireEvent.change(screen.getByPlaceholderText('Password'), {
      target: { name: 'password', value: 'secret' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }))

    await waitFor(() => expect(screen.getByRole('button', { name: 'Sign Out' })).toBeInTheDocument())
  })

  it('opens the calculators view and runs the mortgage calculator', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/loans/mortgage-payment': {
        monthlyPayment: 2275.45,
        financedPrincipal: 360000,
        numberOfPayments: 360,
      },
    }))

    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'Calculators' }))
    fireEvent.click(screen.getByRole('button', { name: 'Calculate payment' }))

    await waitFor(() => expect(screen.getByText('$2,275.45')).toBeInTheDocument())
    expect(screen.getByText('$360,000.00')).toBeInTheDocument()
  })

  it('runs the amortization calculator from the calculators view', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/loans/amortization': {
        monthlyPayment: 2212.11,
        principal: 350000,
        numberOfPayments: 360,
      },
    }))

    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'Calculators' }))
    fireEvent.click(screen.getByRole('button', { name: 'Amortization' }))
    fireEvent.click(screen.getByRole('button', { name: 'Calculate amortization' }))

    await waitFor(() => expect(screen.getByText('$2,212.11')).toBeInTheDocument())
    expect(screen.getByText('$350,000.00')).toBeInTheDocument()
  })
})
