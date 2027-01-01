/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

// In this browser for now; the server keeps them later.
const SETTINGS_KEY = 'ntrloc-settings'

/** Type colours kept as appearance.typeColors before they moved to display.types[name].color. */
function upgraded(settings) {
  const colors = settings.appearance?.typeColors
  if (!colors) return settings
  const { appearance: _, ...rest } = settings
  const types = { ...rest.display?.types }
  for (const [name, color] of Object.entries(colors)) types[name] = { color, ...types[name] }
  return { ...rest, display: { ...rest.display, types } }
}

/** This user's settings, as saved; {} when there are none or they can't be read. */
export function loadSettings() {
  try {
    const stored = JSON.parse(localStorage.getItem(SETTINGS_KEY))
    return stored && typeof stored === 'object' ? upgraded(stored) : {}
  } catch {
    return {}
  }
}

/** Keeps these settings; false if they couldn't be kept. */
export function saveSettings(settings) {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings))
    return true
  } catch {
    return false
  }
}
