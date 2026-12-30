/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * The pending change, as the canvas holds it. nodes: the canvas's nodes; those it concerns are drafts
 * ({ id, kind: 'draft', typeName, values }, new items) and item nodes ({ id, kind: 'item', item }, existing ones).
 * links: { id, from, name, to, values }, one per new link, from the node whose perspective `name` is, to the other.
 * edits: itemId to { itemType, values, original }, the changed properties of existing items. A draft's binaries:
 * binary link name to [{ key, file, url }], files to attach, uploaded only when the change is saved. linkChanges: linkId
 * to { ownerType, name, ends, values, removed }, existing links changed or removed; `name` is the link as seen from an
 * item of type ownerType, `ends` the two items' ids. deletes: itemId to true, existing items to delete; while one is,
 * the rest of the change leaves it alone (its edits, and links to or from it, wait), its links going with it.
 */

/** A draft's own reference in the request; guidance names it "$" + this. */
export const refOf = (node) => `t${node.id}`

/** A typed-in value as the property's type takes it; blank is no value at all. */
function valueOf(text, type) {
  if (text === '' || text === null || text === undefined) return undefined
  if (type === 'INTEGER') return Number.parseInt(text, 10)
  if (type === 'DECIMAL') return Number.parseFloat(text)
  if (type === 'BOOLEAN') return text === true || text === 'true'
  return text
}

function typedProperties(values, properties) {
  return Object.fromEntries(
    properties.map((p) => [p.name, valueOf(values[p.name], p.type)]).filter(([, v]) => v !== undefined && !Number.isNaN(v)),
  )
}

/** An existing item's changed properties as an update takes them: one emptied is cleared (null). */
export function changedProperties(values, properties) {
  return Object.fromEntries(
    properties
      .filter((p) => p.name in values)
      .map((p) => {
        const v = valueOf(values[p.name], p.type)
        return [p.name, v === undefined || Number.isNaN(v) ? null : v]
      }),
  )
}

/** A node's item type: a draft's chosen one (or none yet), an existing item's own. */
export const typeNameOf = (node) => (node.kind === 'draft' ? node.typeName : node.item?.itemType)

export const typeOf = (schema, node) => schema.items.find((t) => t.name === typeNameOf(node))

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

/** Whether these two nodes are already linked through this link, from either end, in the pending change. */
export function alreadyLinked(schema, links, from, name, to) {
  const reverse = typeOf(schema, from)?.links?.[name]?.reverse
  return links.some((l) => (l.from === from.id && l.name === name && l.to === to.id) || (l.from === to.id && l.name === reverse && l.to === from.id))
}

/** The properties of a link through `name`, as seen from node `from`. */
export const linkPropertiesOf = (schema, from, name) => typeOf(schema, from)?.links?.[name]?.properties ?? []

/**
 * The one mutation request the pending change makes: each draft with a type chosen, each existing item's changed
 * properties, each new link, between drafts or to existing items, with the link's properties, each existing link's
 * changed properties or its removal, each item to delete, and each file a draft is to attach, as a file (by name) until
 * it's uploaded.
 */
export function changeRequest(schema, nodes, links, edits, linkChanges = {}, deletes = {}) {
  const byId = new Map(nodes.map((n) => [n.id, n]))
  const deleted = (node) => node.kind === 'item' && deletes[node.item.itemId] === true
  const end = (node) => (node.kind === 'draft' ? { type: 'NEW', refId: refOf(node) } : { type: 'EXISTING', itemId: node.item.itemId })
  const updates = Object.entries(edits)
    .filter(([itemId]) => !deletes[itemId])
    .map(([itemId, edit]) => ({
      type: 'UPDATE',
      itemId,
      properties: changedProperties(edit.values, schema.items.find((t) => t.name === edit.itemType)?.properties ?? []),
    }))
  return {
    items: [
      ...nodes
        .filter((n) => n.kind === 'draft' && n.typeName)
        .map((n) => ({ type: 'CREATE', refId: refOf(n), itemTypeName: n.typeName, properties: typedProperties(n.values, typeOf(schema, n).properties) })),
      ...updates,
      ...Object.keys(deletes).map((itemId) => ({ type: 'DELETE', itemId })),
    ],
    itemLinks: [
      ...links
        .filter((l) => byId.has(l.from) && byId.has(l.to) && !deleted(byId.get(l.from)) && !deleted(byId.get(l.to)))
        .map((l) => {
          const from = byId.get(l.from)
          return {
            type: 'CREATE',
            item: end(from),
            perspectiveName: l.name,
            target: end(byId.get(l.to)),
            properties: typedProperties(l.values, linkPropertiesOf(schema, from, l.name)),
          }
        }),
      ...Object.entries(linkChanges)
        .filter(([, change]) => !change.ends.some((id) => deletes[id]))
        .map(([linkId, change]) =>
          change.removed
            ? { type: 'DELETE', linkId }
            : {
                type: 'UPDATE',
                linkId,
                properties: changedProperties(change.values, schema.items.find((t) => t.name === change.ownerType)?.links?.[change.name]?.properties ?? []),
              },
        ),
    ],
    binaryLinks: filesToAttach(nodes).map(({ node, name, file }) => ({
      type: 'CREATE',
      item: { type: 'NEW', refId: refOf(node) },
      perspectiveName: name,
      binary: { type: 'FILE', name: file.name },
      properties: {},
    })),
  }
}

/** Every file a draft (with its type chosen) is to attach: { node, name, file }. */
export const filesToAttach = (nodes) =>
  nodes
    .filter((n) => n.kind === 'draft' && n.typeName)
    .flatMap((n) => Object.entries(n.binaries ?? {}).flatMap(([name, files]) => files.map((f) => ({ node: n, name, file: f.file }))))

/**
 * The ways out the server offers, by the item they're about (as requirementsByItem keys them): for each requirement
 * through a link, { link, ways }, a way being { kind, itemType }, such as linking an existing item of that type
 * (EXISTING) or deleting this one (DELETE).
 */
export function waysByItem(validation) {
  const byItem = {}
  for (const requirement of validation?.requirements ?? []) {
    const { item, link } = requirement.subject
    if (item && link && requirement.ways?.length) (byItem[item] ??= []).push({ link, ways: requirement.ways })
  }
  return byItem
}

/**
 * The request's requirements, by the item they're about (a draft as "$" + its ref, an existing item by its id), then by
 * what: property name, or "link:" + link name; each a list of reasons.
 */
export function requirementsByItem(validation) {
  const byItem = {}
  for (const requirement of validation?.requirements ?? []) {
    const { item, property, link } = requirement.subject
    const key = link ? `link:${link}` : property
    if (!item || !key) continue
    const forItem = (byItem[item] ??= {})
    forItem[key] = [...(forItem[key] ?? []), ...(requirement.because ?? [])]
  }
  return byItem
}
