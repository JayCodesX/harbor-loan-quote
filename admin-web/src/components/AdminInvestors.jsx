import { useEffect } from 'react'
import AdminShell from './AdminShell'
import AdminField from './AdminField'
import AdminErrorMessage from './AdminErrorMessage'
import { investorTypeLabel, investorTypeOptions } from '../lib/adminApp'
import './AdminStyles.css'

export default function AdminInvestors({
  activeTab,
  setActiveTab,
  investors,
  loadInvestors,
  investorForm,
  setInvestorForm,
  editingInvestorId,
  saveInvestor,
  startEditInvestor,
  resetInvestorForm,
  handleInput,
  loadingTarget,
  errorMessage,
  errorTarget,
  authState,
  onSignOut,
}) {
  // Load the list each time the screen opens.
  useEffect(() => {
    loadInvestors()
  }, [])

  const isEditing = editingInvestorId !== null
  const isSaving = loadingTarget === 'save-investor'

  return (
    <AdminShell activeTab={activeTab} setActiveTab={setActiveTab} authState={authState} onSignOut={onSignOut}>
      <div className="admin-v3-layout">
        <section className="admin-v3-page-header">
          <h1>Investors</h1>
          <p>The companies that buy loans. Each one has its own products, rate sheets and markup.</p>
        </section>

        <p className="admin-v3-note">
          Example data. Investor names are for illustration only. All rates, prices and eligibility rules are invented and are not these companies&apos; actual terms.
        </p>

        <AdminErrorMessage errorMessage={errorMessage} errorTarget={errorTarget} targets={['investors']} />

        <div className="admin-v3-grid-2 admin-v3-grid-form-list">
          <section className="admin-v3-card admin-v3-panel" aria-labelledby="investor-form-heading">
            <h2 id="investor-form-heading">{isEditing ? 'Edit investor' : 'Add investor'}</h2>
            <form onSubmit={saveInvestor}>
              <div className="admin-v3-fields">
                <AdminField
                  id="investor-code"
                  label="Code"
                  hint={isEditing
                    ? 'The code cannot change. Products and rate sheets refer to it.'
                    : 'Letters, digits or underscores, for example FANNIE_MAE.'}
                >
                  <input
                    id="investor-code"
                    className="admin-v3-input admin-v3-input-compact"
                    name="code"
                    value={investorForm.code}
                    onChange={handleInput(setInvestorForm)}
                    aria-describedby="investor-code-hint"
                    readOnly={isEditing}
                    required
                  />
                </AdminField>
                <AdminField id="investor-name" label="Name">
                  <input
                    id="investor-name"
                    className="admin-v3-input admin-v3-input-compact"
                    name="name"
                    value={investorForm.name}
                    onChange={handleInput(setInvestorForm)}
                    required
                  />
                </AdminField>
                <AdminField id="investor-type" label="Investor type">
                  <select
                    id="investor-type"
                    className="admin-v3-input admin-v3-input-compact"
                    name="investorType"
                    value={investorForm.investorType}
                    onChange={handleInput(setInvestorForm)}
                  >
                    {investorTypeOptions.map((option) => (
                      <option key={option.value} value={option.value}>{option.label}</option>
                    ))}
                  </select>
                </AdminField>
                <AdminField id="investor-active" label="Active">
                  <select
                    id="investor-active"
                    className="admin-v3-input admin-v3-input-compact"
                    name="active"
                    value={investorForm.active}
                    onChange={handleInput(setInvestorForm)}
                  >
                    <option value="true">Yes</option>
                    <option value="false">No</option>
                  </select>
                </AdminField>
              </div>

              <AdminErrorMessage errorMessage={errorMessage} errorTarget={errorTarget} targets={['save-investor']} />

              <div className="admin-v3-form-actions">
                <button type="submit" className="admin-v3-btn admin-v3-btn-blue" disabled={isSaving}>
                  {isSaving ? 'Saving...' : 'Save investor'}
                </button>
                {isEditing ? (
                  <button type="button" className="admin-v3-btn admin-v3-btn-muted" onClick={resetInvestorForm}>
                    Cancel
                  </button>
                ) : null}
              </div>
            </form>
          </section>

          <section className="admin-v3-card admin-v3-panel" aria-labelledby="investor-list-heading">
            <h2 id="investor-list-heading">Investor list</h2>
            <div className="admin-v3-table-wrap">
              <table className="admin-v3-table" aria-labelledby="investor-list-heading">
                <thead>
                  <tr className="admin-v3-table-header">
                    <th scope="col">Name</th>
                    <th scope="col">Code</th>
                    <th scope="col">Type</th>
                    <th scope="col">Active</th>
                    <th scope="col">Products</th>
                    <th scope="col">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {investors.length === 0 ? (
                    <tr>
                      <td colSpan="6" className="admin-v3-empty-state">No investors loaded</td>
                    </tr>
                  ) : (
                    investors.map((investor) => (
                      <tr
                        key={investor.id}
                        className={`admin-v3-table-row ${editingInvestorId === investor.id ? 'admin-v3-row-editing' : ''}`}
                      >
                        <td>{investor.name}</td>
                        <td>{investor.code}</td>
                        <td>{investorTypeLabel(investor.investorType)}</td>
                        <td>
                          <span className={`admin-v3-status-badge ${investor.active ? 'admin-v3-status-active' : 'admin-v3-status-inactive'}`}>
                            {investor.active ? 'Active' : 'Inactive'}
                          </span>
                        </td>
                        <td>{investor.productCount ?? 0}</td>
                        <td>
                          <button
                            type="button"
                            className="admin-v3-btn-action"
                            aria-label={`Edit ${investor.name}`}
                            onClick={() => startEditInvestor(investor)}
                          >
                            Edit
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      </div>
    </AdminShell>
  )
}
