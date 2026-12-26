/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * The layout's calls to the server: the domain's display name (BrandingController) and who's signed in
 * (AccountController). Null if either can't be had.
 */
async function getJson(path) {
  try {
    const res = await fetch(path, { credentials: 'same-origin', headers: { Accept: 'application/json' } })
    return res.ok ? await res.json() : null
  } catch {
    return null
  }
}

export const fetchBranding = () => getJson('/api/branding')
export const fetchMe = () => getJson('/api/account/me')
