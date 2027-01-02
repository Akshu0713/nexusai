export type User = { id: string; email: string; fullName: string; role: 'ADMIN' | 'EMPLOYEE'; enabled: boolean }
export type Doc = {
  id: string; ownerId: string; title: string; visibility: 'PRIVATE' | 'SHARED' | 'ORG'
  status: 'PENDING' | 'PROCESSING' | 'READY' | 'FAILED'
  category: 'HR' | 'IT' | 'FINANCE' | 'GENERAL'; sizeBytes: number; createdAt: string
}
export type Page<T> = { items: T[]; totalPages?: number }
export type ChatSession = { id: string; title: string }
export type Citation = { number: number; documentId: string; title: string; pageNumber: number; snippet: string }
export type Priority = 'LOW' | 'MEDIUM' | 'HIGH'
export type TicketDraft = {
  actionId: string; title: string; description: string; priority: Priority
  /** Only present on drafts restored from chat history. */
  status?: 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED'; ticketId?: number | null
}
export type Message = { role: 'USER' | 'ASSISTANT'; content: string; citations: Citation[]; draft?: TicketDraft; searchedFor?: string; hidden?: boolean }
export type Answer = { answer: string; citations: Citation[]; ticketDraft: TicketDraft | null; searchedFor: string | null }
export type TicketStatus = 'OPEN' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
export type Ticket = {
  id: number; title: string; description: string; status: TicketStatus; priority: Priority
  version: number; createdAt: string
  /** Only in the administrators' list. */
  requesterName?: string | null; requesterEmail?: string | null
}
export type AccessChange = {
  id: number; at: string; document: string; changedBy: string
  from: Doc['visibility'] | null; to: Doc['visibility']; added: string[]; removed: string[]
}
export type Stats = {
  users: number; questions: number; answers: number; answeredWithoutModel: number
  averageRetrievalMs: number | null; averageModelMs: number | null
  documents: Record<string, number>; tickets: Record<string, number>; ticketDrafts: Record<string, number>
}

type TokenResponse = { accessToken: string; user: User }

// The access token lives only in memory, so page scripts cannot find it in storage.
let token = ''
let refreshing: Promise<User | null> | null = null

export class ApiError extends Error {
  constructor(text: string, readonly status: number) { super(text) }
}

async function problem(response: Response): Promise<Error> {
  const body = await response.json().catch(() => null)
  const fields = body?.errors ? ': ' + Object.entries(body.errors).map(([k, v]) => `${k} ${v}`).join(', ') : ''
  return new ApiError((body?.detail ?? `Request failed (${response.status}). Is the backend running?`) + fields, response.status)
}

async function signIn(path: string, body: object): Promise<User> {
  const response = await fetch(`/api/v1/auth/${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!response.ok) throw await problem(response)
  const session: TokenResponse = await response.json()
  token = session.accessToken
  return session.user
}

/** Hidden when the answer cannot be had: the server refuses registration anyway. */
export const registrationOpen = (): Promise<boolean> =>
  fetch('/api/v1/auth/config')
    .then(async (response) => response.ok && (await response.json()).registrationEnabled === true)
    .catch(() => false)

export const login = (email: string, password: string) => signIn('login', { email, password })
export const register = (email: string, password: string, fullName: string) =>
  signIn('register', { email, password, fullName })

/** Uses the HttpOnly cookie. Calls are shared, because each refresh token works only once. */
export function refresh(): Promise<User | null> {
  refreshing ??= fetch('/api/v1/auth/refresh', { method: 'POST', headers: { 'X-CSRF-Protection': '1' } })
    .then(async (response) => {
      if (!response.ok) return null
      const session: TokenResponse = await response.json()
      token = session.accessToken
      return session.user
    })
    .catch(() => null)
    .finally(() => { refreshing = null })
  return refreshing
}

export async function logout(): Promise<void> {
  await fetch('/api/v1/auth/logout', { method: 'POST', headers: { 'X-CSRF-Protection': '1' } })
  token = ''
}

export async function api<T = void>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const send = () => {
    const headers: Record<string, string> = { Authorization: `Bearer ${token}` }
    const form = body instanceof FormData
    // The browser sets the multipart header itself.
    if (method !== 'GET' && !form) headers['Content-Type'] = 'application/json'
    return fetch(`/api/v1${path}`, {
      method,
      headers,
      body: form ? body : body === undefined ? undefined : JSON.stringify(body),
    })
  }
  let response = await send()
  if (response.status === 401 && (await refresh())) response = await send()
  if (response.status === 401) window.location.reload() // session is over: back to the login screen
  if (!response.ok) throw await problem(response)
  return (response.status === 204 ? undefined : await response.json()) as T
}

export const message = (error: unknown) => (error instanceof Error ? error.message : String(error))
