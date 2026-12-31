import { useEffect, useState } from 'react'

export type Theme = 'system' | 'light' | 'dark'
// The script in index.html reads the same key, so the first paint already has the right colours.
const KEY = 'nexusai-theme'

export function read(key: string): string | null {
  try { return localStorage.getItem(key) } catch { return null }
}

export function save(key: string, value: string) {
  try { localStorage.setItem(key, value) } catch { /* private mode: the choice lasts until reload */ }
}

const darkSystem = () => window.matchMedia?.('(prefers-color-scheme: dark)')

export function useTheme(): [Theme, (theme: Theme) => void] {
  const [theme, setTheme] = useState<Theme>(() => {
    const stored = read(KEY)
    return stored === 'light' || stored === 'dark' ? stored : 'system'
  })

  useEffect(() => {
    const system = darkSystem()
    const apply = () => {
      document.documentElement.dataset.theme = theme === 'system' ? (system?.matches ? 'dark' : 'light') : theme
    }
    apply()
    save(KEY, theme)
    system?.addEventListener('change', apply)
    return () => system?.removeEventListener('change', apply)
  }, [theme])

  return [theme, setTheme]
}
