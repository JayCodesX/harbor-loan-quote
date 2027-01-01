import AdminField from '../AdminField'

// When a new version takes effect and what it is called. The Terms and Markup panels
// both use these, so idPrefix keeps their ids apart.
export default function VersionFields({ idPrefix, form, setForm, handleInput }) {
  return (
    <>
      <AdminField id={`${idPrefix}-effective-from`} label="Takes effect" hint="Optional. Leave empty to take effect now. Times are in your local time zone.">
        <input
          id={`${idPrefix}-effective-from`}
          className="admin-v3-input admin-v3-input-compact"
          name="effectiveFrom"
          type="datetime-local"
          value={form.effectiveFrom}
          onChange={handleInput(setForm)}
          aria-describedby={`${idPrefix}-effective-from-hint`}
        />
      </AdminField>
      <AdminField id={`${idPrefix}-release-label`} label="Release label" hint="Optional. A name for this change.">
        <input
          id={`${idPrefix}-release-label`}
          className="admin-v3-input admin-v3-input-compact"
          name="releaseLabel"
          value={form.releaseLabel}
          onChange={handleInput(setForm)}
          aria-describedby={`${idPrefix}-release-label-hint`}
        />
      </AdminField>
    </>
  )
}
