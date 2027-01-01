// Shows the latest API error when it came from one of the given callApi targets, so the
// message appears next to the form or list that caused it.
export default function AdminErrorMessage({ errorMessage, errorTarget, targets }) {
  if (!errorMessage || !targets.includes(errorTarget)) {
    return null
  }

  return (
    <div className="admin-v3-error-message admin-v3-inline-message" role="alert">
      {errorMessage}
    </div>
  )
}
