import { formatApiDateTime, versionStatusLabels } from '../../lib/adminApp'

const statusClasses = {
  SCHEDULED: 'admin-v3-status-scheduled',
  IN_EFFECT: 'admin-v3-status-active',
  CLOSED: 'admin-v3-status-closed',
}

// The first five cells of a version history row. Terms and markup versions share them.
export default function VersionCells({ version }) {
  return (
    <>
      <td>{version.versionNumber}</td>
      <td>
        <span className={`admin-v3-status-badge ${statusClasses[version.status] ?? 'admin-v3-status-closed'}`}>
          {versionStatusLabels[version.status] ?? version.status}
        </span>
      </td>
      <td>{formatApiDateTime(version.effectiveFrom)}</td>
      <td>{version.effectiveTo ? formatApiDateTime(version.effectiveTo) : 'Open'}</td>
      <td>{version.releaseLabel || ''}</td>
    </>
  )
}
