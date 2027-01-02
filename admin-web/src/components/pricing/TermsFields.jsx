import AdminField from '../AdminField'
import { occupancyOptions } from '../../lib/adminApp'

// The eligibility terms inputs. The new product form and the Terms panel both use them,
// so idPrefix keeps their ids apart.
export default function TermsFields({ idPrefix, form, setForm, handleInput }) {
  const toggleOccupancy = (value) => {
    setForm((current) => ({
      ...current,
      occupancies: current.occupancies.includes(value)
        ? current.occupancies.filter((occupancy) => occupancy !== value)
        : [...current.occupancies, value],
    }))
  }

  return (
    <>
      <div className="admin-v3-fields">
        <AdminField id={`${idPrefix}-min-credit-score`} label="Minimum credit score" hint="Leave empty for no minimum.">
          <input
            id={`${idPrefix}-min-credit-score`}
            className="admin-v3-input admin-v3-input-compact"
            name="minCreditScore"
            type="number"
            min="300"
            max="850"
            step="1"
            placeholder="620"
            value={form.minCreditScore}
            onChange={handleInput(setForm)}
            aria-describedby={`${idPrefix}-min-credit-score-hint`}
          />
        </AdminField>
        <AdminField id={`${idPrefix}-max-ltv`} label="Maximum loan-to-value (%)">
          <input
            id={`${idPrefix}-max-ltv`}
            className="admin-v3-input admin-v3-input-compact"
            name="maxLtv"
            type="number"
            min="0"
            step="0.01"
            placeholder="97"
            value={form.maxLtv}
            onChange={handleInput(setForm)}
            required
          />
        </AdminField>
        <AdminField id={`${idPrefix}-min-loan-amount`} label="Minimum loan amount">
          <input
            id={`${idPrefix}-min-loan-amount`}
            className="admin-v3-input admin-v3-input-compact"
            name="minLoanAmount"
            type="number"
            min="0"
            step="0.01"
            placeholder="50000"
            value={form.minLoanAmount}
            onChange={handleInput(setForm)}
            required
          />
        </AdminField>
        <AdminField id={`${idPrefix}-max-loan-amount`} label="Maximum loan amount">
          <input
            id={`${idPrefix}-max-loan-amount`}
            className="admin-v3-input admin-v3-input-compact"
            name="maxLoanAmount"
            type="number"
            min="0"
            step="0.01"
            placeholder="800000"
            value={form.maxLoanAmount}
            onChange={handleInput(setForm)}
            required
          />
        </AdminField>
        <AdminField id={`${idPrefix}-max-dti`} label="Maximum debt-to-income (%)" hint="Optional. Leave empty for no limit.">
          <input
            id={`${idPrefix}-max-dti`}
            className="admin-v3-input admin-v3-input-compact"
            name="maxDebtToIncome"
            type="number"
            min="0"
            step="0.01"
            placeholder="45"
            value={form.maxDebtToIncome}
            onChange={handleInput(setForm)}
            aria-describedby={`${idPrefix}-max-dti-hint`}
          />
        </AdminField>
      </div>

      <fieldset className="admin-v3-fieldset">
        <legend>Occupancy</legend>
        <div className="admin-v3-check-row">
          {occupancyOptions.map((option) => (
            <label key={option.value} className="admin-v3-check" htmlFor={`${idPrefix}-occupancy-${option.value}`}>
              <input
                id={`${idPrefix}-occupancy-${option.value}`}
                type="checkbox"
                checked={form.occupancies.includes(option.value)}
                onChange={() => toggleOccupancy(option.value)}
              />
              {option.label}
            </label>
          ))}
        </div>
      </fieldset>
    </>
  )
}
