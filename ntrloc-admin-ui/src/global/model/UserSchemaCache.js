import { useEffect, useSyncExternalStore } from 'react'
import { onAccessChanged, onSchemaChanged } from '../delegate/ClusterEventDelegate'
import { onActingForChanged, onBehalfOfHeaders } from '../viewmodel/actingFor'

// The user schema (GET /api/schema): the schema as the user acted for -- or the admin themselves --
// sees it, by name, with what they may set when creating. What a user sees and does (Search,
// Inventory) is built on it; schema management uses the admin schema (SchemaCache). Reloaded when the
// schema or anyone's access changes, and when the user acted for changes.
let cached = null
let status = 'loading' // 'loading' | 'ready' | 'error'
let started = false
let latest = 0
const listeners = new Set()

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

async function fetchUserSchema() {
  const res = await fetch('/api/schema', { credentials: 'same-origin', headers: onBehalfOfHeaders() })
  if (!res.ok) throw new Error(`Failed to fetch the schema (${res.status})`)
  return res.json()
}

// Only the latest load lands, so a slow one can't overwrite a newer schema (or another user's).
function load() {
  started = true
  const thisLoad = ++latest
  return fetchUserSchema()
    .then((schema) => {
      if (thisLoad !== latest) return
      cached = schema
      status = 'ready'
      notify()
    })
    .catch((error) => {
      if (thisLoad !== latest) return
      if (cached === null) {
        status = 'error'
        notify()
      } else {
        console.error('Failed to reload the user schema', error)
      }
    })
}

function reloadIfStarted() {
  if (started) void load()
}

const unsubscribers = [
  onSchemaChanged(reloadIfStarted),
  onAccessChanged(reloadIfStarted),
  onActingForChanged(reloadIfStarted),
]
if (import.meta.hot) import.meta.hot.dispose(() => unsubscribers.forEach((unsubscribe) => unsubscribe()))

export function useUserSchemaSnapshot() {
  const snapshot = useSyncExternalStore(subscribe, () => cached)
  useEffect(() => {
    if (!started) void load()
  }, [])
  return snapshot
}

export function useUserSchemaStatus() {
  const snapshot = useSyncExternalStore(subscribe, () => status)
  useEffect(() => {
    if (!started) void load()
  }, [])
  return snapshot
}
