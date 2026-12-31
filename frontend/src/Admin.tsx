import { useCallback, useState } from 'react'
import { api, type Doc, type Page, type Stats, type User } from './api'
import DocumentTable from './DocumentTable'
import { useAction } from './useAction'

const list = (counts: Record<string, number>) =>
  Object.entries(counts).map(([k, v]) => `${k}: ${v}`).join(', ') || 'none'
const millis = (value: number | null) => (value === null ? 'no data' : `${value} ms`)

export default function Admin({ user }: { user: User }) {
  const [stats, setStats] = useState<Stats | null>(null)
  const [users, setUsers] = useState<User[]>([])
  const [docs, setDocs] = useState<Doc[]>([])

  const load = useCallback(async () => {
    const [s, u, d] = await Promise.all([
      api<Stats>('/admin/stats'),
      api<Page<User>>('/admin/users?size=100'),
      api<Page<Doc>>('/admin/documents?size=100'),
    ])
    setStats(s)
    setUsers(u.items)
    setDocs(d.items)
  }, [])
  const { run, busy, error, refreshData } = useAction(load)

  const cards: [string, string | number][] = stats ? [
    ['Users', stats.users],
    ['Documents', list(stats.documents)],
    ['Tickets', list(stats.tickets)],
    ['Ticket drafts', list(stats.ticketDrafts)],
    ['Questions in saved chats', stats.questions],
    ['Answers logged', `${stats.answers} (${stats.answeredWithoutModel} without the model)`],
    ['Average search time', millis(stats.averageRetrievalMs)],
    ['Average model time', millis(stats.averageModelMs)],
  ] : []

  return (
    <main className="page">
      <div className="row"><h2 className="grow">Overview</h2><button onClick={() => void refreshData()}>Refresh</button></div>
      {error && <p className="error">{error}</p>}
      <div className="cards">
        {cards.map(([name, value]) => <div key={name}><small>{name}</small><p>{value}</p></div>)}
      </div>

      <h2>Users</h2>
      <table>
        <thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Access</th></tr></thead>
        <tbody>
          {users.map((u) => (
            <tr key={u.id}>
              <td>{u.fullName}</td><td>{u.email}</td><td>{u.role}</td>
              <td>
                {u.id === user.id ? 'You' : (
                  <button disabled={busy}
                    onClick={() => void run(() => api(`/admin/users/${u.id}`, 'PATCH', { enabled: !u.enabled }))}>
                    {u.enabled ? 'Disable' : 'Enable'}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>

      <h2>All documents</h2>
      <DocumentTable docs={docs} user={user} busy={busy} error={error} run={run} />
    </main>
  )
}
