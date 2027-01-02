import { useRef } from 'react'
import AdminField from '../AdminField'
import AdminErrorMessage from '../AdminErrorMessage'
import { formatApiDateTime, productTermIdsForInvestor } from '../../lib/adminApp'

export default function RateSheetForm({
  rateSheetForm,
  setRateSheetForm,
  rateSheetResult,
  publishRateSheet,
  investors,
  products,
  handleInput,
  loadingTarget,
  errorMessage,
  errorTarget,
}) {
  const csvFileInputRef = useRef(null)
  const isPublishing = loadingTarget === 'publish-rate-sheet'
  const activeInvestors = investors.filter((investor) => investor.active)
  const selectedInvestor = investors.find((investor) => investor.code === rateSheetForm.investorId)
  const productTermIds = selectedInvestor ? productTermIdsForInvestor(products, selectedInvestor.code) : []

  const handleCsvFileUpload = (event) => {
    const file = event.target.files[0]
    if (!file) return
    const reader = new FileReader()
    reader.onload = (loadEvent) => {
      setRateSheetForm((current) => ({ ...current, entriesCsv: loadEvent.target.result }))
    }
    reader.readAsText(file)
    event.target.value = ''
  }

  let investorHint = 'A rate sheet may list only the products its investor buys.'
  if (selectedInvestor) {
    investorHint = productTermIds.length > 0
      ? `${selectedInvestor.name} buys: ${productTermIds.join(', ')}`
      : `${selectedInvestor.name} has no active products yet. Add a product before publishing a rate sheet.`
  }

  return (
    <section className="admin-v3-card admin-v3-panel admin-v3-section" aria-labelledby="rate-sheet-heading">
      <h2 id="rate-sheet-heading">Publish rate sheet</h2>
      <form onSubmit={publishRateSheet}>
        <div className="admin-v3-fields">
          <AdminField id="rate-sheet-investor" label="Investor" hint={investorHint} wide>
            <select
              id="rate-sheet-investor"
              className="admin-v3-input admin-v3-input-compact"
              name="investorId"
              value={rateSheetForm.investorId}
              onChange={handleInput(setRateSheetForm)}
              aria-describedby="rate-sheet-investor-hint"
              required
            >
              <option value="">Select an investor</option>
              {activeInvestors.map((investor) => (
                <option key={investor.code} value={investor.code}>
                  {investor.name} ({investor.code})
                </option>
              ))}
            </select>
          </AdminField>
          <AdminField id="rate-sheet-effective-at" label="Effective at" hint="Times are in your local time zone.">
            <input
              id="rate-sheet-effective-at"
              className="admin-v3-input admin-v3-input-compact"
              type="datetime-local"
              name="effectiveAt"
              value={rateSheetForm.effectiveAt}
              onChange={handleInput(setRateSheetForm)}
              aria-describedby="rate-sheet-effective-at-hint"
            />
          </AdminField>
          <AdminField id="rate-sheet-expires-at" label="Expires at" hint="Times are in your local time zone.">
            <input
              id="rate-sheet-expires-at"
              className="admin-v3-input admin-v3-input-compact"
              type="datetime-local"
              name="expiresAt"
              value={rateSheetForm.expiresAt}
              onChange={handleInput(setRateSheetForm)}
              aria-describedby="rate-sheet-expires-at-hint"
            />
          </AdminField>
          <AdminField id="rate-sheet-source" label="Source">
            <input
              id="rate-sheet-source"
              className="admin-v3-input admin-v3-input-compact"
              placeholder="fannie-mae-morning-2027-01-15"
              name="source"
              value={rateSheetForm.source}
              onChange={handleInput(setRateSheetForm)}
            />
          </AdminField>
        </div>

        <div className="admin-v3-field admin-v3-field-wide">
          <div className="admin-v3-field-header">
            <label htmlFor="rate-sheet-entries">Entries</label>
            <button
              type="button"
              className="admin-v3-btn admin-v3-btn-blue admin-v3-btn-small"
              onClick={() => csvFileInputRef.current?.click()}
            >
              Upload CSV
            </button>
            <input
              ref={csvFileInputRef}
              className="admin-v3-file-input"
              type="file"
              accept=".csv,text/csv"
              aria-label="Rate sheet CSV file"
              onChange={handleCsvFileUpload}
            />
          </div>
          <textarea
            id="rate-sheet-entries"
            className="admin-v3-input admin-v3-input-mono"
            name="entriesCsv"
            rows={6}
            placeholder="CONVENTIONAL_30,6.5000,0.0000"
            value={rateSheetForm.entriesCsv}
            onChange={handleInput(setRateSheetForm)}
            aria-describedby="rate-sheet-entries-hint"
          />
          <p className="admin-v3-field-hint" id="rate-sheet-entries-hint">
            One entry per line: productTermId,rate,price. The rate is a percent such as 6.5000. Blank lines and lines that start with # are skipped.
          </p>
        </div>

        <AdminErrorMessage errorMessage={errorMessage} errorTarget={errorTarget} targets={['publish-rate-sheet']} />

        <div className="admin-v3-form-actions">
          <button type="submit" className="admin-v3-btn admin-v3-btn-blue" disabled={isPublishing}>
            {isPublishing ? 'Publishing...' : 'Publish rate sheet'}
          </button>
        </div>
      </form>
      {rateSheetResult ? (
        <div className="admin-v3-result-card" role="status">
          <h3>Rate sheet published</h3>
          <div className="admin-v3-stack">
            <div><strong>ID:</strong> {rateSheetResult.id}</div>
            <div><strong>Investor:</strong> {rateSheetResult.investorId}</div>
            <div><strong>Status:</strong> {rateSheetResult.status}</div>
            <div><strong>Effective at:</strong> {formatApiDateTime(rateSheetResult.effectiveAt)}</div>
            <div><strong>Expires at:</strong> {formatApiDateTime(rateSheetResult.expiresAt)}</div>
          </div>
        </div>
      ) : null}
    </section>
  )
}
