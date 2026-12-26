/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useState } from 'react'

/**
 * Must match index.html's own inline script, which applies whatever's stored here to <html>'s data-theme attribute
 * before first paint (see its own comment) -- this hook never needs to do that itself on mount, only react to further
 * toggling.
 */
const STORAGE_KEY = 'theme'

function systemPrefersDark() {
  return window.matchMedia('(prefers-color-scheme: dark)').matches
}

/**
 * The effective theme ('light' or 'dark') and a toggle, kept in data-theme and localStorage; once chosen, it overrides
 * the system's.
 */
export function useTheme() {
  const [theme, setTheme] = useState(
    () => document.documentElement.dataset.theme || (systemPrefersDark() ? 'dark' : 'light'),
  )

  const toggleTheme = useCallback(() => {
    setTheme((prev) => {
      const next = prev === 'dark' ? 'light' : 'dark'
      document.documentElement.dataset.theme = next
      localStorage.setItem(STORAGE_KEY, next)
      return next
    })
  }, [])

  return { theme, toggleTheme }
}
