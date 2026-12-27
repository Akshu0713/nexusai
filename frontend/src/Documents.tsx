import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, type Doc, type Page, type User } from './api'
import DocumentTable from './DocumentTable'
import { useAction } from './useAction'

export default function Documents({ user }: { user: User }) {
  const [docs, setDocs] = useState<Doc[]>([])
  const [shareWithAll, setShareWithAll] = useState(false)
  const file = useRef<HTMLInputElement>(null)

  const load = useCallback(() => api<Page<Doc>>('/documents?size=50').then((page) => setDocs(page.items)), [])
  const { run, busy, error, refreshData } = useAction(load)

  // Poll only while something is still being processed.
  const processing = docs.some((d) => d.status === 'PENDING' || d.status === 'PROCESSING')
  useEffect(() => {
    if (!processing) return
    const timer = setInterval(refreshData, 3000)
    return () => clearInterval(timer)
  }, [processing, refreshData])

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
        {user.role === 'ADMIN' && (
          <label className="check">
            <input type="checkbox" checked={shareWithAll} onChange={(e) => setShareWithAll(e.target.checked)} />
            Visible to everyone
          </label>
        )}
        <button disabled={busy}>Upload PDF</button>
      </form>
      {error && <p className="error">{error}</p>}
      {docs.length === 0
        ? <p>No documents yet. Upload a PDF to ask questions about it.</p>
        : <DocumentTable docs={docs} user={user} busy={busy} run={run} />}
    </main>
  )
}
