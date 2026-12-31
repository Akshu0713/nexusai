import { useEffect, useId, useRef, type ReactNode } from 'react'

/** The browser's own modal dialog: it traps focus and closes on Escape. */
export default function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)
  const heading = useId()

  useEffect(() => {
    const dialog = ref.current!
    const before = document.activeElement as HTMLElement | null
    // jsdom has no showModal.
    if (dialog.showModal) dialog.showModal()
    else dialog.setAttribute('open', '')
    return () => {
      dialog.close?.()
      before?.focus()
    }
  }, [])

  return (
    <dialog ref={ref} className="panel" aria-labelledby={heading} onCancel={(e) => { e.preventDefault(); onClose() }}>
      <h2 id={heading}>{title}</h2>
      {children}
    </dialog>
  )
}
