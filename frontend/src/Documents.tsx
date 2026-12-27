import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, message, type Doc, type Page, type User } from './api'

export default function Documents({ user }: { user: User }) {
  const [docs, setDocs] = useState<Doc[]>([])
  const [shareWithAll, setShareWithAll] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const file = useRef<HTMLInputElement>(null)
  const admin = user.role === 'ADMIN'

  const load = useCallback(
    () => api<Page<Doc>>('/documents?size=50').then((page) => setDocs(page.items)).catch((e) => setError(message(e))),
    [],
  )
  useEffect(() => { void load() }, [load])

  // Poll only while something is still being processed.
  const processing = docs.some((d) => d.status === 'PENDING' || d.status === 'PROCESSING')
  useEffect(() => {
    if (!processing) return
    const timer = setInterval(load, 3000)
    return () => clearInterval(timer)
  }, [processing, load])

  async function run(action: () => Promise<unknown>) {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (e) {
      setError(message(e))
    }
    await load()
    setBusy(false)
  }

  function upload(event: FormEvent) {
    event.preventDefault()
    const chosen = file.current?.files?.[0]
    if (!chosen) return
    const form = new FormData()
    form.append('file', chosen)
    form.append('visibility', shareWithAll ? 'ORG' : 'PRIVATE')
    void run(async () => {
      await api('/documents', 'POST', form)
      if (file.current) file.current.value = ''
    })
  }

  return (
    <main className="page">
      <form className="row" onSubmit={upload}>
        <input ref={file} type="file" accept="application/pdf" required />
        {admin && (
          <label className="check">
            <input type="checkbox" checked={shareWithAll} onChange={(e) => setShareWithAll(e.target.checked)} />
            Visible to everyone
          </label>
        )}
        <button disabled={busy}>Upload PDF</button>
      </form>
      {error && <p className="error">{error}</p>}
      {docs.length === 0 ? <p>No documents yet. Upload a PDF to ask questions about it.</p> : (
        <table>
          <thead><tr><th>Title</th><th>Access</th><th>Status</th><th /></tr></thead>
          <tbody>
            {docs.map((d) => (
              <tr key={d.id}>
                <td>{d.title}</td>
                <td>{d.visibility}</td>
                <td>{d.status}</td>
                <td>
                  {(admin || d.ownerId === user.id) && (
                    <button disabled={busy}
                      onClick={() => confirm(`Delete "${d.title}"?`) && void run(() => api(`/documents/${d.id}`, 'DELETE'))}>
                      Delete
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </main>
  )
}
