import { expect, test } from '@playwright/test'

// Where pricing-service's MCP endpoints can be reached from the machine running the tests.
// No compose file publishes that port, so the MCP half of these tests runs only when this is
// set, for example E2E_MCP_URL=http://localhost:8084 with the port published.
const MCP_URL = process.env.E2E_MCP_URL

/** Registers a brand new account through the API and signs in to it through the sign-in form. */
async function signInAsNewUser(page) {
  const email = `keys-${Date.now()}-${Math.floor(Math.random() * 1e6)}@example.test`
  const password = `Pw-${Math.random().toString(36).slice(2)}-Aa1!`
  const registered = await page.request.post('/api/auth/register', { data: { email, password } })
  expect(registered.ok()).toBeTruthy()

  await page.goto('/')
  await page.getByRole('button', { name: /^Sign In$/i }).click()
  await page.locator('input[name="email"]').first().fill(email)
  await page.locator('input[name="password"]').first().fill(password)
  await page.getByRole('button', { name: /^Continue$/i }).click()
  await expect(page.getByRole('button', { name: 'API keys' }).first()).toBeVisible()
  return email
}

async function openApiKeys(page) {
  await page.getByRole('button', { name: 'API keys' }).first().click()
  await expect(page.getByRole('heading', { name: 'API keys', level: 1 })).toBeVisible()
}

async function createKey(page, name) {
  await page.getByLabel('Key name').fill(name)
  await page.getByRole('button', { name: 'Create API key' }).click()
  const panel = page.getByTestId('new-api-key')
  await expect(panel).toBeVisible()
  const key = await page.getByTestId('new-api-key-value').inputValue()
  expect(key).toMatch(/^hbr_[a-z0-9]{8}_[A-Za-z0-9_-]{43}$/)
  return key
}

/** Opens the MCP event stream with a key and returns the HTTP status, then hangs up. */
async function openMcpSession(headers) {
  const controller = new AbortController()
  try {
    const response = await fetch(`${MCP_URL}/sse`, { headers, signal: controller.signal })
    return response.status
  } finally {
    controller.abort()
  }
}

test('the API keys screen is not offered to a visitor who is not signed in', async ({ page }) => {
  await page.goto('/')

  await expect(page.getByRole('button', { name: /^Sign In$/i })).toBeVisible()
  await expect(page.getByRole('button', { name: 'API keys' })).toHaveCount(0)

  const unauthenticated = await page.request.get('/api/account/api-keys')
  expect(unauthenticated.status()).toBe(401)
})

test('a signed-in user creates a key, sees it once, and finds it in their list by prefix only', async ({ page }) => {
  await signInAsNewUser(page)
  await openApiKeys(page)
  await expect(page.getByText('You have no API keys yet.')).toBeVisible()

  const key = await createKey(page, 'My laptop')
  await expect(page.getByText('Copy this key now. It is shown only once and cannot be recovered.')).toBeVisible()

  await page.getByRole('button', { name: 'Done' }).click()
  await expect(page.getByTestId('new-api-key')).toHaveCount(0)

  const prefix = key.split('_')[1]
  const secret = key.split('_').slice(2).join('_')
  const row = page.getByRole('table', { name: 'Your API keys' }).getByRole('row', { name: /My laptop/ })
  await expect(row).toContainText(`hbr_${prefix}_`)
  await expect(row).toContainText('Active')
  await expect(page.locator('body')).not.toContainText(secret)

  // Nothing in the browser kept the key after Done, and a reload cannot bring it back.
  const stored = await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }))
  expect(stored).not.toContain(secret)
  await page.reload()
  await openApiKeys(page)
  await expect(page.getByRole('row', { name: /My laptop/ })).toBeVisible()
  await expect(page.locator('body')).not.toContainText(secret)
})

test('one account does not see another account\'s keys', async ({ browser }) => {
  const first = await browser.newContext({ ignoreHTTPSErrors: true })
  const second = await browser.newContext({ ignoreHTTPSErrors: true })
  try {
    const firstPage = await first.newPage()
    await signInAsNewUser(firstPage)
    await openApiKeys(firstPage)
    await createKey(firstPage, 'First account key')

    const secondPage = await second.newPage()
    await signInAsNewUser(secondPage)
    await openApiKeys(secondPage)

    await expect(secondPage.getByText('You have no API keys yet.')).toBeVisible()
    await expect(secondPage.getByText('First account key')).toHaveCount(0)
  } finally {
    await first.close()
    await second.close()
  }
})

test('a key made in the browser opens an MCP session, and revoking it in the browser shuts it out', async ({ page }) => {
  test.skip(!MCP_URL, 'Set E2E_MCP_URL to where pricing-service is reachable to run the MCP half.')

  await signInAsNewUser(page)
  await openApiKeys(page)
  const key = await createKey(page, 'Agent key')
  await page.getByRole('button', { name: 'Done' }).click()

  expect(await openMcpSession({})).toBe(401)
  expect(await openMcpSession({ 'X-API-Key': key })).toBe(200)
  expect(await openMcpSession({ Authorization: `Bearer ${key}` })).toBe(200)

  page.once('dialog', (dialog) => dialog.accept())
  await page.getByRole('button', { name: 'Revoke Agent key' }).click()
  const row = page.getByRole('table', { name: 'Your API keys' }).getByRole('row', { name: /Agent key/ })
  await expect(row).toContainText('Revoked')
  await expect(page.getByRole('button', { name: 'Revoke Agent key' })).toHaveCount(0)

  expect(await openMcpSession({ 'X-API-Key': key })).toBe(401)
})
