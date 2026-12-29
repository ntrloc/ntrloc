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
