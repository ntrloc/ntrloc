/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// A condition's subject chain and predicates as short text for the diagram: conditions have no names, so this is how it
// says what they read. Every predicate gets some text; the common ones real phrasing. Reads the raw admin schema, as
// chains cross item types.

import { describeTest } from './pipelineTests'
import { describeCountQuantifier } from './countQuantifiers'
import { countedScope } from './pipelineDraft'
import { linkPropertiesOf, linksOf, propertiesOf, stateMachinesOf } from './pipelineSchema'

function resolvePropertyName(schema, itemTypeId, propertyId) {
  return propertiesOf(schema, itemTypeId).find((p) => p.id === propertyId)?.name ?? propertyId
}

function resolveLink(schema, itemTypeId, linkPerspectiveId) {
  return linksOf(schema, itemTypeId).find((link) => link.id === linkPerspectiveId) ?? null
}

function resolveStateMachine(schema, itemTypeId, stateMachineId) {
  return stateMachinesOf(schema, itemTypeId).find((m) => m.id === stateMachineId) ?? null
}

function resolveStateName(machine, stateId) {
  return machine?.states?.find((s) => s.id === stateId)?.name ?? stateId
}

/**
 * A Context chain as a dotted path of names, and what it ends on: a property, state machine, link, or nothing. onLink:
 * the link a test within a count over links starts on.
 */
export function describeConditionSubject(schema, itemTypeId, context, onLink = null) {
  if (!context || context.type === 'SELF') {
    return { path: [], itemTypeId, terminal: onLink ? { kind: 'link', link: onLink } : { kind: 'self' } }
  }
  if (onLink) return describeFromLink(schema, itemTypeId, context, onLink)
  if (context.type === 'STEP_TO_PROPERTY') {
    const name = resolvePropertyName(schema, itemTypeId, context.propertyId)
    const rest = describeConditionSubject(schema, itemTypeId, context.next)
    if (rest.terminal.kind === 'self') return { path: [name], itemTypeId, terminal: { kind: 'property', name } }
    return { path: [name, ...rest.path], itemTypeId: rest.itemTypeId, terminal: rest.terminal }
  }
  if (context.type === 'STEP_TO_ITEM') {
    const link = resolveLink(schema, itemTypeId, context.linkPerspectiveId)
    const rest = describeConditionSubject(schema, link?.targetItemTypeId ?? null, context.next)
    return { path: [link?.name ?? '?', ...rest.path], itemTypeId: rest.itemTypeId, terminal: rest.terminal }
  }
  if (context.type === 'STEP_TO_LINK') {
    const link = resolveLink(schema, itemTypeId, context.linkPerspectiveId)
    const rest = link ? describeConditionSubject(schema, itemTypeId, context.next, link) : { path: [], itemTypeId, terminal: { kind: 'unknown' } }
    return { path: [link?.name ?? '?', ...rest.path], itemTypeId: rest.itemTypeId, terminal: rest.terminal }
  }
  if (context.type === 'STEP_TO_STATE_MACHINE') {
    const machine = resolveStateMachine(schema, itemTypeId, context.stateMachineId)
    return { path: [], itemTypeId, terminal: { kind: 'stateMachine', machine } }
  }
  return { path: [], itemTypeId, terminal: { kind: 'unknown' } }
}

/**
 * Standing on a link: one of its own properties, or -- through it to its far item, its target -- what's read there,
 * which is the target's.
 */
function describeFromLink(schema, itemTypeId, context, link) {
  if (context.type === 'STEP_TO_PROPERTY') {
    const name = linkPropertiesOf(schema, link.linkId).find((p) => p.id === context.propertyId)?.name ?? context.propertyId
    return { path: [name], itemTypeId, terminal: { kind: 'property', name, link } }
  }
  if (context.type === 'STEP_TO_ITEM') {
    const rest = describeConditionSubject(schema, link.targetItemTypeId, context.next)
    return { ...rest, terminal: { ...rest.terminal, target: true } }
  }
  return { path: [], itemTypeId, terminal: { kind: 'unknown' } }
}

/**
 * A leaf predicate's own text, ignoring its subject (shown separately, by whatever walks the subject chain -- see
 * describeCondition and describeTestPill). machine: the state machine the subject ends on, if it does, to name "is in
 * state"'s state.
 */
function describeLeafPredicate(predicate, terminal = null) {
  const onMachine = terminal?.kind === 'stateMachine'
  return describeTest(predicate, (stateId) => resolveStateName(terminal?.machine, stateId), onMachine)
}

/**
 * The count-predicate's own quantifier phrase -- the two shapes an admin actually reaches for ("at least one" / "none")
 * get real words; anything else falls back to the bare comparison.
 */
const TOTALITY_QUALIFIERS = { ALL: 'all match', ANY: 'any match' }

/**
 * A predicate as a box: labelled 'count', 'totality' or 'value', with its own test text, and its sub-predicates as
 * child boxes, recursively. onLink: as describeConditionSubject.
 */
function describePredicateBox(schema, itemTypeId, predicate, onLink = null) {
  if (!predicate) return null
  if (predicate.type === 'COUNTED') {
    const chain = describeConditionSubject(schema, itemTypeId, predicate.subject, onLink)
    // What's counted -- "linked item: reviewers", "link: contributors"; what's read of each is its test's to say.
    const { items, tail } = countedScope(predicate.subject)
    const counted = describeConditionSubject(schema, itemTypeId, items, onLink)
    const countedLink = counted.terminal.kind === 'link' ? counted.terminal.link : null
    const subjectText = describeSubjectChip(schema, itemTypeId, items, onLink)
    const testText = describeCountQuantifier(predicate) ?? describeLeafPredicate(predicate.countPredicate)
    // The common case in practice: a subPredicate with nothing else to read from a linked item is
    // almost always "what state is it in" (same own-or-inherited subject rule SignalEvaluator.java
    // enforces server-side) -- special-cased for the nicer "<machine> = <state>" phrasing a generic
    // leaf render can't produce (it has no access to the chain's own state-machine terminal).
    if (chain.terminal.kind === 'stateMachine' && predicate.subPredicate?.type === 'STATE_EQUALS') {
      const stateName = resolveStateName(chain.terminal.machine, predicate.subPredicate.stateId)
      const child = { label: 'value', subjectText: null, testText: `${chain.terminal.machine?.name ?? 'state'} = ${stateName}`, children: [] }
      return { label: 'count', subjectText, testText, children: [child] }
    }
    // Each counted thing's test reads from it, an item or a link; one with nothing of its own to read reads the count's
    // property of each, which it names.
    const child = describePredicateBox(schema, counted.itemTypeId, predicate.subPredicate, countedLink)
    if (child && tail && !predicate.subPredicate.subject && !child.subjectText) {
      child.subjectText = describeSubjectChip(schema, counted.itemTypeId, tail, countedLink)
    }
    return { label: 'count', subjectText, testText, children: child ? [child] : [] }
  }
  if (predicate.type === 'TOTALITY') {
    const qualifier = TOTALITY_QUALIFIERS[predicate.quantity] ?? 'none match'
    const children = (predicate.subPredicates ?? []).map((p) => describePredicateBox(schema, itemTypeId, p, onLink)).filter(Boolean)
    return { label: 'totality', subjectText: null, testText: qualifier, children }
  }
  // A test reading something of its own says what -- within a count, of each item counted.
  const subjectText = predicate.subject ? describeSubjectChip(schema, itemTypeId, predicate.subject, onLink) : null
  return { label: 'value', subjectText, testText: describeLeafPredicate(predicate), children: [] }
}

/**
 * A condition as one predicate box, with its subject shown unless it's the item itself (even before it has a test).
 * withSubject false leaves the subject out.
 */
export function describeCondition(schema, itemTypeId, condition, { withSubject = true } = {}) {
  const predicate = condition.predicate
  const ownPath = describeConditionSubject(schema, itemTypeId, condition.subject ?? { type: 'SELF' }).path
  const ownSubjectText = ownPath.length ? ownPath.join('.') : null
  if (!predicate) return ownSubjectText ? { label: 'value', subjectText: ownSubjectText, testText: null, children: [] } : null
  if (predicate.type === 'COUNTED') return describePredicateBox(schema, itemTypeId, predicate)
  if (predicate.type === 'TOTALITY') return { ...describePredicateBox(schema, itemTypeId, predicate), subjectText: withSubject ? ownSubjectText : null }
  const effectiveSubject = predicate.subject ?? condition.subject ?? { type: 'SELF' }
  const chain = describeConditionSubject(schema, itemTypeId, effectiveSubject)
  return {
    label: 'value',
    subjectText: withSubject && chain.path.length ? chain.path.join('.') : null,
    testText: describeLeafPredicate(predicate, chain.terminal),
    children: [],
  }
}

/**
 * A condition's (non-counting) test as its pill shows it: { lead, text } -- what the test reads, only when it reads
 * something of its own rather than the condition's subject, then the test itself; null with no test yet. context: the
 * subject it reads otherwise -- its own, or its group's.
 */
export function describeTestPill(schema, itemTypeId, condition, context = condition.subject) {
  const predicate = condition.predicate
  if (!predicate) return null
  const chain = describeConditionSubject(schema, itemTypeId, predicate.subject ?? context ?? { type: 'SELF' })
  // What the test reads of its own, named -- a state machine's as "Onboarding state".
  const ownChain = predicate.subject ? describeConditionSubject(schema, itemTypeId, predicate.subject) : null
  const own = ownChain?.terminal.kind === 'stateMachine' ? [...ownChain.path, `${ownChain.terminal.machine?.name ?? 'machine'} state`] : (ownChain?.path ?? [])
  return { lead: own.length ? own.join('.') : null, text: describeLeafPredicate(predicate, chain.terminal) }
}

/**
 * A subject's pill text, named for what it ends on -- "property: product.owner", "linked item: product", "state:
 * Onboarding" -- or null for the item itself, which has nothing to show. onLink: see describeConditionSubject.
 */
export function describeSubjectChip(schema, itemTypeId, context, onLink = null) {
  const chain = describeConditionSubject(schema, itemTypeId, context ?? { type: 'SELF' }, onLink)
  const isState = chain.terminal.kind === 'stateMachine'
  // A state machine isn't part of the chain's path (see describeConditionSubject); here it's named.
  const path = isState ? [...chain.path, chain.terminal.machine?.name ?? 'state machine'] : chain.path
  if (path.length === 0) return null
  const linkProperty = chain.terminal.kind === 'property' && chain.terminal.link
  const kind = linkProperty ? 'link property' : ({ property: 'property', stateMachine: 'state', link: 'link' }[chain.terminal.kind] ?? 'linked item')
  // Read on the item at a link's far end, from the link: "target property: active".
  return `${chain.terminal.target ? 'target ' : ''}${kind}: ${path.join('.')}`
}

/**
 * A ConditionGroup's own subject, as the pill shown once for the whole group (every member condition's subject is
 * inherited from this, never its own -- see ConditionGroup.java).
 */
export function describeConditionGroupSubject(schema, itemTypeId, group) {
  return describeSubjectChip(schema, itemTypeId, group.subject)
}

