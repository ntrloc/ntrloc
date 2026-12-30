/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * What a create node holds. tiles: { id, x, y, z } and either { kind: 'draft', typeName, values } (a new item) or
 * { kind: 'existing', item } (one already made, dropped in to link to). links: { id, from, name, to, values }, one per
 * link, from the tile whose perspective `name` is, to the other.
 */

/** A draft's own reference in the request; guidance names it "$" + this. */
export const refOf = (tile) => `t${tile.id}`

/** A typed-in value as the property's type takes it; blank is no value at all. */
function valueOf(text, type) {
  if (text === '' || text === null || text === undefined) return undefined
  if (type === 'INTEGER') return Number.parseInt(text, 10)
  if (type === 'DECIMAL') return Number.parseFloat(text)
  if (type === 'BOOLEAN') return text === true || text === 'true'
  return text
}

export function typedProperties(values, properties) {
  return Object.fromEntries(
    properties.map((p) => [p.name, valueOf(values[p.name], p.type)]).filter(([, v]) => v !== undefined && !Number.isNaN(v)),
  )
}

/** A tile's item type: a draft's chosen one (or none yet), an existing item's own. */
export const typeNameOf = (tile) => (tile.kind === 'draft' ? tile.typeName : tile.item.itemType)

export const typeOf = (schema, tile) => schema.items.find((t) => t.name === typeNameOf(tile))

/** Whether an item of this type may be at the far end of a link that takes `targets`: itself or a subtype of one. */
export function isA(schema, typeName, targets) {
  if (!targets?.length) return true
  const seen = new Set()
  for (let t = typeName; t && !seen.has(t); t = schema.items.find((i) => i.name === t)?.supertype) {
    if (targets.includes(t)) return true
    seen.add(t)
  }
  return false
}

/** Whether these two tiles are already linked through this link, from either end. */
export function alreadyLinked(schema, links, from, name, to) {
  const reverse = typeOf(schema, from)?.links?.[name]?.reverse
  return links.some((l) => (l.from === from.id && l.name === name && l.to === to.id) || (l.from === to.id && l.name === reverse && l.to === from.id))
}

/** The properties of a link through `name`, as seen from tile `from`. */
export const linkPropertiesOf = (schema, from, name) => typeOf(schema, from)?.links?.[name]?.properties ?? []

/**
 * The one mutation request a create node makes: each draft with a type chosen, and each link, between drafts or to
 * existing items, with the link's properties.
 */
export function createRequest(schema, tiles, links) {
  const byId = new Map(tiles.map((t) => [t.id, t]))
  const end = (tile) => (tile.kind === 'draft' ? { type: 'NEW', refId: refOf(tile) } : { type: 'EXISTING', itemId: tile.item.itemId })
  return {
    items: tiles
      .filter((t) => t.kind === 'draft' && t.typeName)
      .map((t) => ({ type: 'CREATE', refId: refOf(t), itemTypeName: t.typeName, properties: typedProperties(t.values, typeOf(schema, t).properties) })),
    itemLinks: links.map((l) => {
      const from = byId.get(l.from)
      return {
        type: 'CREATE',
        item: end(from),
        perspectiveName: l.name,
        target: end(byId.get(l.to)),
        properties: typedProperties(l.values, linkPropertiesOf(schema, from, l.name)),
      }
    }),
  }
}

/**
 * The request's requirements, by the draft they're about ("$" + its ref), then by what: property name, or "link:" + link
 * name; each a list of reasons.
 */
export function requirementsByDraft(validation) {
  const byDraft = {}
  for (const requirement of validation?.requirements ?? []) {
    const { item, property, link } = requirement.subject
    const key = link ? `link:${link}` : property
    if (!item || !key) continue
    const forDraft = (byDraft[item] ??= {})
    forDraft[key] = [...(forDraft[key] ?? []), ...(requirement.because ?? [])]
  }
  return byDraft
}
