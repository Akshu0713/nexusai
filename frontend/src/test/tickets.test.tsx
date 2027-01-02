import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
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

  expect(await screen.findByRole('listitem', { name: 'Ticket 7' })).toHaveTextContent('In progress')
  expect(screen.getByRole('heading', { name: 'My tickets' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Resolve' })).not.toBeInTheDocument()
})

test('an admin moves a ticket using the version they saw', async () => {
  const api = server({
    'GET /admin/tickets?size=50': page([ticket()]),
    'PATCH /admin/tickets/7': new Failure(409, 'The ticket was changed by someone else. Reload it.'),
  })
  render(<Tickets user={admin} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Resolve' }))

  expect(api.sent('PATCH', '/admin/tickets/7')[0].body).toEqual({ status: 'RESOLVED', version: 3 })
  expect(await screen.findByText(/changed by someone else/)).toBeInTheDocument()
})

const two = [ticket(), ticket({ id: 8, title: 'Printer jam', description: 'Third floor', status: 'RESOLVED', priority: 'LOW' })]

test('status, priority and search narrow the list', async () => {
  server({ 'GET /tickets?size=50': page(two) })
  render(<Tickets user={employee} />)
  await screen.findByText('Printer jam')

  await userEvent.click(screen.getByRole('button', { name: /^Resolved/ }))
  expect(screen.queryByText('VPN down')).not.toBeInTheDocument()

  await userEvent.click(screen.getByRole('button', { name: /^All/ }))
  await userEvent.type(screen.getByRole('searchbox'), 'floor')
  expect(screen.getAllByRole('listitem')).toHaveLength(1)

  await userEvent.selectOptions(screen.getByLabelText('Filter by priority'), 'HIGH')
  expect(screen.getByText('No tickets match these filters.')).toBeInTheDocument()
})

test('closing asks first, because it cannot be undone', async () => {
  const api = server({ 'GET /admin/tickets?size=50': page([ticket()]), 'PATCH /admin/tickets/7': ticket({ status: 'CLOSED' }) })
  const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
  render(<Tickets user={admin} />)
  const close = await screen.findByRole('button', { name: 'Close' })

  await userEvent.click(close)
  expect(api.sent('PATCH', '/admin/tickets/7')).toHaveLength(0)

  ask.mockReturnValue(true)
  await userEvent.click(close)
  expect(api.sent('PATCH', '/admin/tickets/7')[0].body).toEqual({ status: 'CLOSED', version: 3 })
})

test('a new ticket is sent from the form', async () => {
  const api = server({ 'GET /tickets?size=50': page([]), 'POST /tickets': ticket() })
  render(<Tickets user={employee} />)

  await userEvent.click(screen.getByRole('button', { name: 'New ticket' }))
  await userEvent.type(screen.getByLabelText('Title'), 'Wifi')
  await userEvent.type(screen.getByLabelText('What is wrong?'), 'No signal')
  await userEvent.click(screen.getByRole('button', { name: 'Create ticket' }))

  expect(api.sent('POST', '/tickets')[0].body).toEqual({ title: 'Wifi', description: 'No signal', priority: 'MEDIUM' })
  expect(screen.queryByLabelText('Title')).not.toBeInTheDocument()
})

test('older tickets are on the next page, and an admin sees who raised each one', async () => {
  const api = server({
    'GET /admin/tickets?size=50': { items: [ticket({ requesterName: 'Emma', requesterEmail: 'emma@example.com' })], totalPages: 2 },
    'GET /admin/tickets?size=50&page=1': { items: [ticket({ id: 1, title: 'Old laptop' })], totalPages: 2 },
  })
  render(<Tickets user={admin} />)
  expect(await screen.findByText('By Emma (emma@example.com)')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Newer' })).toBeDisabled()

  await userEvent.click(screen.getByRole('button', { name: 'Older' }))

  expect(await screen.findByText('Old laptop')).toBeInTheDocument()
  expect(screen.queryByText('VPN down')).not.toBeInTheDocument()
  expect(api.sent('GET', '/admin/tickets?size=50&page=1')).toHaveLength(1)
})
