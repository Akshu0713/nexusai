import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import DraftCard from '../DraftCard'
import Tickets from '../Tickets'
import type { TicketDraft } from '../api'
import { admin, employee, Failure, page, server, ticket } from './server'

const draft: TicketDraft = { actionId: 'x1', title: 'VPN down', description: 'It stopped', priority: 'HIGH' }

test('a draft creates nothing until it is confirmed, and sends the corrected text', async () => {
  const api = server({ 'POST /actions/x1/confirm': ticket({ id: 12 }) })
  render(<DraftCard draft={draft} />)
  expect(screen.getByLabelText('Title')).toHaveValue('VPN down')
  expect(api.calls).toHaveLength(0)

  await userEvent.clear(screen.getByLabelText('Title'))
  await userEvent.type(screen.getByLabelText('Title'), 'VPN fails')
  await userEvent.selectOptions(screen.getByLabelText('Priority'), 'LOW')
  await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))

  expect(await screen.findByText('Ticket #12 created.')).toBeInTheDocument()
  expect(api.sent('POST', '/actions/x1/confirm')[0].body)
    .toEqual({ title: 'VPN fails', description: 'It stopped', priority: 'LOW' })
})

test('cancelling a draft creates no ticket', async () => {
  const api = server({ 'POST /actions/x1/cancel': undefined })
  render(<DraftCard draft={draft} />)

  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))

  expect(await screen.findByText('Draft cancelled. No ticket was created.')).toBeInTheDocument()
  expect(api.sent('POST', '/actions/x1/confirm')).toHaveLength(0)
})

test('an already used draft shows the conflict', async () => {
  server({ 'POST /actions/x1/confirm': new Failure(409, 'This draft was already used') })
  render(<DraftCard draft={draft} />)

  await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))

  expect(await screen.findByText('This draft was already used')).toBeInTheDocument()
})

test('an employee sees their tickets and their status, with no status buttons', async () => {
  server({ 'GET /tickets?size=50': page([ticket({ status: 'IN_PROGRESS' })]) })
  render(<Tickets user={employee} />)

  expect(await screen.findByText('IN_PROGRESS')).toBeInTheDocument()
  expect(screen.getByRole('heading', { name: 'My tickets' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'RESOLVED' })).not.toBeInTheDocument()
})

test('an admin moves a ticket using the version they saw', async () => {
  const api = server({
    'GET /admin/tickets?size=50': page([ticket()]),
    'PATCH /admin/tickets/7': new Failure(409, 'The ticket was changed by someone else. Reload it.'),
  })
  render(<Tickets user={admin} />)

  await userEvent.click(await screen.findByRole('button', { name: 'RESOLVED' }))

  expect(api.sent('PATCH', '/admin/tickets/7')[0].body).toEqual({ status: 'RESOLVED', version: 3 })
  expect(await screen.findByText(/changed by someone else/)).toBeInTheDocument()
})
