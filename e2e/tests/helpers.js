import { expect } from '@playwright/test'

// The seeded local admin. Its password is whatever APP_SEED_ADMIN_PASSWORD was when the stack
// first started; nothing is built in, so the suite has to be told.
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || 'admin@jaycodesx.dev'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || process.env.APP_SEED_ADMIN_PASSWORD

export async function signInAsAdmin(page) {
  if (!ADMIN_PASSWORD) {
    throw new Error('Set E2E_ADMIN_PASSWORD (or APP_SEED_ADMIN_PASSWORD) to the seeded admin password before running the admin tests.')
  }
  await page.goto('/admin/')
  await expect(page.getByRole('heading', { name: /Sign in to Mortgage Desk/i })).toBeVisible()
  await page.locator('input[name="email"]').fill(ADMIN_EMAIL)
  await page.locator('input[name="password"]').fill(ADMIN_PASSWORD)
  await page.getByRole('button', { name: /^Sign in$/i }).click()
  await expect(page.getByRole('heading', { name: /Quote funnel/i })).toBeVisible()
}

/**
 * Gets a public quote with the landing page's default scenario (a $525,000 home with $60,000
 * down, Conventional 30) in a brand new browser context. A new context is a new visitor, so
 * the quote is priced fresh instead of being matched to an earlier identical request.
 *
 * Returns what each option card shows, keyed by investor code, plus the products not offered.
 */
export async function quoteAsNewVisitor(browser) {
  const context = await browser.newContext({ ignoreHTTPSErrors: true })
  const page = await context.newPage()
  try {
    await page.goto('/')
    await page.getByRole('button', { name: /See result/i }).click()
    await expect(page.getByRole('heading', { name: /Your \d+ loan options?/i })).toBeVisible()

    const options = {}
    for (const card of await page.locator('[data-testid^="quote-option-"]').all()) {
      const investor = (await card.getAttribute('data-testid')).replace('quote-option-', '')
      const figure = async (label) =>
        (await card.locator('dl div', { hasText: label }).locator('dd').innerText()).trim()
      options[investor] = {
        rate: await figure('Rate'),
        payment: await figure('Monthly payment'),
        cashToClose: await figure('Cash to close'),
        rateSource: (await card.locator('li', { hasText: 'Rate source' }).locator('strong').innerText()).trim(),
        suggested: (await card.getByText('Suggested', { exact: true }).count()) > 0,
      }
    }
    const notOffered = []
    for (const row of await page.locator('[data-testid^="quote-not-offered-"]').all()) {
      notOffered.push((await row.getAttribute('data-testid')).replace('quote-not-offered-', ''))
    }
    return { options, notOffered }
  } finally {
    await context.close()
  }
}

/** A datetime-local value (the browser's local time) offset from now by the given minutes. */
export function localDateTime(offsetMinutes) {
  const at = new Date(Date.now() + offsetMinutes * 60_000)
  const pad = (n) => String(n).padStart(2, '0')
  return `${at.getFullYear()}-${pad(at.getMonth() + 1)}-${pad(at.getDate())}T${pad(at.getHours())}:${pad(at.getMinutes())}`
}
