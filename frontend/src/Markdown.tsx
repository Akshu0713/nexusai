import { isValidElement, type ReactNode } from 'react'
import ReactMarkdown from 'react-markdown'
import CopyButton from './CopyButton'

const textOf = (node: ReactNode): string => {
  if (typeof node === 'string') return node
  if (Array.isArray(node)) return node.map(textOf).join('')
  return isValidElement<{ children?: ReactNode }>(node) ? textOf(node.props.children) : ''
}

/**
 * Answers are built from uploaded files, which are untrusted. Raw HTML is not rendered, images are
 * dropped (loading one could send data to another server) and links are shown as plain text.
 */
export default function Markdown({ text }: { text: string }) {
  return (
    <div className="markdown">
      <ReactMarkdown components={{
        a: ({ children, href }) => <span>{children}{href && textOf(children) !== href ? ` (${href})` : ''}</span>,
        img: () => null,
        pre: ({ children }) => (
          <div className="code">
            <CopyButton label="Copy code" text={textOf(children)} />
            <pre>{children}</pre>
          </div>
        ),
      }}>{text}</ReactMarkdown>
    </div>
  )
}
