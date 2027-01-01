/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { labelOf, leavesOf, treeOf } from './propertyTree'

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

function predicateOf(criterion) {
  const { property, operator, value } = criterion
  if (criterion.picked?.length > 0) return pickedPredicate(criterion)
  if (operator === 'CONTAINS') return { type: 'PROPERTY_VALUE', propertyName: property, operator: 'LIKE', value: `%${value}%` }
  return { type: 'PROPERTY_VALUE', propertyName: property, operator, value: String(value) }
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

/**
 * What one page of a search asks for: its type, criteria and order, and the links named (each one hop, with the linked
 * items' properties), or every direct link if none are given.
 */
export function searchSpec(itemType, criteria, { offset = 0, limit = 25, sort = NO_SORT, links } = {}) {
  return {
    itemTypeName: itemType,
    filter: filterOf(criteria),
    sortField: sort.property || null,
    sortDirection: sort.direction,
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
 * with how to say it (`label`: "dimensions › height").
 */
export function searchable(type) {
  if (!type) return null
  return { name: type.name, properties: leavesOf(treeOf(type)).map((leaf) => ({ ...leaf.property, name: leaf.path, label: labelOf(leaf.path) })) }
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
