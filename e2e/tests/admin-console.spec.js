import { expect, test } from '@playwright/test'

// Seeded local admin (see the data seeder and scripts/local-smoke.mjs). Override for other environments.
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || 'admin@jaycodesx.dev'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || 'StrongPass123!'

async function signInAsAdmin(page) {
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
