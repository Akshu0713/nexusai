import { useState, type FormEvent } from 'react'
import { api, message, type Priority, type Ticket, type TicketDraft } from './api'

/** The model only suggested this. Nothing is created until the user presses Confirm. */
export default function DraftCard({ draft }: { draft: TicketDraft }) {
  const [title, setTitle] = useState(draft.title)
  const [description, setDescription] = useState(draft.description)
  const [priority, setPriority] = useState<Priority>(draft.priority)
  const [result, setResult] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function run(action: () => Promise<string>) {
    setBusy(true)
    setError('')
    try {
      setResult(await action())
    } catch (e) {
      setError(message(e))
    }
    setBusy(false)
  }

  function confirmDraft(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      const ticket = await api<Ticket>(`/actions/${draft.actionId}/confirm`, 'POST', { title, description, priority })
      return `Ticket #${ticket.id} created.`
    })
  }

  function cancel() {
    void run(async () => {
      await api(`/actions/${draft.actionId}/cancel`, 'POST')
      return 'Draft cancelled. No ticket was created.'
    })
  }

  if (result) return <p className="draft">{result}</p>

  return (
    <form className="draft" onSubmit={confirmDraft}>
      <strong>Ticket draft: check it before confirming</strong>
      <label>Title<input required maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} /></label>
      <label>Description
        <textarea required maxLength={4000} rows={3} value={description} onChange={(e) => setDescription(e.target.value)} />
      </label>
      <label>Priority
        <select value={priority} onChange={(e) => setPriority(e.target.value as Priority)}>
          <option>LOW</option><option>MEDIUM</option><option>HIGH</option>
        </select>
      </label>
      {error && <p className="error">{error}</p>}
      <div className="row">
        <button disabled={busy}>Confirm</button>
        <button type="button" disabled={busy} onClick={cancel}>Cancel</button>
      </div>
    </form>
  )
}
