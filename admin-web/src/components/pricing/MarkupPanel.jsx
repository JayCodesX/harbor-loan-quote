import AdminField from '../AdminField'
import AdminErrorMessage from '../AdminErrorMessage'
import VersionFields from './VersionFields'
import VersionCells from './VersionCells'
import { formatApiDateTime, pointsText } from '../../lib/adminApp'

export default function MarkupPanel({
  product,
  markupForm,
  setMarkupForm,
  markupVersions,
  saveVersion,
  notice,
  handleInput,
  loadingTarget,
  errorMessage,
  errorTarget,
}) {
  const current = product.currentMarkup
  const isSaving = loadingTarget === 'save-markup-version'

  return (
    <section className="admin-v3-card admin-v3-panel admin-v3-section" aria-labelledby="markup-heading">
      <h2 id="markup-heading">Markup</h2>
      <p className="admin-v3-doc-intro">
        Points the investor adds on top of its rate sheet price for {product.productName}. Saving creates a new markup version. Earlier versions are kept in the history.
      </p>
      <p className="admin-v3-current-line">
        Current markup:{' '}
        <strong>{current ? pointsText(current.markupPoints) : 'No markup'}</strong>
        {current ? ` (version ${current.versionNumber}, in effect since ${formatApiDateTime(current.effectiveFrom)})` : ''}
      </p>

      <form onSubmit={(event) => saveVersion(event, 'markup')}>
        <div className="admin-v3-fields">
          <AdminField id="markup-points" label="Markup (points)" hint="From 0 to 5. Use 0 for no markup.">
            <input
              id="markup-points"
              className="admin-v3-input admin-v3-input-compact"
              name="markupPoints"
              type="number"
              min="0"
              max="5"
              step="0.001"
              placeholder="0.250"
              value={markupForm.markupPoints}
              onChange={handleInput(setMarkupForm)}
              aria-describedby="markup-points-hint"
              required
            />
          </AdminField>
          <VersionFields idPrefix="markup" form={markupForm} setForm={setMarkupForm} handleInput={handleInput} />
        </div>

        <AdminErrorMessage errorMessage={errorMessage} errorTarget={errorTarget} targets={['save-markup-version']} />
        {notice ? <div className="admin-v3-success-message" role="status">{notice}</div> : null}

        <div className="admin-v3-form-actions">
          <button type="submit" className="admin-v3-btn admin-v3-btn-blue" disabled={isSaving}>
            {isSaving ? 'Saving...' : 'Save as new markup version'}
          </button>
        </div>
      </form>

      <h3 id="markup-versions-heading" className="admin-v3-subheading">Markup versions</h3>
      <div className="admin-v3-table-wrap">
        <table className="admin-v3-table" aria-labelledby="markup-versions-heading">
          <thead>
            <tr className="admin-v3-table-header">
              <th scope="col">Version</th>
              <th scope="col">Status</th>
              <th scope="col">Effective from</th>
              <th scope="col">Effective to</th>
              <th scope="col">Release label</th>
              <th scope="col">Points</th>
            </tr>
          </thead>
          <tbody>
            {markupVersions.length === 0 ? (
              <tr>
                <td colSpan="6" className="admin-v3-empty-state">No markup versions</td>
              </tr>
            ) : (
              markupVersions.map((version) => (
                <tr key={version.id} className="admin-v3-table-row">
                  <VersionCells version={version} />
                  <td>{version.markupPoints}</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </section>
  )
}
