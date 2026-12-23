/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSyncExternalStore } from 'react'
import { useControlledListModel, useControlledListValues } from '../../../global/model/ControlledListModel'
import { getRawSchema } from '../../../global/model/SchemaCache'
import { TYPE_LABELS } from '../propertyLabels'
import { deleteDefinition, sameValues } from '../SchemaEditing'
import { VALUE_TYPE_OPTIONS, valueType as valueTypeOf } from './controlledListValueTypes'

const OVERVIEW_LABELS = { name: 'Name', valueType: 'Value type' }

// Keys for value rows added here, until they're saved.
let nextNewValue = 1

// A draft as the saved list it will become, with nothing set yet but its name.
const draftList = (draft) => ({ id: draft.id, name: draft.name, valueType: 'STRING', usedBy: [] })

const asEntries = (rows) =>
  rows.filter((row) => !row.removed).map((row) => ({ value: row.value.trim(), label: row.label.trim() || null }))

function nameProblem(fields, nameTaken) {
  const name = fields.name.trim()
  if (name === '') return 'A controlled list needs a name.'
  if (nameTaken(name)) return `There's already a controlled list named ${name}.`
  return null
}

// What's wrong with each value as edited, by row key: { value, label }, each a message or absent.
// The server holds a list's values to the same rules -- distinct values, and labels on all of them
// or none. `pending` marks the problems of something not filled in yet (a blank value, a missing
// label), which a new row only shows once it's been left -- they still hold Save back meanwhile.
function valueProblems(valueType, rows) {
  const type = valueTypeOf(valueType)
  const kept = rows.filter((row) => !row.removed)
  const problems = new Map()
  const flag = (row, field, message, pending = false) => {
    if (!problems.has(row.key)) problems.set(row.key, {})
    problems.get(row.key)[field] ??= { message, pending }
  }
  const values = new Set()
  const labels = new Set()
  for (const row of kept) {
    const value = row.value.trim()
    const label = row.label.trim()
    const problem = value === '' ? null : type.problem(value)
    if (value === '') flag(row, 'value', 'Enter a value.', true)
    else if (problem) flag(row, 'value', problem)
    else if (values.has(type.key(value))) flag(row, 'value', 'Already in the list.')
    else values.add(type.key(value))
    if (label !== '' && labels.has(label)) flag(row, 'label', 'Already used as a label.')
    labels.add(label)
  }
  flagMixedLabels(kept, flag)
  return problems
}

// Labels go on all of them or none: whichever side is smaller is the one out of line.
function flagMixedLabels(rows, flag) {
  const labeled = rows.filter((row) => row.label.trim() !== '')
  const unlabeled = rows.filter((row) => row.label.trim() === '')
  if (labeled.length === 0 || unlabeled.length === 0) return
  if (labeled.length >= unlabeled.length) {
    unlabeled.forEach((row) => flag(row, 'label', 'Needs a label, as the other values have one.', true))
  } else {
    labeled.forEach((row) => flag(row, 'label', 'The other values have no label: clear this one, or label them all.'))
  }
}

// A saved list's values as editable rows -- null until they've loaded.
function savedRowsOf(values) {
  if (values.status !== 'ready') return null
  return values.values.map((entry, index) => ({ key: `saved-${index}`, value: String(entry.value), label: entry.label ?? '' }))
}

// Saving a saved list's edits: a check that it's still as `savedName` (and, with `valueEdit`, still
// has its saved values), then the update. `newName` is null when unchanged; `valueEdit`, the values
// as saved and as edited, is absent when they're unchanged. Nothing at all when neither changed.
function updateMutations(listId, savedName, newName, valueEdit) {
  if (newName === null && !valueEdit) return []
  return [
    { type: 'EXPECT_CONTROLLED_LIST', listId, name: savedName, values: valueEdit ? asEntries(valueEdit.savedRows) : null },
    { type: 'UPDATE_CONTROLLED_LIST', listId, name: newName, values: valueEdit ? asEntries(valueEdit.rows) : null },
  ]
}

// A row's problems as shown: a new row's pending ones wait until it's been left.
function shownProblems(row, problems) {
  const shown = {}
  for (const [field, problem] of Object.entries(problems ?? {})) {
    if (!problem.pending || !row.isNew || row.visited) shown[field] = problem.message
  }
  return shown
}

// A controlled list as its detail view shows and edits it: what the schema says about it, its values
// (loaded on their own, as they aren't part of the schema), and the properties that use it. Its pending
// edits live in `controlledListViewModels` (one per list, kept by SchemaViewModel), held until Save as
// an item type's are. `navigation` ({ selectControlledList, closeControlledList }) moves on once a
// draft is saved or discarded, or once a list is deleted.
export function useControlledListDetailViewModel(controlledListViewModels, listId, navigation) {
  const vm = controlledListViewModels.get(listId)
  const state = useSyncExternalStore(controlledListViewModels.subscribe, vm.getSnapshot)
  const { getControlledList, getControlledLists } = useControlledListModel()
  const draft = controlledListViewModels.getDraft(listId)
  const list = draft ? draftList(draft) : getControlledList(listId)
  const values = useControlledListValues(list && !draft ? listId : null)
  if (!list) return { list: null }

  const saved = { name: list.name, valueType: list.valueType }
  const fields = { ...saved }
  for (const [key, change] of Object.entries(state.fieldChanges)) fields[key] = change.value
  const setField = (key) => (value) => vm.setField(key, value, saved[key])

  const savedRows = draft ? [] : savedRowsOf(values)
  const rows = state.valuesChange?.rows ?? savedRows ?? []
  const setRows = (next) => vm.setValues(next, savedRows)

  const nameTaken = (name) =>
    [...getControlledLists(), ...controlledListViewModels.getDrafts()].some(
      (other) => other.id !== listId && other.name.toLowerCase() === name.toLowerCase(),
    )

  const nameIssue = nameProblem(fields, nameTaken)
  const problems = valueProblems(fields.valueType, rows)

  const fieldConflicts = Object.entries(state.fieldChanges)
    .filter(([key, change]) => change.base !== saved[key] && change.value !== saved[key])
    .map(([key]) => ({
      key,
      label: OVERVIEW_LABELS[key],
      theirs: key === 'valueType' ? TYPE_LABELS[saved[key]] : saved[key],
      keepMine: () => vm.keepMine(key, saved[key]),
      useTheirs: () => vm.useTheirs(key),
    }))
  // As for a field: the values someone else saved since this edit started, unless they're the ones
  // entered here anyway.
  const change = state.valuesChange
  const valuesConflict =
    change && savedRows && !sameValues(change.base, savedRows) && !sameValues(change.rows, savedRows)
      ? [
          {
            key: 'values',
            label: 'Values',
            note: 'were changed by someone else',
            keepMine: () => vm.keepMyValues(savedRows),
            useTheirs: vm.useTheirValues,
          },
        ]
      : []

  async function save() {
    if (draft) {
      const created = {
        type: 'CREATE_CONTROLLED_LIST',
        refId: listId,
        name: fields.name.trim(),
        valueType: fields.valueType,
        values: asEntries(rows),
      }
      if (!(await vm.save([created]))) return
      const stored = getRawSchema()?.controlledLists.find((other) => other.name === created.name)
      if (stored) navigation.selectControlledList(stored.id)
      else navigation.closeControlledList()
      controlledListViewModels.discard(listId)
      return
    }
    const nameChanged = 'name' in state.fieldChanges
    await vm.save(updateMutations(listId, saved.name, nameChanged ? fields.name.trim() : null, change && { savedRows, rows }))
  }

  const usedBy = [...list.usedBy].sort(
    (a, b) => a.ownerLabel.localeCompare(b.ownerLabel) || a.propertyName.localeCompare(b.propertyName),
  )
  const detached = usedBy.map((usage) => `${usage.ownerLabel} · ${usage.propertyName}`)
  return {
    list,
    editing: state.editing,
    dirty: state.dirty,
    saving: state.saving,
    saveError: state.saveError,
    conflicts: [...fieldConflicts, ...valuesConflict],
    // Shown by the fields they're about; any of them holds Save back.
    invalid: Boolean(nameIssue) || problems.size > 0,
    startEditing: vm.startEditing,
    isDraft: Boolean(draft),
    noun: 'controlled list',
    deletion: draft
      ? null
      : {
          consequence: detached.length > 0 ? `Properties using it stop using it: ${detached.join(', ')}.` : null,
          confirm: async () => {
            await deleteDefinition({ type: 'DELETE_CONTROLLED_LIST', listId })
            navigation.closeControlledList()
            controlledListViewModels.discard(listId)
          },
        },
    cancel: draft
      ? () => {
          navigation.closeControlledList()
          controlledListViewModels.discard(listId)
        }
      : vm.cancel,
    save,
    overview: {
      fields,
      setName: setField('name'),
      nameProblem: nameIssue,
      // Only a new list's type can be chosen; a saved one's values are already of it.
      typeEditable: Boolean(draft),
      typeOptions: VALUE_TYPE_OPTIONS,
      typeLabel: TYPE_LABELS[fields.valueType] ?? fields.valueType,
      setValueType: setField('valueType'),
      usedBy,
    },
    values: {
      status: draft ? 'ready' : values.status,
      rows: rows.map((row) => ({ ...row, problems: shownProblems(row, problems.get(row.key)) })),
      editable: state.editing && savedRows !== null,
      // How a value of the list's type is entered and shown.
      type: valueTypeOf(fields.valueType),
      // Focus has left a new row, so whatever it's still missing can be pointed out.
      leave: (key) => {
        const row = rows.find((candidate) => candidate.key === key)
        if (row?.isNew && !row.visited) setRows(rows.map((other) => (other.key === key ? { ...other, visited: true } : other)))
      },
      setValue: (key, field, text) => setRows(rows.map((row) => (row.key === key ? { ...row, [field]: text } : row))),
      // A saved value is struck through until Save, so it can be kept after all; a new one just goes.
      toggleRemove: (key) => {
        const row = rows.find((candidate) => candidate.key === key)
        setRows(
          row.isNew
            ? rows.filter((other) => other.key !== key)
            : rows.map((other) => (other.key === key ? { ...other, removed: !other.removed } : other)),
        )
      },
      // Returns the new row's key.
      add: () => {
        const key = `new-value-${nextNewValue++}`
        setRows([...rows, { key, value: '', label: '', isNew: true }])
        return key
      },
    },
  }
}
