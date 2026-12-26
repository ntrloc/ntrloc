/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSchemaSnapshot } from './SchemaCache'
import { toPropertyTree, toSource } from './propertyTreeShaping'

/**
 * A perspective's limits; going forward, the minimum binds new items only and the maximum only stops additions
 * (decision 20).
 */
const cardinalityOf = (p) => ({
  min: p.minCardinality,
  max: p.maxCardinality,
  minimumOnCreate: Boolean(p.minimumOnCreate),
  maximumGoingForward: Boolean(p.maximumGoingForward),
})

/**
 * A link's details from one side: its reverse perspective is found on the target type by linkId, a different
 * perspective, so a link to its own type doesn't match itself. Only the first target is resolved. A symmetric link has
 * one perspective and no reverse.
 */
function toLinkDetails(adminSchema, owner) {
  if (!owner?.links) return []

  const details = Object.entries(owner.links).flatMap(([name, perspectives]) =>
    perspectives.map((perspective) => {
      const target = perspective.targets[0] ?? null
      // The far end can be a trait as well as an item type.
      const targetEntities = target?.kind === 'trait' ? adminSchema.traits : adminSchema.items
      const targetItem = target ? targetEntities.find((it) => it.name === target.name) : null

      let reverse = null
      if (targetItem?.links && !perspective.symmetric) {
        for (const [reverseName, reversePerspectives] of Object.entries(targetItem.links)) {
          const match = reversePerspectives.find((p) => p.linkId === perspective.linkId && p.id !== perspective.id)
          if (match) {
            reverse = {
              id: match.id,
              name: reverseName,
              description: match.description ?? '',
              cardinality: cardinalityOf(match),
            }
            break
          }
        }
      }

      return {
        id: perspective.id,
        linkId: perspective.linkId,
        name,
        description: perspective.description ?? '',
        cardinality: cardinalityOf(perspective),
        target: target ? { name: target.name, kind: target.kind === 'trait' ? 'trait' : 'item' } : null,
        reverse,
        symmetric: Boolean(perspective.symmetric),
        // From a trait or supertype rather than declared on this item type.
        inherited: Boolean(perspective.definedIn),
        source: perspective.definedIn ? toSource(adminSchema, perspective.definedIn) : null,
      }
    }),
  )
  return details
}

/**
 * A link's own properties/groups live in their own top-level list on the wire (one entry per linkId, shared by both
 * perspectives), not on either item type -- unlike an item type/trait's properties, which live right on the container
 * itself.
 */
function toLinkPropertyTree(adminSchema, linkId) {
  const link = adminSchema.links.find((l) => l.id === linkId)
  return link ? toPropertyTree(link, adminSchema) : { properties: [], groups: [] }
}

// The links an item of type `fromName` can have to one of type `toName`: each of fromName's links
// whose far end takes toName -- the type itself, a type above it, or a trait it or one above it has.
// Each comes with the names to give its two ends (`name` on the from side, `reverse.name` on the to side, or
// `name` again for a symmetric link).
function linkOptions(adminSchema, fromName, toName) {
  const from = adminSchema.items.find((it) => it.name === fromName)
  const byId = new Map(adminSchema.items.map((it) => [it.id, it]))
  const accepted = new Set()
  for (let t = adminSchema.items.find((it) => it.name === toName); t; t = byId.get(t.supertypeId)) {
    accepted.add(`item:${t.name}`)
    for (const trait of t.traits ?? []) accepted.add(`trait:${trait.name}`)
  }
  return toLinkDetails(adminSchema, from).filter(
    (link) => link.target && (link.reverse || link.symmetric) && accepted.has(`${link.target.kind}:${link.target.name}`),
  )
}

export function useLinkModel() {
  const schema = useSchemaSnapshot()
  return {
    getItemTypeLinkDetails: (itemTypeId) =>
      schema
        ? toLinkDetails(
            schema,
            schema.items.find((item) => item.id === itemTypeId),
          )
        : [],
    getTraitLinkDetails: (traitId) =>
      schema
        ? toLinkDetails(
            schema,
            schema.traits.find((trait) => trait.id === traitId),
          )
        : [],
    getLinkOptions: (fromName, toName) => (schema ? linkOptions(schema, fromName, toName) : []),
    getLinkPropertyTree: (linkId) => (schema ? toLinkPropertyTree(schema, linkId) : { properties: [], groups: [] }),
  }
}
