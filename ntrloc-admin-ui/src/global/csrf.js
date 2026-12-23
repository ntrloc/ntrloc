// CSRF protection (SecurityConfig): every write this page makes to its own server carries the XSRF-TOKEN cookie's value
// as the X-XSRF-TOKEN header. Installed by main.jsx before anything renders, so every fetch -- the admin UI's own and any
// extension's -- sends it without knowing.
const UNSAFE = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

export function csrfToken() {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/)
  return match ? decodeURIComponent(match[1]) : null
}

export function installCsrfHeader() {
  const original = window.fetch
  window.fetch = (input, init = {}) => {
    const request = input instanceof Request ? input : null
    const method = (init.method ?? request?.method ?? 'GET').toUpperCase()
    const url = new URL(request ? request.url : String(input), window.location.href)
    const token = csrfToken()
    if (UNSAFE.has(method) && url.origin === window.location.origin && token) {
      const headers = new Headers(init.headers ?? request?.headers)
      headers.set('X-XSRF-TOKEN', token)
      init = { ...init, headers }
    }
    return original.call(window, input, init)
  }
}

// Signing out is a POST, so another site can't sign someone out by linking to it. It ends the session, and any identity
// provider's, where it has one.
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
