import { expect, test } from '@playwright/test'
import { localDateTime, quoteAsNewVisitor, signInAsAdmin } from './helpers'

// These tests use the example catalog the stack seeds itself with. Investor names are for
// illustration only, and every rate, price and eligibility rule in it is invented.

test('a quote shows one option per investor side by side, with pros, cons and one suggested', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('button', { name: /See result/i }).click()

  await expect(page.getByRole('heading', { name: /Your \d+ loan options/i })).toBeVisible()

  // $465,000 at 88.57% loan-to-value qualifies with four of the five Conventional 30 investors.
  for (const investor of ['FANNIE_MAE', 'FREDDIE_MAC', 'WELLS_FARGO', 'BBT']) {
    const card = page.getByTestId(`quote-option-${investor}`)
    await expect(card).toBeVisible()
    await expect(card.getByRole('heading', { name: 'Pros' })).toBeVisible()
    await expect(card.getByRole('heading', { name: 'Cons' })).toBeVisible()
    await expect(card.getByText('Rate source')).toBeVisible()
  }
  await expect(page.getByTestId('quote-option-FANNIE_MAE').getByRole('heading', { name: 'Fannie Mae' })).toBeVisible()
  await expect(page.getByTestId('quote-option-BBT').getByText(/Investor markup of 0\.250 points adds/)).toBeVisible()

  // Exactly one option is suggested, and it says why.
  await expect(page.getByText('Suggested', { exact: true })).toHaveCount(1)
  await expect(page.getByText(/Lowest monthly payment of the \d+ options\./).first()).toBeVisible()

  // JPM buys Conventional 30 only up to 80% loan-to-value, so it is listed with the reason.
  await expect(page.getByTestId('quote-not-offered-JPM'))
    .toContainText("Loan-to-value 88.57% is above this product's maximum of 80%.")

  await expect(page.getByText(/^Example data\. Investor names are for illustration only\./)).toBeVisible()
})

test('the borrower can choose an option other than the suggested one', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('button', { name: /See result/i }).click()
  await expect(page.getByRole('heading', { name: /Your \d+ loan options/i })).toBeVisible()

  const fannie = page.getByTestId('quote-option-FANNIE_MAE')
  await fannie.getByRole('button', { name: 'Choose this option' }).click()

  await expect(fannie.getByRole('button', { name: 'Selected' })).toHaveAttribute('aria-pressed', 'true')
  await expect(page.getByRole('button', { name: 'Selected' })).toHaveCount(1)
})

test('the admin investors screen lists the example investors and says the data is invented', async ({ page }) => {
  await signInAsAdmin(page)
  await page.getByRole('button', { name: /^Investors$/ }).click()

  await expect(page.getByRole('heading', { name: 'Investors', level: 1 })).toBeVisible()
  await expect(page.getByText(
    "Example data. Investor names are for illustration only. All rates, prices and eligibility rules are invented and are not these companies' actual terms.",
  )).toBeVisible()

  const list = page.getByRole('table', { name: 'Investor list' })
  for (const code of ['FANNIE_MAE', 'FREDDIE_MAC', 'GINNIE_MAE', 'WELLS_FARGO', 'BBT', 'JPM', 'REGIONAL_BANK']) {
    // JPM's name and code are the same text, so a code can match two cells in its row.
    await expect(list.getByRole('cell', { name: code, exact: true }).first()).toBeVisible()
  }
})

test("publishing one investor's rate sheet changes that investor's option and no other", async ({ page, browser }) => {
  const before = await quoteAsNewVisitor(browser)
  expect(Object.keys(before.options).sort()).toEqual(['BBT', 'FANNIE_MAE', 'FREDDIE_MAC', 'WELLS_FARGO'])

  // Pick a par rate for Freddie Mac that differs from the one it is quoting now, so the test
  // can be run again and again against the same stack.
  const newPar = before.options.FREDDIE_MAC.rate === '6.25%' ? '6.5000' : '6.2500'
  const newRateShown = newPar === '6.5000' ? '6.5%' : '6.25%'
  const lower = (Number(newPar) - 0.125).toFixed(4)
  const higher = (Number(newPar) + 0.125).toFixed(4)

  await signInAsAdmin(page)
  await page.getByRole('button', { name: /^Pricing$/ }).click()
  const form = page.getByRole('region', { name: 'Publish rate sheet' })
  await form.getByLabel('Investor').selectOption('FREDDIE_MAC')
  await expect(form.getByText('Freddie Mac buys: CONVENTIONAL_15, CONVENTIONAL_30')).toBeVisible()
  await form.getByLabel('Effective at').fill(localDateTime(-2))
  await form.getByLabel('Expires at').fill(localDateTime(24 * 60))
  await form.getByLabel('Source').fill(`e2e-freddie-mac-${Date.now()}`)
  await form.getByLabel('Entries').fill([
    '# Example data. All rates and prices are invented.',
    `CONVENTIONAL_30,${lower},0.5000`,
    `CONVENTIONAL_30,${newPar},0.0000`,
    `CONVENTIONAL_30,${higher},-0.3750`,
    'CONVENTIONAL_15,5.8750,0.0000',
  ].join('\n'))
  await form.getByRole('button', { name: 'Publish rate sheet' }).click()
  await expect(form.getByRole('heading', { name: 'Rate sheet published' })).toBeVisible()

  const after = await quoteAsNewVisitor(browser)

  // Freddie Mac now quotes the new sheet's par rate, from a different sheet.
  expect(after.options.FREDDIE_MAC.rate).toBe(newRateShown)
  expect(after.options.FREDDIE_MAC.rate).not.toBe(before.options.FREDDIE_MAC.rate)
  expect(after.options.FREDDIE_MAC.rateSource).toMatch(/^Freddie Mac rate sheet #\d+$/)
  expect(after.options.FREDDIE_MAC.rateSource).not.toBe(before.options.FREDDIE_MAC.rateSource)

  // Every other investor's option is exactly what it was.
  for (const investor of ['FANNIE_MAE', 'WELLS_FARGO', 'BBT']) {
    expect(after.options[investor].rate, `${investor} rate`).toBe(before.options[investor].rate)
    expect(after.options[investor].payment, `${investor} payment`).toBe(before.options[investor].payment)
    expect(after.options[investor].cashToClose, `${investor} cash to close`).toBe(before.options[investor].cashToClose)
    expect(after.options[investor].rateSource, `${investor} rate source`).toBe(before.options[investor].rateSource)
  }
})

test('a rate sheet row for a product the investor does not buy is rejected with the reason', async ({ page }) => {
  await signInAsAdmin(page)
  await page.getByRole('button', { name: /^Pricing$/ }).click()
  const form = page.getByRole('region', { name: 'Publish rate sheet' })
  await form.getByLabel('Investor').selectOption('GINNIE_MAE')
  await form.getByLabel('Effective at').fill(localDateTime(-2))
  await form.getByLabel('Expires at').fill(localDateTime(60))
  await form.getByLabel('Source').fill('e2e-wrong-product')
  await form.getByLabel('Entries').fill('JUMBO_30,6.7500,0.0000')
  await form.getByRole('button', { name: 'Publish rate sheet' }).click()

  await expect(form.getByRole('alert')).toContainText('GINNIE_MAE does not buy [JUMBO_30]')
})

test('saving changed terms creates a new version that changes who qualifies', async ({ page, browser }) => {
  const saveBbtTerms = async (maxLtv, label) => {
    const terms = page.getByRole('region', { name: 'Terms', exact: true })
    await terms.getByLabel('Maximum loan-to-value (%)').fill(maxLtv)
    await terms.getByLabel('Release label').fill(label)
    await terms.getByRole('button', { name: 'Save as new terms version' }).click()
    await expect(terms.getByRole('status')).toContainText(/Saved terms version \d+\. It is in effect now\./)
  }

  expect((await quoteAsNewVisitor(browser)).options).toHaveProperty('BBT')

  await signInAsAdmin(page)
  await page.getByRole('button', { name: /^Pricing$/ }).click()
  // Count the history only once this product's own versions have arrived. Counted sooner,
  // the table can still hold the rows of the product that was selected before.
  const versionsLoaded = page.waitForResponse((response) =>
    /\/products\/\d+\/terms-versions$/.test(new URL(response.url()).pathname) && response.request().method() === 'GET')
  await page.getByRole('region', { name: 'Pricing products' })
    .getByRole('button', { name: /BB&T Conventional 30 Fixed/ }).click()
  const loaded = await (await versionsLoaded).json()
  const history = page.getByRole('table', { name: 'Terms versions' })
  await expect(history.getByRole('row')).toHaveCount(loaded.length + 1)
  const versionsBefore = loaded.length + 1

  try {
    // Tighten BB&T to 80% loan-to-value, effective now. The default scenario is at 88.57%.
    await saveBbtTerms('80', 'e2e tightening')
    await expect(history.getByRole('row')).toHaveCount(versionsBefore + 1)
    await expect(history.getByRole('cell', { name: 'e2e tightening' }).first()).toBeVisible()

    const tightened = await quoteAsNewVisitor(browser)
    expect(tightened.options).not.toHaveProperty('BBT')
    expect(tightened.notOffered).toContain('BBT')
  } finally {
    // Put the example terms back with another new version. The tighter one stays in the history.
    await saveBbtTerms('95', 'e2e restore')
  }

  await expect(history.getByRole('row')).toHaveCount(versionsBefore + 2)
  expect((await quoteAsNewVisitor(browser)).options).toHaveProperty('BBT')
})
