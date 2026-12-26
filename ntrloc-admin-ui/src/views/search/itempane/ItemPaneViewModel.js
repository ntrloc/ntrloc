/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState, useSyncExternalStore } from 'react'
import { ItemPaneModel } from './ItemPaneModel'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { controlledListRawValue, isControlledListValue } from '../../../global/model/ControlledListValue'

/**
 * One pane's item, its property groups and, for editing, every property the type defines, worked out here so the views
 * only render.
 */
export function useItemPaneViewModel(itemTypeName, itemId) {
  const [model] = useState(() => new ItemPaneModel())
  const status = useSyncExternalStore(model.subscribe, model.getStatus)
  const item = useSyncExternalStore(model.subscribe, model.getItem)
  const { sandbox } = useWorkspace()
  const draftId = sandbox?.id ?? null

  useEffect(() => {
    void model.load(itemTypeName, itemId, draftId)
  }, [model, itemTypeName, itemId, draftId])

  return {
    status,
    item,
    groupedProperties: item ? groupProperties(item.properties) : [],
    reload: () => model.load(itemTypeName, itemId, draftId),
    // Items aren't drafted yet, so a draft only reads them.
    writable: draftId === null,
  }
}

/** A group of an item's (STRUCTURE) or a link's (LINK_TYPE) own revisions: one with gaps and what it defines. */
const ownAxis = (g) => g.axis === 'STRUCTURE' || g.axis === 'LINK_TYPE'

/**
 * The revisions an edit may aim at: the item's (or link's) own, as it is, then each newer one -- reaching any of them
 * is progress.
 */
export function editTargets(edit) {
  if (!edit) return []
  const newer = edit.toMeet.filter(ownAxis).map((g) => g.revision)
  return newer.length === 0 ? [] : [edit.revision, ...newer]
}

// The form for an edit aimed at `target` (null: its own revision), as { path, leaves } groups merged with the values of
// `item` -- an item, or a link (both carry edit and properties): each property as that revision defines it -- its own
// definition, changed by what each newer revision up to the target defines differently -- leaving out properties only
// revisions beyond the target have.
export function editableGroupsFor(item, target) {
  const edit = item?.edit
  if (!edit) return []
  const at = target ?? edit.revision
  const changed = new Map()
  edit.toMeet
    .filter((g) => ownAxis(g) && g.revision <= at)
    .sort((a, b) => a.revision - b.revision)
    .forEach((g) => (g.defines ?? []).forEach((p) => changed.set(p.name, p)))
  return mergeEditableGroups(editGroups(edit.properties, edit.groups, null, at, changed), item.properties)
}

/** Leaves before subgroups at each level, each band alphabetical. */
function editGroups(properties, groups, path, at, changed) {
  const leaves = [...properties]
    .filter((p) => p.revision <= at)
    .map((p) => changed.get(path ? `${path}.${p.name}` : p.name) ?? p)
    .map((p) => ({ ...p, name: p.name.split('.').pop() }))
    .sort((a, b) => a.name.localeCompare(b.name))
    .map((p) => ({ name: p.name, type: p.type, cardinality: p.cardinality, usage: p.usage, values: p.values ?? undefined, editable: p.editable }))
  const result = leaves.length > 0 ? [{ path, leaves }] : []
  for (const group of [...groups].sort((a, b) => a.name.localeCompare(b.name))) {
    result.push(...editGroups(group.properties, group.groups, path ? `${path}.${group.name}` : group.name, at, changed))
  }
  return result
}

/**
 * Properties as ordered { path, leaves } groups, one per level with values (the root's path null): leaves before
 * subgroups, each alphabetical.
 */
export function groupProperties(properties, path = null) {
  const entries = Object.entries(properties ?? {})
  const leafEntries = entries.filter(([, value]) => !isGroup(value)).sort(([a], [b]) => a.localeCompare(b))
  const groupEntries = entries.filter(([, value]) => isGroup(value)).sort(([a], [b]) => a.localeCompare(b))

  const groups = []
  if (leafEntries.length > 0) {
    groups.push({ path, leaves: leafEntries.map(([name, value]) => ({ name, value })) })
  }
  for (const [key, value] of groupEntries) {
    groups.push(...groupProperties(value, path ? `${path}.${key}` : key))
  }
  return groups
}

// Same leaf/group split PropertyTreeView.js already uses: a plain object is a nested group to
// recurse into, everything else (including arrays) is a leaf value as-is -- except a
// {value,label} object, which is a controlled-list leaf's own value, not a group to descend into
// (see ControlledListValue.js's own comment on why that shape is reserved).
function isGroup(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value) && !isControlledListValue(value)
}

/**
 * A leaf whose name or text is longer than this (in characters, roughly) spans two columns. Multi-valued properties
 * aren't widened unless their text is long.
 */
const WIDE_TEXT_THRESHOLD = 20

export function isWideLeaf(name, formattedText) {
  if (typeof name === 'string' && name.length > WIDE_TEXT_THRESHOLD) return true
  return typeof formattedText === 'string' && formattedText.length > WIDE_TEXT_THRESHOLD
}

/**
 * Reads a (possibly nested) properties object down to the object living at `path` -- the same navigation
 * resolveGroupValue performs server-side, just read-only here.
 */
function resolveGroupValue(properties, path) {
  if (!path) return properties ?? {}
  return path.split('.').reduce((node, key) => (node && typeof node === 'object' ? node[key] : undefined), properties) ?? {}
}

export function mergeEditableGroups(schemaGroups, properties) {
  return schemaGroups.map((group) => {
    const groupValue = resolveGroupValue(properties, group.path)
    return { path: group.path, leaves: group.leaves.map((leaf) => ({ ...leaf, value: groupValue[leaf.name] })) }
  })
}

/**
 * The draft key an edit form's own <input> is keyed/controlled by -- the leaf's full dot-path, the same identity
 * buildPropertyDiff below re-parses it back from.
 */
export function leafKey(path, name) {
  return path ? `${path}.${name}` : name
}

/**
 * An edit draft from the current values, every leaf defined: a list property's array (or comma-separated text without a
 * list), booleans as booleans, '' when unset.
 */
export function buildDraft(editableGroups) {
  const draft = {}
  for (const group of editableGroups) {
    for (const leaf of group.leaves) {
      if (leaf.editable) draft[leafKey(group.path, leaf.name)] = draftValue(leaf)
    }
  }
  return draft
}

/**
 * Whether a leaf takes its values from a controlled list: one from the admin schema names the list, one from the user
 * schema carries its values.
 */
function hasList(leaf) {
  return Boolean(leaf.controlledListId || leaf.values)
}

function draftValue(leaf) {
  // Every picker/input downstream (CheckboxOptionList's selectedValues, OptionList's value, a plain text input) works
  // against raw values, never a {value,label} wrapper -- see ControlledListValue.js's own comment on why a labeled
  // controlled list projects wrapped. A value held in another revision's shape starts in the field's shape: a list
  // joined for a single value, a single value as a one-element list.
  const value = controlledListRawValue(leaf.value)
  if (leaf.cardinality !== 'SINGLE') {
    const values = Array.isArray(value) ? value : [value].filter((v) => v != null)
    return hasList(leaf) ? [...values] : values.join(', ')
  }
  if (Array.isArray(value)) return value.join(', ')
  if (leaf.type === 'BOOLEAN') return Boolean(value)
  return value ?? ''
}

/**
 * The changed leaves as a nested properties diff; a cleared field sends null if it had a value, nothing if it didn't.
 */
export function buildPropertyDiff(editableGroups, draft) {
  const diff = {}
  for (const group of editableGroups) {
    for (const leaf of group.leaves.filter((l) => l.editable)) {
      const value = changedValue(leaf, draft[leafKey(group.path, leaf.name)])
      if (value !== NO_CHANGE) setNestedValue(diff, group.path, leaf.name, value)
    }
  }
  return diff
}

/** null is a value (it clears the property), so "nothing to send" is its own marker. */
const NO_CHANGE = Symbol('no change')

/** What the leaf's draft value sends, or NO_CHANGE. */
function changedValue(leaf, draftValue) {
  const nextValue = toWireValue(leaf, draftValue)
  // leaf.value may still be the server's {value,label}-wrapped shape -- unwrap before
  // comparing, or every labeled controlled-list field would always look "changed" against
  // nextValue's bare wire shape even when the draft was never touched.
  return valuesDiffer(controlledListRawValue(leaf.value), nextValue) ? nextValue : NO_CHANGE
}

function toWireValue(leaf, rawDraft) {
  if (leaf.cardinality !== 'SINGLE') {
    // A controlled-list value already came straight from the list's own API response -- it's
    // already correctly typed (matching the list's own valueType), so this is a
    // plain pass-through rather than re-parsing user-typed text through coerceScalar.
    if (hasList(leaf)) {
      const values = Array.isArray(rawDraft) ? rawDraft : []
      return values.length > 0 ? values : null
    }
    const values = String(rawDraft ?? '')
      .split(',')
      .map((s) => s.trim())
      .filter((s) => s.length > 0)
      .map((s) => coerceScalar(leaf.type, s))
      .filter((v) => v !== undefined)
    return values.length > 0 ? values : null
  }
  if (leaf.type === 'BOOLEAN') return Boolean(rawDraft)
  const coerced = coerceScalar(leaf.type, rawDraft)
  return coerced === undefined || coerced === '' ? null : coerced
}

function coerceScalar(type, raw) {
  switch (type) {
    case 'INTEGER': {
      const n = Number.parseInt(raw, 10)
      return Number.isNaN(n) ? undefined : n
    }
    case 'DECIMAL': {
      const n = Number.parseFloat(raw)
      return Number.isNaN(n) ? undefined : n
    }
    case 'BOOLEAN':
      return Boolean(raw)
    // A native datetime-local input has no seconds or offset ("yyyy-MM-ddTHH:mm") -- the server
    // requires a real offset/instant (OffsetDateTime/Instant.parse), so this assumes the input is
    // UTC and completes it into one.
    case 'DATETIME':
      return raw ? `${raw}:00Z` : undefined
    default:
      return raw
  }
}

function valuesDiffer(original, next) {
  return JSON.stringify(original ?? null) !== JSON.stringify(next)
}

function setNestedValue(target, path, name, value) {
  if (!path) {
    target[name] = value
    return
  }
  let node = target
  for (const segment of path.split('.')) {
    node[segment] ??= {}
    node = node[segment]
  }
  node[name] = value
}
