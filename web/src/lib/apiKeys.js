// Helpers for the API keys screen.

export const API_KEY_EXPIRY_OPTIONS = [
  { value: '', label: 'Never' },
  { value: '30', label: 'In 30 days' },
  { value: '90', label: 'In 90 days' },
  { value: '365', label: 'In 1 year' },
]

export const API_KEY_NAME_MAX_LENGTH = 100

const STATUS_LABELS = {
  ACTIVE: 'Active',
  REVOKED: 'Revoked',
  EXPIRED: 'Expired',
}

export function apiKeyStatusLabel(status) {
  return STATUS_LABELS[String(status || '').toUpperCase()] || 'Unknown'
}

// The list only ever shows the public prefix. The secret part is never sent again after
// the key is created, so there is nothing else to show.
export function maskedApiKey(keyPrefix) {
  return `hbr_${keyPrefix || ''}_…`
}

// The API sends UTC times without a zone suffix, for example "2027-01-01T09:00:00".
// Without a suffix the browser would read that as local time, so add the Z first.
export function parseApiTime(value) {
  if (!value) {
    return null
  }
  const text = String(value)
  const hasZone = /(Z|[+-]\d{2}:?\d{2})$/i.test(text)
  const parsed = new Date(hasZone ? text : `${text}Z`)
  return Number.isNaN(parsed.getTime()) ? null : parsed
}

// Shown in the viewer's local time.
export function formatApiDate(value, fallback) {
  const parsed = parseApiTime(value)
  if (!parsed) {
    return fallback
  }
  return parsed.toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' })
}

export function formatApiDateTime(value, fallback) {
  const parsed = parseApiTime(value)
  if (!parsed) {
    return fallback
  }
  return parsed.toLocaleString('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  })
}

// A list item must never carry the secret. Only the create response has one, and it is
// held separately until the user dismisses it.
export function withoutSecret(apiKey) {
  return { ...apiKey, key: null }
}
