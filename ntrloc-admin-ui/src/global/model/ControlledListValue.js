/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * Whether a value is a controlled-list { value, label } object (a list with labels projects as one), rather than a
 * nested group, which is also an object. A group with only "value" and "label" leaves would look the same.
 */
export function isControlledListValue(value) {
  return (
    value !== null &&
    typeof value === 'object' &&
    !Array.isArray(value) &&
    Object.keys(value).length === 2 &&
    'value' in value &&
    'label' in value
  )
}

/**
 * Display form: the resolved label, or the bare value for an unwrapped (unlabeled-list, or non-controlled-list) scalar.
 * Arrays (SET/LIST cardinality) are handled element-wise by the caller, same as every other leaf-shape concern in this
 * codebase.
 */
export function controlledListDisplayValue(value) {
  return isControlledListValue(value) ? value.label ?? value.value : value
}

// Edit/diff form: the raw value a mutation actually submits -- never the label (rules (1)-(3) of
// the controlled-list design: label is never read on the mutation/validation path). Unwraps one
// level of {value,label}, or a SET/LIST array of them; a plain scalar or array passes through
// unchanged.
export function controlledListRawValue(value) {
  if (Array.isArray(value)) return value.map(controlledListRawValue)
  return isControlledListValue(value) ? value.value : value
}
