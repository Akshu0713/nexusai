import { useEffect, useState } from 'react'
import { logout, refresh, type User } from './api'
import Admin from './Admin'
import Chat from './Chat'
import Documents from './Documents'
import Login from './Login'
import Tickets from './Tickets'

export default function App() {
  const [user, setUser] = useState<User | null>(null)
  const [loading, setLoading] = useState(true)
  const [tab, setTab] = useState<'chat' | 'documents' | 'tickets' | 'admin'>('chat')

  // Keeps you signed in across page reloads.
  useEffect(() => {
    refresh().then((found) => { setUser(found); setLoading(false) })
  }, [])

  if (loading) return <p className="center">Loading…</p>
  if (!user) return <Login onLogin={setUser} />

  return (
    <div className="app">
      <header>
        <strong>NexusAI</strong>
        <button className={tab === 'chat' ? 'active' : ''} onClick={() => setTab('chat')}>Chat</button>
        <button className={tab === 'documents' ? 'active' : ''} onClick={() => setTab('documents')}>Documents</button>
        <button className={tab === 'tickets' ? 'active' : ''} onClick={() => setTab('tickets')}>Tickets</button>
        {user.role === 'ADMIN' && (
          <button className={tab === 'admin' ? 'active' : ''} onClick={() => setTab('admin')}>Admin</button>
        )}
        <span className="grow" />
        <span>{user.fullName}</span>
        <button onClick={() => logout().finally(() => { setUser(null); setTab('chat') })}>Sign out</button>
      </header>
      {tab === 'chat' && <Chat />}
      {tab === 'documents' && <Documents user={user} />}
      {tab === 'tickets' && <Tickets user={user} />}
      {tab === 'admin' && user.role === 'ADMIN' && <Admin user={user} />}
    </div>
  )
}
