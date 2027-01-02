/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * CSRF protection (SecurityConfig): a form posted to this page's own server carries the CSRF cookie's value as its
 * _csrf field, and a write with fetch as the X-XSRF-TOKEN header.
 */
let cookieName = null

/**
 * Learns this system's CSRF cookie name (BrandingController): each system on a host has its own. Once, before the UI
 * renders. Signed out (as under a dev server, which serves the page without asking) there's nothing to write yet, so
 * the UI renders anyway.
 */
export async function loadCsrfCookieName() {
  try {
    const res = await fetch('/api/branding', { credentials: 'same-origin' })
    if (res.ok) cookieName = (await res.json()).csrfCookie
  } catch {
    cookieName = null
  }
}

export function csrfToken() {
  if (!cookieName) return null
  const prefix = `${cookieName}=`
  const cookie = document.cookie.split('; ').find((c) => c.startsWith(prefix))
  return cookie ? decodeURIComponent(cookie.slice(prefix.length)) : null
}
