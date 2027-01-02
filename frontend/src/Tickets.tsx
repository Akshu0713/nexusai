import { useCallback, useRef, useState, type FormEvent } from 'react'
import { api, type Page, type Priority, type Ticket, type TicketStatus, type User } from './api'
import { useAction } from './useAction'

const LABEL: Record<TicketStatus, string> = {
  OPEN: 'Open', IN_PROGRESS: 'In progress', RESOLVED: 'Resolved', CLOSED: 'Closed',
}
const PRIORITY: Record<Priority, string> = { HIGH: 'High', MEDIUM: 'Medium', LOW: 'Low' }
const STATUSES = Object.keys(LABEL) as TicketStatus[]
const PAGE_SIZE = 50

// Mirrors the server's rule, only to choose which buttons to show.
const NEXT: Record<TicketStatus, [TicketStatus, string][]> = {
  OPEN: [['IN_PROGRESS', 'Start'], ['RESOLVED', 'Resolve'], ['CLOSED', 'Close']],
  IN_PROGRESS: [['RESOLVED', 'Resolve'], ['OPEN', 'Move to open']],
  RESOLVED: [['IN_PROGRESS', 'Reopen'], ['CLOSED', 'Close']],
  CLOSED: [],
}

const day = (value: string) =>
  new Date(value).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })

export default function Tickets({ user }: { user: User }) {
  const admin = user.role === 'ADMIN'
  const [tickets, setTickets] = useState<Ticket[]>([])
  const [loaded, setLoaded] = useState(false)
  const [page, setPage] = useState(0)
  const [pages, setPages] = useState(1)
  const wanted = useRef(0)
  const [status, setStatus] = useState<TicketStatus | 'ALL'>('ALL')
  const [urgency, setUrgency] = useState<Priority | 'ALL'>('ALL')
  const [search, setSearch] = useState('')
  const [creating, setCreating] = useState(false)
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [priority, setPriority] = useState<Priority>('MEDIUM')

  const load = useCallback(async () => {
    wanted.current = page
    const result = await api<Page<Ticket>>(
      `${admin ? '/admin' : ''}/tickets?size=${PAGE_SIZE}${page ? `&page=${page}` : ''}`)
    if (wanted.current !== page) return // the reader has moved to another page since
    setTickets(result.items)
    setPages(result.totalPages ?? 1)
    setLoaded(true)
  }, [admin, page])
  const { run, busy, error } = useAction(load)

  function create(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      await api('/tickets', 'POST', { title, description, priority })
      setTitle('')
      setDescription('')
      setCreating(false)
    })
  }

  function move(ticket: Ticket, next: TicketStatus) {
    // A closed ticket cannot be reopened, so ask first.
    if (next === 'CLOSED' && !confirm(`Close ticket #${ticket.id}? A closed ticket cannot be reopened.`)) return
    void run(() => api(`/admin/tickets/${ticket.id}`, 'PATCH', { status: next, version: ticket.version }))
  }

  // Search and filters work on the tickets already loaded; the server has no search.
  const words = search.trim().toLowerCase()
  const matching = tickets.filter((t) =>
    (urgency === 'ALL' || t.priority === urgency)
    && (!words || `#${t.id} ${t.title} ${t.description}`.toLowerCase().includes(words)))
  const shown = matching.filter((t) => status === 'ALL' || t.status === status)

  return (
    <main className="page">
      <div className="page-head">
        <h1>{admin ? 'All tickets' : 'My tickets'}</h1>
        <button className={creating ? '' : 'primary'} aria-expanded={creating} onClick={() => setCreating(!creating)}>
          {creating ? 'Discard' : 'New ticket'}
        </button>
      </div>

      {creating && (
        <form className="panel new-ticket" onSubmit={create}>
          <label>Title<input autoFocus required maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} /></label>
          <label>What is wrong?
            <textarea required rows={3} maxLength={4000} value={description} onChange={(e) => setDescription(e.target.value)} />
          </label>
          <div className="row">
            <label className="check">Priority
              <select value={priority} onChange={(e) => setPriority(e.target.value as Priority)}>
                <option value="LOW">Low</option><option value="MEDIUM">Medium</option><option value="HIGH">High</option>
              </select>
            </label>
            <span className="grow" />
            <button className="primary" disabled={busy}>Create ticket</button>
          </div>
        </form>
      )}

      {error && <p className="error" role="alert">{error}</p>}

      <div className="filters">
        <div className="tabs" role="group" aria-label="Filter by status">
          {(['ALL', ...STATUSES] as const).map((s) => (
            <button key={s} className={status === s ? 'active' : 'quiet'} aria-pressed={status === s}
              onClick={() => setStatus(s)}>
              {s === 'ALL' ? 'All' : LABEL[s]}
              <span className="count">{s === 'ALL' ? matching.length : matching.filter((t) => t.status === s).length}</span>
            </button>
          ))}
        </div>
        <input type="search" aria-label="Search tickets" placeholder="Search by number or words"
          value={search} onChange={(e) => setSearch(e.target.value)} />
        <select aria-label="Filter by priority" value={urgency} onChange={(e) => setUrgency(e.target.value as Priority | 'ALL')}>
          <option value="ALL">Any priority</option>
          <option value="HIGH">High</option><option value="MEDIUM">Medium</option><option value="LOW">Low</option>
        </select>
      </div>

      {!loaded ? (!error && <p className="hint">Loading tickets…</p>)
        : tickets.length === 0 ? <p className="hint">No tickets yet. Use “New ticket” or ask in Chat to raise one.</p>
        : shown.length === 0 ? <p className="hint">No tickets match these filters.</p>
        : (
          <ul className="panel tickets">
            {shown.map((t) => (
              <li key={t.id} aria-label={`Ticket ${t.id}`}>
                <span className="number">#{t.id}</span>
                <div className="body">
                  <h2>{t.title}</h2>
                  <p>{t.description}</p>
                  <div className="meta">
                    <span className={`priority ${t.priority.toLowerCase()}`}>{PRIORITY[t.priority]} priority</span>
                    <span>Raised {day(t.createdAt)}</span>
                    {t.requesterEmail && <span>By {t.requesterName} ({t.requesterEmail})</span>}
                  </div>
                </div>
                <div className="side">
                  <span className={`status ${t.status.toLowerCase()}`}>{LABEL[t.status]}</span>
                  {admin && (
                    <div className="row">
                      {NEXT[t.status].map(([next, verb]) => (
                        <button key={next} className="small" disabled={busy} onClick={() => move(t, next)}>{verb}</button>
                      ))}
                    </div>
                  )}
                </div>
              </li>
            ))}
          </ul>
        )}
      {pages > 1 && (
        <nav className="row" aria-label="Ticket pages">
          <button className="small" disabled={page === 0} onClick={() => setPage(page - 1)}>Newer</button>
          <span className="hint">Page {page + 1} of {pages}. Search and counts cover this page only.</span>
          <button className="small" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Older</button>
        </nav>
      )}
    </main>
  )
}
