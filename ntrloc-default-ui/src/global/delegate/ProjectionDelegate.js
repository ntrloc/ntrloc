/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from '../csrf'

async function post(path, body) {
  return fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken() ?? '' },
    body: JSON.stringify(body),
  })
}

/** A collection projection (POST /api/projection/collection): { items, totalCount, facetedCount, facets }. */
export async function fetchCollection(spec) {
  const res = await post('/api/projection/collection', spec)
  if (!res.ok) throw new Error(`Search failed (${res.status})`)
  return res.json()
}

/** One item with every direct link one hop out, and its display image. */
export async function fetchItem(itemTypeName, itemId) {
  const res = await post('/api/projection/item', { itemTypeName, itemId, includeDisplayBinary: true })
  if (!res.ok) throw new Error(`Couldn't load the item (${res.status})`)
  return res.json()
}
