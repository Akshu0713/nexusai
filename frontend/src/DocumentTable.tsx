import { useState, type FormEvent } from 'react'
import { api, type Doc, type User } from './api'
import Dialog from './Dialog'

type Props = {
  docs: Doc[]; user: User; busy: boolean; error: string
  run: (action: () => Promise<unknown>) => Promise<void>
}
type Open = { kind: 'share' | 'reindex' | 'delete'; doc: Doc } | null

const ACCESS: Record<Doc['visibility'], string> = { PRIVATE: 'Private', SHARED: 'Shared', ORG: 'Everyone' }
const STATUS: Record<Doc['status'], string> = { PENDING: 'Queued', PROCESSING: 'Indexing', READY: 'Ready', FAILED: 'Failed' }
const CATEGORY: Record<Doc['category'], string> = { GENERAL: 'General', HR: 'HR', IT: 'IT', FINANCE: 'Finance' }

const size = (bytes: number) =>
  bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`
const day = (value: string) =>
  new Date(value).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })

/** Used by the Documents screen and the admin screen. The server checks every action again. */
export default function DocumentTable({ docs, user, busy, error, run }: Props) {
  const [search, setSearch] = useState('')
  const [access, setAccess] = useState<Doc['visibility'] | 'ALL'>('ALL')
  const [open, setOpen] = useState<Open>(null)
  const [visibility, setVisibility] = useState<Doc['visibility']>('PRIVATE')
  const [emails, setEmails] = useState('')
  const [tried, setTried] = useState(false)
  const admin = user.role === 'ADMIN'

  const words = search.trim().toLowerCase()
  const shown = docs.filter((d) =>
    (access === 'ALL' || d.visibility === access) && d.title.toLowerCase().includes(words))

  function show(kind: 'share' | 'reindex' | 'delete', doc: Doc) {
    setOpen({ kind, doc })
    setVisibility(doc.visibility)
    setEmails('')
    setTried(false)
  }

  function share(event: FormEvent) {
    event.preventDefault()
    const userEmails = emails.split(/[\s,;]+/).filter(Boolean)
    const id = open!.doc.id
    setTried(true)
    void run(async () => {
      await api(`/documents/${id}/permissions`, 'PUT', { visibility, userEmails })
      setOpen(null) // stays open on failure, so the emails can be corrected
    })
  }

  function confirmAction(action: () => Promise<unknown>) {
    setOpen(null)
    void run(action)
  }

  return (
    <>
      <div className="filters">
        <input type="search" className="grow" aria-label="Search documents" placeholder="Search by file name"
          value={search} onChange={(e) => setSearch(e.target.value)} />
        <select aria-label="Filter by access" value={access} onChange={(e) => setAccess(e.target.value as typeof access)}>
          <option value="ALL">Any access</option>
          <option value="PRIVATE">Private</option><option value="SHARED">Shared</option><option value="ORG">Everyone</option>
        </select>
      </div>

      {shown.length === 0 ? <p className="hint">No documents match.</p> : (
        <ul className="panel rows">
          {shown.map((d) => (
            <li key={d.id} aria-label={d.title}>
              <span className="filetype" aria-hidden="true">PDF</span>
              <div className="body">
                <h3>{d.title}</h3>
                <div className="meta">
                  <span>{CATEGORY[d.category]}</span>
                  <span>{size(d.sizeBytes)}</span>
                  <span>Added {day(d.createdAt)}</span>
                  {d.ownerId === user.id && <span>Yours</span>}
                </div>
                {d.status === 'FAILED' && <p className="error">Could not be indexed. Check that the PDF has selectable text and Ollama is running, then re-index.</p>}
              </div>
              <div className="side">
                <div className="row">
                  <span className={`status access-${d.visibility.toLowerCase()}`}>{ACCESS[d.visibility]}</span>
                  <span className={`status ${d.status.toLowerCase()}`}>{STATUS[d.status]}</span>
                </div>
                {(admin || d.ownerId === user.id) && (
                  <div className="row">
                    <button className="small" disabled={busy} onClick={() => show('share', d)}>Share</button>
                    <button className="small" disabled={busy} onClick={() => show('reindex', d)}>Re-index</button>
                    <button className="small danger" disabled={busy} onClick={() => show('delete', d)}>Delete</button>
                  </div>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}

      {open?.kind === 'share' && (
        <Dialog title={`Who can read ${open.doc.title}?`} onClose={() => setOpen(null)}>
          <form className="stack" onSubmit={share}>
            <label>Access
              <select value={visibility} onChange={(e) => setVisibility(e.target.value as Doc['visibility'])}>
                <option value="PRIVATE">Only the owner</option>
                <option value="SHARED">These people</option>
                {admin && <option value="ORG">Everyone</option>}
              </select>
            </label>
            {visibility === 'SHARED' && (
              <label>Emails, separated by commas
                <input required value={emails} onChange={(e) => setEmails(e.target.value)} />
                <small>This replaces the current list.</small>
              </label>
            )}
            {tried && error && <p className="error" role="alert">{error}</p>}
            <div className="buttons">
              <button type="button" onClick={() => setOpen(null)}>Cancel</button>
              <button className="primary" disabled={busy}>Save access</button>
            </div>
          </form>
        </Dialog>
      )}

      {open?.kind === 'reindex' && (
        <Dialog title={`Re-index ${open.doc.title}?`} onClose={() => setOpen(null)}>
          <p>It will not be used to answer questions until indexing finishes.</p>
          <div className="buttons">
            <button onClick={() => setOpen(null)}>Cancel</button>
            <button className="primary"
              onClick={() => confirmAction(() => api(`/documents/${open.doc.id}/reindex`, 'POST'))}>
              Re-index document
            </button>
          </div>
        </Dialog>
      )}

      {open?.kind === 'delete' && (
        <Dialog title={`Delete ${open.doc.title}?`} onClose={() => setOpen(null)}>
          <p>The file and its indexed text are removed. This cannot be undone.</p>
          <div className="buttons">
            <button onClick={() => setOpen(null)}>Cancel</button>
            <button className="danger"
              onClick={() => confirmAction(() => api(`/documents/${open.doc.id}`, 'DELETE'))}>
              Delete document
            </button>
          </div>
        </Dialog>
      )}
    </>
  )
}
