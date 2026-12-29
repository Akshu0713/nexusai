import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import App from '../App'
import Login from '../Login'
import { admin, employee, Failure, server, session } from './server'

const signedOut = { 'POST /auth/refresh': new Failure(401, 'No session') }

test('an empty sign-in form is not sent', async () => {
  const api = server({})
  render(<Login onLogin={vi.fn()} />)

  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))

  expect(api.calls).toHaveLength(0)
  expect(screen.getByLabelText('Email')).toBeInvalid()
})

test('a failed sign-in shows the reason and allows another try', async () => {
  server({ 'POST /auth/login': new Failure(401, 'Invalid email or password') })
  const onLogin = vi.fn()
  render(<Login onLogin={onLogin} />)

  await userEvent.type(screen.getByLabelText('Email'), 'emma@example.com')
  await userEvent.type(screen.getByLabelText('Password'), 'wrong-password')
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))

  expect(await screen.findByText('Invalid email or password')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Sign in' })).toBeEnabled()
  expect(onLogin).not.toHaveBeenCalled()
})

test('registration needs a name, then sends the details and signs in', async () => {
  const api = server({ 'POST /auth/register': session(employee) })
  const onLogin = vi.fn()
  render(<Login onLogin={onLogin} />)
  await userEvent.click(screen.getByRole('button', { name: 'Create an account' }))

  await userEvent.type(screen.getByLabelText('Email'), 'emma@example.com')
  const password = screen.getByLabelText('Password (at least 12 characters)')
  // jsdom does not enforce minLength, so this checks that the browser is told the rule.
  expect(password).toHaveAttribute('minlength', '12')
  await userEvent.type(password, 'correct-horse-battery')
  await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
  expect(api.calls).toHaveLength(0)

  await userEvent.type(screen.getByLabelText('Full name'), 'Emma')
  await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

  expect(api.sent('POST', '/auth/register')[0].body)
    .toEqual({ email: 'emma@example.com', password: 'correct-horse-battery', fullName: 'Emma' })
  expect(onLogin).toHaveBeenCalledWith(employee)
})

test('without a session only the sign-in screen is shown', async () => {
  server(signedOut)
  render(<App />)

  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Documents' })).not.toBeInTheDocument()
})

test('an employee has no admin tab', async () => {
  server({ 'POST /auth/refresh': session(employee), 'GET /chat/sessions': [] })
  render(<App />)

  expect(await screen.findByRole('button', { name: 'Documents' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Admin' })).not.toBeInTheDocument()
})

test('signing out returns to the sign-in screen', async () => {
  server({ 'POST /auth/refresh': session(admin), 'GET /chat/sessions': [], 'POST /auth/logout': undefined })
  render(<App />)

  expect(await screen.findByRole('button', { name: 'Admin' })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))

  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument()
})
