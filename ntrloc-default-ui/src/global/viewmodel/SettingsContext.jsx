/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { createContext, useCallback, useContext, useMemo, useState } from 'react'
import { loadSettings, saveSettings } from '../delegate/SettingsDelegate'

const SettingsContext = createContext(null)

/** This user's settings (see SettingsView) and save(next), which keeps them and hands them to everything reading them. */
export function SettingsProvider({ children }) {
  const [settings, setSettings] = useState(loadSettings)
  const save = useCallback((next) => {
    const kept = saveSettings(next)
    setSettings(next)
    return kept
  }, [])
  const value = useMemo(() => ({ settings, save }), [settings, save])
  return <SettingsContext.Provider value={value}>{children}</SettingsContext.Provider>
}

export function useSettings() {
  return useContext(SettingsContext)
}
