/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// A guidance requirement (/api/mutation/validate) put in words, for the panels that show them.

/** What the subject must be, in words; `current` (what it is now) where it says something. */
export function describe({ subject, predicate, current }) {
  const now = current !== undefined && current !== null && current !== '' ? ` (now ${String(current)})` : ''
  const property = subject.link && subject.property ? `${subject.link} link's ${subject.property}` : subject.property
  switch (predicate.type) {
    case 'PRESENT':
      return `${property} needs a value`
    case 'UNCHANGED':
      return `${property} can't be changed by your roles; leave it as it was`
    case 'ABSENT':
      return `${property} can't be set by your roles here; clear it${now}`
    case 'ONE_OF':
      return now
        ? `${property} must be one of ${[...predicate.values].join(', ')}${now}`
        : `set ${property} to ${[...predicate.values].join(' or ')}`
    case 'STRING_EQUALS':
      return `set ${property} to ${predicate.value}${now}`
    case 'LINK_COUNT':
      return `needs ${countWords(predicate)} ${subject.link}${now}`
    case 'IN_CATEGORY':
      return `the ${subject.link} must be in ${predicate.categories.join(' or ')}${now}`
    case 'NOT_LINKED':
      return `can't be created with a ${subject.link} link`
    case 'READABLE':
      return `its ${subject.link} must be one you can see`
    case 'ALLOWED_BY_ROLE':
      return `one of your roles must allow it (${predicate.roles.join(', ')})`
    default:
      return `${property ?? subject.link ?? ''} ${predicate.type} ${predicate.value ?? ''}${now}`
  }
}

function countWords({ min, max }) {
  if (max === min) return `exactly ${min}`
  if (max === undefined) return `at least ${min}`
  return `${min} to ${max}`
}
