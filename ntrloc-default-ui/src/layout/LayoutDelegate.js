/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/** The layout's own call to the server: the domain's display name (BrandingController). Null if it can't be had. */
async function getJson(path) {
  try {
    const res = await fetch(path, { credentials: 'same-origin', headers: { Accept: 'application/json' } })
    return res.ok ? await res.json() : null
  } catch {
    return null
  }
}

export const fetchBranding = () => getJson('/api/branding')
