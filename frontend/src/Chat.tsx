import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, message, type Answer, type ChatSession, type Message } from './api'
import DraftCard from './DraftCard'

export default function Chat() {
  const [sessions, setSessions] = useState<ChatSession[]>([])
  const [current, setCurrent] = useState<string | null>(null)
  const [messages, setMessages] = useState<Message[]>([])
  const [question, setQuestion] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const end = useRef<HTMLDivElement>(null)

  const loadSessions = () => api<ChatSession[]>('/chat/sessions').then(setSessions)

  useEffect(() => { loadSessions().catch((e) => setError(message(e))) }, [])
  useEffect(() => { end.current?.scrollIntoView() }, [messages, busy])

  // Session buttons are disabled while busy, so a late answer cannot land in another chat.
  async function open(id: string) {
    setBusy(true)
    setError('')
    try {
      setMessages(await api<Message[]>(`/chat/sessions/${id}/messages`))
      setCurrent(id)
    } catch (e) {
      setError(message(e))
    }
    setBusy(false)
  }

  function startNew() {
    setCurrent(null)
    setMessages([])
    setError('')
  }

  async function remove() {
    if (!current || !confirm('Delete this chat?')) return
    setBusy(true)
    try {
      await api(`/chat/sessions/${current}`, 'DELETE')
      startNew()
      await loadSessions()
    } catch (e) {
      setError(message(e))
    }
    setBusy(false)
  }

  async function ask(event: FormEvent) {
    event.preventDefault()
    const text = question.trim()
    if (!text || busy) return
    setBusy(true)
    setError('')
    setQuestion('')
    setMessages((all) => [...all, { role: 'USER', content: text, citations: [] }])
    try {
      // A chat is created with its first question, so no empty chats pile up.
      const id = current ?? (await api<ChatSession>('/chat/sessions', 'POST')).id
      setCurrent(id)
      const answer = await api<Answer>(`/chat/sessions/${id}/messages`, 'POST', { question: text })
      setMessages((all) => [...all, {
        role: 'ASSISTANT', content: answer.answer, citations: answer.citations,
        draft: answer.ticketDraft ?? undefined, searchedFor: answer.searchedFor ?? undefined,
      }])
      await loadSessions()
    } catch (e) {
      setError(message(e))
      setMessages((all) => all.slice(0, -1))
      setQuestion(text)
    }
    setBusy(false)
  }

  return (
    <div className="chat">
      <aside>
        <button disabled={busy} onClick={startNew}>+ New chat</button>
        {current && <button disabled={busy} onClick={() => void remove()}>Delete this chat</button>}
        {sessions.map((s) => (
          <button key={s.id} disabled={busy} className={s.id === current ? 'active' : ''} onClick={() => void open(s.id)}>
            {s.title}
          </button>
        ))}
      </aside>
      <main>
        <div className="messages">
          {messages.length === 0 && (
            <p>Ask a question about your documents, say “raise a ticket” and describe an IT problem, or ask for the status of ticket #1.</p>
          )}
          {messages.map((m, i) => (
            <div key={`${current}-${i}`} className={`message ${m.role.toLowerCase()}`}>
              <p>{m.content}</p>
              {m.searchedFor && <p><small>Searched for: {m.searchedFor}</small></p>}
              {m.citations.length > 0 && (
                <div className="sources">
                  Sources to check:
                  {m.citations.map((c) => (
                    <details key={c.number}>
                      <summary>[{c.number}] {c.title}, page {c.pageNumber}</summary>
                      <p>{c.snippet}</p>
                    </details>
                  ))}
                </div>
              )}
              {m.draft && <DraftCard draft={m.draft} />}
            </div>
          ))}
          {busy && <p>Thinking… the first answer can be slow while the model loads.</p>}
          <div ref={end} />
        </div>
        {error && <p className="error">{error}</p>}
        <form className="row" onSubmit={ask}>
          <input className="grow" maxLength={1000} placeholder="Ask a question"
            value={question} onChange={(e) => setQuestion(e.target.value)} />
          <button disabled={busy || !question.trim()}>Send</button>
        </form>
      </main>
    </div>
  )
}
