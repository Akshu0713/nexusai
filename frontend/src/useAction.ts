import { useCallback, useEffect, useState } from 'react'
import { message } from './api'

/** Loads data when the screen opens and again after every action, showing any error. */
export function useAction(load: () => Promise<void>) {
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const refreshData = useCallback(() => load().catch((e) => setError(message(e))), [load])
  useEffect(() => { void refreshData() }, [refreshData])

  async function run(action: () => Promise<unknown>) {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (e) {
      setError(message(e))
    }
    await refreshData()
    setBusy(false)
  }

  return { run, busy, error, refreshData }
}
