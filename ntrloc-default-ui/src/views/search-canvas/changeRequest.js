/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * The pending change, as the canvas holds it. nodes: the canvas's nodes; those it concerns are drafts
 * ({ id, kind: 'draft', typeName, values }, new items) and item nodes ({ id, kind: 'item', item }, existing ones).
 * links: { id, from, name, to, values }, one per new link, from the node whose perspective `name` is, to the other.
 * edits: itemId to { itemType, values, original }, the changed properties of existing items. A draft's binaries:
 * binary link name to pending adds (binaryModel.newBinaryAdd). binaryAdds: itemId to { itemType, links: binary link name
 * to pending adds }, an existing item's. binaryChanges: linkId to { itemId, itemType, name, values, removed }, an
 * existing item's held binaries changed or detached. linkChanges: linkId
 * to { ownerType, name, ends, values, removed }, existing links changed or removed; `name` is the link as seen from an
 * item of type ownerType, `ends` the two items' ids. deletes: itemId to true, existing items to delete; while one is,
 * the rest of the change leaves it alone (its edits, and links to or from it, wait), its links going with it.
 */

import { leavesOf, multiValued, propertyTree, treeOf, withValueAt } from './propertyTree'

/** A draft's own reference in the request; guidance names it "$" + this. */
export const refOf = (node) => `t${node.id}`

/** One typed-in value as the property's type takes it; blank is no value at all. */
function scalarOf(text, type) {
  if (text === '' || text === null || text === undefined) return undefined
  if (type === 'INTEGER') return Number.parseInt(text, 10)
  if (type === 'DECIMAL') return Number.parseFloat(text)
  if (type === 'BOOLEAN') return text === true || text === 'true'
  return text
}

const usable = (v) => v !== undefined && !Number.isNaN(v)

/** A value as the property takes it: a list of them for a property holding several (none: no value at all). */
function valueOf(raw, property) {
  if (!multiValued(property)) return scalarOf(raw, property.type)
  const values = (Array.isArray(raw) ? raw : []).map((v) => scalarOf(v, property.type)).filter(usable)
  return values.length ? values : undefined
}

/**
 * Properties to write ({ path, property }, a tree's leaves; a link's top-level properties also do, named by `name`),
 * and values typed in for them by path: what a create takes, nested as the type's groups nest them.
 */
function typedProperties(values, leaves) {
  let typed = {}
  for (const leaf of leaves) {
    const path = leaf.path ?? leaf.name
    const v = valueOf(values[path], leaf.property ?? leaf)
    if (usable(v)) typed = withValueAt(typed, path, v)
  }
  return typed
}

/** An existing item's changed properties (values by path) as an update takes them, nested: one emptied is cleared (null). */
export function changedProperties(values, leaves) {
  let changed = {}
  for (const leaf of leaves) {
    const path = leaf.path ?? leaf.name
    if (!(path in values)) continue
    const v = valueOf(values[path], leaf.property ?? leaf)
    changed = withValueAt(changed, path, usable(v) ? v : null)
  }
  return changed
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
export function changeRequest(schema, { nodes, links, edits, linkChanges = {}, deletes = {}, binaryAdds = {}, binaryChanges = {} }) {
  const byId = new Map(nodes.map((n) => [n.id, n]))
  const deleted = (node) => node.kind === 'item' && deletes[node.item.itemId] === true
  const end = (node) => (node.kind === 'draft' ? { type: 'NEW', refId: refOf(node) } : { type: 'EXISTING', itemId: node.item.itemId })
  const updates = Object.entries(edits)
    .filter(([itemId]) => !deletes[itemId])
    .map(([itemId, edit]) => ({
      type: 'UPDATE',
      itemId,
      properties: changedProperties(edit.values, [
        ...Object.entries(edit.definitions ?? {}).map(([path, property]) => ({ path, property })),
        ...leavesOf(treeOf(schema.items.find((t) => t.name === edit.itemType))).filter((leaf) => !edit.definitions?.[leaf.path]),
      ]),
    }))
  return {
    items: [
      ...nodes
        .filter((n) => n.kind === 'draft' && n.typeName)
        .map((n) => ({ type: 'CREATE', refId: refOf(n), itemTypeName: n.typeName, properties: typedProperties(n.values, leavesOf(treeOf(typeOf(schema, n)))) })),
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
    binaryLinks: [
      ...pendingBinaries(nodes, binaryAdds, deletes).map(({ item, itemType, name, add }) => ({
        type: 'CREATE',
        item,
        perspectiveName: name,
        binary: add.file ? { type: 'FILE', name: add.file.name } : { type: 'ID', id: add.binary.binaryId },
        properties: typedProperties(add.values ?? {}, binaryLinkLeaves(schema, itemType, name)),
      })),
      ...Object.entries(binaryChanges)
        .filter(([, change]) => !deletes[change.itemId])
        .map(([linkId, change]) =>
          change.removed
            ? { type: 'DELETE', linkId }
            : { type: 'UPDATE', linkId, properties: changedProperties(change.values, binaryLinkLeaves(schema, change.itemType, change.name)) },
        ),
    ],
  }
}

/** A binary link's properties (as a type's binary links define them), as a tree's leaves. */
export const binaryLinkLeaves = (schema, itemType, name) => {
  const link = schema.items.find((t) => t.name === itemType)?.binaryLinks?.[name]
  return link ? leavesOf(propertyTree(link.properties, link.groups)) : []
}

/**
 * Every binary the change attaches, in the order the request lists them: drafts' (with a type chosen), then existing
 * items' (not being deleted). Each { item (the request's reference to it), itemType, name (the binary link), add }.
 */
export function pendingBinaries(nodes, binaryAdds = {}, deletes = {}) {
  const fromDrafts = nodes
    .filter((n) => n.kind === 'draft' && n.typeName)
    .flatMap((n) =>
      Object.entries(n.binaries ?? {}).flatMap(([name, adds]) => adds.map((add) => ({ item: { type: 'NEW', refId: refOf(n) }, itemType: n.typeName, name, add }))),
    )
  const fromItems = Object.entries(binaryAdds)
    .filter(([itemId]) => !deletes[itemId])
    .flatMap(([itemId, entry]) =>
      Object.entries(entry.links).flatMap(([name, adds]) => adds.map((add) => ({ item: { type: 'EXISTING', itemId }, itemType: entry.itemType, name, add }))),
    )
  return [...fromDrafts, ...fromItems]
}

/**
 * The ways out the server offers, by the item they're about (as requirementsByItem keys them): for each requirement
 * through a link, { link, ways }, a way being { kind, itemType }, such as linking an existing item of that type
 * (EXISTING) or deleting this one (DELETE).
 */
export function waysByItem(validation) {
  const byItem = {}
  for (const requirement of validation?.requirements ?? []) {
    const { item, link } = requirement.subject
    if (!item || !link || !requirement.ways?.length) continue
    byItem[item] ??= []
    byItem[item].push({ link, ways: requirement.ways })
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
