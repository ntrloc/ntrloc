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

/** Abstract item types exist only to be extended -- never instantiated, so never a valid search target on their own. */
function concreteItemTypes(itemTypes) {
  return itemTypes.filter((it) => !it.abstractType).sort((a, b) => a.name.localeCompare(b.name))
}

// projectableFields is its own flat, dot-notation list per item type (e.g. "File.name"), apart from
// sortableFields, which leaves out properties that may hold lists. System fields (itemId, itemType,
// createdAt, ...) are already excluded server-side: they're item metadata, not entries in
// ProjectedItem.properties.
function projectableProperties(adminSchema, itemTypeId) {
  const item = adminSchema.items.find((it) => it.id === itemTypeId)
  if (!item) return []
  return item.projectableFields
}

/**
 * The fields a sort or filter can name. System fields can be sorted by but not filtered on, so a filter picker leaves
 * them out.
 */
function sortableFields(adminSchema, itemTypeId) {
  const item = adminSchema.items.find((it) => it.id === itemTypeId)
  if (!item) return []
  return item.sortableFields
}

// stateMachines (AdminItemDefinitionView's own field) is the *effective* list -- inherited ones
// included, not just this type's own -- so this is really "can an item of this type ever have
// states," not just "does this exact type declare one." By name, not id, since a projected item
// only ever reports its own itemType as a name (see ProjectedItem), never the schema id.
function hasStateMachines(adminSchema, itemTypeName) {
  const item = adminSchema.items.find((it) => it.name === itemTypeName)
  return Boolean(item?.stateMachines?.length)
}

/** Whether the type itself declares the trait (not through a supertype), by name. */
function hasTrait(adminSchema, itemTypeName, traitName) {
  const item = adminSchema.items.find((it) => it.name === itemTypeName)
  return Boolean(item?.traits?.some((trait) => trait.name === traitName))
}

/**
 * Every property the type defines, as { path, leaves } groups, values or not, for editing: leaves before subgroups,
 * each alphabetical.
 */
function editablePropertyGroups(adminSchema, itemTypeName) {
  const item = adminSchema.items.find((it) => it.name === itemTypeName)
  return item ? walkSchemaGroup(item.properties, item.groups, null) : []
}

/** The same, for a link's own properties. */
function editableLinkPropertyGroups(adminSchema, linkId) {
  const link = adminSchema.links.find((l) => l.id === linkId)
  return link ? walkSchemaGroup(link.properties, link.groups, null) : []
}

/** The same, for a binary link's own properties. */
function editableBinaryLinkPropertyGroups(adminSchema, linkId) {
  const link = (adminSchema.binaryLinks ?? []).find((l) => l.id === linkId)
  return link ? walkSchemaGroup(link.properties, link.groups, null) : []
}

/** An item type's binary links, own and inherited, by name: { name, perspectiveId, linkId, accepts, max }. */
function binaryLinksOf(adminSchema, itemTypeName) {
  const item = adminSchema.items.find((it) => it.name === itemTypeName)
  return Object.entries(item?.binaryLinks ?? {})
    .map(([name, p]) => ({ name, perspectiveId: p.id, linkId: p.linkId, accepts: p.accepts ?? null, max: p.maxCardinality }))
    .sort((a, b) => a.name.localeCompare(b.name))
}

function walkSchemaGroup(properties, groups, path) {
  const leaves = [...properties].sort((a, b) => a.name.localeCompare(b.name))
  const subgroups = [...groups].sort((a, b) => a.name.localeCompare(b.name))

  const result = []
  if (leaves.length > 0) {
    result.push({
      path,
      leaves: leaves.map((p) => ({
        name: p.name,
        type: p.type,
        cardinality: p.cardinality,
        usage: p.usage,
        controlledListId: p.controlledListId,
        editable: true,
      })),
    })
  }
  for (const group of subgroups) {
    result.push(...walkSchemaGroup(group.properties, group.groups, path ? `${path}.${group.name}` : group.name))
  }
  return result
}

export function useItemTypeModel() {
  const schema = useSchemaSnapshot()
  return {
    getItemTypes: () => (schema ? toItemTypes(schema) : []),
    getItemType: (itemTypeId) => (schema ? toItemTypeDetail(schema, itemTypeId) : null),
    getSupertypeCandidates: (itemTypeId) => (schema ? supertypeCandidates(schema, itemTypeId) : []),
    getItemTypePropertyTree: (itemTypeId) =>
      schema ? toItemTypePropertyTree(schema, itemTypeId) : { properties: [], groups: [] },
    getConcreteItemTypes: () => (schema ? concreteItemTypes(toItemTypes(schema)) : []),
    getProjectableProperties: (itemTypeId) => (schema ? projectableProperties(schema, itemTypeId) : []),
    getSortableFields: (itemTypeId) => (schema ? sortableFields(schema, itemTypeId) : []),
    getHasStateMachines: (itemTypeName) => (schema ? hasStateMachines(schema, itemTypeName) : false),
    getHasTrait: (itemTypeName, traitName) => (schema ? hasTrait(schema, itemTypeName, traitName) : false),
    getEditablePropertyGroups: (itemTypeName) => (schema ? editablePropertyGroups(schema, itemTypeName) : []),
    getEditableLinkPropertyGroups: (linkId) => (schema ? editableLinkPropertyGroups(schema, linkId) : []),
    getEditableBinaryLinkPropertyGroups: (linkId) => (schema ? editableBinaryLinkPropertyGroups(schema, linkId) : []),
    getBinaryLinks: (itemTypeName) => (schema ? binaryLinksOf(schema, itemTypeName) : []),
  }
}
