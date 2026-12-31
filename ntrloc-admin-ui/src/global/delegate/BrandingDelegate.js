/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/** Which system this is and the environment it runs in: { name, environment }. */
export async function fetchBranding() {
  const res = await fetch('/api/branding', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`Failed to load the system's name (${res.status})`)
  return res.json()
}
