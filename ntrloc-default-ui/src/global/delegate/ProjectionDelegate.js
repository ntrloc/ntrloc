/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from '../csrf'
import { onBehalfOfHeaders } from '../viewmodel/actingFor'
import { workspaceAddress } from './WorkspaceDelegate'

async function post(path, body) {
  return fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken() ?? '', ...onBehalfOfHeaders() },
    body: JSON.stringify(body),
  })
}

/** A collection projection, in live or a sandbox: { items, totalCount, facetedCount, facets }. */
export async function fetchCollection(spec, sandboxId = null) {
  const res = await post(workspaceAddress(sandboxId, 'projection/collection'), spec)
  if (!res.ok) throw new Error(`Search failed (${res.status})`)
  return res.json()
}

/**
 * One item, its states, and its display image, in live or a sandbox; null when it isn't there (or the user can't read it
 * there). With every direct link and binary link one hop out, or given links / binaries (names), only those; given
 * counts, with how many of each link and binary link it has (aggregates.linkCounts and .binaryCounts, by name).
 */
export async function fetchItem(itemTypeName, itemId, sandboxId = null, { links, binaries, counts = false } = {}) {
  const spec = { itemTypeName, itemId, includeDisplayBinary: true, includeStates: true }
  const only = (names) => Object.fromEntries(names.map((name) => [name, {}]))
  if (links) spec.links = only(links)
  if (binaries) spec.binaries = only(binaries)
  if (counts) spec.aggregates = { linkCounts: { type: 'GROUPED_LINK_COUNT' }, binaryCounts: { type: 'GROUPED_BINARY_LINK_COUNT' } }
  const res = await post(workspaceAddress(sandboxId, 'projection/item'), spec)
  if (res.status === 404) return null
  if (!res.ok) throw new Error(`Couldn't load the item (${res.status})`)
  return res.json()
}

/**
 * The binaries linked to a binary, read through the path it was reached by: the item holding it, the binary link, then
 * the links between binaries followed from there (hops). names: the binary's links to follow. Resolves to
 * { [name]: [{ linkId, properties, binary }] }, or {} once the path leads nowhere.
 */
export async function fetchLinkedBinaries(path, binaryId, names, sandboxId = null) {
  const follow = (hops) => ({ links: hops.length === 0 ? Object.fromEntries(names.map((n) => [n, {}])) : { [hops[0]]: follow(hops.slice(1)) } })
  const spec = { itemTypeName: path.itemType, itemId: path.itemId, links: {}, properties: [], binaries: { [path.binaryLink]: follow(path.hops) } }
  const res = await post(workspaceAddress(sandboxId, 'projection/item'), spec)
  if (res.status === 404) return {}
  if (!res.ok) throw new Error(`Couldn't load the binaries linked to it (${res.status})`)
  let reached = (await res.json()).binaries?.[path.binaryLink] ?? []
  for (const hop of path.hops) reached = reached.flatMap((b) => (b.links?.[hop] ?? []).map((l) => l.binary))
  return reached.find((b) => b.binaryId === binaryId)?.links ?? {}
}

/**
 * Stored binaries the signed-in user could attach through an item type's binary link, newest first: { binaries, more }.
 * spec: { itemTypeName, binaryLink, offset, limit }.
 */
export async function fetchAttachableBinaries(spec) {
  const res = await post('/api/projection/binary/attachable', spec)
  if (!res.ok) throw new Error(`Couldn't load stored binaries (${res.status})`)
  return res.json()
}

/**
 * The items holding a binary, as far as the signed-in user may see: { items: [{ itemId, itemType, displayLabel,
 * binaryLink, linkId }], totalCount }. spec: { binaryId, offset, limit }.
 */
export async function fetchLinkedItems(spec) {
  const res = await post('/api/projection/binary/linked-items', spec)
  if (!res.ok) throw new Error(`Couldn't load the items holding it (${res.status})`)
  return res.json()
}
