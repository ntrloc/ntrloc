/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from './csrf'

/** The schema the signed-in user may search: item types, their properties and links. */
export async function fetchProjectionSchema() {
  const res = await fetch('/api/schema/projection', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(`Failed to load the schema (${res.status})`)
  return res.json()
}

/** A collection projection (POST /api/projection/collection): { items, totalCount, facetedCount, facets }. */
export async function fetchCollection(spec) {
  const res = await fetch('/api/projection/collection', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken() ?? '' },
    body: JSON.stringify(spec),
  })
  if (!res.ok) throw new Error(`Search failed (${res.status})`)
  return res.json()
}

/** One item with every direct link one hop out, and its display image. */
export async function fetchItem(itemTypeName, itemId) {
  const res = await fetch('/api/projection/item', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken() ?? '' },
    body: JSON.stringify({ itemTypeName, itemId, includeDisplayBinary: true }),
  })
  if (!res.ok) throw new Error(`Couldn't load the item (${res.status})`)
  return res.json()
}

async function postMutation(path, request) {
  return fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken() ?? '' },
    body: JSON.stringify(request),
  })
}

/** What a mutation request still needs before it can be made: { ready, requirements, problems }. Writes nothing. */
export async function validateMutation(request) {
  const res = await postMutation('/api/mutation/validate', request)
  if (!res.ok) throw new Error(`Couldn't check the request (${res.status})`)
  return res.json()
}

/** Makes a mutation request, all or nothing: { items, itemLinks, binaryLinks }, or the problems that stopped it. */
export async function submitMutation(request) {
  const res = await postMutation('/api/mutation', request)
  const body = await res.json().catch(() => ({}))
  if (!res.ok) throw Object.assign(new Error(`The request was refused (${res.status})`), { problems: body.errors ?? [] })
  return body
}
