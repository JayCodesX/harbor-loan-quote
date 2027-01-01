import { useEffect, useRef, useState } from 'react'
import BorrowerShell from './BorrowerShell'
import './BorrowerStyles.css'
import {
  API_KEY_EXPIRY_OPTIONS,
  API_KEY_NAME_MAX_LENGTH,
  apiKeyStatusLabel,
  formatApiDate,
  formatApiDateTime,
  maskedApiKey,
  withoutSecret,
} from '../lib/apiKeys'

const statusClass = (status) => {
  const s = String(status || '').toUpperCase()
  if (s === 'ACTIVE') return 'ak-status ak-status-active'
  return 'ak-status ak-status-muted'
}

export default function ApiKeys({
  onLoadKeys,
  onCreateKey,
  onRevokeKey,
  errorMessage,
  ...shellProps
}) {
  // The list never holds a secret. Each item is stored with its key removed.
  const [keys, setKeys] = useState(null)
  const [loadState, setLoadState] = useState('loading')
  const [reloadCount, setReloadCount] = useState(0)
  const [name, setName] = useState('')
  const [expires, setExpires] = useState('')
  const [creating, setCreating] = useState(false)
  const [revokingId, setRevokingId] = useState(null)
  // The full key from a create. It lives only here, and only until the user picks Done.
  const [newKey, setNewKey] = useState(null)
  const [copied, setCopied] = useState(false)
  const keyFieldRef = useRef(null)
  const nameInputRef = useRef(null)

  // The load handler is a new function on every parent render, so keep the latest one in
  // a ref. The load effect then runs once per view open or retry, not once per render.
  const loadKeysRef = useRef(onLoadKeys)
  useEffect(() => {
    loadKeysRef.current = onLoadKeys
  })

  useEffect(() => {
    let ignore = false
    const load = async () => {
      const result = await loadKeysRef.current?.()
      if (ignore) {
        return
      }
      if (Array.isArray(result)) {
        setKeys(result.map(withoutSecret))
        setLoadState('ready')
      } else {
        setLoadState('failed')
      }
    }
    load()
    return () => {
      ignore = true
    }
  }, [reloadCount])

  // Put the new key under the cursor so it can be copied straight away.
  const newKeyId = newKey?.id ?? null
  useEffect(() => {
    if (newKeyId !== null) {
      keyFieldRef.current?.focus()
    }
  }, [newKeyId])

  const trimmedName = name.trim()

  const handleRetry = () => {
    setLoadState('loading')
    setReloadCount((count) => count + 1)
  }

  const handleCreate = async (event) => {
    event.preventDefault()
    if (!trimmedName || creating) {
      return
    }
    setCreating(true)
    try {
      const created = await onCreateKey?.({
        name: trimmedName,
        expiresInDays: expires ? Number(expires) : undefined,
      })
      if (!created) {
        return
      }
      if (created.key) {
        setCopied(false)
        setNewKey({ id: created.id, name: created.name, key: created.key })
      }
      if (loadState === 'ready') {
        setKeys((current) => [
          withoutSecret(created),
          ...(current || []).filter((item) => item.id !== created.id),
        ])
      } else {
        // The list never loaded, so fetch it now instead of showing one key on its own.
        handleRetry()
      }
      setName('')
      setExpires('')
    } finally {
      setCreating(false)
    }
  }

  const handleCopy = async () => {
    if (!newKey) {
      return
    }
    try {
      await navigator.clipboard.writeText(newKey.key)
      setCopied(true)
    } catch {
      // No clipboard access. Select the key so it can be copied by hand.
      setCopied(false)
      keyFieldRef.current?.select()
    }
  }

  const handleDone = () => {
    setNewKey(null)
    setCopied(false)
    nameInputRef.current?.focus()
  }

  const handleRevoke = async (apiKey) => {
    if (revokingId !== null) {
      return
    }
    setRevokingId(apiKey.id)
    try {
      const revoked = await onRevokeKey?.(apiKey.id)
      if (revoked) {
        setKeys((current) => (current || []).map((item) => (
          item.id === apiKey.id ? withoutSecret({ ...item, ...revoked }) : item
        )))
      }
    } finally {
      setRevokingId(null)
    }
  }

  const hasKeys = Array.isArray(keys) && keys.length > 0

  return (
    <BorrowerShell {...shellProps} activeView="api-keys">
      <div className="borrower-v3-layout">

        <section className="borrower-v3-card ak-hero">
          <h1 className="borrower-v3-hero-title">API keys</h1>
          <p className="borrower-v3-hero-copy ak-intro">
            An API key lets an AI agent, such as Claude, use Harbor's pricing tools as you. Create one key per agent so you can revoke them separately.
          </p>
        </section>

        {errorMessage ? (
          <div className="borrower-v3-auth-error" role="alert">{errorMessage}</div>
        ) : null}

        {newKey ? (
          <div className="borrower-v3-card ak-new-key" role="status" data-testid="new-api-key">
            <h2 className="borrower-v3-panel-title">New key: {newKey.name}</h2>
            <p className="ak-new-key-warning">Copy this key now. It is shown only once and cannot be recovered.</p>
            <textarea
              ref={keyFieldRef}
              className="ak-new-key-value"
              aria-label="Your new API key"
              data-testid="new-api-key-value"
              value={newKey.key}
              readOnly
              rows={2}
              spellCheck={false}
              autoComplete="off"
              onFocus={(event) => event.target.select()}
            />
            <div className="ak-new-key-actions">
              <button type="button" className="borrower-v3-btn borrower-v3-btn-primary ak-btn" onClick={handleCopy}>
                Copy key
              </button>
              <button type="button" className="borrower-v3-btn borrower-v3-btn-secondary ak-btn" onClick={handleDone}>
                Done
              </button>
              {copied ? <span className="ak-copied">Copied</span> : null}
            </div>
          </div>
        ) : null}

        <section className="borrower-v3-card ak-panel" aria-labelledby="api-key-create-title">
          <h2 id="api-key-create-title" className="borrower-v3-panel-title">Create an API key</h2>
          <form className="ak-form" onSubmit={handleCreate}>
            <div className="ak-field ak-field-name">
              <label htmlFor="api-key-name">Key name</label>
              <input
                ref={nameInputRef}
                id="api-key-name"
                type="text"
                name="name"
                className="borrower-v3-input ak-input"
                value={name}
                onChange={(event) => setName(event.target.value)}
                maxLength={API_KEY_NAME_MAX_LENGTH}
                autoComplete="off"
                required
              />
            </div>
            <div className="ak-field">
              <label htmlFor="api-key-expires">Expires</label>
              <select
                id="api-key-expires"
                name="expiresInDays"
                className="borrower-v3-input ak-input"
                value={expires}
                onChange={(event) => setExpires(event.target.value)}
              >
                {API_KEY_EXPIRY_OPTIONS.map((option) => (
                  <option key={option.label} value={option.value}>{option.label}</option>
                ))}
              </select>
            </div>
            <button
              type="submit"
              className="borrower-v3-btn borrower-v3-btn-primary ak-btn"
              disabled={creating || !trimmedName}
            >
              Create API key
            </button>
          </form>
        </section>

        <section className="borrower-v3-card ak-panel">
          <h2 className="borrower-v3-panel-title">Your keys</h2>

          {loadState === 'loading' ? (
            <p className="ak-list-note">Loading your keys.</p>
          ) : loadState === 'failed' ? (
            <div className="ak-list-note">
              <p>Your keys could not be loaded.</p>
              <button type="button" className="borrower-v3-btn borrower-v3-btn-secondary ak-btn" onClick={handleRetry}>
                Try again
              </button>
            </div>
          ) : !hasKeys ? (
            <p className="ak-list-note">You have no API keys yet.</p>
          ) : (
            <div className="ak-table-wrap">
              <table className="ak-table" aria-label="Your API keys">
                <thead>
                  <tr>
                    <th scope="col">Name</th>
                    <th scope="col">Key</th>
                    <th scope="col">Status</th>
                    <th scope="col">Created</th>
                    <th scope="col">Expires</th>
                    <th scope="col">Last used</th>
                    <th scope="col"><span className="visually-hidden">Actions</span></th>
                  </tr>
                </thead>
                <tbody>
                  {keys.map((apiKey) => {
                    const active = String(apiKey.status || '').toUpperCase() === 'ACTIVE'
                    return (
                      <tr
                        key={apiKey.id}
                        data-testid={`api-key-row-${apiKey.id}`}
                        className={active ? undefined : 'ak-row-muted'}
                      >
                        <th scope="row" className="ak-cell-name">{apiKey.name}</th>
                        <td><code className="ak-key">{maskedApiKey(apiKey.keyPrefix)}</code></td>
                        <td><span className={statusClass(apiKey.status)}>{apiKeyStatusLabel(apiKey.status)}</span></td>
                        <td>{formatApiDate(apiKey.createdAt, 'Unknown')}</td>
                        <td>{formatApiDate(apiKey.expiresAt, 'Never')}</td>
                        <td>{formatApiDateTime(apiKey.lastUsedAt, 'Never used')}</td>
                        <td className="ak-cell-action">
                          {active ? (
                            <button
                              type="button"
                              className="ak-btn-revoke"
                              aria-label={`Revoke ${apiKey.name}`}
                              disabled={revokingId !== null}
                              onClick={() => handleRevoke(apiKey)}
                            >
                              Revoke
                            </button>
                          ) : null}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}

          <p className="borrower-v3-example-note">Example data. Rates and eligibility rules in this demo are invented.</p>
        </section>
      </div>
    </BorrowerShell>
  )
}
