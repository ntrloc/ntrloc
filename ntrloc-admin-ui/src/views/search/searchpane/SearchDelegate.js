/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Owns the calls to the projection API -- what the Search view shows the user is really a
// collection or single-item projection over the graph, not a distinct "search" concept on the
// backend. In a draft, projections read live's items with the user's draft grants. Projections and
// mutations run on behalf of the user an admin is acting for, if any (actingFor).
import { sandboxAddress } from '../../../global/delegate/draftAddress'
import { onBehalfOfHeaders } from '../../../global/viewmodel/actingFor'

const projectionAddress = (draftId) => (draftId ? sandboxAddress(draftId, 'projection') : '/api/projection')

export async function fetchCollectionProjection(draftId, spec) {
  return postProjection(`${projectionAddress(draftId)}/collection`, spec)
}

/**
 * Unlike fetchCollectionProjection, a 404 here is a real, expected outcome (the item was deleted, or the caller can no
 * longer read it) -- returned as null rather than thrown, so callers don't need to special-case an HTTP status out of a
 * generic error path.
 */
export async function fetchItemProjection(draftId, spec) {
  const res = await fetch(`${projectionAddress(draftId)}/item`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', ...onBehalfOfHeaders() },
    body: JSON.stringify(spec),
  })
  if (res.status === 404) return null
  if (!res.ok) throw new Error(`Failed to run item projection (${res.status})`)
  return res.json()
}

/**
 * A DELETE mutation, same POST /api/mutation endpoint create/update use (MutationRequestProcessor dispatches on each
 * item's own "type").
 */
export async function deleteItem(itemId) {
  const res = await fetch('/api/mutation', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', ...onBehalfOfHeaders() },
    body: JSON.stringify({ items: [{ type: 'DELETE', itemId }], itemLinks: [] }),
  })
  if (!res.ok) throw new Error(`Failed to delete item (${res.status})`)
  return res.json()
}

/** A file stored as a binary, for a binary link to attach: resolves to its id. */
export async function uploadBinary(file) {
  const body = new FormData()
  body.append('file', file, file.name)
  const res = await fetch('/api/binary/upload', { method: 'POST', credentials: 'same-origin', headers: onBehalfOfHeaders(), body })
  if (!res.ok) throw new Error(`Failed to upload ${file.name} (${res.status})`)
  return (await res.json()).id
}

/** Several items deleted in one request: all or none. */
export async function deleteItems(itemIds) {
  const res = await fetch('/api/mutation', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', ...onBehalfOfHeaders() },
    body: JSON.stringify({ items: itemIds.map((itemId) => ({ type: 'DELETE', itemId })), itemLinks: [] }),
  })
  if (!res.ok) throw new Error(`Failed to delete (${res.status})`)
  return res.json()
}

/**
 * An admin's request to recalculate an item's categories: its type's pipelines decide again from the item as it is now.
 * Always as the admin, never on anyone's behalf. Resolves to { added, removed }, by name.
 */
export async function recalculateCategories(itemId) {
  const res = await fetch(`/api/admin/items/${itemId}/categories/recalculate`, {
    method: 'POST',
    credentials: 'same-origin',
  })
  if (!res.ok) throw new Error(`Failed to recalculate categories (${res.status})`)
  return res.json()
}

/**
 * Any mutation request ({ items, itemLinks }), sent as one: { ok: true, response } once applied, or { ok: false, errors
 * } when the server refuses it (a missing required property, a role that doesn't allow it, ...).
 */
export async function sendMutation(request) {
  const res = await fetch('/api/mutation', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', ...onBehalfOfHeaders() },
    body: JSON.stringify(request),
  })
  if (res.status === 400 || res.status === 403) {
    const body = await res.json().catch(() => ({}))
    return { ok: false, errors: body.errors ?? [{ path: '', message: body.message ?? `Refused (${res.status})` }] }
  }
  if (!res.ok) throw new Error(`Failed to save (${res.status})`)
  return { ok: true, response: await res.json() }
}

/**
 * The same request, checked and not executed (POST /api/mutation/validate): { ready, requirements, problems, warnings }
 * -- what it still needs, each a subject in the request and a predicate it must meet, with the ways to meet it; and
 * what the user won't see once it's saved.
 */
export async function validateMutation(request) {
  const res = await fetch('/api/mutation/validate', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', ...onBehalfOfHeaders() },
    body: JSON.stringify(request),
  })
  if (!res.ok) throw new Error(`Failed to check the changes (${res.status})`)
  return res.json()
}

async function postProjection(url, spec) {
  const res = await fetch(url, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', ...onBehalfOfHeaders() },
    body: JSON.stringify(spec),
  })
  if (!res.ok) throw new Error(`Failed to run projection (${res.status})`)
  return res.json()
}

/**
 * The binaries the user could attach through an item type's binary link ({ itemTypeName, binaryLink, offset, limit }):
 * those items already hold where the user may see them, and their own uploads, of the type the link accepts, newest
 * first. Resolves to { binaries, more }, `more` saying older ones follow.
 */
export async function fetchAttachableBinaries(spec) {
  return postProjection('/api/projection/binary/attachable', spec)
}

/**
 * The items holding a binary, as far as the caller may see: { items: [{ itemId, itemType, displayLabel, binaryLink,
 * linkId }], totalCount }.
 */
export async function fetchLinkedItems(spec) {
  return postProjection('/api/projection/binary/linked-items', spec)
}
