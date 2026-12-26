/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSchemaSnapshot } from './SchemaCache'
import { toPropertyTree } from './propertyTreeShaping'

/**
 * The binary schema as the Schema screen shows it, shaped as item types are (ItemTypeModel, LinkModel): binary types
 * for items and binary traits for traits, so the same property tree and link views show them. Read only: binary types
 * are declared in code.
 */
function binarySpace(schema) {
  return { items: schema.binaryTypes ?? [], traits: schema.binaryTraits ?? [], links: schema.binaryBinaryLinks ?? [] }
}

/**
 * A binary link's two sides, as LinkModel's are: this type's name for it, and the other side's, found on the binary
 * type or trait at that end.
 */
function toLinkDetails(space, owner) {
  return Object.entries(owner.links ?? {}).flatMap(([name, perspectives]) =>
    perspectives.map((perspective) => {
      const target = perspective.targets[0] ?? null
      const far = target ? entityAt(space, target) : null
      let reverse = null
      if (far && !perspective.symmetric) {
        for (const [reverseName, reversePerspectives] of Object.entries(far.links ?? {})) {
          const match = reversePerspectives.find((p) => p.linkId === perspective.linkId && p.id !== perspective.id)
          if (match) {
            reverse = { id: match.id, name: reverseName, description: match.description ?? '', cardinality: cardinalityOf(match) }
            break
          }
        }
      }
      const link = space.links.find((l) => l.id === perspective.linkId)
      return {
        id: perspective.id,
        linkId: perspective.linkId,
        name,
        description: perspective.description ?? '',
        cardinality: cardinalityOf(perspective),
        target: target ? { name: target.name, kind: target.kind === 'trait' ? 'trait' : 'binary' } : null,
        reverse,
        symmetric: Boolean(perspective.symmetric),
        inherited: Boolean(perspective.definedIn),
        source: perspective.definedIn ? sourceOf(space, perspective.definedIn) : null,
        propertyTree: link ? toPropertyTree(link, space) : { properties: [], groups: [] },
      }
    }),
  )
}

/** The binary type or trait at a link's other end. */
function entityAt(space, target) {
  const candidates = target.kind === 'trait' ? space.traits : space.items
  return candidates.find((e) => e.name === target.name)
}

function cardinalityOf(p) {
  return { min: p.minCardinality, max: p.maxCardinality }
}

function sourceOf(space, definedIn) {
  const candidates = definedIn.entityType === 'trait' ? space.traits : space.items
  return { kind: definedIn.entityType, id: candidates.find((c) => c.name === definedIn.entityName)?.id ?? null, name: definedIn.entityName }
}

function byName(a, b) {
  return a.name.localeCompare(b.name)
}

function toBinaryType(space, type) {
  const supertype = type.supertypeId ? space.items.find((t) => t.id === type.supertypeId) : null
  return {
    id: type.id,
    name: type.name,
    description: type.description ?? '',
    abstractType: type.abstractType,
    supertype: supertype ? { id: supertype.id, name: supertype.name } : null,
    subtypes: space.items.filter((t) => t.supertypeId === type.id).map((t) => ({ id: t.id, name: t.name })).sort(byName),
    traits: type.traits.map((t) => ({ id: t.id, name: t.name })),
    mimeTypes: type.mimeTypes,
    propertyTree: toPropertyTree(type, space),
    links: toLinkDetails(space, type),
  }
}

/** A binary trait as a trait is shown: its own properties and links, and the binary types built on it directly. */
function toBinaryTrait(space, trait) {
  return {
    id: trait.id,
    name: trait.name,
    description: trait.description ?? '',
    implementedBy: space.items.filter((t) => t.traits.some((r) => r.id === trait.id)).map((t) => ({ id: t.id, name: t.name })).sort(byName),
    propertyTree: toPropertyTree(trait, space),
    links: toLinkDetails(space, trait),
  }
}

export function useBinaryTypeModel() {
  const schema = useSchemaSnapshot()
  const space = schema ? binarySpace(schema) : null
  return {
    binaryTypes: space ? space.items.map((t) => ({ id: t.id, name: t.name })).sort(byName) : [],
    getBinaryType: (id) => {
      const type = space?.items.find((t) => t.id === id)
      return type ? toBinaryType(space, type) : null
    },
    binaryTraits: space ? space.traits.map((t) => ({ id: t.id, name: t.name })).sort(byName) : [],
    getBinaryTrait: (id) => {
      const trait = space?.traits.find((t) => t.id === id)
      return trait ? toBinaryTrait(space, trait) : null
    },
  }
}
