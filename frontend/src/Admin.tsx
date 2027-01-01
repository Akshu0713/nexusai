import { useCallback, useState } from 'react'
import { api, type AccessChange, type Doc, type Page, type Stats, type User } from './api'
import Dialog from './Dialog'
import DocumentTable from './DocumentTable'
import { useAction } from './useAction'

const millis = (value: number | null) => (value === null ? 'no data' : `${value} ms`)
const words = (key: string) => key.charAt(0) + key.slice(1).toLowerCase().replaceAll('_', ' ')

/** Totals by state. Each bar is that state's share of the total; there is no history behind these numbers. */
function Breakdown({ title, counts }: { title: string; counts: Record<string, number> }) {
  const entries = Object.entries(counts)
  const total = entries.reduce((sum, [, n]) => sum + n, 0)
  return (
    <section className="panel stat" aria-label={title}>
      <h2>{title}</h2>
      <p className="figure">{total}</p>
      {entries.length === 0 ? <p className="hint">None yet.</p> : (
        <ul>
          {entries.map(([key, n]) => (
            <li key={key}>
              <span>{words(key)}</span><span className="value">{n}</span>
              <span className="bar" aria-hidden="true"><span style={{ width: `${(n / total) * 100}%` }} /></span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export default function Admin({ user }: { user: User }) {
  const [stats, setStats] = useState<Stats | null>(null)
  const [users, setUsers] = useState<User[]>([])
  const [docs, setDocs] = useState<Doc[]>([])
  const [changes, setChanges] = useState<AccessChange[]>([])
  const [disabling, setDisabling] = useState<User | null>(null)

  const load = useCallback(async () => {
    const [s, u, d, c] = await Promise.all([
      api<Stats>('/admin/stats'),
      api<Page<User>>('/admin/users?size=100'),
      api<Page<Doc>>('/admin/documents?size=100'),
      api<AccessChange[]>('/admin/access-changes'),
    ])
    setChanges(c)
    setStats(s)
    setUsers(u.items)
    setDocs(d.items)
  }, [])
  const { run, busy, error, refreshData } = useAction(load)

  const setEnabled = (target: User, enabled: boolean) =>
    void run(() => api(`/admin/users/${target.id}`, 'PATCH', { enabled }))

  return (
    <main className="page">
      <div className="page-head">
        <h1>Overview</h1>
        <button onClick={() => void refreshData()}>Refresh</button>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {!stats && !error && <p className="hint">Loading…</p>}

      {stats && (
        <>
          <div className="stats">
            <Breakdown title="Documents" counts={stats.documents} />
            <Breakdown title="Tickets" counts={stats.tickets} />
            <Breakdown title="Ticket drafts" counts={stats.ticketDrafts} />
          </div>
          <section className="panel stat" aria-label="Answering">
            <h2>Answering</h2>
            <dl>
              <div><dt>Questions in saved chats</dt><dd>{stats.questions}</dd></div>
              <div><dt>Answers logged</dt><dd>{stats.answers} ({stats.answeredWithoutModel} without the model)</dd></div>
              <div><dt>Average search time</dt><dd>{millis(stats.averageRetrievalMs)}</dd></div>
              <div><dt>Average model time</dt><dd>{millis(stats.averageModelMs)}</dd></div>
            </dl>
          </section>
        </>
      )}

      <h2 className="section">Users <span className="count">{stats?.users}</span></h2>
      {stats && stats.users > users.length && users.length > 0 && (
        <p className="hint">Showing the first {users.length} users.</p>
      )}
      <ul className="panel rows">
        {users.map((u) => (
          <li key={u.id} aria-label={u.fullName}>
            <div className="body">
              <h3>{u.fullName}</h3>
              <div className="meta"><span>{u.email}</span><span>{u.role === 'ADMIN' ? 'Administrator' : 'Employee'}</span></div>
            </div>
            <div className="side">
              <div className="row">
                {!u.enabled && <span className="status failed">Disabled</span>}
                {u.id === user.id ? <span className="hint">You</span> : (
                  <button className="small" disabled={busy}
                    onClick={() => (u.enabled ? setDisabling(u) : setEnabled(u, true))}>
                    {u.enabled ? 'Disable' : 'Enable'}
                  </button>
                )}
              </div>
            </div>
          </li>
        ))}
      </ul>

      <h2 className="section">All documents</h2>
      <DocumentTable docs={docs} user={user} busy={busy} error={error} run={run} />

      <h2 className="section">Sharing changes</h2>
      {changes.length === 0 ? <p className="hint">No changes recorded yet.</p> : (
        <ul className="panel rows" aria-label="Sharing changes">
          {changes.map((c) => (
            <li key={c.id}>
              <div className="body">
                <h3>{c.document}</h3>
                <div className="meta">
                  <span>{c.from ? `${words(c.from)} to ${words(c.to)}` : `Uploaded for everyone`}</span>
                  {c.added.length > 0 && <span>Added {c.added.join(', ')}</span>}
                  {c.removed.length > 0 && <span>Removed {c.removed.join(', ')}</span>}
                  <span>{c.changedBy}</span>
                  <span>{new Date(c.at).toLocaleString()}</span>
                </div>
              </div>
            </li>
          ))}
        </ul>
      )}

      {disabling && (
        <Dialog title={`Disable ${disabling.fullName}?`} onClose={() => setDisabling(null)}>
          <p>They are signed out on their next action and cannot sign in until you enable the account.</p>
          <div className="buttons">
            <button onClick={() => setDisabling(null)}>Cancel</button>
            <button className="danger" onClick={() => { setDisabling(null); setEnabled(disabling, false) }}>
              Disable account
            </button>
          </div>
        </Dialog>
      )}
    </main>
  )
}
