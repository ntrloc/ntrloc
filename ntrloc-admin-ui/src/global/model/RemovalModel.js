/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useSyncExternalStore } from 'react'
import { addSchemaReloadHook } from './SchemaCache'
import { fetchSchemaRemovals } from '../delegate/SchemaDelegate'

/**
 * What's been removed from the schema (GET /api/admin/schema/removals), fetched on first use and again with every
 * schema reload, since a removal or a restore is a schema change.
 */
let snapshot = { status: 'idle', removals: [] }
const listeners = new Set()

function set(next) {
  snapshot = next
  listeners.forEach((listener) => listener())
}

function load() {
  return fetchSchemaRemovals()
    .then((removals) => set({ status: 'ready', removals }))
    .catch(() => set({ status: 'error', removals: snapshot.removals }))
}

addSchemaReloadHook(() => (snapshot.status === 'idle' ? Promise.resolve() : load()))

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/**
 * { status, removals }: each removal { removalId, element: { kind, id, name, parent }, restorable, at, by,
 * schemaRevision, alsoRemoved: [element], history: [{ status, at, actorName, schemaRevision }] }.
 */
export function useRemovals() {
  const current = useSyncExternalStore(subscribe, () => snapshot)
  useEffect(() => {
    if (snapshot.status !== 'idle') return
    set({ status: 'loading', removals: [] })
    void load()
  }, [])
  return current
}

/** How each kind of schema element is named to admins. */
export const KIND_LABELS = {
  'item-type': 'Item type',
  trait: 'Trait',
  link: 'Link type',
  perspective: 'Link perspective',
  'property-group': 'Property group',
  property: 'Property',
  'controlled-list': 'Controlled list',
  'state-machine': 'State machine',
  state: 'State',
  transition: 'Transition',
}
