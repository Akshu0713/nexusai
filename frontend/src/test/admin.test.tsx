import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import Admin from '../Admin'
import { admin, employee, Failure, page, server, stats } from './server'

const screenData = (users = [admin, employee]) => ({
  'GET /admin/stats': stats,
  'GET /admin/users?size=100': page(users),
  'GET /admin/documents?size=100': page([]),
  'GET /admin/access-changes': [],
})

test('shows the counts, and says when nothing was measured', async () => {
  server(screenData())
  render(<Admin user={admin} />)

  expect(await screen.findByText('4 (1 without the model)')).toBeInTheDocument()
  expect(screen.getByText('120 ms')).toBeInTheDocument()
  expect(screen.getByText('no data')).toBeInTheDocument()
})

test('an admin can disable another user but not themselves', async () => {
  const api = server({ ...screenData(), 'PATCH /admin/users/u1': { ...employee, enabled: false } })
  render(<Admin user={admin} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Disable' }))
  expect(api.sent('PATCH', '/admin/users/u1')).toHaveLength(0)
  await userEvent.click(screen.getByRole('button', { name: 'Disable account' }))

  expect(screen.getAllByRole('button', { name: /Disable|Enable/ })).toHaveLength(1)
  expect(screen.getByText('You')).toBeInTheDocument()
  expect(api.sent('PATCH', '/admin/users/u1')[0].body).toEqual({ enabled: false })
})

test('a refusal from the server is shown', async () => {
  server({
    'GET /admin/stats': new Failure(403, 'Access denied'),
    'GET /admin/users?size=100': new Failure(403, 'Access denied'),
    'GET /admin/documents?size=100': new Failure(403, 'Access denied'),
    'GET /admin/access-changes': new Failure(403, 'Access denied'),
  })
  render(<Admin user={admin} />)

  expect(await screen.findByText('Access denied')).toBeInTheDocument()
})

test('lists who changed a document and for whom', async () => {
  server({
    ...screenData(),
    'GET /admin/access-changes': [{ id: 1, at: '2026-01-01T00:00:00Z', document: 'Salaries.pdf',
      changedBy: 'ada@example.com', from: 'PRIVATE', to: 'SHARED', added: ['emma@example.com'], removed: [] }],
  })
  render(<Admin user={admin} />)

  expect(await screen.findByText('Private to Shared')).toBeInTheDocument()
  expect(screen.getByText('Added emma@example.com')).toBeInTheDocument()
})
