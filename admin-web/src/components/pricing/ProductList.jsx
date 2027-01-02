import { pointsText } from '../../lib/adminApp'

const versionCountText = (count) => `${count} terms ${count === 1 ? 'version' : 'versions'}`

export default function ProductList({ products, editingProductId, startEditProduct }) {
  return (
    <section className="admin-v3-card admin-v3-panel" aria-labelledby="product-list-heading">
      <h2 id="product-list-heading">Pricing products</h2>
      <p className="admin-v3-doc-intro">
        Select a product to edit it and to see its terms and markup versions. Products are not deleted. Set Active to No to stop offering one.
      </p>
      <div className="admin-v3-stack">
        {products.length === 0 ? (
          <p className="admin-v3-empty-state">No products loaded</p>
        ) : (
          products.map((product) => {
            const isEditing = editingProductId === product.id
            const details = [
              `${product.programCode} ${product.termYears} year`,
              `Base rate ${product.baseRate}%`,
              product.currentMarkup ? `Markup ${pointsText(product.currentMarkup.markupPoints)}` : null,
              versionCountText(product.termsVersionCount ?? 0),
            ].filter(Boolean)

            return (
              <button
                key={product.id}
                type="button"
                className={`admin-v3-action-card admin-v3-product-row ${isEditing ? 'admin-v3-product-editing' : ''}`}
                aria-current={isEditing ? 'true' : undefined}
                onClick={() => startEditProduct(product)}
              >
                <span className="admin-v3-product-row-title">
                  {product.investorName ?? product.investorCode} • {product.productName}
                  {product.active ? '' : ' (inactive)'}
                </span>
                <span className="admin-v3-subtext">{details.join(' • ')}</span>
              </button>
            )
          })
        )}
      </div>
    </section>
  )
}
