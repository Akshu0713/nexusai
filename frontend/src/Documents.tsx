import { useCallback, useEffect, useRef, useState, type DragEvent, type FormEvent } from 'react'
import { api, type Doc, type Page, type User } from './api'
import DocumentTable from './DocumentTable'
import { useAction } from './useAction'

const PAGE_SIZE = 50
const MAX_BYTES = 20 * 1024 * 1024

export default function Documents({ user }: { user: User }) {
  const [docs, setDocs] = useState<Doc[]>([])
  const [loaded, setLoaded] = useState(false)
  const [picked, setPicked] = useState<File | null>(null)
  const [category, setCategory] = useState<Doc['category']>('GENERAL')
  const [shareWithAll, setShareWithAll] = useState(false)
  const [dragging, setDragging] = useState(false)
  const [uploading, setUploading] = useState(false)
  const [notice, setNotice] = useState('')
  const [rejected, setRejected] = useState('')
  const file = useRef<HTMLInputElement>(null)

  const load = useCallback(() => api<Page<Doc>>(`/documents?size=${PAGE_SIZE}`).then((page) => {
    setDocs(page.items)
    setLoaded(true)
  }), [])
  const { run, busy, error, refreshData } = useAction(load)

  // Poll only while something is still being processed.
  const processing = docs.some((d) => d.status === 'PENDING' || d.status === 'PROCESSING')
  useEffect(() => {
    if (!processing) return
    const timer = setInterval(refreshData, 3000)
    return () => clearInterval(timer)
  }, [processing, refreshData])

  /** A quick answer before sending. The server checks the file itself. */
  function choose(chosen: File | undefined) {
    setNotice('')
    setPicked(null)
    setRejected('')
    if (!chosen) return
    if (!chosen.name.toLowerCase().endsWith('.pdf')) setRejected('Only PDF files can be uploaded.')
    else if (chosen.size > MAX_BYTES) setRejected('The file is larger than 20 MB.')
    else setPicked(chosen)
  }

  function drop(event: DragEvent) {
    event.preventDefault()
    setDragging(false)
    if (!busy) choose(event.dataTransfer.files[0])
  }

  function upload(event: FormEvent) {
    event.preventDefault()
    if (!picked || busy) return
    const form = new FormData()
    form.append('file', picked)
    form.append('category', category)
    form.append('visibility', shareWithAll ? 'ORG' : 'PRIVATE')
    setNotice('')
    setUploading(true)
    void run(async () => {
      try {
        await api('/documents', 'POST', form)
        setNotice(`${picked.name} uploaded. It can be searched once it shows Ready.`)
        setPicked(null)
        if (file.current) file.current.value = ''
      } finally {
        setUploading(false)
      }
    })
  }

  return (
    <main className="page">
      <div className="page-head"><h1>Documents</h1></div>

      <form className="upload" onSubmit={upload}>
        <label className={dragging ? 'dropzone over' : 'dropzone'} onDrop={drop}
          onDragOver={(e) => { e.preventDefault(); setDragging(true) }} onDragLeave={() => setDragging(false)}>
          <input ref={file} className="visually-hidden" type="file" accept="application/pdf"
            onChange={(e) => choose(e.target.files?.[0])} />
          <strong>{picked ? picked.name : 'Drop a PDF here, or click to choose'}</strong>
          <small>{picked ? 'Ready to upload' : 'Text PDFs up to 20 MB. Private unless you share it.'}</small>
        </label>
        <div className="row">
          <label className="check">Category
            <select value={category} onChange={(e) => setCategory(e.target.value as Doc['category'])}>
              <option value="GENERAL">General</option><option value="HR">HR</option>
              <option value="IT">IT</option><option value="FINANCE">Finance</option>
            </select>
          </label>
          {user.role === 'ADMIN' && (
            <label className="check">
              <input type="checkbox" checked={shareWithAll} onChange={(e) => setShareWithAll(e.target.checked)} />
              Visible to everyone
            </label>
          )}
          <span className="grow" />
          <button className="primary" disabled={!picked || busy}>{uploading ? 'Uploading…' : 'Upload PDF'}</button>
        </div>
        {uploading && <progress aria-label="Uploading" />}
      </form>

      {notice && <p className="notice" role="status">{notice}</p>}
      {(rejected || error) && <p className="error" role="alert">{rejected || error}</p>}

      {!loaded ? (!error && <p className="hint">Loading documents…</p>)
        : docs.length === 0 ? <p className="hint">No documents yet. Upload a PDF to ask questions about it.</p>
        : <DocumentTable docs={docs} user={user} busy={busy} error={error} run={run} />}
      {docs.length === PAGE_SIZE && (
        <p className="hint">Showing the newest {PAGE_SIZE} documents. Search covers only these.</p>
      )}
    </main>
  )
}
