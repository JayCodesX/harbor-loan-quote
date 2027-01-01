// A labelled form field. The control passed as children must carry the same id so the
// label names it. Give the control aria-describedby={`${id}-hint`} when there is a hint.
// A wide field takes two columns of the field grid.
export default function AdminField({ id, label, hint, wide = false, children }) {
  return (
    <div className={`admin-v3-field ${wide ? 'admin-v3-field-span' : ''}`}>
      <label htmlFor={id}>{label}</label>
      {children}
      {hint ? <p className="admin-v3-field-hint" id={`${id}-hint`}>{hint}</p> : null}
    </div>
  )
}
