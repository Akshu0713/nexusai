import { vi } from 'vitest'
import type { Doc, Stats, Ticket, User } from '../api'

export type Call = { method: string; path: string; body: unknown; headers: Record<string, string> }
type Reply = unknown | ((call: Call) => unknown)

/** A response with a status other than 200. */
export class Failure {
  constructor(readonly status: number, readonly detail: string) {}
}

/**
 * Replaces fetch, so the real api.ts runs. Keys are "METHOD /path" without /api/v1.
 * An unexpected request fails the test instead of being silently answered.
 */
export function server(routes: Record<string, Reply>) {
  const calls: Call[] = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit = {}) => {
    const call: Call = {
      method: init.method ?? 'GET',
      path: url.replace('/api/v1', ''),
      body: typeof init.body === 'string' ? JSON.parse(init.body) : init.body,
      headers: (init.headers ?? {}) as Record<string, string>,
    }
    calls.push(call)
    const key = `${call.method} ${call.path}`
    if (!(key in routes)) throw new Error(`Unexpected request: ${key}`)
    const route = routes[key]
    const reply = await (typeof route === 'function' ? route(call) : route)
    if (reply instanceof Failure) return Response.json({ detail: reply.detail }, { status: reply.status })
    return reply === undefined ? new Response(null, { status: 204 }) : Response.json(reply)
  }))
  return {
    calls,
    sent: (method: string, path: string) => calls.filter((c) => c.method === method && c.path === path),
  }
}

export const employee: User = { id: 'u1', email: 'emma@example.com', fullName: 'Emma', role: 'EMPLOYEE', enabled: true }
export const admin: User = { id: 'a1', email: 'ada@example.com', fullName: 'Ada', role: 'ADMIN', enabled: true }
export const session = (user: User) => ({ accessToken: 'test-token', user })
export const page = <T>(items: T[]) => ({ items })

export const doc = (over: Partial<Doc> = {}): Doc =>
  ({ id: 'd1', ownerId: 'u1', title: 'Handbook.pdf', visibility: 'PRIVATE', status: 'READY',
    category: 'GENERAL', sizeBytes: 2048, createdAt: '2026-01-01T00:00:00Z', ...over })
export const ticket = (over: Partial<Ticket> = {}): Ticket =>
  ({ id: 7, title: 'VPN down', description: 'Cannot connect', status: 'OPEN', priority: 'HIGH',
    version: 3, createdAt: '2026-01-01T00:00:00Z', ...over })
export const stats: Stats = {
  users: 2, questions: 5, answers: 4, answeredWithoutModel: 1, averageRetrievalMs: 120, averageModelMs: null,
  documents: { READY: 1 }, tickets: {}, ticketDrafts: {},
}
