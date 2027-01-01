import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import {
  formatApiDateTime,
  parseApiDateTime,
  parseRateSheetEntries,
  toApiDateTime,
} from './lib/adminApp'

const AUTH_KEY = 'harbor-loan-quote-auth'
const EXAMPLE_DATA_NOTE = "Example data. Investor names are for illustration only. All rates, prices and eligibility rules are invented and are not these companies' actual terms."

function mockSummary() {
  return {
    auth: { totalUsers: 3, adminUsers: 1, standardUsers: 2 },
    borrowers: { totalBorrowers: 4, averageCreditScore: 716.5, creditScoreBands: [] },
    pricing: { totalProducts: 4, activeProducts: 4, activeRateSheets: 5, activeAdjustmentRules: 16, programDistribution: [] },
    leads: { totalLeads: 3, leadStatusDistribution: [], leadSourceDistribution: [] },
    notifications: { cachedQuoteSnapshots: 1 },
    quotes: { quotesStarted: 8, quotesCompleted: 11, quotesFailed: 0, quotesDeduped: 0, sessionsWithQuotes: 1, authenticatedSessions: 0, sessionsWithRefinements: 0, leadConvertedSessions: 0, averagePricingDurationMs: 1987, averageLeadDurationMs: 2636, quoteRefinementsRequested: 0 },
  }
}

function mockInvestors() {
  return [
    { id: 1, code: 'FANNIE_MAE', name: 'Fannie Mae', investorType: 'AGENCY', active: true, productCount: 2 },
    { id: 2, code: 'PENNYMAC', name: 'PennyMac', investorType: 'AGGREGATOR', active: true, productCount: 1 },
    { id: 3, code: 'HARBOR_PORTFOLIO', name: 'Harbor Portfolio', investorType: 'PORTFOLIO', active: false, productCount: 0 },
  ]
}

function termsVersion(overrides = {}) {
  return {
    id: 12,
    productId: 7,
    versionNumber: 2,
    schemaVersion: 2,
    releaseLabel: 'Debt-to-income limit',
    effectiveFrom: '2026-12-01T09:00:00',
    effectiveTo: null,
    status: 'IN_EFFECT',
    minCreditScore: 620,
    maxLtv: 97,
    minLoanAmount: 50000,
    maxLoanAmount: 800000,
    occupancies: ['PRIMARY_RESIDENCE', 'SECOND_HOME'],
    attributes: { maxDebtToIncome: 45 },
    fieldsNotInThisVersion: [],
    createdAt: '2026-11-20T10:00:00',
    ...overrides,
  }
}

function markupVersion(overrides = {}) {
  return {
    id: 31,
    productId: 7,
    versionNumber: 1,
    releaseLabel: 'Initial markup',
    effectiveFrom: '2026-11-01T09:00:00',
    effectiveTo: null,
    status: 'IN_EFFECT',
    markupPoints: 0.25,
    createdAt: '2026-11-01T09:00:00',
    ...overrides,
  }
}

function mockProducts() {
  return [
    {
      id: 6,
      investorCode: 'FANNIE_MAE',
      investorName: 'Fannie Mae',
      programCode: 'CONVENTIONAL',
      termYears: 15,
      productTermId: 'CONVENTIONAL_15',
      productName: 'Conventional 15 Year Fixed',
      baseRate: 5.75,
      active: true,
      currentTerms: termsVersion({ id: 10, productId: 6, versionNumber: 1 }),
      currentMarkup: null,
      termsVersionCount: 1,
      markupVersionCount: 0,
    },
    {
      id: 7,
      investorCode: 'FANNIE_MAE',
      investorName: 'Fannie Mae',
      programCode: 'CONVENTIONAL',
      termYears: 30,
      productTermId: 'CONVENTIONAL_30',
      productName: 'Conventional 30 Year Fixed',
      baseRate: 6.125,
      active: true,
      currentTerms: termsVersion(),
      currentMarkup: markupVersion(),
      termsVersionCount: 2,
      markupVersionCount: 1,
    },
    {
      id: 8,
      investorCode: 'PENNYMAC',
      investorName: 'PennyMac',
      programCode: 'FHA',
      termYears: 30,
      productTermId: 'FHA_30',
      productName: 'FHA Streamline',
      baseRate: 5.875,
      active: false,
      currentTerms: null,
      currentMarkup: null,
      termsVersionCount: 0,
      markupVersionCount: 0,
    },
  ]
}

function mockTermsHistory() {
  return [
    termsVersion(),
    termsVersion({
      id: 11,
      versionNumber: 1,
      schemaVersion: 1,
      releaseLabel: null,
      effectiveFrom: '2026-10-01T09:00:00',
      effectiveTo: '2026-12-01T09:00:00',
      status: 'CLOSED',
      attributes: { maxDebtToIncome: null },
      fieldsNotInThisVersion: ['maxDebtToIncome'],
    }),
  ]
}

// An error answer for mockFetch, shaped like the API's 4xx responses.
function rejected(status, message) {
  return { mockError: { status, body: JSON.stringify({ message }) } }
}

// URL-based mock. A route key is a path fragment such as '/admin/products', or a method and
// a fragment such as 'POST /admin/products'. The longest matching key wins, so a nested path
// beats its parent. Routes are never consumed, which avoids ordering issues with concurrent
// fetches.
function mockFetch(routes = {}) {
  return vi.fn((url, options = {}) => {
    const method = options.method || 'GET'
    const key = Object.keys(routes)
      .filter((candidate) => {
        const [routeMethod, fragment] = candidate.includes(' ') ? candidate.split(' ') : [null, candidate]
        return (!routeMethod || routeMethod === method) && url.includes(fragment)
      })
      .sort((a, b) => b.length - a.length)[0]

    if (!key) {
      return Promise.resolve({ ok: false, status: 404, json: async () => null, text: async () => '' })
    }

    const payload = routes[key]
    if (payload?.mockError) {
      return Promise.resolve({
        ok: false,
        status: payload.mockError.status,
        json: async () => JSON.parse(payload.mockError.body),
        text: async () => payload.mockError.body,
      })
    }

    return Promise.resolve({
      ok: true,
      status: 200,
      json: async () => payload,
      text: async () => '',
    })
  })
}

// The requests the app made with this method to a URL ending in this path.
function requestsTo(fetchMock, method, pathEnding) {
  return fetchMock.mock.calls.filter(([url, options = {}]) => (options.method || 'GET') === method && url.endsWith(pathEnding))
}

function sentBody(fetchMock, method, pathEnding) {
  const calls = requestsTo(fetchMock, method, pathEnding)
  expect(calls).toHaveLength(1)
  return JSON.parse(calls[0][1].body)
}

function pricingRoutes(extra = {}) {
  return {
    '/metrics/admin/summary': mockSummary(),
    '/admin/investors': mockInvestors(),
    '/admin/products': mockProducts(),
    '/admin/products/7/terms-versions': mockTermsHistory(),
    '/admin/products/7/markup-versions': [markupVersion()],
    ...extra,
  }
}

function seedAdminSession() {
  window.sessionStorage.setItem(AUTH_KEY, JSON.stringify({
    accessToken: 'admin-token',
    role: 'ADMIN',
    email: 'admin@example.com',
  }))
}

async function openTab(routes, tabName) {
  seedAdminSession()
  const fetchMock = mockFetch(routes)
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  await waitFor(() => expect(screen.getByText('Quote funnel')).toBeInTheDocument())
  fireEvent.click(screen.getByRole('button', { name: tabName }))
  return fetchMock
}

async function openPricing(extraRoutes = {}) {
  const fetchMock = await openTab(pricingRoutes(extraRoutes), 'Pricing')
  await waitFor(() => expect(screen.getByRole('button', { name: /Conventional 30 Year Fixed/ })).toBeInTheDocument())
  await waitFor(() => expect(screen.getAllByRole('option', { name: 'Fannie Mae (FANNIE_MAE)' })).toHaveLength(2))
  return fetchMock
}

async function openProductForEdit(extraRoutes = {}) {
  const fetchMock = await openPricing(extraRoutes)
  fireEvent.click(screen.getByRole('button', { name: /Conventional 30 Year Fixed/ }))
  await waitFor(() => expect(screen.getByRole('heading', { name: 'Edit product' })).toBeInTheDocument())
  return fetchMock
}

function setField(container, label, value) {
  fireEvent.change(within(container).getByLabelText(label), { target: { value } })
}

describe('Admin console', () => {
  beforeEach(() => {
    vi.stubGlobal('crypto', { randomUUID: () => 'admin-session-id' })
    window.localStorage.clear()
    window.sessionStorage.clear()
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
  })

  it('shows a direct admin sign-in form when there is no session', () => {
    vi.stubGlobal('fetch', mockFetch())
    render(<App />)
    expect(screen.getByText(/Sign in to Mortgage Desk/i)).toBeInTheDocument()
  })

  it('signs in directly and loads the dashboard', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/auth/login': { accessToken: 'admin-token', tokenType: 'Bearer', expiresIn: 900, email: 'admin@example.com', role: 'ADMIN' },
      '/metrics/admin/summary': mockSummary(),
    }))

    render(<App />)

    // Fill in required fields so HTML5 validation does not block submission in jsdom.
    fireEvent.change(screen.getByPlaceholderText('admin@harborloanquotes.com'), {
      target: { name: 'email', value: 'admin@example.com' },
    })
    fireEvent.change(screen.getByPlaceholderText('Password'), {
      target: { name: 'password', value: 'secret' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

    await waitFor(() => expect(screen.getByText('Quote funnel')).toBeInTheDocument())
    expect(screen.getByText('Operational highlights')).toBeInTheDocument()
  })

  it('shows the sign-in error message from a JSON error body', async () => {
    vi.stubGlobal('fetch', mockFetch({
      '/auth/login': rejected(401, 'Invalid email or password'),
    }))

    render(<App />)
    fireEvent.change(screen.getByPlaceholderText('admin@harborloanquotes.com'), { target: { value: 'admin@example.com' } })
    fireEvent.change(screen.getByPlaceholderText('Password'), { target: { value: 'wrong' } })
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

    await waitFor(() => expect(screen.getByText('Invalid email or password')).toBeInTheDocument())
  })

  it('rejects non-admin sessions', () => {
    window.sessionStorage.setItem(AUTH_KEY, JSON.stringify({ accessToken: 'user-token', role: 'USER', email: 'user@example.com' }))
    vi.stubGlobal('fetch', mockFetch())
    render(<App />)
    expect(screen.getByText(/does not have the ADMIN role/i)).toBeInTheDocument()
  })

  it('shows pricing tab and can load products', async () => {
    await openPricing()

    const list = screen.getByRole('region', { name: 'Pricing products' })
    const row = within(list).getByRole('button', { name: /Conventional 30 Year Fixed/ })
    expect(row).toHaveTextContent('Fannie Mae • Conventional 30 Year Fixed')
    expect(row).toHaveTextContent('CONVENTIONAL 30 year • Base rate 6.125% • Markup 0.25 points • 2 terms versions')

    const inactiveRow = within(list).getByRole('button', { name: /FHA Streamline/ })
    expect(inactiveRow).toHaveTextContent('PennyMac • FHA Streamline (inactive)')
    expect(inactiveRow).not.toHaveTextContent('Markup')

    expect(screen.queryByRole('button', { name: /delete/i })).not.toBeInTheDocument()
  })

  it('does not keep asking for products when the catalog is empty', async () => {
    const fetchMock = await openTab(pricingRoutes({ '/admin/products': [] }), 'Pricing')

    await waitFor(() => expect(screen.getAllByRole('option', { name: 'Fannie Mae (FANNIE_MAE)' })).toHaveLength(2))
    expect(screen.getByText('No products loaded')).toBeInTheDocument()
    expect(requestsTo(fetchMock, 'GET', '/admin/products')).toHaveLength(1)
  })

  it('lists investors and shows the example data note', async () => {
    await openTab(pricingRoutes(), 'Investors')

    expect(screen.getByRole('heading', { name: 'Investors' })).toBeInTheDocument()
    expect(screen.getByText(EXAMPLE_DATA_NOTE)).toBeInTheDocument()

    const table = await screen.findByRole('table', { name: 'Investor list' })
    await waitFor(() => expect(within(table).getByText('Fannie Mae')).toBeInTheDocument())

    const pennymacRow = within(table).getByText('PennyMac').closest('tr')
    expect(pennymacRow).toHaveTextContent('PENNYMAC')
    expect(pennymacRow).toHaveTextContent('Aggregator (resells to the agencies)')
    expect(pennymacRow).toHaveTextContent('Active')
    expect(within(pennymacRow).getAllByRole('cell')[4]).toHaveTextContent('1')

    const inactiveRow = within(table).getByText('Harbor Portfolio').closest('tr')
    expect(inactiveRow).toHaveTextContent('Portfolio (keeps its loans)')
    expect(inactiveRow).toHaveTextContent('Inactive')
  })

  it('adds an investor with its code, name, type and active flag', async () => {
    const fetchMock = await openTab(pricingRoutes({
      'POST /admin/investors': { id: 4, code: 'OAK_LENDING', name: 'Oak Lending', investorType: 'INSTITUTIONAL', active: true, productCount: 0 },
    }), 'Investors')
    const form = screen.getByRole('region', { name: 'Add investor' })

    setField(form, 'Code', 'oak_lending')
    setField(form, 'Name', 'Oak Lending')
    setField(form, 'Investor type', 'INSTITUTIONAL')
    fireEvent.click(within(form).getByRole('button', { name: 'Save investor' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/investors')).toHaveLength(1))
    expect(sentBody(fetchMock, 'POST', '/admin/investors')).toEqual({
      code: 'OAK_LENDING',
      name: 'Oak Lending',
      investorType: 'INSTITUTIONAL',
      active: true,
    })
  })

  it('edits the name, type and active flag of an investor but not its code', async () => {
    const fetchMock = await openTab(pricingRoutes({
      'PUT /admin/investors/2': { id: 2, code: 'PENNYMAC', name: 'PennyMac Loan Services', investorType: 'AGGREGATOR', active: false, productCount: 1 },
    }), 'Investors')

    fireEvent.click(await screen.findByRole('button', { name: 'Edit PennyMac' }))
    const form = screen.getByRole('region', { name: 'Edit investor' })
    expect(within(form).getByLabelText('Code')).toHaveValue('PENNYMAC')
    expect(within(form).getByLabelText('Code')).toHaveAttribute('readonly')

    setField(form, 'Name', 'PennyMac Loan Services')
    setField(form, 'Active', 'false')
    fireEvent.click(within(form).getByRole('button', { name: 'Save investor' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'PUT', '/admin/investors/2')).toHaveLength(1))
    expect(sentBody(fetchMock, 'PUT', '/admin/investors/2')).toEqual({
      name: 'PennyMac Loan Services',
      investorType: 'AGGREGATOR',
      active: false,
    })
  })

  it('shows the message when saving an investor is rejected', async () => {
    await openTab(pricingRoutes({
      'POST /admin/investors': rejected(400, "Invalid investor: investor 'FANNIE_MAE' already exists"),
    }), 'Investors')
    const form = screen.getByRole('region', { name: 'Add investor' })

    setField(form, 'Code', 'FANNIE_MAE')
    setField(form, 'Name', 'Fannie Mae')
    fireEvent.click(within(form).getByRole('button', { name: 'Save investor' }))

    expect(await within(form).findByRole('alert')).toHaveTextContent("Invalid investor: investor 'FANNIE_MAE' already exists")
  })

  it('creates a product with its investor, term, terms and attributes', async () => {
    const fetchMock = await openPricing({
      'POST /admin/products': { ...mockProducts()[1], id: 9, productName: 'Conventional 20 Year Fixed' },
    })
    const form = screen.getByRole('region', { name: 'New product' })

    // Only active investors can be chosen.
    const investorSelect = within(form).getByLabelText('Investor')
    expect(within(investorSelect).getAllByRole('option').map((option) => option.textContent)).toEqual([
      'Select an investor',
      'Fannie Mae (FANNIE_MAE)',
      'PennyMac (PENNYMAC)',
    ])

    setField(form, 'Investor', 'FANNIE_MAE')
    setField(form, 'Program code', 'conventional')
    setField(form, 'Term (years)', '20')
    setField(form, 'Product name', 'Conventional 20 Year Fixed')
    setField(form, 'Base rate (%)', '6.0000')
    setField(form, 'Minimum credit score', '640')
    setField(form, 'Maximum loan-to-value (%)', '95')
    setField(form, 'Minimum loan amount', '50000')
    setField(form, 'Maximum loan amount', '800000')
    setField(form, 'Maximum debt-to-income (%)', '45')
    setField(form, 'Markup (points)', '0.25')
    fireEvent.click(within(form).getByLabelText('Second home'))
    fireEvent.click(within(form).getByRole('button', { name: 'Save product' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/products')).toHaveLength(1))
    expect(sentBody(fetchMock, 'POST', '/admin/products')).toEqual({
      investorCode: 'FANNIE_MAE',
      programCode: 'CONVENTIONAL',
      termYears: 20,
      productName: 'Conventional 20 Year Fixed',
      baseRate: 6,
      active: true,
      terms: {
        effectiveFrom: null,
        releaseLabel: null,
        minCreditScore: 640,
        maxLtv: 95,
        minLoanAmount: 50000,
        maxLoanAmount: 800000,
        occupancies: ['PRIMARY_RESIDENCE', 'SECOND_HOME'],
        attributes: { maxDebtToIncome: 45 },
      },
      markupPoints: 0.25,
    })
  })

  it('sends empty attributes and no markup when those fields are left blank', async () => {
    const fetchMock = await openPricing({
      'POST /admin/products': { ...mockProducts()[1], id: 9 },
    })
    const form = screen.getByRole('region', { name: 'New product' })

    setField(form, 'Investor', 'PENNYMAC')
    setField(form, 'Product name', 'Conventional 30 Year Fixed')
    setField(form, 'Maximum loan-to-value (%)', '97')
    setField(form, 'Minimum loan amount', '50000')
    setField(form, 'Maximum loan amount', '800000')
    fireEvent.click(within(form).getByRole('button', { name: 'Save product' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/products')).toHaveLength(1))
    const body = sentBody(fetchMock, 'POST', '/admin/products')
    expect(body.terms.attributes).toEqual({})
    expect(body.terms.minCreditScore).toBeNull()
    expect(body.terms.occupancies).toEqual(['PRIMARY_RESIDENCE'])
    expect(body.markupPoints).toBeNull()
  })

  it('shows the message when creating a product is rejected', async () => {
    await openPricing({
      'POST /admin/products': rejected(400, 'Invalid product: FANNIE_MAE already has a CONVENTIONAL 30 year product'),
    })
    const form = screen.getByRole('region', { name: 'New product' })

    setField(form, 'Investor', 'FANNIE_MAE')
    setField(form, 'Product name', 'Conventional 30 Year Fixed')
    setField(form, 'Maximum loan-to-value (%)', '97')
    setField(form, 'Minimum loan amount', '50000')
    setField(form, 'Maximum loan amount', '800000')
    fireEvent.click(within(form).getByRole('button', { name: 'Save product' }))

    expect(await within(form).findByRole('alert')).toHaveTextContent('Invalid product: FANNIE_MAE already has a CONVENTIONAL 30 year product')
  })

  it('shows identity read-only when editing and saves only name, base rate and active', async () => {
    const fetchMock = await openProductForEdit({
      'PUT /admin/products/7': { ...mockProducts()[1], productName: 'Conventional 30 Year' },
    })
    const form = screen.getByRole('region', { name: 'Edit product' })

    expect(within(form).getByLabelText('Investor')).toHaveValue('Fannie Mae (FANNIE_MAE)')
    expect(within(form).getByLabelText('Investor')).toHaveAttribute('readonly')
    expect(within(form).getByLabelText('Program code')).toHaveAttribute('readonly')
    expect(within(form).getByLabelText('Term (years)')).toHaveAttribute('readonly')
    expect(within(form).queryByLabelText('Minimum credit score')).not.toBeInTheDocument()

    setField(form, 'Product name', 'Conventional 30 Year')
    setField(form, 'Base rate (%)', '6.25')
    setField(form, 'Active', 'false')
    fireEvent.click(within(form).getByRole('button', { name: 'Save product' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'PUT', '/admin/products/7')).toHaveLength(1))
    expect(sentBody(fetchMock, 'PUT', '/admin/products/7')).toEqual({
      productName: 'Conventional 30 Year',
      baseRate: 6.25,
      active: false,
    })
    expect(await within(form).findByRole('status')).toHaveTextContent('Product saved.')
  })

  it('saves terms for an existing product as a new terms version', async () => {
    const fetchMock = await openProductForEdit({
      'POST /admin/products/7/terms-versions': termsVersion({ id: 13, versionNumber: 3, minCreditScore: 660 }),
    })
    const terms = screen.getByRole('region', { name: 'Terms' })

    // The form starts from the terms in effect now.
    expect(within(terms).getByLabelText('Minimum credit score')).toHaveValue(620)
    expect(within(terms).getByLabelText('Maximum loan-to-value (%)')).toHaveValue(97)
    expect(within(terms).getByLabelText('Minimum loan amount')).toHaveValue(50000)
    expect(within(terms).getByLabelText('Maximum loan amount')).toHaveValue(800000)
    expect(within(terms).getByLabelText('Maximum debt-to-income (%)')).toHaveValue(45)
    expect(within(terms).getByLabelText('Primary residence')).toBeChecked()
    expect(within(terms).getByLabelText('Second home')).toBeChecked()
    expect(within(terms).getByLabelText('Investment')).not.toBeChecked()
    expect(within(terms).getByLabelText('Takes effect')).toHaveValue('')
    expect(within(terms).getByLabelText('Takes effect')).toHaveAccessibleDescription(
      'Optional. Leave empty to take effect now. Times are in your local time zone.',
    )
    expect(within(terms).getByText(/Saving creates a new terms version\. The current version is kept/)).toBeInTheDocument()

    await waitFor(() => expect(requestsTo(fetchMock, 'GET', '/admin/products/7/terms-versions')).toHaveLength(1))
    setField(terms, 'Minimum credit score', '660')
    fireEvent.click(within(terms).getByRole('button', { name: 'Save as new terms version' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/products/7/terms-versions')).toHaveLength(1))
    expect(sentBody(fetchMock, 'POST', '/admin/products/7/terms-versions')).toEqual({
      effectiveFrom: null,
      releaseLabel: null,
      minCreditScore: 660,
      maxLtv: 97,
      minLoanAmount: 50000,
      maxLoanAmount: 800000,
      occupancies: ['PRIMARY_RESIDENCE', 'SECOND_HOME'],
      attributes: { maxDebtToIncome: 45 },
    })
    expect(requestsTo(fetchMock, 'PUT', '/admin/products/7')).toHaveLength(0)

    // The product list and the history are loaded again after the save.
    expect(await within(terms).findByRole('status')).toHaveTextContent('Saved terms version 3. It is in effect now.')
    await waitFor(() => expect(requestsTo(fetchMock, 'GET', '/admin/products/7/terms-versions')).toHaveLength(2))
    await waitFor(() => expect(requestsTo(fetchMock, 'GET', '/admin/products')).toHaveLength(2))
  })

  it('sends the chosen time and release label when terms are scheduled', async () => {
    const fetchMock = await openProductForEdit({
      'POST /admin/products/7/terms-versions': termsVersion({
        id: 13,
        versionNumber: 3,
        status: 'SCHEDULED',
        effectiveFrom: '2027-01-15T17:00:00',
      }),
    })
    const terms = screen.getByRole('region', { name: 'Terms' })

    setField(terms, 'Takes effect', '2027-01-15T09:00')
    setField(terms, 'Release label', 'January update')
    setField(terms, 'Maximum debt-to-income (%)', '')
    fireEvent.click(within(terms).getByRole('button', { name: 'Save as new terms version' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/products/7/terms-versions')).toHaveLength(1))
    const body = sentBody(fetchMock, 'POST', '/admin/products/7/terms-versions')
    // The input is local time. The API takes UTC without a zone suffix.
    expect(body.effectiveFrom).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/)
    expect(new Date(`${body.effectiveFrom}Z`)).toEqual(new Date('2027-01-15T09:00'))
    expect(body.releaseLabel).toBe('January update')
    expect(body.attributes).toEqual({})
    expect(await within(terms).findByRole('status')).toHaveTextContent(
      `Saved terms version 3. It is scheduled to take effect ${formatApiDateTime('2027-01-15T17:00:00')}.`,
    )
  })

  it('shows the message when a terms version is rejected', async () => {
    await openProductForEdit({
      'POST /admin/products/7/terms-versions': rejected(400, 'Invalid product terms: maxLoanAmount must not be below minLoanAmount'),
    })
    const terms = screen.getByRole('region', { name: 'Terms' })

    setField(terms, 'Maximum loan amount', '1000')
    fireEvent.click(within(terms).getByRole('button', { name: 'Save as new terms version' }))

    expect(await within(terms).findByRole('alert')).toHaveTextContent(
      'Invalid product terms: maxLoanAmount must not be below minLoanAmount',
    )
    // The rejected values stay in the form so the admin can correct them.
    expect(within(terms).getByLabelText('Maximum loan amount')).toHaveValue(1000)
  })

  it('shows the terms history, including versions written before a field existed', async () => {
    await openProductForEdit({
      '/admin/products/7/terms-versions': [
        ...mockTermsHistory(),
        termsVersion({
          id: 14,
          versionNumber: 3,
          status: 'SCHEDULED',
          releaseLabel: 'No limit release',
          effectiveFrom: '2027-02-01T09:00:00',
          minCreditScore: null,
          attributes: { maxDebtToIncome: null },
        }),
      ],
    })

    expect(screen.getByRole('heading', { name: 'Terms versions' })).toBeInTheDocument()
    const table = screen.getByRole('table', { name: 'Terms versions' })
    await waitFor(() => expect(within(table).getByText('Not in this version (no limit)')).toBeInTheDocument())

    const cellsOf = (text) => within(within(table).getByText(text).closest('tr')).getAllByRole('cell').map((cell) => cell.textContent)
    expect(cellsOf('Not in this version (no limit)')).toEqual([
      '1',
      'Closed',
      formatApiDateTime('2026-10-01T09:00:00'),
      formatApiDateTime('2026-12-01T09:00:00'),
      '',
      '620',
      '97%',
      '$50,000 to $800,000',
      'Primary residence, Second home',
      'Not in this version (no limit)',
    ])
    expect(cellsOf('Debt-to-income limit')).toEqual([
      '2',
      'In effect',
      formatApiDateTime('2026-12-01T09:00:00'),
      'Open',
      'Debt-to-income limit',
      '620',
      '97%',
      '$50,000 to $800,000',
      'Primary residence, Second home',
      '45%',
    ])
    const scheduled = cellsOf('No limit release')
    expect(scheduled[1]).toBe('Scheduled')
    expect(scheduled[5]).toBe('No minimum')
    expect(scheduled[9]).toBe('No limit')
  })

  it('shows the current markup and saves a new markup version', async () => {
    const fetchMock = await openProductForEdit({
      'POST /admin/products/7/markup-versions': markupVersion({ id: 32, versionNumber: 2, markupPoints: 0.375 }),
    })
    const markup = screen.getByRole('region', { name: 'Markup' })

    expect(within(markup).getByText('0.25 points')).toBeInTheDocument()
    expect(within(markup).getByLabelText('Markup (points)')).toHaveValue(0.25)
    expect(within(markup).getByRole('heading', { name: 'Markup versions' })).toBeInTheDocument()
    const table = within(markup).getByRole('table', { name: 'Markup versions' })
    await waitFor(() => expect(within(table).getByText('Initial markup')).toBeInTheDocument())
    expect(within(within(table).getByText('Initial markup').closest('tr')).getAllByRole('cell').map((cell) => cell.textContent)).toEqual([
      '1',
      'In effect',
      formatApiDateTime('2026-11-01T09:00:00'),
      'Open',
      'Initial markup',
      '0.25',
    ])

    setField(markup, 'Markup (points)', '0.375')
    setField(markup, 'Release label', 'Spring markup')
    fireEvent.click(within(markup).getByRole('button', { name: 'Save as new markup version' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/products/7/markup-versions')).toHaveLength(1))
    expect(sentBody(fetchMock, 'POST', '/admin/products/7/markup-versions')).toEqual({
      effectiveFrom: null,
      releaseLabel: 'Spring markup',
      markupPoints: 0.375,
    })
    expect(await within(markup).findByRole('status')).toHaveTextContent('Saved markup version 2. It is in effect now.')
    await waitFor(() => expect(requestsTo(fetchMock, 'GET', '/admin/products/7/markup-versions')).toHaveLength(2))
  })

  it('shows No markup for a product without one', async () => {
    await openPricing({
      '/admin/products/6/terms-versions': [termsVersion({ id: 10, productId: 6, versionNumber: 1 })],
      '/admin/products/6/markup-versions': [],
    })
    fireEvent.click(screen.getByRole('button', { name: /Conventional 15 Year Fixed/ }))

    const markup = await screen.findByRole('region', { name: 'Markup' })
    expect(within(markup).getByText('No markup')).toBeInTheDocument()
    expect(within(markup).getByLabelText('Markup (points)')).toHaveValue(null)
  })

  it('picks the rate sheet investor from the investors list and shows what it buys', async () => {
    await openPricing()
    const rateSheet = screen.getByRole('region', { name: 'Publish rate sheet' })
    expect(within(rateSheet).getByRole('heading', { name: 'Publish rate sheet' })).toBeInTheDocument()

    const investorSelect = within(rateSheet).getByLabelText('Investor')
    expect(investorSelect.tagName).toBe('SELECT')
    expect(within(investorSelect).getAllByRole('option').map((option) => [option.value, option.textContent])).toEqual([
      ['', 'Select an investor'],
      ['FANNIE_MAE', 'Fannie Mae (FANNIE_MAE)'],
      ['PENNYMAC', 'PennyMac (PENNYMAC)'],
    ])

    fireEvent.change(investorSelect, { target: { value: 'FANNIE_MAE' } })
    expect(within(rateSheet).getByText('Fannie Mae buys: CONVENTIONAL_15, CONVENTIONAL_30')).toBeInTheDocument()

    // The only PennyMac product is inactive, so it buys nothing yet.
    fireEvent.change(investorSelect, { target: { value: 'PENNYMAC' } })
    expect(within(rateSheet).getByText(/PennyMac has no active products yet/)).toBeInTheDocument()

    expect(within(rateSheet).getByLabelText('Entries')).toHaveAttribute('placeholder', 'CONVENTIONAL_30,6.5000,0.0000')
    expect(within(rateSheet).getByLabelText('Effective at')).toHaveAccessibleDescription('Times are in your local time zone.')
    expect(within(rateSheet).getByLabelText('Expires at')).toHaveAccessibleDescription('Times are in your local time zone.')
  })

  it('publishes a rate sheet and skips comment and blank lines in the CSV', async () => {
    const fetchMock = await openPricing({
      'POST /admin/rate-sheets': { id: 44, investorId: 'FANNIE_MAE', status: 'ACTIVE', effectiveAt: '2027-01-15T09:00:00', expiresAt: '2027-01-16T09:00:00' },
    })
    const rateSheet = screen.getByRole('region', { name: 'Publish rate sheet' })

    setField(rateSheet, 'Investor', 'FANNIE_MAE')
    setField(rateSheet, 'Effective at', '2027-01-15T09:00')
    setField(rateSheet, 'Expires at', '2027-01-16T09:00')
    setField(rateSheet, 'Source', 'fannie-mae-morning-2027-01-15')
    setField(rateSheet, 'Entries', [
      '# Example data. Not Fannie Mae\'s actual rates.',
      '# productTermId,rate,price',
      '',
      'CONVENTIONAL_30,6.5000,0.0000',
      '  # indented comment',
      'CONVENTIONAL_15, 5.8750, -0.2500',
      '',
    ].join('\r\n'))
    fireEvent.click(within(rateSheet).getByRole('button', { name: 'Publish rate sheet' }))

    await waitFor(() => expect(requestsTo(fetchMock, 'POST', '/admin/rate-sheets')).toHaveLength(1))
    expect(sentBody(fetchMock, 'POST', '/admin/rate-sheets')).toEqual({
      investorId: 'FANNIE_MAE',
      effectiveAt: toApiDateTime('2027-01-15T09:00'),
      expiresAt: toApiDateTime('2027-01-16T09:00'),
      source: 'fannie-mae-morning-2027-01-15',
      entries: [
        { productTermId: 'CONVENTIONAL_30', rate: 6.5, price: 0 },
        { productTermId: 'CONVENTIONAL_15', rate: 5.875, price: -0.25 },
      ],
    })
    // The answer's UTC times are shown in local time.
    const published = (await within(rateSheet).findByText('Rate sheet published')).closest('div')
    expect(published).toHaveTextContent(`Effective at: ${formatApiDateTime('2027-01-15T09:00:00')}`)
    expect(published).toHaveTextContent(`Expires at: ${formatApiDateTime('2027-01-16T09:00:00')}`)
  })

  it('shows the message when a rate sheet is rejected', async () => {
    await openPricing({
      'POST /admin/rate-sheets': rejected(400, 'Invalid rate sheet: FANNIE_MAE does not buy [FHA_30]; its products are [CONVENTIONAL_15, CONVENTIONAL_30]'),
    })
    const rateSheet = screen.getByRole('region', { name: 'Publish rate sheet' })

    setField(rateSheet, 'Investor', 'FANNIE_MAE')
    setField(rateSheet, 'Entries', 'FHA_30,6.2500,0.0000')
    fireEvent.click(within(rateSheet).getByRole('button', { name: 'Publish rate sheet' }))

    expect(await within(rateSheet).findByRole('alert')).toHaveTextContent(
      'Invalid rate sheet: FANNIE_MAE does not buy [FHA_30]; its products are [CONVENTIONAL_15, CONVENTIONAL_30]',
    )
    // The form keeps what was typed so the admin can fix it.
    expect(within(rateSheet).getByLabelText('Entries')).toHaveValue('FHA_30,6.2500,0.0000')
    expect(within(rateSheet).queryByText('Rate sheet published')).not.toBeInTheDocument()
  })

  it('parses rate sheet CSV text, skipping blank lines and lines that start with #', () => {
    expect(parseRateSheetEntries('# comment\n\nCONVENTIONAL_30,6.5000,0.0000\n#FHA_30,6.1,0\nVA_15,5.9900,0.1250\n')).toEqual([
      { productTermId: 'CONVENTIONAL_30', rate: 6.5, price: 0 },
      { productTermId: 'VA_15', rate: 5.99, price: 0.125 },
    ])
    expect(parseRateSheetEntries('')).toEqual([])
    expect(parseRateSheetEntries('# only a comment')).toEqual([])
  })

  it('shows reports tab and can run a report', async () => {
    seedAdminSession()
    vi.stubGlobal('fetch', mockFetch({
      '/metrics/admin/summary': mockSummary(),
      '/admin/reports/query': { totalRecords: 5, quotesStarted: 3, refined: 1 },
    }))

    render(<App />)
    await waitFor(() => expect(screen.getByText('Quote funnel')).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: /reports/i }))
    fireEvent.click(screen.getByRole('button', { name: /run report/i }))
    await waitFor(() => expect(screen.getByText('Report output')).toBeInTheDocument())
    expect(screen.getByRole('button', { name: /Export CSV/i })).toBeInTheDocument()
  })

  it('shows the workspace tab with borrower and loan sections', async () => {
    seedAdminSession()
    vi.stubGlobal('fetch', mockFetch({
      '/metrics/admin/summary': mockSummary(),
    }))

    render(<App />)
    await waitFor(() => expect(screen.getByText('Quote funnel')).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: /workspace/i }))
    expect(screen.getByText('Borrower workspace')).toBeInTheDocument()
    expect(screen.getByText('Loan workspace')).toBeInTheDocument()
    expect(screen.getByText('Loan lookup')).toBeInTheDocument()
  })
})

describe('API date-time helpers', () => {
  it('converts a datetime-local value to UTC without a zone suffix', () => {
    const sent = toApiDateTime('2027-01-15T09:00')

    expect(sent).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/)
    // Read as UTC, the value sent is the same moment as the local time the admin typed.
    expect(new Date(`${sent}Z`)).toEqual(new Date(2027, 0, 15, 9, 0, 0))
  })

  it('sends null for an empty date-time', () => {
    expect(toApiDateTime('')).toBeNull()
    expect(toApiDateTime(undefined)).toBeNull()
    expect(toApiDateTime('   ')).toBeNull()
  })

  it('reads a date-time from the API as UTC, not as local time', () => {
    const expected = new Date(Date.UTC(2027, 0, 15, 17, 0, 0))

    expect(parseApiDateTime('2027-01-15T17:00:00')).toEqual(expected)
    expect(parseApiDateTime('2027-01-15T17:00:00Z')).toEqual(expected)
    expect(parseApiDateTime('2027-01-15T17:00:00.000000')).toEqual(expected)
    expect(parseApiDateTime(null)).toBeNull()
    expect(parseApiDateTime('')).toBeNull()
  })

  it('shows a date-time from the API in local time', () => {
    const moment = new Date(Date.UTC(2027, 0, 15, 17, 0, 0))

    expect(formatApiDateTime('2027-01-15T17:00:00')).toBe(moment.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }))
    expect(formatApiDateTime(null)).toBe('')
  })

  it('reads back what it sent as the same moment', () => {
    expect(parseApiDateTime(toApiDateTime('2027-06-30T23:45'))).toEqual(new Date(2027, 5, 30, 23, 45, 0))
  })
})
