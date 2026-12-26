/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useSyncExternalStore } from 'react'
import { onAccessChanged, onChangesetChanged, onSchemaChanged } from '../delegate/ClusterEventDelegate'
import { sandboxAddress } from '../delegate/draftAddress'
import { onActingForChanged, onBehalfOfHeaders } from '../viewmodel/actingFor'

// The user schema (or a sandbox's): what the user acted for, or the admin, can read and create, by name, cached as {
// projection, create }. Search and Inventory build on it. Reloaded when the schema or access changes, the user acted
// for changes, or the tab's sandbox or its changeset does.
let cached = null
let status = 'loading' // 'loading' | 'ready' | 'error'
let started = false
let latest = 0
const listeners = new Set()
/** Where the schema is read: { sandboxId, changesetId } while the tab is in a sandbox, null in live. */
let where = null

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

async function fetchSchemaPart(part) {
  const address = where ? sandboxAddress(where.sandboxId, `schema/${part}`) : `/api/schema/${part}`
  const res = await fetch(address, { credentials: 'same-origin', headers: onBehalfOfHeaders() })
  if (!res.ok) throw new Error(`Failed to fetch the ${part} schema (${res.status})`)
  return res.json()
}

async function fetchUserSchema() {
  const [projection, create] = await Promise.all([fetchSchemaPart('projection'), fetchSchemaPart('create')])
  return { projection, create }
}

/** Only the latest load lands, so a slow one can't overwrite a newer schema (or another user's). */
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

/** The sandbox the tab is in, and the changeset attached to it (either null); reloads the schema when they change. */
export function setUserSchemaSandbox(sandboxId, changesetId) {
  const next = sandboxId ? { sandboxId, changesetId: changesetId ?? null } : null
  if (next?.sandboxId === where?.sandboxId && next?.changesetId === where?.changesetId) return
  where = next
  reloadIfStarted()
}

const unsubscribers = [
  onSchemaChanged(reloadIfStarted),
  onAccessChanged(reloadIfStarted),
  onActingForChanged(reloadIfStarted),
  // The sandbox's changeset changed (its roles, groups): what its users see may have too.
  onChangesetChanged((change) => {
    if (where?.changesetId && (change === null || change.changesetId === where.changesetId)) reloadIfStarted()
  }),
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
