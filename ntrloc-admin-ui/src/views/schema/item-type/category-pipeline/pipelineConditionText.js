/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Turns a Condition/ConditionGroup's own subject chain + predicate tree into the short, readable
// text the diagram shows inside a signal block -- the one place in this diagram that *does* surface
// gate/condition detail, deliberately, since a Condition has no admin-authored name of its own the
// way a category or a block's title does; this is the only way to say what it actually reads. Schema-
// aware (needs property/link/state-machine names by id, crossing item-type boundaries as a subject
// chain follows a link to another type), so this lives here rather than in categoryPipelineLayout.js,
// which stays deliberately schema-free pure math.
//
// Pragmatic, not exhaustive: every predicate type gets *some* text (falls back to a humanized type
// name), but only the shapes this pipeline actually uses (STRING_EQUALS/STRING_LIST_INCLUDES/NUMBER/
// STATE_EQUALS/EXISTS, COUNTED, TOTALITY) get real phrasing. `schema` is the raw admin schema
// snapshot from useSchemaSnapshot() -- the one place this diagram reaches past the shaped per-concept
// Models (ItemTypeModel/LinkModel/StateMachineModel), which are each scoped to a single item type and
// can't resolve an id against whatever type a chain has stepped onto by then.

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

// Walks a Context chain (Self | StepToProperty | StepToItem | StepToLink | StepToStateMachine) into a dotted path
// of human names plus what kind of thing it ends on -- a property, a state machine (StepToStateMachine
// is always a terminal step, never carries its own `next`), a link (a StepToLink with nothing after it), or nothing
// at all (bare Self). StepToItem follows a link onto another item type, changing whose properties and state
// machines everything past it resolves against; StepToLink stands on the link itself, whose own properties a
// StepToProperty then reads and a StepToItem goes through to its far item.
// onLink: the link (see linksOf) the chain starts standing on -- a test within a count over links.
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

// Standing on a link: one of its own properties, or -- through it to its far item, its target -- what's read there,
// which is the target's.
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

// A leaf predicate's own text, ignoring its subject (shown separately, by whatever walks the subject
// chain -- see describeCondition and describeTestPill). machine: the state machine the subject
// ends on, if it does, to name "is in state"'s state.
function describeLeafPredicate(predicate, terminal = null) {
  const onMachine = terminal?.kind === 'stateMachine'
  return describeTest(predicate, (stateId) => resolveStateName(terminal?.machine, stateId), onMachine)
}

// The count-predicate's own quantifier phrase -- the two shapes an admin actually reaches for
// ("at least one" / "none") get real words; anything else falls back to the bare comparison.
const TOTALITY_QUALIFIERS = { ALL: 'all match', ANY: 'any match' }

// Every predicate -- leaf or compound, at any depth -- renders as its own bordered box, labeled with
// a fixed, predicate-family label rather than its exact type: 'count' for a CountedPredicate,
// 'totality' for a TotalityPredicate, 'value' for every leaf comparison type alike (there are ~30 of
// those -- STRING_EQUALS, NUMBER, STATE_EQUALS, etc. -- and spelling out which one it is would be
// noise; "value" already says "this is a comparison", which is all an admin needs to read it). A
// box's own `testText` is its own associated comparison/quantifier phrase, when it has one directly --
// every leaf does; CountedPredicate's is its own countPredicate (describeCountQuantifier); TOTALITY's
// is its own ALL/ANY/NONE qualifier -- shown inside this box, never a child's. `children` is this
// predicate's own nested sub-predicate(s) (TOTALITY's subPredicates, CountedPredicate's single
// subPredicate), each its own recursively described box -- CountedPredicate.java's own doc comment
// allows subPredicate to itself be another CountedPredicate or a TotalityPredicate, nested arbitrarily
// deep, so this recurses rather than assuming a child is always a leaf.
// onLink: the link a test within a count over links stands on (see describeConditionSubject).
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

// The full, standalone rendering of one Condition -- always one recursive predicate box (see
// describePredicateBox), rooted either at the Condition's own leaf predicate (a 'value' box, carrying
// a subject chip only if its chain actually traverses something beyond bare Self) or, for a COUNTED/
// TOTALITY predicate, at that compound predicate's own box.
// A condition's own subject, when it's anything but the item itself (nothing to show for that), shows
// even before it has a test.
// withSubject false: leave the subject out of the text (it's shown on its own, as a pill).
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

// A condition's (non-counting) test as its pill shows it: { lead, text } -- what the test reads, only
// when it reads something of its own rather than the condition's subject, then the test itself; null
// with no test yet. context: the subject it reads otherwise -- its own, or its group's.
export function describeTestPill(schema, itemTypeId, condition, context = condition.subject) {
  const predicate = condition.predicate
  if (!predicate) return null
  const chain = describeConditionSubject(schema, itemTypeId, predicate.subject ?? context ?? { type: 'SELF' })
  // What the test reads of its own, named -- a state machine's as "Onboarding state".
  const ownChain = predicate.subject ? describeConditionSubject(schema, itemTypeId, predicate.subject) : null
  const own = ownChain?.terminal.kind === 'stateMachine' ? [...ownChain.path, `${ownChain.terminal.machine?.name ?? 'machine'} state`] : (ownChain?.path ?? [])
  return { lead: own.length ? own.join('.') : null, text: describeLeafPredicate(predicate, chain.terminal) }
}

// A subject's pill text, named for what it ends on -- "property: product.owner", "linked item:
// product", "state: Onboarding" -- or null for the item itself, which has nothing to show.
// onLink: see describeConditionSubject.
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

// A ConditionGroup's own subject, as the pill shown once for the whole group (every member
// condition's subject is inherited from this, never its own -- see ConditionGroup.java).
export function describeConditionGroupSubject(schema, itemTypeId, group) {
  return describeSubjectChip(schema, itemTypeId, group.subject)
}

