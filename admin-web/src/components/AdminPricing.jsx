import { useEffect } from 'react'
import AdminShell from './AdminShell'
import AdminErrorMessage from './AdminErrorMessage'
import ProductForm from './pricing/ProductForm'
import ProductList from './pricing/ProductList'
import TermsPanel from './pricing/TermsPanel'
import MarkupPanel from './pricing/MarkupPanel'
import RateSheetForm from './pricing/RateSheetForm'
import './AdminStyles.css'

export default function AdminPricing({
  activeTab,
  setActiveTab,
  productForm,
  setProductForm,
  products,
  editingProductId,
  saveProduct,
  startEditProduct,
  resetProductForm,
  loadProducts,
  termsForm,
  setTermsForm,
  termsVersions,
  markupForm,
  setMarkupForm,
  markupVersions,
  saveVersion,
  pricingNotice,
  investors,
  loadInvestors,
  handleInput,
  loadingTarget,
  errorMessage,
  errorTarget,
  authState,
  onSignOut,
  rateSheetForm,
  setRateSheetForm,
  rateSheetResult,
  publishRateSheet,
}) {
  // Load the products and the investors each time the screen opens.
  useEffect(() => {
    loadProducts()
    loadInvestors()
  }, [])

  const editingProduct = products.find((product) => product.id === editingProductId) ?? null
  const noticeFor = (scope) => (pricingNotice?.scope === scope ? pricingNotice.text : '')
  const shared = { handleInput, loadingTarget, errorMessage, errorTarget }

  return (
    <AdminShell activeTab={activeTab} setActiveTab={setActiveTab} authState={authState} onSignOut={onSignOut}>
      <div className="admin-v3-layout">
        <AdminErrorMessage
          errorMessage={errorMessage}
          errorTarget={errorTarget}
          targets={['products', 'investors', 'terms-versions', 'markup-versions']}
        />

        <div className="admin-v3-grid-2">
          <ProductForm
            productForm={productForm}
            setProductForm={setProductForm}
            editingProduct={editingProduct}
            investors={investors}
            saveProduct={saveProduct}
            resetProductForm={resetProductForm}
            notice={noticeFor('product')}
            {...shared}
          />
          <ProductList
            products={products}
            editingProductId={editingProductId}
            startEditProduct={startEditProduct}
          />
        </div>

        {editingProduct ? (
          <>
            <TermsPanel
              product={editingProduct}
              termsForm={termsForm}
              setTermsForm={setTermsForm}
              termsVersions={termsVersions}
              saveVersion={saveVersion}
              notice={noticeFor('terms')}
              {...shared}
            />
            <MarkupPanel
              product={editingProduct}
              markupForm={markupForm}
              setMarkupForm={setMarkupForm}
              markupVersions={markupVersions}
              saveVersion={saveVersion}
              notice={noticeFor('markup')}
              {...shared}
            />
          </>
        ) : null}

        <RateSheetForm
          rateSheetForm={rateSheetForm}
          setRateSheetForm={setRateSheetForm}
          rateSheetResult={rateSheetResult}
          publishRateSheet={publishRateSheet}
          investors={investors}
          products={products}
          {...shared}
        />
      </div>
    </AdminShell>
  )
}
