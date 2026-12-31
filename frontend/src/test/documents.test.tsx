import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import Documents from '../Documents'
import { admin, doc, employee, Failure, page, server } from './server'

const LIST = 'GET /documents?size=50'
const pdf = () => new File(['%PDF-1.7'], 'leave.pdf', { type: 'application/pdf' })
const fileInput = (container: HTMLElement) => container.querySelector<HTMLInputElement>('input[type=file]')!

async function upload(container: HTMLElement) {
  await userEvent.upload(fileInput(container), pdf())
  // jsdom cannot mark a scripted file input as filled, so submit the form itself.
  fireEvent.submit(fileInput(container).closest('form')!)
}

test('an upload is private unless an admin says otherwise', async () => {
  const api = server({ [LIST]: page([]), 'POST /documents': doc() })
  const { container } = render(<Documents user={employee} />)
  expect(screen.queryByLabelText('Visible to everyone')).not.toBeInTheDocument()

  await upload(container)

  await waitFor(() => expect(api.sent('POST', '/documents')).toHaveLength(1))
  const form = api.sent('POST', '/documents')[0].body as FormData
  expect((form.get('file') as File).name).toBe('leave.pdf')
  expect(form.get('visibility')).toBe('PRIVATE')
})

test('an admin can publish an upload to everyone', async () => {
  const api = server({ [LIST]: page([]), 'POST /documents': doc() })
  const { container } = render(<Documents user={admin} />)

  await userEvent.click(screen.getByLabelText('Visible to everyone'))
  await upload(container)

  await waitFor(() => expect(api.sent('POST', '/documents')).toHaveLength(1))
  expect((api.sent('POST', '/documents')[0].body as FormData).get('visibility')).toBe('ORG')
})

test('a rejected file shows why', async () => {
  server({ [LIST]: page([]), 'POST /documents': new Failure(400, 'Only PDF files are accepted') })
  const { container } = render(<Documents user={employee} />)

  await upload(container)

  expect(await screen.findByText('Only PDF files are accepted')).toBeInTheDocument()
})

test('only your own documents offer sharing, re-indexing and delete', async () => {
  server({ [LIST]: page([doc(), doc({ id: 'd2', ownerId: 'other', title: 'Policy.pdf', visibility: 'ORG' })]) })
  render(<Documents user={employee} />)

  expect(await screen.findByText('Policy.pdf')).toBeInTheDocument()
  expect(screen.getAllByRole('button', { name: 'Delete' })).toHaveLength(1)
  expect(screen.getAllByRole('button', { name: 'Share' })).toHaveLength(1)
})

test('sharing sends the chosen people', async () => {
  const api = server({ [LIST]: page([doc()]), 'PUT /documents/d1/permissions': doc({ visibility: 'SHARED' }) })
  render(<Documents user={employee} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Share' }))
  const dialog = within(screen.getByRole('dialog'))
  expect(dialog.queryByRole('option', { name: 'Everyone' })).not.toBeInTheDocument()
  await userEvent.selectOptions(dialog.getByRole('combobox'), 'SHARED')
  await userEvent.type(dialog.getByLabelText(/Emails/), 'a@example.com, b@example.com')
  await userEvent.click(dialog.getByRole('button', { name: 'Save access' }))

  expect(api.sent('PUT', '/documents/d1/permissions')[0].body)
    .toEqual({ visibility: 'SHARED', userEmails: ['a@example.com', 'b@example.com'] })
})

test('re-index warns first, then asks the server to process the document again', async () => {
  const api = server({ [LIST]: page([doc({ status: 'FAILED' })]), 'POST /documents/d1/reindex': undefined })
  render(<Documents user={employee} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Re-index' }))
  expect(api.sent('POST', '/documents/d1/reindex')).toHaveLength(0)
  await userEvent.click(screen.getByRole('button', { name: 'Re-index document' }))

  expect(api.sent('POST', '/documents/d1/reindex')).toHaveLength(1)
})

test('delete happens only after the user confirms', async () => {
  const api = server({ [LIST]: page([doc()]), 'DELETE /documents/d1': undefined })
  render(<Documents user={employee} />)
  const button = await screen.findByRole('button', { name: 'Delete' })

  await userEvent.click(button)
  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(api.sent('DELETE', '/documents/d1')).toHaveLength(0)

  await userEvent.click(button)
  await userEvent.click(screen.getByRole('button', { name: 'Delete document' }))
  expect(api.sent('DELETE', '/documents/d1')).toHaveLength(1)
})

test('a failed share keeps the dialog open with the reason', async () => {
  server({ [LIST]: page([doc()]), 'PUT /documents/d1/permissions': new Failure(400, 'No user with email x@example.com') })
  render(<Documents user={employee} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Share' }))
  const dialog = within(screen.getByRole('dialog'))
  await userEvent.selectOptions(dialog.getByRole('combobox'), 'SHARED')
  await userEvent.type(dialog.getByLabelText(/Emails/), 'x@example.com')
  await userEvent.click(dialog.getByRole('button', { name: 'Save access' }))

  expect(await dialog.findByRole('alert')).toHaveTextContent('No user with email')
})

test('search and the access filter narrow the list', async () => {
  server({ [LIST]: page([doc(), doc({ id: 'd2', title: 'Policy.pdf', visibility: 'ORG' })]) })
  render(<Documents user={employee} />)
  await screen.findByText('Policy.pdf')

  await userEvent.type(screen.getByRole('searchbox'), 'pol')
  expect(screen.getAllByRole('listitem')).toHaveLength(1)
  await userEvent.selectOptions(screen.getByLabelText('Filter by access'), 'PRIVATE')
  expect(screen.getByText('No documents match.')).toBeInTheDocument()
})

test('a dropped PDF is uploaded with its category, and another file type is refused', async () => {
  const api = server({ [LIST]: page([]), 'POST /documents': doc() })
  render(<Documents user={employee} />)
  const zone = screen.getByText('Drop a PDF here, or click to choose')

  fireEvent.drop(zone, { dataTransfer: { files: [new File(['x'], 'notes.txt')] } })
  expect(screen.getByRole('alert')).toHaveTextContent('Only PDF files')
  expect(screen.getByRole('button', { name: 'Upload PDF' })).toBeDisabled()

  fireEvent.drop(zone, { dataTransfer: { files: [pdf()] } })
  await userEvent.selectOptions(screen.getByLabelText('Category'), 'HR')
  await userEvent.click(screen.getByRole('button', { name: 'Upload PDF' }))

  expect(await screen.findByRole('status')).toHaveTextContent('leave.pdf uploaded')
  expect((api.sent('POST', '/documents')[0].body as FormData).get('category')).toBe('HR')
})
