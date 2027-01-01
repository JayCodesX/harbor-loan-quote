import { expect, test } from '@playwright/test'

// The seeded local admin. Its password is whatever APP_SEED_ADMIN_PASSWORD was when the stack
// first started; nothing is built in, so the suite has to be told.
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || 'admin@jaycodesx.dev'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || process.env.APP_SEED_ADMIN_PASSWORD

async function signInAsAdmin(page) {
  if (!ADMIN_PASSWORD) {
    throw new Error('Set E2E_ADMIN_PASSWORD (or APP_SEED_ADMIN_PASSWORD) to the seeded admin password before running the admin tests.')
  }
  await page.goto('/admin/')
  await expect(page.getByRole('heading', { name: /Sign in to Mortgage Desk/i })).toBeVisible()
  await page.locator('input[name="email"]').fill(ADMIN_EMAIL)
  await page.locator('input[name="password"]').fill(ADMIN_PASSWORD)
  await page.getByRole('button', { name: /^Sign in$/i }).click()
}

test('admin console supports seeded admin login and summary access', async ({ page }) => {
  await signInAsAdmin(page)

  await expect(page.getByRole('heading', { name: /Quote funnel/i })).toBeVisible()
  await expect(page.getByRole('heading', { name: /Daily quotes/i })).toBeVisible()
})

test('admin workspace is available after login', async ({ page }) => {
  await signInAsAdmin(page)
  await expect(page.getByRole('heading', { name: /Quote funnel/i })).toBeVisible()

  await page.getByRole('button', { name: /^Workspace$/i }).click()
  await expect(page.getByRole('heading', { name: /Borrower workspace/i })).toBeVisible()
  await expect(page.getByRole('heading', { name: /Loan workspace/i })).toBeVisible()
})
