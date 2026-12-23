/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// How the item pane says what keeps an item or link from its type's latest revision (docs/ntrloc-schema-evolution-plan.md
// step 5.6): the read gives requirements, not prose (decisions 37, 39); these put them in words.

const element = (gap) => (gap.index == null ? '' : ` (value ${gap.index + 1})`)

export function gapPhrase(gap) {
  const name = `'${gap.property}'`
  switch (gap.kind) {
    case 'MISSING':
      return `${name} is required`
    case 'WRONG_SHAPE':
      return gap.requires.cardinality === 'SINGLE' ? `${name} takes a single value` : `${name} takes a list of values`
    case 'DUPLICATE':
      return `${name} can't hold the same value twice`
    case 'WRONG_TYPE':
      return `${name} takes ${gap.requires.type.toLowerCase()} values${element(gap)}`
    case 'NOT_IN_LIST':
      return `${name} has a value that isn't in its controlled list${element(gap)}`
    default:
      return `${name} doesn't meet the latest revision`
  }
}

const links = (n) => `${n} ${n === 1 ? 'link' : 'links'}`

// What a perspective's latest limits ask that the item's links don't give; null when they already do.
export function standingPhrase(standing) {
  if (standing.unmet === 'MIN') return `the latest needs at least ${links(standing.requires.min)}`
  if (standing.unmet === 'MAX') return `the latest allows at most ${links(standing.requires.max)}`
  return null
}
