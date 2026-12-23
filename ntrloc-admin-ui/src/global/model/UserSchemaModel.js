/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useMemo } from 'react'
import { useUserSchemaSnapshot } from './UserSchemaCache'

// Shaped getters over the user schema (UserSchemaCache), by name -- the user schema has no ids. An
// item type's `id` here is its name, so pickers built for the admin schema's types work unchanged.
//
// Property groups come in the { path, leaves } shape the item pane's editors take: each leaf { name, type, cardinality,
// usage, values, editable, value }, `values` being a controlled list's values when it has one. Only creating takes
// them from here; editing what exists takes them from its own read (docs/ntrloc-schema-evolution-plan.md step 5.7).

// The projection and create schemata as one: each type the user can read or create, each property with what may be
// set when creating (`create`: { values, prefill, cardinality }) where it may, each link end with its limits and
// `addOnCreate` where it may be added then. `required` comes from the create schema.
function combine({ projection, create }) {
  const creatable = new Map(create.items.map((t) => [t.name, t]))
  const names = [...new Set([...projection.items.map((t) => t.name), ...creatable.keys()])]
  const readable = new Map(projection.items.map((t) => [t.name, t]))
  return {
    schemaRevision: projection.schemaRevision,
    items: names.map((name) => {
      const read = readable.get(name)
      const made = creatable.get(name)
      const tree = mergeTree(read ?? { properties: [], groups: [] }, made ?? { properties: [], groups: [] })
      return {
        name,
        description: read?.description ?? made?.description ?? null,
        abstractType: read?.abstractType ?? false,
        supertype: read?.supertype ?? made?.supertype ?? null,
        creatable: Boolean(made),
        ...tree,
        links: mergeLinks(read?.links ?? {}, made?.links ?? {}),
        // The binary links that may be filled when creating, as the create schema has them.
        binaryLinks: Object.fromEntries(
          Object.entries(made?.binaryLinks ?? {}).map(([name, link]) => [name, { ...link, ...mergeTree({ properties: [], groups: [] }, link) }]),
        ),
        sortableFields: read?.sortableFields ?? [],
      }
    }),
  }
}

// A property or group tree read, with what may be set when creating laid over it; properties only settable are added.
function mergeTree(read, made) {
  const settable = new Map(made.properties.map((p) => [p.name, p]))
  const properties = read.properties.map((p) => withCreate(p, settable.get(p.name)))
  made.properties.filter((p) => !read.properties.some((r) => r.name === p.name)).forEach((p) => properties.push(withCreate(null, p)))
  const madeGroups = new Map(made.groups.map((g) => [g.name, g]))
  const groups = read.groups.map((g) => ({ ...g, ...mergeTree(g, madeGroups.get(g.name) ?? { properties: [], groups: [] }) }))
  made.groups
    .filter((g) => !read.groups.some((r) => r.name === g.name))
    .forEach((g) => groups.push({ name: g.name, description: g.description, ...mergeTree({ properties: [], groups: [] }, g) }))
  return { properties, groups }
}

function withCreate(read, made) {
  return {
    name: (read ?? made).name,
    description: (read ?? made).description,
    type: (read ?? made).type,
    cardinality: read ? read.cardinality : made.cardinality,
    deprecated: read?.deprecated ?? false,
    required: made?.required ?? false,
    values: read ? read.values : made.values,
    create: made ? { values: made.values, prefill: made.prefill, cardinality: made.cardinality } : null,
  }
}

function mergeLinks(read, made) {
  const links = {}
  for (const name of new Set([...Object.keys(read), ...Object.keys(made)])) {
    const r = read[name]
    const m = made[name]
    links[name] = {
      description: (r ?? m).description,
      targets: r?.targets ?? m.targets,
      // What the far end calls the link, where the user can read it.
      reverse: r?.reverse ?? null,
      min: m?.min ?? 0,
      max: m ? m.max : null,
      addOnCreate: Boolean(m),
      ...mergeTree(r ?? { properties: [], groups: [] }, m ?? { properties: [], groups: [] }),
    }
  }
  return links
}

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

function usageOf(p) {
  if (p.deprecated) return 'DEPRECATED'
  return p.required ? 'REQUIRED' : 'OPTIONAL'
}

function leaf(p, values = p.values) {
  return {
    name: p.name,
    type: p.type,
    cardinality: p.cardinality,
    usage: usageOf(p),
    values: values ?? undefined,
    // A BINARY value is set by choosing a file, uploaded when the item is saved. A deprecated value is frozen.
    editable: !p.deprecated,
  }
}

// What may be set when creating, each leaf with the values allowed then and its prefill (`value`, so
// a draft starts from it).
function createLeaf(p) {
  if (!p.create) return null
  return { ...leaf(p, p.create.values ?? p.values), cardinality: p.create.cardinality, value: p.create.prefill ?? undefined }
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
  const parts = useUserSchemaSnapshot()
  const schema = useMemo(() => (parts ? combine(parts) : null), [parts])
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
    // The binary links a new item of the type may be given binaries through: { name, description, accepts, min, max, groups },
    // `groups` what may be set on each link, as getCreatePropertyGroups has them.
    getCreateBinaryLinks: (typeName) => {
      const type = ready && typeNamed(schema, typeName)
      if (!type) return []
      return Object.entries(type.binaryLinks)
        .map(([name, link]) => ({
          name,
          description: link.description,
          accepts: link.accepts,
          min: link.min,
          max: link.max,
          groups: walk(link.properties, link.groups, null, createLeaf),
        }))
        .sort((a, b) => a.name.localeCompare(b.name))
    },
    getLinkCreatePropertyGroups: (typeName, endName) => {
      const end = ready && linkEnd(schema, typeName, endName)
      if (!end) return []
      return walk(end.properties, end.groups, null, createLeaf)
    },
  }
}
