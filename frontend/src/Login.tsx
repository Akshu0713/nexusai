import { useEffect, useState, type FormEvent } from 'react'
import { login, message, register, registrationOpen, type User } from './api'

export default function Login({ onLogin }: { onLogin: (user: User) => void }) {
  const [creating, setCreating] = useState(false)
  const [fullName, setFullName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [canRegister, setCanRegister] = useState(false)

  useEffect(() => { void registrationOpen().then(setCanRegister) }, [])

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      onLogin(await (creating ? register(email, password, fullName) : login(email, password)))
    } catch (e) {
      setError(message(e))
      setBusy(false)
    }
  }

  return (
    <form className="login" onSubmit={submit}>
      <h1>NexusAI</h1>
      {creating && (
        <label>Full name<input required maxLength={120} value={fullName} onChange={(e) => setFullName(e.target.value)} /></label>
      )}
      <label>Email<input type="email" required value={email} onChange={(e) => setEmail(e.target.value)} /></label>
      <label>Password{creating && ' (at least 12 characters)'}
        <input type="password" required minLength={creating ? 12 : undefined} maxLength={72}
          value={password} onChange={(e) => setPassword(e.target.value)} />
      </label>
      {error && <p className="error">{error}</p>}
      <button disabled={busy}>{creating ? 'Create account' : 'Sign in'}</button>
      {canRegister && (
        <button type="button" disabled={busy} onClick={() => { setCreating(!creating); setError('') }}>
          {creating ? 'I already have an account' : 'Create an account'}
        </button>
      )}
    </form>
  )
}
