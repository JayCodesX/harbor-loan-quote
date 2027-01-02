export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'
export const AUTH_STORAGE_KEY = 'harbor-loan-quote-auth'
export const SESSION_STORAGE_KEY = 'harbor-loan-quote-session-id'
export const palette = ['#0b5ed7', '#1d7a69', '#f59f28', '#cf4f4f', '#6c757d']

export const defaultAdminLogin = {
  email: '',
  password: '',
}

export const defaultBorrowerForm = {
  firstName: '',
  lastName: '',
  email: '',
  creditScore: '0',
  stateCode: '',
  countyName: '',
}

export const defaultLoanForm = {
  borrowerId: '',
  loanAmount: '385000',
  interestRate: '6.125',
  termYears: '30',
  status: 'PENDING',
}

export const investorTypeOptions = [
  { value: 'AGENCY', label: 'Agency' },
  { value: 'GOVERNMENT', label: 'Government' },
  { value: 'AGGREGATOR', label: 'Aggregator (resells to the agencies)' },
  { value: 'INSTITUTIONAL', label: 'Institutional (creates its own securities)' },
  { value: 'PORTFOLIO', label: 'Portfolio (keeps its loans)' },
  { value: 'UNCLASSIFIED', label: 'Unclassified' },
]

export const occupancyOptions = [
  { value: 'PRIMARY_RESIDENCE', label: 'Primary residence' },
  { value: 'SECOND_HOME', label: 'Second home' },
  { value: 'INVESTMENT', label: 'Investment' },
]

export const versionStatusLabels = {
  SCHEDULED: 'Scheduled',
  IN_EFFECT: 'In effect',
  CLOSED: 'Closed',
}

export const defaultInvestorForm = {
  code: '',
  name: '',
  investorType: 'UNCLASSIFIED',
  active: 'true',
}

// The eligibility terms fields. A new product sends them as its first terms version.
export const defaultTermsFields = {
  minCreditScore: '',
  maxLtv: '',
  minLoanAmount: '',
  maxLoanAmount: '',
  occupancies: ['PRIMARY_RESIDENCE'],
  maxDebtToIncome: '',
}

export const defaultProductForm = {
  investorCode: '',
  programCode: 'CONVENTIONAL',
  termYears: '30',
  productName: '',
  baseRate: '6.1250',
  active: 'true',
  ...defaultTermsFields,
  markupPoints: '',
}

// An empty effectiveFrom means the version takes effect now.
export const defaultTermsVersionForm = {
  ...defaultTermsFields,
  effectiveFrom: '',
  releaseLabel: '',
}

export const defaultMarkupVersionForm = {
  markupPoints: '',
  effectiveFrom: '',
  releaseLabel: '',
}

export const defaultRateSheetForm = {
  investorId: '',
  effectiveAt: '',
  expiresAt: '',
  source: '',
  entriesCsv: '',
}

export const defaultPartnerForm = {
  displayName: '',
  companyName: '',
  email: '',
  phone: '',
  stateCode: 'WA',
  countyName: 'King',
  city: '',
  specialty: '',
  licenseNumber: '',
  nmlsId: '',
  rankingScore: '92',
  responseSlaHours: '4',
  languages: 'English',
  websiteUrl: '',
  active: 'true',
}

export const defaultReportForm = {
  reportType: 'PRODUCTS',
  preset: '',
  search: '',
  activeOnly: 'false',
  status: '',
  minCreditScore: '',
  maxCreditScore: '',
  programCode: '',
  stateCode: '',
  countyName: '',
  dateFrom: '',
  dateTo: '',
  sortBy: 'id',
  sortDirection: 'ASC',
  page: '1',
  pageSize: '25',
}

export function getStoredAuth() {
  if (typeof window === 'undefined') {
    return null
  }

  const raw = window.sessionStorage.getItem(AUTH_STORAGE_KEY)
  if (!raw) {
    return null
  }

  try {
    return JSON.parse(raw)
  } catch {
    window.sessionStorage.removeItem(AUTH_STORAGE_KEY)
    return null
  }
}

export function getOrCreateSessionId() {
  if (typeof window === 'undefined') {
    return 'server-session'
  }

  const existing = window.localStorage.getItem(SESSION_STORAGE_KEY)
  if (existing) {
    return existing
  }

  const created = crypto.randomUUID()
  window.localStorage.setItem(SESSION_STORAGE_KEY, created)
  return created
}

export function formatCurrency(value) {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '--'
  }

  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    maximumFractionDigits: 2,
  }).format(Number(value))
}

export function investorTypeLabel(investorType) {
  const match = investorTypeOptions.find((option) => option.value === investorType)
  return match ? match.label : investorType || 'Unclassified'
}

export function occupancyLabel(occupancy) {
  const match = occupancyOptions.find((option) => option.value === occupancy)
  return match ? match.label : occupancy
}

// Reads the message out of an error response such as {"message": "..."}.
// Falls back to the raw text when the body is not that shape.
export function errorMessageFromBody(body) {
  if (!body) {
    return ''
  }

  try {
    const parsed = JSON.parse(body)
    if (parsed && typeof parsed.message === 'string' && parsed.message) {
      return parsed.message
    }
    if (parsed && typeof parsed.error === 'string' && parsed.error) {
      return parsed.error
    }
  } catch {
    // Not JSON, so show the text as it came.
  }

  return body
}

const numberOrNull = (value) => {
  if (value === undefined || value === null || String(value).trim() === '') {
    return null
  }
  return Number(value)
}

const textOrNull = (value) => {
  const trimmed = String(value ?? '').trim()
  return trimmed ? trimmed : null
}

// The API stores and returns every date-time as UTC without a zone suffix, so
// "2027-01-15T17:00:00" means 17:00 UTC. A datetime-local input holds the admin's local
// time. This converts an input value to what the API takes. An empty value gives null.
export function toApiDateTime(value) {
  const trimmed = String(value ?? '').trim()
  if (!trimmed) {
    return null
  }
  const date = new Date(trimmed)
  // Text that is not a date goes through as typed so the API can reject it with a message.
  return Number.isNaN(date.getTime()) ? trimmed : date.toISOString().slice(0, 19)
}

// Reads a date-time from the API as UTC. Returns null for an empty or unreadable value.
export function parseApiDateTime(value) {
  if (!value) {
    return null
  }
  const text = String(value)
  const date = new Date(/(Z|[+-]\d{2}:?\d{2})$/.test(text) ? text : `${text}Z`)
  return Number.isNaN(date.getTime()) ? null : date
}

// Shows a date-time from the API in the admin's local time zone.
export function formatApiDateTime(value) {
  const date = parseApiDateTime(value)
  return date ? date.toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : ''
}

export function buildTermsRequest(form) {
  const maxDebtToIncome = numberOrNull(form.maxDebtToIncome)
  return {
    effectiveFrom: toApiDateTime(form.effectiveFrom),
    releaseLabel: textOrNull(form.releaseLabel),
    minCreditScore: numberOrNull(form.minCreditScore),
    maxLtv: numberOrNull(form.maxLtv),
    minLoanAmount: numberOrNull(form.minLoanAmount),
    maxLoanAmount: numberOrNull(form.maxLoanAmount),
    occupancies: occupancyOptions
      .map((option) => option.value)
      .filter((value) => form.occupancies.includes(value)),
    attributes: maxDebtToIncome === null ? {} : { maxDebtToIncome },
  }
}

export function buildProductCreateRequest(form) {
  return {
    investorCode: form.investorCode,
    programCode: form.programCode.trim().toUpperCase(),
    termYears: numberOrNull(form.termYears),
    productName: form.productName.trim(),
    baseRate: numberOrNull(form.baseRate),
    active: form.active === 'true',
    terms: buildTermsRequest(form),
    markupPoints: numberOrNull(form.markupPoints),
  }
}

export function buildMarkupRequest(form) {
  return {
    effectiveFrom: toApiDateTime(form.effectiveFrom),
    releaseLabel: textOrNull(form.releaseLabel),
    markupPoints: numberOrNull(form.markupPoints),
  }
}

const fieldText = (value) => (value === undefined || value === null ? '' : String(value))

// Fills the terms form from a terms version. With no version it returns the blank form.
export function termsFormFromVersion(version) {
  if (!version) {
    return defaultTermsVersionForm
  }
  return {
    ...defaultTermsVersionForm,
    minCreditScore: fieldText(version.minCreditScore),
    maxLtv: fieldText(version.maxLtv),
    minLoanAmount: fieldText(version.minLoanAmount),
    maxLoanAmount: fieldText(version.maxLoanAmount),
    occupancies: version.occupancies ?? [],
    maxDebtToIncome: fieldText(version.attributes?.maxDebtToIncome),
  }
}

export function markupFormFromVersion(version) {
  return {
    ...defaultMarkupVersionForm,
    markupPoints: fieldText(version?.markupPoints),
  }
}

// One entry per line: productTermId,rate,price. Blank lines and lines that start with #
// are skipped, so the sample files can keep their comment lines.
export function parseRateSheetEntries(csv) {
  return String(csv ?? '')
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line && !line.startsWith('#'))
    .map((line) => {
      const parts = line.split(',').map((part) => part.trim())
      return {
        productTermId: parts[0] || '',
        rate: parts[1] ? Number(parts[1]) : 0,
        price: parts[2] ? Number(parts[2]) : 0,
      }
    })
    .filter((entry) => entry.productTermId)
}

export function formatWholeCurrency(value) {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '--'
  }

  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    minimumFractionDigits: 0,
    maximumFractionDigits: 2,
  }).format(Number(value))
}

// The maximum debt-to-income cell of a terms version. A version written before the field
// existed is read as having no limit.
export function maxDebtToIncomeText(version) {
  if ((version.fieldsNotInThisVersion ?? []).includes('maxDebtToIncome')) {
    return 'Not in this version (no limit)'
  }
  const value = version.attributes?.maxDebtToIncome
  return value === undefined || value === null ? 'No limit' : `${value}%`
}

// The product term ids an investor buys, from its active products.
export function productTermIdsForInvestor(products, investorCode) {
  const ids = products
    .filter((product) => product.investorCode === investorCode && product.active)
    .map((product) => product.productTermId)
    .filter(Boolean)
  return [...new Set(ids)].sort()
}

export function versionSavedText(kind, version) {
  const when = version.status === 'SCHEDULED'
    ? `It is scheduled to take effect ${formatApiDateTime(version.effectiveFrom)}.`
    : 'It is in effect now.'
  return `Saved ${kind} version ${version.versionNumber}. ${when}`
}

export function pointsText(points) {
  return `${points} ${Number(points) === 1 ? 'point' : 'points'}`
}
