import { useCallback, useState, type FormEvent } from 'react'
import { api, type Page, type Priority, type Ticket, type TicketStatus, type User } from './api'
import { useAction } from './useAction'

// Mirrors the server's rule, only to choose which buttons to show.
const NEXT: Record<TicketStatus, TicketStatus[]> = {
  OPEN: ['IN_PROGRESS', 'RESOLVED', 'CLOSED'],
  IN_PROGRESS: ['OPEN', 'RESOLVED'],
  RESOLVED: ['IN_PROGRESS', 'CLOSED'],
  CLOSED: [],
}

export default function Tickets({ user }: { user: User }) {
  const admin = user.role === 'ADMIN'
  const [tickets, setTickets] = useState<Ticket[]>([])
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [priority, setPriority] = useState<Priority>('MEDIUM')

  const load = useCallback(
    () => api<Page<Ticket>>(`${admin ? '/admin' : ''}/tickets?size=50`).then((page) => setTickets(page.items)),
    [admin],
  )
  const { run, busy, error } = useAction(load)

  function create(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      await api('/tickets', 'POST', { title, description, priority })
      setTitle('')
      setDescription('')
    })
  }

  return (
    <main className="page">
      <h2>{admin ? 'All tickets' : 'My tickets'}</h2>
      <form className="row" onSubmit={create}>
        <input required maxLength={200} placeholder="Title" value={title} onChange={(e) => setTitle(e.target.value)} />
        <input className="grow" required maxLength={4000} placeholder="Describe the problem"
          value={description} onChange={(e) => setDescription(e.target.value)} />
        <select value={priority} onChange={(e) => setPriority(e.target.value as Priority)}>
          <option>LOW</option><option>MEDIUM</option><option>HIGH</option>
        </select>
        <button disabled={busy}>New ticket</button>
      </form>
      {error && <p className="error">{error}</p>}
      {tickets.length === 0 ? <p>No tickets yet.</p> : (
        <table>
          <thead><tr><th>#</th><th>Problem</th><th>Priority</th><th>Status</th>{admin && <th>Move to</th>}</tr></thead>
          <tbody>
            {tickets.map((t) => (
              <tr key={t.id}>
                <td>{t.id}</td>
                <td><strong>{t.title}</strong><br />{t.description}</td>
                <td>{t.priority}</td>
                <td>{t.status}</td>
                {admin && (
                  <td>
                    <div className="row">
                      {NEXT[t.status].map((status) => (
                        <button key={status} disabled={busy}
                          onClick={() => void run(() => api(`/admin/tickets/${t.id}`, 'PATCH', { status, version: t.version }))}>
                          {status}
                        </button>
                      ))}
                    </div>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </main>
  )
}
