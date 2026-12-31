import { useState } from 'react'
import Icon from './Icon'

export default function CopyButton({ text, label }: { text: string; label: string }) {
  const [state, setState] = useState<'idle' | 'copied' | 'failed'>('idle')

  async function copy() {
    try {
      await navigator.clipboard.writeText(text)
      setState('copied')
    } catch {
      setState('failed')
    }
    setTimeout(() => setState('idle'), 2000)
  }

  return (
    <button type="button" className="quiet small" onClick={() => void copy()}>
      <Icon name={state === 'copied' ? 'check' : 'copy'} />
      {state === 'idle' ? label : state === 'copied' ? 'Copied' : 'Could not copy'}
    </button>
  )
}
