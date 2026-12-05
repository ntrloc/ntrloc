import { useUserSchemaSnapshot } from './UserSchemaCache'

// Shaped getters over the user schema (UserSchemaCache), by name -- the user schema has no ids. An
// item type's `id` here is its name, so pickers built for the admin schema's types work unchanged.
//
// Property groups come in the { path, leaves } shape the item pane's editors take (see
// ItemTypeModel.getEditablePropertyGroups): each leaf { name, type, cardinality, usage, values,
// editable }, `values` being a controlled list's values when it has one.

function typeNamed(schema, name) {
  return schema.items.find((t) => t.name === name) ?? null
}

// Leaves before subgroups at each level, each band alphabetical -- as the admin-schema version does.
function walk(properties, groups, path, pick) {
  const leaves = [...properties]
    .sort((a, b) => a.name.localeCompare(b.name))
    .map((property) => pick(property))
    .filter(Boolean)
  const result = leaves.length > 0 ? [{ path, leaves }] : []
  for (const group of [...groups].sort((a, b) => a.name.localeCompare(b.name))) {
    result.push(...walk(group.properties, group.groups, path ? `${path}.${group.name}` : group.name, pick))
  }
  return result
}

function leaf(p, values = p.values) {
  return {
    name: p.name,
    type: p.type,
    cardinality: p.cardinality,
    usage: p.deprecated ? 'DEPRECATED' : p.required ? 'REQUIRED' : 'OPTIONAL',
    values: values ?? undefined,
    // A BINARY value is set by choosing a file, uploaded when the item is saved. A deprecated value is frozen.
    editable: !p.deprecated,
  }
}

// What may be set when creating, each leaf with the values allowed then and its prefill (`value`, so
// a draft starts from it).
function createLeaf(p) {
  if (!p.create) return null
  return { ...leaf(p, p.create.values ?? p.values), value: p.create.prefill ?? undefined }
}

// Every leaf's dot path; a group's own name isn't one.
function paths(properties, groups, prefix = '') {
  return [
    ...properties.map((p) => prefix + p.name),
    ...groups.flatMap((g) => paths(g.properties, g.groups, `${prefix}${g.name}.`)),
  ]
}

// The type and every type above it the user can see.
function lineage(schema, name) {
  const names = []
  for (let t = typeNamed(schema, name); t; t = t.supertype ? typeNamed(schema, t.supertype) : null) names.push(t.name)
  return names
}

// A type's link ends, each with its name, the type it's on, and the first far type (for a short label).
function linkEnds(schema, typeName) {
  const type = typeNamed(schema, typeName)
  if (!type) return []
  return Object.entries(type.links ?? {}).map(([name, end]) => ({
    ...end,
    id: `${typeName}:${name}`,
    name,
    typeName,
    target: end.targets.length > 0 ? { name: end.targets[0] } : null,
  }))
}

function linkEnd(schema, typeName, endName) {
  return linkEnds(schema, typeName).find((e) => e.name === endName) ?? null
}

export function useUserSchemaModel() {
  const schema = useUserSchemaSnapshot()
  const ready = Boolean(schema)
  return {
    ready,
    getConcreteItemTypes: () =>
      ready
        ? schema.items
            .filter((t) => !t.abstractType)
            .map((t) => ({ id: t.name, name: t.name }))
            .sort((a, b) => a.name.localeCompare(b.name))
        : [],
    getCreatableItemTypes: () =>
      ready
        ? schema.items
            .filter((t) => t.creatable)
            .map((t) => ({ id: t.name, name: t.name }))
            .sort((a, b) => a.name.localeCompare(b.name))
        : [],
    getProjectableProperties: (typeName) => {
      const type = ready && typeNamed(schema, typeName)
      return type ? paths(type.properties, type.groups) : []
    },
    getSortableFields: (typeName) => (ready && typeNamed(schema, typeName)?.sortableFields) || [],
    getEditablePropertyGroups: (typeName) => {
      const type = ready && typeNamed(schema, typeName)
      return type ? walk(type.properties, type.groups, null, (p) => leaf(p)) : []
    },
    getCreatePropertyGroups: (typeName) => {
      const type = ready && typeNamed(schema, typeName)
      return type ? walk(type.properties, type.groups, null, createLeaf) : []
    },
    getLinkEnds: (typeName) => (ready ? linkEnds(schema, typeName) : []),
    // The link ends an item of type `fromName` can have to one of type `toName`: those whose far end
    // takes that type or a type above it.
    getLinkOptions: (fromName, toName) => {
      if (!ready) return []
      const accepted = new Set(lineage(schema, toName))
      return linkEnds(schema, fromName).filter((end) => end.targets.some((t) => accepted.has(t)))
    },
    // A link's property groups, from the end named; `creating`: only what may be set when adding it.
    getLinkPropertyGroups: (typeName, endName, { creating = false } = {}) => {
      const end = ready && linkEnd(schema, typeName, endName)
      if (!end) return []
      return walk(end.properties, end.groups, null, creating ? createLeaf : (p) => leaf(p))
    },
  }
}
