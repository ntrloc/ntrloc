/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

// Muted, distinct colours that keep white text readable.
const PALETTE = ['#2e6b62', '#3f7a3a', '#6b4766', '#8a2a14', '#2f5a8a', '#8a6a1e', '#5a4a8a', '#7a3e52']

/** An item type's colour: the same for the same name, everywhere (FNV-1a of the name). */
export function typeColor(typeName) {
  let hash = 2166136261
  for (const ch of typeName ?? '') {
    hash ^= ch.codePointAt(0)
    hash = Math.imul(hash, 16777619) >>> 0
  }
  return PALETTE[hash % PALETTE.length]
}
