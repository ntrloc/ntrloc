/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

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

/** A criterion counts once it names a property and has a value. */
export function isComplete(criterion) {
  return Boolean(criterion.property && criterion.value !== '')
}

function predicateOf({ property, operator, value }) {
  if (operator === 'CONTAINS') return { type: 'PROPERTY_VALUE', propertyName: property, operator: 'LIKE', value: `%${value}%` }
  return { type: 'PROPERTY_VALUE', propertyName: property, operator, value: String(value) }
}

/** The filter for these criteria (all must hold), or null for none. */
export function filterOf(criteria) {
  const predicates = criteria.filter(isComplete).map(predicateOf)
  if (predicates.length === 0) return null
  return predicates.length === 1 ? predicates[0] : { type: 'AND', predicates }
}

/** What one page of a search asks for: its type, criteria and order, and every direct link with the linked items' properties. */
export function searchSpec(itemType, criteria, { offset = 0, limit = 25, sort = NO_SORT } = {}) {
  return {
    itemTypeName: itemType,
    filter: filterOf(criteria),
    sortField: sort.property || null,
    sortDirection: sort.direction,
    offset,
    limit,
    links: null,
    includeDisplayBinary: true,
  }
}

/** No property chosen: the results come in the server's default order. */
export const NO_SORT = { property: '', direction: 'ASC' }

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
