import AdminField from '../AdminField'
import AdminErrorMessage from '../AdminErrorMessage'
import TermsFields from './TermsFields'

export default function ProductForm({
  productForm,
  setProductForm,
  editingProduct,
  investors,
  saveProduct,
  resetProductForm,
  notice,
  handleInput,
  loadingTarget,
  errorMessage,
  errorTarget,
}) {
  const isEditing = editingProduct !== null
  const isSaving = loadingTarget === 'save-product'
  const activeInvestors = investors.filter((investor) => investor.active)

  return (
    <section className="admin-v3-card admin-v3-panel" aria-labelledby="product-form-heading">
      <h2 id="product-form-heading">{isEditing ? 'Edit' : 'New'} product</h2>
      <p className="admin-v3-doc-intro">
        {isEditing
          ? 'The investor, program and term identify the product and cannot change. Terms and markup are saved as versions in the panels below.'
          : 'A product is an investor, a program and a term. Its eligibility terms become the first terms version.'}
      </p>
      <form onSubmit={saveProduct}>
        <div className="admin-v3-fields">
          {isEditing ? (
            <AdminField id="product-investor" label="Investor">
              <input
                id="product-investor"
                className="admin-v3-input admin-v3-input-compact"
                value={`${editingProduct.investorName ?? editingProduct.investorCode} (${editingProduct.investorCode})`}
                readOnly
              />
            </AdminField>
          ) : (
            <AdminField
              id="product-investor"
              label="Investor"
              hint={activeInvestors.length === 0 ? 'Add an active investor on the Investors screen first.' : undefined}
            >
              <select
                id="product-investor"
                className="admin-v3-input admin-v3-input-compact"
                name="investorCode"
                value={productForm.investorCode}
                onChange={handleInput(setProductForm)}
                aria-describedby={activeInvestors.length === 0 ? 'product-investor-hint' : undefined}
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
          )}
          <AdminField id="product-program-code" label="Program code">
            <input
              id="product-program-code"
              className="admin-v3-input admin-v3-input-compact"
              name="programCode"
              placeholder="CONVENTIONAL"
              value={productForm.programCode}
              onChange={handleInput(setProductForm)}
              readOnly={isEditing}
              required
            />
          </AdminField>
          <AdminField id="product-term-years" label="Term (years)">
            <input
              id="product-term-years"
              className="admin-v3-input admin-v3-input-compact"
              name="termYears"
              type="number"
              min="1"
              max="40"
              step="1"
              value={productForm.termYears}
              onChange={handleInput(setProductForm)}
              readOnly={isEditing}
              required
            />
          </AdminField>
          <AdminField id="product-name" label="Product name">
            <input
              id="product-name"
              className="admin-v3-input admin-v3-input-compact"
              name="productName"
              value={productForm.productName}
              onChange={handleInput(setProductForm)}
              required
            />
          </AdminField>
          <AdminField id="product-base-rate" label="Base rate (%)">
            <input
              id="product-base-rate"
              className="admin-v3-input admin-v3-input-compact"
              name="baseRate"
              type="number"
              step="0.0001"
              value={productForm.baseRate}
              onChange={handleInput(setProductForm)}
              required
            />
          </AdminField>
          <AdminField id="product-active" label="Active">
            <select
              id="product-active"
              className="admin-v3-input admin-v3-input-compact"
              name="active"
              value={productForm.active}
              onChange={handleInput(setProductForm)}
            >
              <option value="true">Yes</option>
              <option value="false">No</option>
            </select>
          </AdminField>
        </div>

        {isEditing ? null : (
          <>
            <h3 className="admin-v3-subheading">Eligibility terms</h3>
            <TermsFields idPrefix="product" form={productForm} setForm={setProductForm} handleInput={handleInput} />
            <div className="admin-v3-fields">
              <AdminField id="product-markup-points" label="Markup (points)" hint="Optional. Points the investor adds, from 0 to 5.">
                <input
                  id="product-markup-points"
                  className="admin-v3-input admin-v3-input-compact"
                  name="markupPoints"
                  type="number"
                  min="0"
                  max="5"
                  step="0.001"
                  placeholder="0.250"
                  value={productForm.markupPoints}
                  onChange={handleInput(setProductForm)}
                  aria-describedby="product-markup-points-hint"
                />
              </AdminField>
            </div>
          </>
        )}

        <AdminErrorMessage errorMessage={errorMessage} errorTarget={errorTarget} targets={['save-product']} />
        {notice ? <div className="admin-v3-success-message" role="status">{notice}</div> : null}

        <div className="admin-v3-form-actions">
          <button type="submit" className="admin-v3-btn admin-v3-btn-blue" disabled={isSaving}>
            {isSaving ? 'Saving...' : 'Save product'}
          </button>
          {isEditing ? (
            <button type="button" className="admin-v3-btn admin-v3-btn-muted" onClick={resetProductForm}>
              Close
            </button>
          ) : null}
        </div>
      </form>
    </section>
  )
}
