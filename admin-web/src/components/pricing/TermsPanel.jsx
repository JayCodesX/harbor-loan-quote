import AdminErrorMessage from '../AdminErrorMessage'
import TermsFields from './TermsFields'
import VersionFields from './VersionFields'
import VersionCells from './VersionCells'
import {
  formatApiDateTime,
  formatWholeCurrency,
  maxDebtToIncomeText,
  occupancyLabel,
} from '../../lib/adminApp'

export default function TermsPanel({
  product,
  termsForm,
  setTermsForm,
  termsVersions,
  saveVersion,
  notice,
  handleInput,
  loadingTarget,
  errorMessage,
  errorTarget,
}) {
  const current = product.currentTerms
  const isSaving = loadingTarget === 'save-terms-version'

  return (
    <section className="admin-v3-card admin-v3-panel admin-v3-section" aria-labelledby="terms-heading">
      <h2 id="terms-heading">Terms</h2>
      <p className="admin-v3-doc-intro">
        Eligibility terms for {product.productName}. Saving creates a new terms version. The current version is kept in the history and is never edited.
      </p>
      <p className="admin-v3-doc-intro">
        {current
          ? `The form starts from version ${current.versionNumber}, in effect since ${formatApiDateTime(current.effectiveFrom)}.`
          : 'No terms are in effect right now, so this product is not offered.'}
      </p>

      <form onSubmit={(event) => saveVersion(event, 'terms')}>
        <TermsFields idPrefix="terms" form={termsForm} setForm={setTermsForm} handleInput={handleInput} />
        <div className="admin-v3-fields">
          <VersionFields idPrefix="terms" form={termsForm} setForm={setTermsForm} handleInput={handleInput} />
        </div>

        <AdminErrorMessage errorMessage={errorMessage} errorTarget={errorTarget} targets={['save-terms-version']} />
        {notice ? <div className="admin-v3-success-message" role="status">{notice}</div> : null}

        <div className="admin-v3-form-actions">
          <button type="submit" className="admin-v3-btn admin-v3-btn-blue" disabled={isSaving}>
            {isSaving ? 'Saving...' : 'Save as new terms version'}
          </button>
        </div>
      </form>

      <h3 id="terms-versions-heading" className="admin-v3-subheading">Terms versions</h3>
      <div className="admin-v3-table-wrap">
        <table className="admin-v3-table admin-v3-table-wide" aria-labelledby="terms-versions-heading">
          <thead>
            <tr className="admin-v3-table-header">
              <th scope="col">Version</th>
              <th scope="col">Status</th>
              <th scope="col">Effective from</th>
              <th scope="col">Effective to</th>
              <th scope="col">Release label</th>
              <th scope="col">Minimum credit score</th>
              <th scope="col">Maximum loan-to-value</th>
              <th scope="col">Loan amount range</th>
              <th scope="col">Occupancies</th>
              <th scope="col">Maximum debt-to-income</th>
            </tr>
          </thead>
          <tbody>
            {termsVersions.length === 0 ? (
              <tr>
                <td colSpan="10" className="admin-v3-empty-state">No terms versions loaded</td>
              </tr>
            ) : (
              termsVersions.map((version) => (
                <tr key={version.id} className="admin-v3-table-row">
                  <VersionCells version={version} />
                  <td>{version.minCreditScore ?? 'No minimum'}</td>
                  <td>{version.maxLtv}%</td>
                  <td>{formatWholeCurrency(version.minLoanAmount)} to {formatWholeCurrency(version.maxLoanAmount)}</td>
                  <td>{(version.occupancies ?? []).map(occupancyLabel).join(', ')}</td>
                  <td>{maxDebtToIncomeText(version)}</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </section>
  )
}
