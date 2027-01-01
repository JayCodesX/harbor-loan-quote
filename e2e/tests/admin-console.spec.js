import { expect, test } from '@playwright/test'
import { signInAsAdmin } from './helpers'

test('admin console supports seeded admin login and summary access', async ({ page }) => {
  await signInAsAdmin(page)

  await expect(page.getByRole('heading', { name: /Daily quotes/i })).toBeVisible()
})

test('admin workspace is available after login', async ({ page }) => {
  await signInAsAdmin(page)

  await page.getByRole('button', { name: /^Workspace$/i }).click()
  await expect(page.getByRole('heading', { name: /Borrower workspace/i })).toBeVisible()
  await expect(page.getByRole('heading', { name: /Loan workspace/i })).toBeVisible()
})
