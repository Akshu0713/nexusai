import { useEffect, useState } from 'react'
import { logout, refresh, type User } from './api'
import Admin from './Admin'
import Chat from './Chat'
import Documents from './Documents'
import ErrorBoundary from './ErrorBoundary'
import Icon from './Icon'
import Login from './Login'
import { read, save, useTheme } from './theme'
import ThemePicker from './ThemePicker'
import Tickets from './Tickets'

const SCREENS = [
  { id: 'chat', label: 'Chat' },
  { id: 'documents', label: 'Documents' },
  { id: 'tickets', label: 'Tickets' },
  { id: 'admin', label: 'Admin' },
] as const

export default function App() {
  const [user, setUser] = useState<User | null>(null)
  const [loading, setLoading] = useState(true)
  const [tab, setTab] = useState<(typeof SCREENS)[number]['id']>('chat')
  const [narrow, setNarrow] = useState(() => read('nexusai-sidebar') === 'narrow')
  const [theme, setTheme] = useTheme()

  // Keeps you signed in across page reloads.
  useEffect(() => {
    refresh().then((found) => { setUser(found); setLoading(false) })
  }, [])

  if (loading) return <p className="center">Loading…</p>
  if (!user) {
    return (
      <>
        <div className="corner"><ThemePicker theme={theme} onChange={setTheme} /></div>
        <Login onLogin={setUser} />
      </>
    )
  }

  const role = user.role === 'ADMIN' ? 'Administrator' : 'Employee'

  function toggle() {
    setNarrow(!narrow)
    save('nexusai-sidebar', narrow ? 'wide' : 'narrow')
  }

  return (
    <div className={narrow ? 'app narrow' : 'app'}>
      <nav className="sidebar" aria-label="Main">
        <div className="brand">
          <span className="mark" aria-hidden="true">N</span>
          <strong className="label">NexusAI</strong>
          <button className="quiet collapse" aria-label="Toggle sidebar" aria-expanded={!narrow} onClick={toggle}>
            <Icon name="panel" />
          </button>
        </div>
        {SCREENS.filter((s) => s.id !== 'admin' || user.role === 'ADMIN').map((s) => (
          <button key={s.id} className={tab === s.id ? 'nav active' : 'nav'} title={s.label}
            aria-current={tab === s.id ? 'page' : undefined} onClick={() => setTab(s.id)}>
            <Icon name={s.id} />
            <span className="label">{s.label}</span>
          </button>
        ))}
        <span className="grow" />
        <div className="account">
          <span className="label">
            {user.fullName}
            {user.fullName !== role && <small>{role}</small>}
          </span>
          <ThemePicker theme={theme} onChange={setTheme} />
          <button className="nav" title="Sign out"
            onClick={() => logout().finally(() => { setUser(null); setTab('chat') })}>
            <Icon name="signOut" />
            <span className="label">Sign out</span>
          </button>
        </div>
      </nav>
      <ErrorBoundary key={tab}>
        {tab === 'chat' && <Chat />}
        {tab === 'documents' && <Documents user={user} />}
        {tab === 'tickets' && <Tickets user={user} />}
        {tab === 'admin' && user.role === 'ADMIN' && <Admin user={user} />}
      </ErrorBoundary>
    </div>
  )
}
