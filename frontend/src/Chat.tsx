import { useEffect, useLayoutEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { api, message, type Answer, type ChatSession, type Message } from './api'
import CopyButton from './CopyButton'
import DraftCard from './DraftCard'
import Icon from './Icon'
import Markdown from './Markdown'

const SUGGESTIONS = [
  'How many days of annual leave do I get?',
  'Raise a ticket: my VPN keeps disconnecting',
  'What is the status of ticket #1?',
]
const LIMIT = 1000

export default function Chat() {
  const [sessions, setSessions] = useState<ChatSession[]>([])
  const [current, setCurrent] = useState<string | null>(null)
  const [messages, setMessages] = useState<Message[]>([])
  const [question, setQuestion] = useState('')
  const [error, setError] = useState('')
  const [failedToSend, setFailedToSend] = useState(false)
  const [busy, setBusy] = useState(false)
  const [historyOpen, setHistoryOpen] = useState(false)
  const end = useRef<HTMLDivElement>(null)
  const input = useRef<HTMLTextAreaElement>(null)

  const loadSessions = () => api<ChatSession[]>('/chat/sessions').then(setSessions)

  useEffect(() => { loadSessions().catch((e) => setError(message(e))) }, [])
  useEffect(() => { end.current?.scrollIntoView({ block: 'end' }) }, [messages, busy])
  // The box grows with the text, up to the height set in the stylesheet.
  useLayoutEffect(() => {
    const box = input.current
    if (!box) return
    box.style.height = 'auto'
    box.style.height = `${box.scrollHeight + 2}px`
  }, [question])

  function clearError() {
    setError('')
    setFailedToSend(false)
  }

  // Session buttons are disabled while busy, so a late answer cannot land in another chat.
  async function open(id: string) {
    setBusy(true)
    clearError()
    try {
      setMessages(await api<Message[]>(`/chat/sessions/${id}/messages`))
      setCurrent(id)
      setHistoryOpen(false)
    } catch (e) {
      setError(message(e))
    }
    setBusy(false)
  }

  function startNew() {
    setCurrent(null)
    setMessages([])
    setHistoryOpen(false)
    clearError()
    input.current?.focus()
  }

  async function remove(session: ChatSession) {
    if (!confirm(`Delete the chat "${session.title}"?`)) return
    setBusy(true)
    clearError()
    try {
      await api(`/chat/sessions/${session.id}`, 'DELETE')
      if (session.id === current) startNew()
      await loadSessions()
    } catch (e) {
      setError(message(e))
    }
    setBusy(false)
  }

  async function ask(event?: FormEvent) {
    event?.preventDefault()
    const text = question.trim()
    if (!text || busy) return
    setBusy(true)
    clearError()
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
      setFailedToSend(true)
      setMessages((all) => all.slice(0, -1))
      setQuestion(text)
    }
    setBusy(false)
  }

  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    // isComposing: Enter that only finishes typing a character (Hindi, Japanese...) must not send.
    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
      event.preventDefault()
      void ask()
    }
  }

  return (
    <div className="chat">
      <aside className={historyOpen ? 'history open' : 'history'} aria-label="Conversations">
        <button disabled={busy} onClick={startNew}>+ New chat</button>
        <button className="quiet history-toggle" aria-expanded={historyOpen} onClick={() => setHistoryOpen(!historyOpen)}>
          {historyOpen ? 'Hide chats' : 'Show chats'}
        </button>
        <ul>
          {sessions.map((s) => (
            <li key={s.id} className={s.id === current ? 'active' : ''}>
              <button disabled={busy} className="quiet title" title={s.title} onClick={() => void open(s.id)}>
                {s.title}
              </button>
              <button disabled={busy} className="quiet remove" aria-label={`Delete chat ${s.title}`}
                title="Delete chat" onClick={() => void remove(s)}>
                <Icon name="trash" />
              </button>
            </li>
          ))}
        </ul>
      </aside>
      <main>
        <div className="messages" aria-live="polite">
          <div className="column">
            {messages.length === 0 && !busy && (
              <div className="empty">
                <h1>Ask your company documents</h1>
                <p>Answers name the file and page, so you can check them. You can also report an IT problem.</p>
                <div className="suggestions">
                  {SUGGESTIONS.map((s) => (
                    <button key={s} onClick={() => { setQuestion(s); input.current?.focus() }}>{s}</button>
                  ))}
                </div>
              </div>
            )}
            {messages.map((m, i) => (
              <article key={`${current}-${i}`} className={`message ${m.role.toLowerCase()}`}
                aria-label={m.role === 'USER' ? 'You' : 'NexusAI'}>
                {m.role === 'USER' ? <p>{m.content}</p> : <Markdown text={m.content} />}
                {m.searchedFor && <p className="searched">Searched for: {m.searchedFor}</p>}
                {m.citations.length > 0 && (
                  <div className="sources">
                    Sources to check
                    {m.citations.map((c) => (
                      <details key={c.number}>
                        <summary>[{c.number}] {c.title}, page {c.pageNumber}</summary>
                        <blockquote>{c.snippet}</blockquote>
                      </details>
                    ))}
                  </div>
                )}
                {m.draft && <DraftCard draft={m.draft} />}
                {m.role === 'ASSISTANT' && !m.hidden && <div className="actions"><CopyButton label="Copy answer" text={m.content} /></div>}
              </article>
            ))}
            {busy && <p className="thinking" role="status">Thinking… the first answer can be slow while the model loads.</p>}
            <div ref={end} />
          </div>
        </div>
        <div className="column composer">
          {error && (
            <div className="error row" role="alert">
              <span className="grow">{error}</span>
              {failedToSend && <button onClick={() => void ask()} disabled={busy}>Try again</button>}
            </div>
          )}
          <form onSubmit={(e) => void ask(e)}>
            <textarea ref={input} rows={1} maxLength={LIMIT} placeholder="Ask a question" aria-label="Your question"
              value={question} onChange={(e) => setQuestion(e.target.value)} onKeyDown={onKeyDown} />
            <button className="primary" aria-label="Send" disabled={busy || !question.trim()}><Icon name="send" /></button>
          </form>
          <small>
            Enter sends, Shift + Enter adds a line. Answers can be wrong, so check the source.
            {question.length > LIMIT - 200 && ` ${question.length}/${LIMIT}`}
          </small>
        </div>
      </main>
    </div>
  )
}
