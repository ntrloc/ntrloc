/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * How many of a counting condition's items must pass its test: any, all, none, or at least / at most / exactly n. As a
 * CountedPredicate, a comparison on how many pass -- or, for all, on how many fail (counts FAILING): none of them.
 */
export const COUNT_QUANTIFIERS = [
  { value: 'ANY', label: 'any of them' },
  { value: 'ALL', label: 'all of them' },
  { value: 'NONE', label: 'none of them' },
  { value: 'AT_LEAST', label: 'at least', withN: true },
  { value: 'AT_MOST', label: 'at most', withN: true },
  { value: 'EXACTLY', label: 'exactly', withN: true },
]

const count = (operator, value) => ({ type: 'NUMBER', subject: null, operator, value })

const COMPARISONS = {
  ANY: () => [null, count('GREATER_THAN', 0)],
  ALL: () => ['FAILING', count('EQUALS', 0)],
  NONE: () => [null, count('EQUALS', 0)],
  AT_LEAST: (n) => [null, count('GREATER_THAN_OR_EQUAL', n)],
  AT_MOST: (n) => [null, count('LESS_THAN_OR_EQUAL', n)],
  EXACTLY: (n) => [null, count('EQUALS', n)],
}

/** The counting condition's test (a COUNTED predicate) with quantifier `value`, and n for those that take one. */
export function withCountQuantifier(counted, value, n = 1) {
  const [counts, countPredicate] = COMPARISONS[value](n)
  return { ...counted, counts, countPredicate }
}

/** Its quantifier { value, n }, or null for a comparison the editor doesn't offer. */
export function countQuantifierOf(counted) {
  const { operator, value } = counted?.countPredicate?.type === 'NUMBER' ? counted.countPredicate : {}
  if (counted?.counts === 'FAILING') return operator === 'EQUALS' && value === 0 ? { value: 'ALL', n: null } : null
  if (operator === 'GREATER_THAN' && value === 0) return { value: 'ANY', n: null }
  if (operator === 'EQUALS' && value === 0) return { value: 'NONE', n: null }
  if (operator === 'GREATER_THAN_OR_EQUAL') return { value: 'AT_LEAST', n: value }
  if (operator === 'LESS_THAN_OR_EQUAL') return { value: 'AT_MOST', n: value }
  if (operator === 'EQUALS') return { value: 'EXACTLY', n: value }
  return null
}

/** As the diagram says it: "any match", "all match", "at least 2 match". */
export function describeCountQuantifier(counted) {
  const q = countQuantifierOf(counted)
  if (!q) return null
  const { label, withN } = COUNT_QUANTIFIERS.find((c) => c.value === q.value)
  return withN ? `${label} ${q.n ?? '…'} match` : `${label.replace(' of them', '')} match`
}
