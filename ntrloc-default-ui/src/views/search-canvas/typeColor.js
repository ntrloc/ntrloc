/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSettings } from '../../global/viewmodel/SettingsContext'

// Muted, distinct colours that keep white text readable.
export const PALETTE = ['#2e6b62', '#3f7a3a', '#6b4766', '#8a2a14', '#2f5a8a', '#8a6a1e', '#5a4a8a', '#7a3e52']

/** A type's automatic colour: the same for the same name, everywhere (FNV-1a of the name). */
export function automaticColor(typeName) {
  let hash = 2166136261
  for (const ch of typeName ?? '') {
    hash ^= ch.codePointAt(0)
    hash = Math.imul(hash, 16777619) >>> 0
  }
  return PALETTE[hash % PALETTE.length]
}

/** A type's colour: the one chosen for it in settings (display.types[name].color), else its automatic one. */
export function typeColor(typeName, settings) {
  const chosen = settings?.display?.types?.[typeName]?.color
  return /^#[0-9a-f]{6}$/i.test(chosen ?? '') ? chosen : automaticColor(typeName)
}

/** Text that reads on this colour (#rrggbb): dark on a light one, white otherwise. */
export function textOn(color) {
  const [r, g, b] = [1, 3, 5].map((i) => Number.parseInt(color.slice(i, i + 2), 16) / 255)
  const linear = (c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)
  const luminance = 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)
  return luminance > 0.4 ? '#111' : '#fff'
}

/** A type's header style, background and text, in these settings. */
export function typeStyleIn(settings, typeName) {
  const background = typeColor(typeName, settings)
  return { background, color: textOn(background) }
}

/** typeStyle(typeName): a type's header style, in this user's settings. */
export function useTypeStyle() {
  const { settings } = useSettings()
  return (typeName) => typeStyleIn(settings, typeName)
}
