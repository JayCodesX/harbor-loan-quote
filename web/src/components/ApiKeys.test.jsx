import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../App'
import { AUTH_STORAGE_KEY } from '../lib/demoApp'
import { maskedApiKey, parseApiTime } from '../lib/apiKeys'

class EventSourceMock {
  addEventListener() {}
  removeEventListener() {}
  close() {}
}

const SECRET = 'Zq8L2mXw7Tn4Rb6Yc1Vd9Hs3Kf5Jg0Pa2Ue4Oi6Nt8M'
const FULL_KEY = `hbr_ab12cd34_${SECRET}`
const CONFIRM_TEXT = 'Revoke this key? Any agent using it will stop working.'

function apiKey(overrides = {}) {
  return {
    id: 7,
    name: 'My laptop',
    keyPrefix: 'ab12cd34',
    scopes: ['pricing:read'],
    requestsPerMinute: null,
    status: 'ACTIVE',
    createdAt: '2027-01-01T09:00:00',
    expiresAt: null,
    revokedAt: null,
    lastUsedAt: null,
    key: null,
    ...overrides,
  }
}

function response(status, payload) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => payload,
    // callApi reads the body with response.text(), so serve the payload as text too.
    text: async () => (payload == null ? '' : JSON.stringify(payload)),
  }
}

// Same idea as the URL-based mock in App.test.jsx, with the HTTP method added so that
// GET, POST and DELETE on the same path can answer differently. A route is
// "METHOD /path" and its answer is [status, payload] or a function that returns one.
function mockFetch(routes = {}) {
  return vi.fn((url, options = {}) => {
    const method = String(options.method || 'GET').toUpperCase()
    for (const [route, answer] of Object.entries(routes)) {
      const [routeMethod, pattern] = route.split(' ')
      if (routeMethod === method && String(url).includes(pattern)) {
        return Promise.resolve(typeof answer === 'function' ? answer(url, options) : answer)
          .then(([status, payload]) => response(status, payload))
      }
    }
    return Promise.resolve(response(404, null))
  })
}

function callsTo(fetchMock, method, pathEnd) {
  return fetchMock.mock.calls.filter(([url, options = {}]) => (
    String(options.method || 'GET').toUpperCase() === method && String(url).endsWith(pathEnd)
  ))
}

function signIn() {
  window.sessionStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({
    accessToken: 'token-123',
    tokenType: 'Bearer',
    email: 'borrower@example.com',
    role: 'BORROWER',
  }))
}

async function openApiKeys() {
  render(<App />)
  fireEvent.click(screen.getByRole('button', { name: 'API keys' }))
  await waitFor(() => expect(screen.getByRole('heading', { name: 'API keys' })).toBeInTheDocument())
}

function fillCreateForm(name, expiresLabel) {
  const form = within(screen.getByRole('region', { name: 'Create an API key' }))
  fireEvent.change(form.getByLabelText('Key name'), { target: { value: name } })
  if (expiresLabel) {
    const select = form.getByLabelText('Expires')
    const option = within(select).getByRole('option', { name: expiresLabel })
    fireEvent.change(select, { target: { value: option.value } })
  }
  fireEvent.click(form.getByRole('button', { name: 'Create API key' }))
}

describe('API keys', () => {
  beforeEach(() => {
    vi.stubGlobal('EventSource', EventSourceMock)
    vi.stubGlobal('crypto', { randomUUID: () => 'test-session-id' })
    window.localStorage.clear()
    window.sessionStorage.clear()
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    window.history.replaceState({}, '', '/')
    delete window.navigator.clipboard
  })

  describe('navigation', () => {
    it('does not show the API keys item when signed out', () => {
      vi.stubGlobal('fetch', mockFetch())
      render(<App />)

      expect(screen.getByRole('button', { name: 'Sign In' })).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'API keys' })).not.toBeInTheDocument()
      expect(screen.queryByText('API keys')).not.toBeInTheDocument()

      // The shared navigation bar on the other screens does not show it either.
      fireEvent.click(screen.getByRole('button', { name: 'Calculators' }))
      expect(screen.getByRole('navigation', { name: 'Borrower navigation' })).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'API keys' })).not.toBeInTheDocument()
    })

    it('shows the API keys item when signed in and opens the view', async () => {
      signIn()
      vi.stubGlobal('fetch', mockFetch({ 'GET /account/api-keys': [200, []] }))
      render(<App />)

      // The home screen has its own navigation bar.
      const homeNavItem = within(screen.getByRole('navigation', { name: 'Main navigation' }))
        .getByRole('button', { name: 'API keys' })
      fireEvent.click(homeNavItem)

      await waitFor(() => expect(screen.getByRole('heading', { level: 1, name: 'API keys' })).toBeInTheDocument())
      // Every other screen uses the shared bar, where the item sits beside My Quotes.
      const shellNav = within(screen.getByRole('navigation', { name: 'Borrower navigation' }))
      expect(shellNav.getByRole('button', { name: 'My Quotes' })).toBeInTheDocument()
      expect(shellNav.getByRole('button', { name: 'API keys' })).toHaveClass('borrower-v3-nav-link-active')
      expect(screen.getByText(
        "An API key lets an AI agent, such as Claude, use Harbor's pricing tools as you. Create one key per agent so you can revoke them separately.",
      )).toBeInTheDocument()
      expect(screen.getByText('Example data. Rates and eligibility rules in this demo are invented.')).toBeInTheDocument()
      await waitFor(() => expect(screen.getByText('You have no API keys yet.')).toBeInTheDocument())
    })

    it('stays on API keys when sign-in finishes its background calls after the user opened it', async () => {
      // Sign-in saves the session first and then makes a few more calls before it picks a
      // screen. A user who opens API keys in that gap must not be sent back to the home screen.
      let finishAttach
      const attach = new Promise((resolve) => {
        finishAttach = () => resolve([204, null])
      })
      const fetchMock = mockFetch({
        'POST /auth/login': [200, { accessToken: 'token-123', tokenType: 'Bearer', email: 'borrower@example.com', role: 'BORROWER' }],
        'POST /attach-session': () => attach,
        'GET /account/api-keys': [200, []],
      })
      vi.stubGlobal('fetch', fetchMock)
      render(<App />)

      fireEvent.click(screen.getByRole('button', { name: /^Sign In$/i }))
      fireEvent.change(screen.getAllByPlaceholderText('Email')[0], { target: { name: 'email', value: 'borrower@example.com' } })
      fireEvent.change(screen.getAllByPlaceholderText('Password')[0], { target: { name: 'password', value: 'a-password-123' } })
      fireEvent.click(screen.getByRole('button', { name: 'Continue' }))

      const apiKeysItem = await screen.findByRole('button', { name: 'API keys' })
      await waitFor(() => expect(callsTo(fetchMock, 'POST', '/attach-session')).toHaveLength(1))
      fireEvent.click(apiKeysItem)
      await waitFor(() => expect(screen.getByRole('heading', { level: 1, name: 'API keys' })).toBeInTheDocument())

      finishAttach()
      await waitFor(() => expect(callsTo(fetchMock, 'GET', '/borrower/quotes').length).toBeGreaterThan(0))
      await new Promise((resolve) => setTimeout(resolve, 50))

      expect(screen.getByRole('heading', { level: 1, name: 'API keys' })).toBeInTheDocument()
    })

    it('shows sign in, not the view, when a signed-out visitor follows a direct link', () => {
      const fetchMock = mockFetch({ 'GET /account/api-keys': [200, [apiKey()]] })
      vi.stubGlobal('fetch', fetchMock)
      window.history.replaceState({}, '', '/?screen=keys')
      render(<App />)

      expect(screen.getByText('Save and refine your quote')).toBeInTheDocument()
      expect(screen.queryByRole('heading', { name: 'API keys' })).not.toBeInTheDocument()
      expect(callsTo(fetchMock, 'GET', '/account/api-keys')).toHaveLength(0)
    })

    it('leaves the view when the user signs out', async () => {
      signIn()
      vi.stubGlobal('fetch', mockFetch({ 'GET /account/api-keys': [200, [apiKey()]] }))
      await openApiKeys()
      await waitFor(() => expect(screen.getByTestId('api-key-row-7')).toBeInTheDocument())

      fireEvent.click(screen.getByRole('button', { name: 'Sign Out' }))

      expect(screen.queryByRole('heading', { name: 'API keys' })).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'API keys' })).not.toBeInTheDocument()
      expect(screen.queryByTestId('api-key-row-7')).not.toBeInTheDocument()
    })
  })

  describe('list', () => {
    it('lists the keys from GET /account/api-keys and sends the bearer token', async () => {
      signIn()
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, [
          apiKey({
            id: 9,
            name: 'Office agent',
            keyPrefix: 'ef56ab78',
            createdAt: '2027-01-02T09:00:00',
            expiresAt: '2027-02-01T09:00:00',
            lastUsedAt: '2027-01-03T15:30:00',
          }),
          apiKey(),
          apiKey({ id: 3, name: 'Old script', keyPrefix: '0a1b2c3d', status: 'EXPIRED', expiresAt: '2026-12-01T09:00:00' }),
        ]],
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()

      await waitFor(() => expect(screen.getByRole('table', { name: 'Your API keys' })).toBeInTheDocument())

      const listCalls = callsTo(fetchMock, 'GET', '/account/api-keys')
      expect(listCalls).toHaveLength(1)
      expect(listCalls[0][1].headers.Authorization).toBe('Bearer token-123')

      const table = screen.getByRole('table', { name: 'Your API keys' })
      const rows = within(table).getAllByTestId(/^api-key-row-/)
      expect(rows.map((row) => row.getAttribute('data-testid'))).toEqual([
        'api-key-row-9',
        'api-key-row-7',
        'api-key-row-3',
      ])

      const dateOf = (iso) => new Date(iso).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' })

      const office = within(screen.getByTestId('api-key-row-9'))
      expect(office.getByText('Office agent')).toBeInTheDocument()
      expect(office.getByText('hbr_ef56ab78_…')).toBeInTheDocument()
      expect(office.getByText('Active')).toBeInTheDocument()
      expect(office.getByText(dateOf('2027-01-02T09:00:00Z'))).toBeInTheDocument()
      expect(office.getByText(dateOf('2027-02-01T09:00:00Z'))).toBeInTheDocument()
      expect(office.queryByText('Never used')).not.toBeInTheDocument()
      expect(office.getByRole('button', { name: 'Revoke Office agent' })).toHaveTextContent('Revoke')

      const laptop = within(screen.getByTestId('api-key-row-7'))
      expect(laptop.getByText('My laptop')).toBeInTheDocument()
      expect(laptop.getByText('Never')).toBeInTheDocument()
      expect(laptop.getByText('Never used')).toBeInTheDocument()

      const old = within(screen.getByTestId('api-key-row-3'))
      expect(old.getByText('Expired')).toBeInTheDocument()
      expect(old.queryByRole('button')).not.toBeInTheDocument()

      expect(screen.queryByText('You have no API keys yet.')).not.toBeInTheDocument()
    })

    it('never renders a secret in the list, only the hbr_<prefix>_… form', async () => {
      signIn()
      // The API sends key: null in a list. Even if a full key did arrive, it must not show.
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, [
          apiKey({ key: FULL_KEY }),
          apiKey({ id: 8, name: 'Second', keyPrefix: 'ff00ee11', status: 'REVOKED', revokedAt: '2027-01-01T10:00:00' }),
        ]],
      }))
      await openApiKeys()
      await waitFor(() => expect(screen.getByTestId('api-key-row-7')).toBeInTheDocument())

      expect(within(screen.getByTestId('api-key-row-7')).getByText('hbr_ab12cd34_…')).toBeInTheDocument()
      expect(within(screen.getByTestId('api-key-row-8')).getByText('hbr_ff00ee11_…')).toBeInTheDocument()
      expect(maskedApiKey('ab12cd34')).toBe('hbr_ab12cd34_…')

      expect(document.body.innerHTML).not.toContain(SECRET)
      expect(screen.queryByDisplayValue(FULL_KEY)).not.toBeInTheDocument()
      expect(screen.queryByTestId('new-api-key')).not.toBeInTheDocument()
      // Every key shaped string on the page is a prefix followed by the ellipsis.
      const shown = document.body.textContent.match(/hbr_[A-Za-z0-9]+_\S?/g)
      expect(shown).toEqual(['hbr_ab12cd34_…', 'hbr_ff00ee11_…'])
    })

    it('reads API times as UTC', () => {
      expect(parseApiTime('2027-01-01T09:00:00').toISOString()).toBe('2027-01-01T09:00:00.000Z')
      expect(parseApiTime('2027-01-01T09:00:00Z').toISOString()).toBe('2027-01-01T09:00:00.000Z')
      expect(parseApiTime(null)).toBeNull()
    })
  })

  describe('create', () => {
    it('posts name and expiresInDays, shows the full key once, and removes it after Done', async () => {
      signIn()
      const created = apiKey({ id: 12, expiresAt: '2027-01-31T09:00:00', key: FULL_KEY })
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': [201, created],
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()
      await waitFor(() => expect(screen.getByText('You have no API keys yet.')).toBeInTheDocument())

      fillCreateForm('My laptop', 'In 30 days')

      const panel = await screen.findByTestId('new-api-key')
      expect(panel).toHaveAttribute('role', 'status')
      expect(within(panel).getByText('Copy this key now. It is shown only once and cannot be recovered.')).toBeInTheDocument()
      const field = within(panel).getByLabelText('Your new API key')
      expect(field).toBe(screen.getByTestId('new-api-key-value'))
      expect(field).toHaveValue(FULL_KEY)
      expect(field).toHaveAttribute('readonly')
      expect(field).toHaveTextContent(FULL_KEY)
      expect(document.body.innerHTML).toContain(SECRET)
      expect(within(panel).getByRole('button', { name: 'Copy key' })).toBeInTheDocument()

      const posts = callsTo(fetchMock, 'POST', '/account/api-keys')
      expect(posts).toHaveLength(1)
      expect(posts[0][1].headers.Authorization).toBe('Bearer token-123')
      expect(posts[0][1].headers['Content-Type']).toBe('application/json')
      // Exactly these two fields: no staffAccess, scopes or owner.
      expect(JSON.parse(posts[0][1].body)).toEqual({ name: 'My laptop', expiresInDays: 30 })

      // The new key joins the list by prefix only, and the form is ready for the next one.
      const row = within(screen.getByTestId('api-key-row-12'))
      expect(row.getByText('hbr_ab12cd34_…')).toBeInTheDocument()
      expect(row.getByText('Active')).toBeInTheDocument()
      expect(screen.getByLabelText('Key name')).toHaveValue('')
      expect(screen.queryByText('You have no API keys yet.')).not.toBeInTheDocument()

      fireEvent.click(within(panel).getByRole('button', { name: 'Done' }))

      expect(screen.queryByTestId('new-api-key')).not.toBeInTheDocument()
      expect(screen.queryByTestId('new-api-key-value')).not.toBeInTheDocument()
      expect(screen.queryByText(FULL_KEY)).not.toBeInTheDocument()
      expect(screen.queryByDisplayValue(FULL_KEY)).not.toBeInTheDocument()
      expect(document.body.innerHTML).not.toContain(SECRET)
      expect(screen.getByTestId('api-key-row-12')).toBeInTheDocument()
    })

    it('omits expiresInDays for a key that never expires', async () => {
      signIn()
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': [201, apiKey({ id: 13, key: FULL_KEY })],
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()

      const select = screen.getByLabelText('Expires')
      expect(within(select).getAllByRole('option').map((option) => option.textContent))
        .toEqual(['Never', 'In 30 days', 'In 90 days', 'In 1 year'])
      expect(select).toHaveDisplayValue('Never')

      fillCreateForm('  Build server  ')
      await screen.findByTestId('new-api-key')

      const body = JSON.parse(callsTo(fetchMock, 'POST', '/account/api-keys')[0][1].body)
      expect(body).toEqual({ name: 'Build server' })
      expect('expiresInDays' in body).toBe(false)
    })

    it('sends 90 and 365 days for the other expiry choices', async () => {
      signIn()
      let nextId = 20
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': () => [201, apiKey({ id: nextId++, key: FULL_KEY })],
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()

      fillCreateForm('Ninety', 'In 90 days')
      await screen.findByTestId('api-key-row-20')
      fillCreateForm('Year', 'In 1 year')
      await screen.findByTestId('api-key-row-21')

      const bodies = callsTo(fetchMock, 'POST', '/account/api-keys').map(([, options]) => JSON.parse(options.body))
      expect(bodies).toEqual([
        { name: 'Ninety', expiresInDays: 90 },
        { name: 'Year', expiresInDays: 365 },
      ])
    })

    it('disables the button when the name is blank and while the request is in flight', async () => {
      signIn()
      let finish
      const pending = new Promise((resolve) => { finish = resolve })
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': () => pending,
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()

      const button = screen.getByRole('button', { name: 'Create API key' })
      const nameInput = screen.getByLabelText('Key name')
      expect(nameInput).toBeRequired()
      expect(nameInput).toHaveAttribute('maxlength', '100')
      expect(button).toBeDisabled()

      fireEvent.change(nameInput, { target: { value: '   ' } })
      expect(button).toBeDisabled()

      fireEvent.change(nameInput, { target: { value: 'My laptop' } })
      expect(button).toBeEnabled()

      fireEvent.click(button)
      await waitFor(() => expect(callsTo(fetchMock, 'POST', '/account/api-keys')).toHaveLength(1))
      expect(button).toBeDisabled()

      finish([201, apiKey({ id: 14, key: FULL_KEY })])
      await screen.findByTestId('new-api-key')
      expect(callsTo(fetchMock, 'POST', '/account/api-keys')).toHaveLength(1)
    })

    it('shows the message from a 400 to the user', async () => {
      signIn()
      const message = 'An account can have 5 active keys. Revoke one before creating another.'
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, [apiKey()]],
        'POST /account/api-keys': [400, { message }],
      }))
      await openApiKeys()
      await waitFor(() => expect(screen.getByTestId('api-key-row-7')).toBeInTheDocument())

      fillCreateForm('One too many')

      const alert = await screen.findByRole('alert')
      expect(alert).toHaveTextContent(message)
      // The message alone, not the raw JSON body.
      expect(alert.textContent).toBe(message)
      expect(alert).toHaveClass('borrower-v3-auth-error')
      expect(screen.queryByTestId('new-api-key')).not.toBeInTheDocument()
      // The name stays so the user can try again, and the list is unchanged.
      expect(screen.getByLabelText('Key name')).toHaveValue('One too many')
      expect(screen.getAllByTestId(/^api-key-row-/)).toHaveLength(1)
    })

    it('shows a plain sentence, not the edge\'s HTML page, when the request is rate limited', async () => {
      signIn()
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': [429, '<html><head><title>429 Too Many Requests</title></head><body>nginx</body></html>'],
      }))
      await openApiKeys()

      fillCreateForm('My laptop')

      const alert = await screen.findByRole('alert')
      expect(alert).toHaveTextContent('Too many requests. Wait a moment and try again.')
      expect(alert).not.toHaveTextContent('nginx')
      expect(screen.queryByTestId('new-api-key')).not.toBeInTheDocument()
    })

    it('writes nothing containing the key to storage, the URL or the console', async () => {
      signIn()
      const sessionSetItem = vi.spyOn(Storage.prototype, 'setItem')
      // The test setup replaces localStorage with a plain object, so spy on it directly too.
      const localSetItem = vi.spyOn(window.localStorage, 'setItem')
      const consoleSpies = ['log', 'info', 'warn', 'error', 'debug'].map((level) => vi.spyOn(console, level))
      const urlBefore = window.location.href

      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': [201, apiKey({ id: 15, key: FULL_KEY })],
      }))
      await openApiKeys()
      fillCreateForm('My laptop')
      const panel = await screen.findByTestId('new-api-key')
      expect(screen.getByTestId('new-api-key-value')).toHaveValue(FULL_KEY)

      const assertNotStored = () => {
        for (const spy of [sessionSetItem, localSetItem, ...consoleSpies]) {
          for (const args of spy.mock.calls) {
            expect(args.map(String).join(' ')).not.toContain(SECRET)
          }
        }
        for (let index = 0; index < window.sessionStorage.length; index += 1) {
          const storageKey = window.sessionStorage.key(index)
          expect(storageKey).not.toContain(SECRET)
          expect(window.sessionStorage.getItem(storageKey)).not.toContain(SECRET)
        }
        expect(window.location.href).toBe(urlBefore)
        expect(window.location.href).not.toContain(SECRET)
      }

      assertNotStored()
      fireEvent.click(within(panel).getByRole('button', { name: 'Done' }))
      assertNotStored()
    })
  })

  describe('copy', () => {
    it('copies the key and says Copied', async () => {
      signIn()
      const writeText = vi.fn().mockResolvedValue(undefined)
      Object.defineProperty(window.navigator, 'clipboard', { value: { writeText }, configurable: true })
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': [201, apiKey({ id: 16, key: FULL_KEY })],
      }))
      await openApiKeys()
      fillCreateForm('My laptop')
      const panel = await screen.findByTestId('new-api-key')
      expect(within(panel).queryByText('Copied')).not.toBeInTheDocument()

      fireEvent.click(within(panel).getByRole('button', { name: 'Copy key' }))

      await waitFor(() => expect(within(panel).getByText('Copied')).toBeInTheDocument())
      expect(writeText).toHaveBeenCalledWith(FULL_KEY)
      expect(within(panel).getByRole('button', { name: 'Copy key' })).toBeInTheDocument()
    })

    it('stays quiet and leaves the key selectable when the clipboard is missing or refuses', async () => {
      signIn()
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, []],
        'POST /account/api-keys': [201, apiKey({ id: 17, key: FULL_KEY })],
      }))
      await openApiKeys()
      fillCreateForm('My laptop')
      const panel = await screen.findByTestId('new-api-key')

      // No clipboard API at all.
      expect(window.navigator.clipboard).toBeUndefined()
      fireEvent.click(within(panel).getByRole('button', { name: 'Copy key' }))
      await waitFor(() => expect(screen.getByTestId('new-api-key-value').selectionEnd).toBe(FULL_KEY.length))
      expect(within(panel).queryByText('Copied')).not.toBeInTheDocument()
      expect(screen.queryByRole('alert')).not.toBeInTheDocument()

      // A clipboard API that rejects.
      const writeText = vi.fn().mockRejectedValue(new Error('denied'))
      Object.defineProperty(window.navigator, 'clipboard', { value: { writeText }, configurable: true })
      fireEvent.click(within(panel).getByRole('button', { name: 'Copy key' }))
      await waitFor(() => expect(writeText).toHaveBeenCalledWith(FULL_KEY))
      expect(within(panel).queryByText('Copied')).not.toBeInTheDocument()
      expect(screen.queryByRole('alert')).not.toBeInTheDocument()
      expect(screen.getByTestId('new-api-key-value')).toHaveValue(FULL_KEY)
    })
  })

  describe('revoke', () => {
    it('confirms, sends DELETE for that id, and marks the row Revoked with no Revoke button', async () => {
      signIn()
      const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, [apiKey(), apiKey({ id: 8, name: 'Office agent', keyPrefix: 'ef56ab78' })]],
        'DELETE /account/api-keys/7': [200, apiKey({ status: 'REVOKED', revokedAt: '2027-01-01T10:00:00' })],
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()
      await waitFor(() => expect(screen.getByTestId('api-key-row-7')).toBeInTheDocument())

      fireEvent.click(screen.getByRole('button', { name: 'Revoke My laptop' }))

      await waitFor(() => expect(within(screen.getByTestId('api-key-row-7')).getByText('Revoked')).toBeInTheDocument())
      expect(confirm).toHaveBeenCalledTimes(1)
      expect(confirm).toHaveBeenCalledWith(CONFIRM_TEXT)

      const deletes = fetchMock.mock.calls.filter(([, options = {}]) => options.method === 'DELETE')
      expect(deletes).toHaveLength(1)
      expect(String(deletes[0][0]).endsWith('/account/api-keys/7')).toBe(true)
      expect(deletes[0][1].headers.Authorization).toBe('Bearer token-123')
      expect(deletes[0][1].body).toBeUndefined()

      // The row stays in place, muted, with no Revoke button. The other key is untouched.
      const rows = screen.getAllByTestId(/^api-key-row-/).map((row) => row.getAttribute('data-testid'))
      expect(rows).toEqual(['api-key-row-7', 'api-key-row-8'])
      const revokedRow = within(screen.getByTestId('api-key-row-7'))
      expect(revokedRow.queryByRole('button')).not.toBeInTheDocument()
      expect(revokedRow.queryByText('Active')).not.toBeInTheDocument()
      expect(revokedRow.getByText('hbr_ab12cd34_…')).toBeInTheDocument()
      expect(screen.getByTestId('api-key-row-7')).toHaveClass('ak-row-muted')
      expect(screen.getByTestId('api-key-row-8')).not.toHaveClass('ak-row-muted')
      expect(screen.getByRole('button', { name: 'Revoke Office agent' })).toBeEnabled()
      // One list load only: the row was updated in place, not refetched.
      expect(callsTo(fetchMock, 'GET', '/account/api-keys')).toHaveLength(1)
    })

    it('sends nothing when the user declines the confirm', async () => {
      signIn()
      const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
      const fetchMock = mockFetch({
        'GET /account/api-keys': [200, [apiKey()]],
        'DELETE /account/api-keys/7': [200, apiKey({ status: 'REVOKED' })],
      })
      vi.stubGlobal('fetch', fetchMock)
      await openApiKeys()
      await waitFor(() => expect(screen.getByTestId('api-key-row-7')).toBeInTheDocument())

      fireEvent.click(screen.getByRole('button', { name: 'Revoke My laptop' }))

      await waitFor(() => expect(confirm).toHaveBeenCalledWith(CONFIRM_TEXT))
      await waitFor(() => expect(screen.getByRole('button', { name: 'Revoke My laptop' })).toBeEnabled())
      expect(fetchMock.mock.calls.filter(([, options = {}]) => options.method === 'DELETE')).toHaveLength(0)
      expect(within(screen.getByTestId('api-key-row-7')).getByText('Active')).toBeInTheDocument()
    })

    it('shows the message from a 404 and leaves the row active', async () => {
      signIn()
      vi.spyOn(window, 'confirm').mockReturnValue(true)
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [200, [apiKey()]],
        'DELETE /account/api-keys/7': [404, { message: 'API key not found' }],
      }))
      await openApiKeys()
      await waitFor(() => expect(screen.getByTestId('api-key-row-7')).toBeInTheDocument())

      fireEvent.click(screen.getByRole('button', { name: 'Revoke My laptop' }))

      expect((await screen.findByRole('alert')).textContent).toBe('API key not found')
      expect(within(screen.getByTestId('api-key-row-7')).getByText('Active')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'Revoke My laptop' })).toBeEnabled()
    })
  })

  describe('session', () => {
    it('returns to sign in when the API answers 401', async () => {
      signIn()
      vi.stubGlobal('fetch', mockFetch({
        'GET /account/api-keys': [401, { message: 'Sign in to manage API keys' }],
      }))
      render(<App />)
      fireEvent.click(screen.getByRole('button', { name: 'API keys' }))

      await waitFor(() => expect(screen.getByText('Your session has expired. Please sign in to continue.')).toBeInTheDocument())
      expect(screen.queryByRole('heading', { name: 'API keys' })).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'API keys' })).not.toBeInTheDocument()
    })
  })
})
