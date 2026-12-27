import { Fragment, useState, type FormEvent } from 'react'
import { api, type Doc, type User } from './api'

type Props = { docs: Doc[]; user: User; busy: boolean; run: (action: () => Promise<unknown>) => Promise<void> }

/** Used by the Documents screen and the admin screen. The server checks every action again. */
export default function DocumentTable({ docs, user, busy, run }: Props) {
  const [sharing, setSharing] = useState<string | null>(null)
  const [visibility, setVisibility] = useState<Doc['visibility']>('PRIVATE')
  const [emails, setEmails] = useState('')
  const admin = user.role === 'ADMIN'

  function share(event: FormEvent) {
    event.preventDefault()
    const userEmails = emails.split(/[\s,;]+/).filter(Boolean)
    void run(async () => {
      await api(`/documents/${sharing}/permissions`, 'PUT', { visibility, userEmails })
      setSharing(null)
    })
  }

  return (
    <table>
      <thead><tr><th>Title</th><th>Access</th><th>Status</th><th /></tr></thead>
      <tbody>
        {docs.map((d) => (
          <Fragment key={d.id}>
            <tr>
              <td>{d.title}</td>
              <td>{d.visibility}</td>
              <td>{d.status}</td>
              <td>
                {(admin || d.ownerId === user.id) && (
                  <div className="row">
                    <button disabled={busy} onClick={() => {
                      setSharing(sharing === d.id ? null : d.id)
                      setVisibility(d.visibility)
                      setEmails('')
                    }}>Share</button>
                    <button disabled={busy} onClick={() => void run(() => api(`/documents/${d.id}/reindex`, 'POST'))}>
                      Re-index
                    </button>
                    <button disabled={busy}
                      onClick={() => confirm(`Delete "${d.title}"?`) && void run(() => api(`/documents/${d.id}`, 'DELETE'))}>
                      Delete
                    </button>
                  </div>
                )}
              </td>
            </tr>
            {sharing === d.id && (
              <tr>
                <td colSpan={4}>
                  <form className="row" onSubmit={share}>
                    <select value={visibility} onChange={(e) => setVisibility(e.target.value as Doc['visibility'])}>
                      <option value="PRIVATE">Only the owner</option>
                      <option value="SHARED">These people</option>
                      {admin && <option value="ORG">Everyone</option>}
                    </select>
                    {visibility === 'SHARED' && (
                      <input className="grow" required placeholder="Emails, separated by commas (replaces the current list)"
                        value={emails} onChange={(e) => setEmails(e.target.value)} />
                    )}
                    <button disabled={busy}>Save</button>
                  </form>
                </td>
              </tr>
            )}
          </Fragment>
        ))}
      </tbody>
    </table>
  )
}
