/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useSyncExternalStore } from 'react'
import { fetchAdminSchema } from '../delegate/SchemaDelegate'
import { onSchemaChanged } from '../delegate/ClusterEventDelegate'
import { logInfo } from '../log'

// The admin schema, fetched once, cached, shared by every schema model, and reloaded on a schemaChanged event, so all
// of them update together. The only code that knows GET /api/admin/schema or the event exists.

// Carried across a Vite hot update (see the dispose handler below), so a mounted view doesn't stay loading.
let cachedSchema = import.meta.hot?.data?.cachedSchema ?? null
let status = import.meta.hot?.data?.status ?? 'loading' // 'loading' | 'ready' | 'error'
let hasStartedLoading = import.meta.hot?.data?.hasStartedLoading ?? false
const listeners = new Set()
let latestLoad = 0
let latestLoading = Promise.resolve()
/**
 * Refreshes of data kept beside the schema (a controlled list's values), run with every reload so they land together
 * with it.
 */
const reloadHooks = new Set()

export function addSchemaReloadHook(hook) {
  reloadHooks.add(hook)
}

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function getStatusSnapshot() {
  return status
}

/**
 * The schema itself: a new object whenever it's reloaded, so its identity says it changed. status stays 'ready' through
 * a reload, so it can't.
 */
function getSchemaSnapshot() {
  return cachedSchema
}

/** `reason` is only for the log: what this load is responding to. */
function load(reason) {
  hasStartedLoading = true
  // Only the first fetch shows 'loading'; a reload keeps showing the old schema, so open views aren't torn down.
  const isInitialLoad = cachedSchema === null
  if (isInitialLoad) {
    status = 'loading'
    notify()
  }
  // Loads can overlap (a schemaChanged arriving mid-fetch); only the most recently started one may
  // land, so a slow older response can't overwrite a newer schema. An older one finishes only when
  // that newer one has: whoever awaits a reload (e.g. after a save) then sees a schema at least as
  // new as the one they asked for.
  const thisLoad = ++latestLoad
  logInfo(`Schema load #${thisLoad} started (${reason})`)
  const loading = Promise.all([fetchAdminSchema(), ...(isInitialLoad ? [] : [...reloadHooks].map((hook) => hook()))])
    .then(([schema]) => {
      if (thisLoad !== latestLoad) {
        logInfo(`Schema load #${thisLoad} superseded by #${latestLoad}`)
        return latestLoading
      }
      logInfo(`Schema load #${thisLoad} applied: ${schemaSize(schema)}`)
      cachedSchema = schema
      status = 'ready'
      notify()
    })
    .catch((error) => {
      if (thisLoad !== latestLoad) return latestLoading
      if (isInitialLoad) {
        status = 'error'
        notify()
      } else {
        console.error('Failed to reload schema', error)
      }
    })
  latestLoading = loading
  return loading
}

export function reload(reason = 'requested') {
  return load(reason)
}

/** `data` is null when the event stream (re)connected rather than delivering an event. */
const unsubscribeFromSchemaChanged = onSchemaChanged((data) => {
  void reload(data === null ? 'event stream connected' : 'schemaChanged event')
})

const schemaSize = (schema) =>
  `${schema.items?.length ?? 0} item types, ${schema.traits?.length ?? 0} traits, ${schema.controlledLists?.length ?? 0} controlled lists`

// Dev only: on a hot update, drops the old event listener and hands the state on to the new module.
if (import.meta.hot) {
  import.meta.hot.dispose((data) => {
    unsubscribeFromSchemaChanged()
    data.cachedSchema = cachedSchema
    data.status = status
    data.hasStartedLoading = hasStartedLoading
  })
}

function ensureLoadStarted() {
  if (!hasStartedLoading) void load('first use')
}

/**
 * For a consumer that only needs to know whether the schema is loaded (e.g. to show a loading/error state) without
 * needing any shaped data itself -- SchemaView, and every schema section's own list ViewModel, call this directly
 * rather than going through any one concept's Model.
 */
export function useSchemaStatus() {
  const status = useSyncExternalStore(subscribe, getStatusSnapshot)
  useEffect(() => {
    ensureLoadStarted()
  }, [])
  return status
}

/**
 * The raw schema snapshot every per-concept Model's own hook builds its shaped getters on top of -- not meant to be
 * used directly by a View or ViewModel. See ItemTypeModel/TraitModel/LinkModel/ ControlledListModel/StateMachineModel
 * instead.
 */
export function useSchemaSnapshot() {
  const schema = useSyncExternalStore(subscribe, getSchemaSnapshot)
  useEffect(() => {
    ensureLoadStarted()
  }, [])
  return schema
}

/** Escape hatch for ad-hoc/debugging use -- real features should use one of the shaped Models above, not this. */
export function getRawSchema() {
  return cachedSchema
}
