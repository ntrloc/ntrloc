/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * CSRF protection (SecurityConfig): every write this page makes to its own server carries the CSRF cookie's value as
 * the X-XSRF-TOKEN header. Installed by main.jsx before anything renders, so every fetch -- the admin UI's own and
 * any extension's -- sends it without knowing.
 */
const UNSAFE = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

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

/** What fetch was asked for, as a URL string: a Request's, a URL's, or the string given. */
function urlOf(input) {
  if (input instanceof Request) return input.url
  if (input instanceof URL) return input.href
  return input
}

export function installCsrfHeader() {
  const original = window.fetch
  window.fetch = (input, init = {}) => {
    const request = input instanceof Request ? input : null
    const method = (init.method ?? request?.method ?? 'GET').toUpperCase()
    const url = new URL(urlOf(input), window.location.href)
    const token = csrfToken()
    if (UNSAFE.has(method) && url.origin === window.location.origin && token) {
      const headers = new Headers(init.headers ?? request?.headers)
      headers.set('X-XSRF-TOKEN', token)
      init = { ...init, headers }
    }
    return original.call(window, input, init)
  }
}

/**
 * Signing out is a POST, so another site can't sign someone out by linking to it. It ends the session, and any identity
 * provider's, where it has one.
 */
export function signOut() {
  const form = document.createElement('form')
  form.method = 'post'
  form.action = '/logout'
  const field = document.createElement('input')
  field.type = 'hidden'
  field.name = '_csrf'
  field.value = csrfToken() ?? ''
  form.appendChild(field)
  document.body.appendChild(form)
  form.submit()
}
