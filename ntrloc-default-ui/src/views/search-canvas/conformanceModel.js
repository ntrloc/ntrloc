/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * An item behind its type: its conformance ({ revision, latest, perspectives: [{ perspective, revision, latest }] }) and
 * its edit's toMeet (per newer revision, what it lacks: STRUCTURE groups with gaps and the definitions that revision
 * changes; LINK_COUNT standings with the limits and which isn't met), put in words; and an edit aimed at a newer
 * revision, whose definitions the fields take.
 */

const element = (gap) => (gap.index == null ? '' : ` (value ${gap.index + 1})`)

/** What one property lacks for a revision, in words. */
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

const linkCount = (n) => `${n} ${n === 1 ? 'link' : 'links'}`

/** What a perspective's newer limits ask that the item's links don't give; null when they already do. */
export function standingPhrase(standing) {
  if (standing.unmet === 'MIN') return `it needs at least ${linkCount(standing.requires.min)}`
  if (standing.unmet === 'MAX') return `it allows at most ${linkCount(standing.requires.max)}`
  return null
}

/**
 * What to say of an item behind its type, as lines: { text, details } — its structure, then each perspective behind.
 * None for an item that isn't behind.
 */
export function laggingLines(conformance, toMeet = []) {
  if (!conformance) return []
  const lines = []
  if (conformance.revision < conformance.latest) {
    const gaps = toMeet.filter((g) => g.axis === 'STRUCTURE' && g.gaps?.length)
    lines.push({
      text: `At revision ${conformance.revision} of its type; the latest is ${conformance.latest}.`,
      details: gaps.flatMap((g) => g.gaps.map((gap) => (gaps.length > 1 ? `For revision ${g.revision}: ${gapPhrase(gap)}` : gapPhrase(gap)))),
    })
  }
  for (const p of conformance.perspectives ?? []) {
    const phrases = toMeet
      .filter((g) => g.axis === 'LINK_COUNT' && g.perspective === p.perspective)
      .map((g) => ({ revision: g.revision, phrase: standingPhrase(g) }))
      .filter((g) => g.phrase)
    const standing = phrases.length === 1 ? ': ' + phrases[0].phrase : ''
    lines.push({
      text: `Its ${p.perspective} links are at revision ${p.revision} of ${p.latest}${standing}.`,
      details: phrases.length > 1 ? phrases.map((g) => `For revision ${g.revision}: ${g.phrase}`) : [],
    })
  }
  return lines
}

const structural = (g) => g.axis === 'STRUCTURE' || g.axis === 'LINK_TYPE'

/** The revisions an edit can aim at: the item's own, then each newer one; none when it isn't behind. */
export function editTargets(edit) {
  if (!edit) return []
  const newer = edit.toMeet.filter(structural).map((g) => g.revision)
  return newer.length === 0 ? [] : [edit.revision, ...newer]
}

/** How a revision an edit can aim at reads: "as it is (revision 2)", "towards revision 3 (latest)". */
export function editTargetLabel(revision, own, latest) {
  if (revision === own) return `as it is (revision ${own})`
  return revision === latest ? `towards revision ${revision} (latest)` : `towards revision ${revision}`
}

/**
 * The fields of an edit aimed at `target` (null: the item's own revision), as a property tree (propertyTree): each
 * property as that revision defines it (its own definition, changed by what each newer revision up to the target
 * defines differently), leaving out properties only later revisions have. Each property carries `editable`.
 */
export function editTree(edit, target) {
  if (!edit) return []
  const at = target ?? edit.revision
  const changed = new Map()
  edit.toMeet
    .filter((g) => structural(g) && g.revision <= at)
    .sort((a, b) => a.revision - b.revision)
    .forEach((g) => (g.defines ?? []).forEach((p) => changed.set(p.name, p)))
  const build = (properties, groups, prefix) => {
    const pathOf = (name) => (prefix ? `${prefix}.${name}` : name)
    return [
      ...properties
        .filter((p) => p.revision <= at)
        .map((p) => {
          const path = pathOf(p.name.split('.').pop())
          const property = { ...(changed.get(path) ?? p), name: p.name.split('.').pop() }
          return { kind: 'leaf', path, name: property.name, property }
        }),
      ...groups.map((g) => ({ kind: 'group', path: pathOf(g.name), name: g.name, children: build(g.properties, g.groups, pathOf(g.name)) })),
    ]
  }
  return build(edit.properties, edit.groups, null)
}
