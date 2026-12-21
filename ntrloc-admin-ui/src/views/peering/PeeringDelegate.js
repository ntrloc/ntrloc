// Owns every call to the peering admin API (PeeringAdminController) -- every other layer works with plain data.
const BASE = '/api/admin/peering'

async function call(path, options = {}) {
  const res = await fetch(BASE + path, {
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    ...options,
  })
  if (!res.ok) {
    const body = await res.json().catch(() => null)
    throw new Error(body?.message || `Peering request failed (${res.status})`)
  }
  return res.status === 204 ? null : res.json()
}

export const fetchOverview = () => call('')
// Whether this domain has peering on: its admin API is there only when it is.
// Only its own answer counts: a redirect to sign-in, or the app page served for unknown paths, isn't peering.
export const fetchInstalled = () =>
  fetch(BASE + '/self', { credentials: 'same-origin', headers: { Accept: 'application/json' } })
    .then((res) => (res.ok && res.headers.get('Content-Type')?.includes('json') ? res.json() : null))
    .then((self) => typeof self?.name === 'string')
    .catch(() => false)
export const requestRelationship = (url, lookups, lends) =>
  call('/outbound', { method: 'POST', body: JSON.stringify({ url, lookups, lends }) })
export const proposeChange = (id, lends) => call(`/outbound/${id}/change`, { method: 'POST', body: JSON.stringify({ lends }) })
export const decideChange = (id, decision) => call(`/inbound/${id}/change/${decision}`, { method: 'POST' })
export const checkRelationship = (id) => call(`/outbound/${id}/check`, { method: 'POST' })
export const decideRelationship = (id, decision) => call(`/inbound/${id}/${decision}`, { method: 'POST' })
// What another domain says of itself (its name, whether it can hold copies), or null if it can't be reached or doesn't say.
export const fetchAbout = (url) => call(`/about?url=${encodeURIComponent(url)}`).catch(() => null)
export const fetchRevocationPreview = (id) => call(`/inbound/${id}/revocation`)
// Peering down here for maintenance: until (an ISO instant, or null if not known) and a note, both told to peers.
export const beginMaintenance = (until, note) => call('/maintenance', { method: 'POST', body: JSON.stringify({ until, note }) })
export const endMaintenance = () => call('/maintenance', { method: 'DELETE' })
