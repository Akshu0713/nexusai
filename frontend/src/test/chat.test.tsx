import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import Chat from '../Chat'
import type { Answer } from '../api'
import { Failure, server } from './server'

const SEND = 'POST /chat/sessions/s1/messages'
const answer = (over: Partial<Answer> = {}): Answer =>
  ({ answer: 'You get 22 days. [1]', citations: [], ticketDraft: null, searchedFor: null, ...over })
const base = { 'GET /chat/sessions': [], 'POST /chat/sessions': { id: 's1', title: 'New chat' } }

async function send(text: string) {
  await userEvent.type(screen.getByPlaceholderText('Ask a question'), text)
  await userEvent.click(screen.getByRole('button', { name: 'Send' }))
}

test('a question is sent, and the answer is shown with its source', async () => {
  const api = server({
    ...base,
    [SEND]: answer({
      citations: [{ number: 1, documentId: 'd1', title: 'Handbook.pdf', pageNumber: 2, snippet: '22 days of leave' }],
    }),
  })
  render(<Chat />)

  await send('How much leave?')

  expect(await screen.findByText('You get 22 days. [1]')).toBeInTheDocument()
  expect(screen.getByText('[1] Handbook.pdf, page 2')).toBeInTheDocument()
  expect(screen.getByText('22 days of leave')).toBeInTheDocument()
  expect(api.sent('POST', '/chat/sessions/s1/messages')[0].body).toEqual({ question: 'How much leave?' })
})

test('a follow-up uses the same chat and shows what was searched for', async () => {
  let turn = 0
  const api = server({
    ...base,
    [SEND]: () => (turn++ === 0 ? answer() : answer({ answer: 'Not found.', searchedFor: 'What is maternity leave?' })),
  })
  render(<Chat />)

  await send('How much leave?')
  await screen.findByText('You get 22 days. [1]')
  await send('What about maternity?')

  expect(await screen.findByText('Searched for: What is maternity leave?')).toBeInTheDocument()
  expect(api.sent('POST', '/chat/sessions')).toHaveLength(1)
  expect(api.sent('POST', '/chat/sessions/s1/messages')).toHaveLength(2)
})

test('while waiting it says so and blocks a second send', async () => {
  let finish: (value: Answer) => void = () => {}
  server({ ...base, [SEND]: () => new Promise<Answer>((resolve) => { finish = resolve }) })
  render(<Chat />)

  await send('How much leave?')

  expect(screen.getByText(/Thinking/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Send' })).toBeDisabled()
  expect(screen.getByRole('button', { name: '+ New chat' })).toBeDisabled()
  finish(answer())
  expect(await screen.findByText('You get 22 days. [1]')).toBeInTheDocument()
  expect(screen.queryByText(/Thinking/)).not.toBeInTheDocument()
})

test('if the model is down the question is kept for another try', async () => {
  server({ ...base, [SEND]: new Failure(503, 'The local model is not available. Is Ollama running?') })
  render(<Chat />)

  await send('How much leave?')

  expect(await screen.findByText(/local model is not available/)).toBeInTheDocument()
  expect(screen.getByPlaceholderText('Ask a question')).toHaveValue('How much leave?')
})

const saved = (status: string, ticketId: number | null = null) => ({
  'GET /chat/sessions': [{ id: 's1', title: 'VPN chat' }],
  'GET /chat/sessions/s1/messages': [
    { role: 'USER', content: 'Raise a ticket: VPN down', citations: [], draft: null },
    { role: 'ASSISTANT', content: 'I drafted a ticket for you to confirm: "VPN down".', citations: [],
      draft: { actionId: 'x1', title: 'VPN down', description: 'VPN down', priority: 'HIGH', status, ticketId } },
  ],
})
const openSaved = async () => userEvent.click(await screen.findByRole('button', { name: 'VPN chat' }))

test('a pending draft comes back with the chat and can still be confirmed', async () => {
  const api = server({ ...saved('PENDING'), 'POST /actions/x1/confirm': { id: 7 } })
  render(<Chat />)

  await openSaved()
  await userEvent.click(await screen.findByRole('button', { name: 'Confirm' }))

  expect(await screen.findByText('Ticket #7 created.')).toBeInTheDocument()
  expect(api.sent('POST', '/actions/x1/confirm')).toHaveLength(1)
})

test.each([
  ['CONFIRMED', 7, 'Ticket #7 created.'],
  ['CANCELLED', null, /Draft cancelled/],
  ['EXPIRED', null, /This draft expired/],
] as const)('a %s draft shows its outcome and no form', async (status, ticketId, text) => {
  server(saved(status, ticketId))
  render(<Chat />)

  await openSaved()

  expect(await screen.findByText(text)).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Confirm' })).not.toBeInTheDocument()
})

test('a draft already used elsewhere removes the form and says so', async () => {
  server({ ...saved('PENDING'), 'POST /actions/x1/confirm': new Failure(409, 'This draft was already used') })
  render(<Chat />)

  await openSaved()
  await userEvent.click(await screen.findByRole('button', { name: 'Confirm' }))

  expect(await screen.findByText('This draft was already used')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Confirm' })).not.toBeInTheDocument()
})

test('a hidden answer offers nothing to copy', async () => {
  server({
    'GET /chat/sessions': [{ id: 's1', title: 'Old chat' }],
    'GET /chat/sessions/s1/messages': [
      { role: 'ASSISTANT', content: 'This answer is hidden.', citations: [], hidden: true },
    ],
  })
  render(<Chat />)

  await userEvent.click(await screen.findByRole('button', { name: 'Old chat' }))

  expect(await screen.findByText('This answer is hidden.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Copy answer' })).not.toBeInTheDocument()
})
