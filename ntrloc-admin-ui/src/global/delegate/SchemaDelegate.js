/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { logInfo } from '../log'

/** Owns every call to the schema API -- every other layer works with plain data, never fetch. */
export async function fetchAdminSchema() {
  const res = await fetch('/api/admin/schema', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`Failed to fetch schema (${res.status})`)
  return res.json()
}

/**
 * The server refused a batch because something it expected (see EXPECT_ITEM) no longer holds -- someone else changed
 * the schema first.
 */
export class SchemaConflictError extends Error {}

/** One batch of schema mutations, applied by the server all-or-nothing. */
export async function applySchemaMutations(mutations) {
  logInfo(`Saving schema: ${mutations.map((mutation) => mutation.type).join(', ')}`)
  const res = await fetch('/api/admin/schema/mutations', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(mutations),
  })
  if (!res.ok) {
    const body = await res.json().catch(() => null)
    const message = body?.message || `Failed to save schema changes (${res.status})`
    logInfo(`Schema save refused (${res.status}): ${message}`)
    throw res.status === 409 ? new SchemaConflictError(message) : new Error(message)
  }
  logInfo(`Schema saved (${res.status})`)
}

/** Each removal from the schema not restored since, with what it took along and its element's history. */
export async function fetchSchemaRemovals() {
  const res = await fetch('/api/admin/schema/removals', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`Failed to fetch removals (${res.status})`)
  return res.json()
}

/**
 * What a binary link can accept: every binary type and binary trait, each { name, kind: 'TYPE' | 'TRAIT', description
 * }.
 */
export async function fetchAcceptableBinaries() {
  const res = await fetch('/api/admin/binary-schema/acceptable', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`Failed to fetch binary types (${res.status})`)
  return res.json()
}

/**
 * The binary links binaries of a binary type have, by name: each { name, description, target, max }, `target` the
 * binary type or trait at the other end.
 */
export async function fetchBinaryTypePerspectives(binaryTypeName) {
  const res = await fetch(`/api/admin/binary-schema/types/${encodeURIComponent(binaryTypeName)}/perspectives`, {
    credentials: 'same-origin',
  })
  if (!res.ok) throw new Error(`Failed to fetch the binary links of ${binaryTypeName} (${res.status})`)
  return res.json()
}
