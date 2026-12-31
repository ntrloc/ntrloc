/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSchemaSnapshot } from './SchemaCache'
import { toPropertyTree } from './propertyTreeShaping'

function toItemTypes(adminSchema) {
  return adminSchema.items.map((item) => ({
    id: item.id,
    name: item.name,
    abstractType: item.abstractType,
  }))
}

function toItemTypeDetail(adminSchema, itemTypeId) {
  const item = adminSchema.items.find((it) => it.id === itemTypeId)
  if (!item) return null
  // supertypeId is just an id on the wire -- resolved to {id, name} here so a consumer never needs
  // its own copy of "look up an item type by id" just to show/link to the parent.
  const supertype = item.supertypeId ? adminSchema.items.find((it) => it.id === item.supertypeId) : null
  return {
    id: item.id,
    name: item.name,
    description: item.description,
    abstractType: item.abstractType,
    displayLabelPattern: item.displayLabelPattern,
    // Which binary link shows an item of this type (a canvas node's thumbnail): one of its own or inherited binary
    // links holding at most one binary (displayBinaryLinks), or null for none.
    displayBinaryPerspectiveId: item.displayBinaryPerspectiveId ?? null,
    displayBinaryLinks: Object.entries(item.binaryLinks ?? {})
      .filter(([, perspective]) => perspective.maxCardinality === 1)
      .map(([name, perspective]) => ({ id: perspective.id, name })),
    supertype: supertype ? { id: supertype.id, name: supertype.name } : null,
    traits: item.traits.map((trait) => ({ id: trait.id, name: trait.name })),
  }
}

/**
 * Every item type that could become this one's parent: anything but itself and its own descendants, either of which
 * would make a supertype cycle (the server rejects those too).
 */
function supertypeCandidates(adminSchema, itemTypeId) {
  const byId = new Map(adminSchema.items.map((item) => [item.id, item]))
  function descendsFromSelf(item) {
    for (let current = item; current; current = byId.get(current.supertypeId)) {
      if (current.id === itemTypeId) return true
    }
    return false
  }
  return adminSchema.items
    .filter((item) => !descendsFromSelf(item))
    .map((item) => ({ id: item.id, name: item.name }))
    .sort((a, b) => a.name.localeCompare(b.name))
}

function toItemTypePropertyTree(adminSchema, itemTypeId) {
  const item = adminSchema.items.find((it) => it.id === itemTypeId)
  return item ? toPropertyTree(item, adminSchema) : { properties: [], groups: [] }
}

export function useItemTypeModel() {
  const schema = useSchemaSnapshot()
  return {
    getItemTypes: () => (schema ? toItemTypes(schema) : []),
    getItemType: (itemTypeId) => (schema ? toItemTypeDetail(schema, itemTypeId) : null),
    getSupertypeCandidates: (itemTypeId) => (schema ? supertypeCandidates(schema, itemTypeId) : []),
    getItemTypePropertyTree: (itemTypeId) =>
      schema ? toItemTypePropertyTree(schema, itemTypeId) : { properties: [], groups: [] },
  }
}
