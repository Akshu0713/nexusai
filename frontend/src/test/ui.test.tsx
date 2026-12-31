import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test, vi } from 'vitest'
import App from '../App'
import Chat from '../Chat'
import Markdown from '../Markdown'
import { employee, Failure, page, server, session } from './server'

const SEND = 'POST /chat/sessions/s1/messages'
const reply = { answer: 'You get 22 days. [1]', citations: [], ticketDraft: null, searchedFor: null }
const base = { 'GET /chat/sessions': [], 'POST /chat/sessions': { id: 's1', title: 'New chat' } }

beforeEach(() => {
  localStorage.clear()
  delete document.documentElement.dataset.theme
})

test('the chosen theme is applied and remembered', async () => {
  server({ 'POST /auth/refresh': session(employee), 'GET /chat/sessions': [] })
  const view = render(<App />)

  await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Theme' }), 'dark')
  expect(document.documentElement.dataset.theme).toBe('dark')
  view.unmount()

  render(<App />)
  expect(await screen.findByRole('combobox', { name: 'Theme' })).toHaveValue('dark')
})

test('the collapsed sidebar keeps its button names', async () => {
  server({ 'POST /auth/refresh': session(employee), 'GET /chat/sessions': [], 'GET /documents?size=50': page([]) })
  render(<App />)

  const toggle = await screen.findByRole('button', { name: 'Toggle sidebar' })
  await userEvent.click(toggle)

  expect(toggle).toHaveAttribute('aria-expanded', 'false')
  await userEvent.click(screen.getByRole('button', { name: 'Documents' }))
  expect(screen.getByRole('button', { name: 'Documents' })).toHaveAttribute('aria-current', 'page')
})

test('Enter sends and Shift+Enter adds a line', async () => {
  const api = server({ ...base, [SEND]: reply })
  render(<Chat />)
  const box = screen.getByRole('textbox', { name: 'Your question' })

  await userEvent.type(box, 'first{Shift>}{Enter}{/Shift}second')
  expect(api.sent('POST', '/chat/sessions/s1/messages')).toHaveLength(0)
  await userEvent.type(box, '{Enter}')

  expect(api.sent('POST', '/chat/sessions/s1/messages')[0].body).toEqual({ question: 'first\nsecond' })
})

test('a suggestion fills the box but does not send', async () => {
  const api = server(base)
  render(<Chat />)

  await userEvent.click(screen.getByRole('button', { name: 'What is the status of ticket #1?' }))

  expect(screen.getByRole('textbox', { name: 'Your question' })).toHaveValue('What is the status of ticket #1?')
  expect(api.sent('POST', '/chat/sessions')).toHaveLength(0)
})

test('a failed question can be sent again with one click', async () => {
  let turn = 0
  server({ ...base, [SEND]: () => (turn++ === 0 ? new Failure(503, 'Model is down') : reply) })
  render(<Chat />)

  await userEvent.type(screen.getByRole('textbox', { name: 'Your question' }), 'How much leave?{Enter}')
  await userEvent.click(await screen.findByRole('button', { name: 'Try again' }))

  expect(await screen.findByText('You get 22 days. [1]')).toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

test('a chat is deleted only after confirming', async () => {
  const api = server({ 'GET /chat/sessions': [{ id: 's1', title: 'Leave' }], 'DELETE /chat/sessions/s1': undefined })
  const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
  render(<Chat />)
  const button = await screen.findByRole('button', { name: 'Delete chat Leave' })

  await userEvent.click(button)
  expect(api.sent('DELETE', '/chat/sessions/s1')).toHaveLength(0)

  ask.mockReturnValue(true)
  await userEvent.click(button)
  expect(api.sent('DELETE', '/chat/sessions/s1')).toHaveLength(1)
})

test('text in an answer cannot load images, run HTML or become a link', () => {
  const { container } = render(
    <Markdown text={'**Bold** ![x](http://evil.example/?d=1) [click](http://evil.example) <img src=x onerror=alert(1)>'} />,
  )

  expect(screen.getByText('Bold').tagName).toBe('STRONG')
  expect(container.querySelector('img')).toBeNull()
  expect(container.querySelector('a')).toBeNull()
  expect(container).toHaveTextContent('click (http://evil.example)')
})
