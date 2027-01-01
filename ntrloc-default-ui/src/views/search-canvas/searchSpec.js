/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { labelOf, leavesOf, propertyTree, treeOf } from './propertyTree'

/** The operators a criterion offers, by property type. */
export const OPERATORS = {
  text: [
    ['EQUALS', 'is'],
    ['NOT_EQUALS', 'is not'],
    ['CONTAINS', 'contains'],
  ],
  ordered: [
    ['EQUALS', '='],
    ['NOT_EQUALS', '≠'],
    ['LESS_THAN', '<'],
    ['LESS_THAN_OR_EQUAL', '≤'],
    ['GREATER_THAN', '>'],
    ['GREATER_THAN_OR_EQUAL', '≥'],
  ],
  boolean: [
    ['EQUALS', 'is'],
    ['NOT_EQUALS', 'is not'],
  ],
}

export function operatorsFor(type) {
  if (type === 'BOOLEAN') return OPERATORS.boolean
  if (type === 'STRING') return OPERATORS.text
  return OPERATORS.ordered
}

/** A criterion counts once it names a property and has a value, typed or picked. */
export function isComplete(criterion) {
  return Boolean(criterion.property && (criterion.picked?.length > 0 || criterion.value !== ''))
}

/** Values picked from a property's counts: any of them ("is"), or none of them ("is not"). */
function pickedPredicate({ property, operator, picked }) {
  const negated = operator === 'NOT_EQUALS'
  const each = picked.map((value) => ({ type: 'PROPERTY_VALUE', propertyName: property, operator: negated ? 'NOT_EQUALS' : 'EQUALS', value: String(value) }))
  if (each.length === 1) return each[0]
  return { type: negated ? 'AND' : 'OR', predicates: each }
}

/** Between a link's name and what's tested across it, in a criterion's property ("product›embargoed"). */
const ACROSS = '›'
/** Before a path that's the link's own property ("contributors›link:role"), not the linked item's. */
const OWN = 'link:'

/**
 * What a criterion's property names: a property of the item's own ({ path }), or across a link ({ link, path, onLink }:
 * the linked item's property, or with onLink the link's own).
 */
export function criterionTarget(property) {
  const at = property.indexOf(ACROSS)
  if (at < 0) return { path: property }
  const rest = property.slice(at + 1)
  const onLink = rest.startsWith(OWN)
  return { link: property.slice(0, at), path: onLink ? rest.slice(OWN.length) : rest, onLink }
}

function predicateOf(criterion) {
  const { operator, value } = criterion
  const target = criterionTarget(criterion.property)
  const test =
    criterion.picked?.length > 0
      ? pickedPredicate({ ...criterion, property: target.path })
      : operator === 'CONTAINS'
        ? { type: 'PROPERTY_VALUE', propertyName: target.path, operator: 'LIKE', value: `%${value}%` }
        : { type: 'PROPERTY_VALUE', propertyName: target.path, operator, value: String(value) }
  if (!target.link) return test
  // Across a link: a LINK whose subject is the link; the linked item's property is tested through LINKED_ITEM.
  return { type: 'LINK', link: target.link, predicate: target.onLink ? test : { type: 'LINKED_ITEM', predicate: test } }
}

/** What a criterion asks, for telling whether results still answer it. */
export function criterionKey({ property, operator, value, picked }) {
  return [property, operator, picked?.length ? [...picked].sort((a, b) => String(a).localeCompare(String(b))) : value]
}

/** The filter for these criteria (all must hold), or null for none. */
export function filterOf(criteria) {
  const predicates = criteria.filter(isComplete).map(predicateOf)
  if (predicates.length === 0) return null
  return predicates.length === 1 ? predicates[0] : { type: 'AND', predicates }
}

/** Before a link's name, in a sort's property: the order is by how many of those links each item has. */
const COUNT = 'count:'

/** The link a sort counts ("count:contributors"), or null for a sort by a property. */
export const countedLink = (property) => (property?.startsWith(COUNT) ? property.slice(COUNT.length) : null)

/** The sort by how many of this link each item has. */
export const countSort = (link) => `${COUNT}${link}`

/** The name a search gives the count it sorts by, which each result then carries (item.aggregates). */
export const countName = (link) => `${link}Count`

/**
 * The server's order for a sort ({ property, direction }): by the property, or by a count of links (asked for as an
 * aggregate, which each result then carries), then by nothing more; none for the default order.
 */
function orderOf(sort) {
  if (!sort.property) return {}
  const link = countedLink(sort.property)
  if (!link) return { sort: [{ type: 'PROPERTY', property: sort.property, direction: sort.direction }] }
  return {
    aggregates: { [countName(link)]: { type: 'LINK_COUNT', link } },
    sort: [{ type: 'AGGREGATE', aggregate: countName(link), direction: sort.direction }],
  }
}

/**
 * What one page of a search asks for: its type, criteria and order, and the links named (each one hop, with the linked
 * items' properties), or every direct link if none are given.
 */
export function searchSpec(itemType, criteria, { offset = 0, limit = 25, sort = NO_SORT, links } = {}) {
  return {
    itemTypeName: itemType,
    filter: filterOf(criteria),
    ...orderOf(sort),
    offset,
    limit,
    links: links ? Object.fromEntries(links.map((name) => [name, {}])) : null,
    includeDisplayBinary: true,
    includeStates: true,
  }
}

/** No property chosen: the results come in the server's default order. */
export const NO_SORT = { property: '', direction: 'ASC' }

/**
 * A type as a search sees it: every property it can be searched or sorted by, nested ones by their dot-path (`name`)
 * with how to say it (`label`: "dimensions › height"); and what its criteria can test (`criteria`): those, then per
 * link (given the schema) a group of the linked items' properties and the link's own, never counted (facets don't
 * reach across links); and its links, by name (`links`), which it can be sorted by how many of.
 */
export function searchable(type, schema) {
  if (!type) return null
  const own = leavesOf(treeOf(type)).map((leaf) => ({ ...leaf.property, name: leaf.path, label: labelOf(leaf.path) }))
  const across = Object.entries(type.links ?? {}).map(([link, definition]) => {
    const far = schema?.items.find((t) => t.name === definition.targets?.[0])
    const itemProperties = leavesOf(treeOf(far)).map((leaf) => ({
      ...leaf.property,
      facetable: false,
      name: `${link}${ACROSS}${leaf.path}`,
      label: `${link} › ${labelOf(leaf.path)}`,
    }))
    const linkProperties = leavesOf(propertyTree(definition.properties, definition.groups)).map((leaf) => ({
      ...leaf.property,
      facetable: false,
      name: `${link}${ACROSS}${OWN}${leaf.path}`,
      label: `${link} › ${labelOf(leaf.path)} (link)`,
    }))
    return { label: `${link} ›`, properties: [...itemProperties, ...linkProperties] }
  })
  return {
    name: type.name,
    properties: own,
    links: Object.keys(type.links ?? {}),
    criteria: [{ label: null, properties: own }, ...across.filter((g) => g.properties.length > 0)],
  }
}

/** The order a search of this type starts in: the user's default for it (settings.search.sorts), if the type still has that property. */
export function defaultSort(settings, type) {
  const chosen = settings?.search?.sorts?.[type?.name]
  if (!chosen || !type.properties.some((p) => p.name === chosen.property)) return NO_SORT
  return { property: chosen.property, direction: chosen.direction === 'DESC' ? 'DESC' : 'ASC' }
}

/** Counts of a property's values among the items the other criteria leave. */
export function valueCountsSpec(itemType, criteria, property, exceptId) {
  return {
    itemTypeName: itemType,
    filter: filterOf(criteria.filter((c) => c.id !== exceptId)),
    facets: [property],
    limit: 0,
    links: {},
  }
}
