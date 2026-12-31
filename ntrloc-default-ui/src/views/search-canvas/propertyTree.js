/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * A type's properties as the tree its groups make: { kind: 'leaf', path, name, property } or { kind: 'group', path,
 * name, children }. A path is the dot-path the server takes ("dimensions.height"); an item's values are nested the
 * same way ({ dimensions: { height: 12 } }).
 */
export function propertyTree(properties = [], groups = [], prefix = '') {
  const pathOf = (name) => (prefix ? `${prefix}.${name}` : name)
  return [
    ...properties.map((property) => ({ kind: 'leaf', path: pathOf(property.name), name: property.name, property })),
    ...groups.map((group) => ({
      kind: 'group',
      path: pathOf(group.name),
      name: group.name,
      children: propertyTree(group.properties, group.groups, pathOf(group.name)),
    })),
  ]
}

/** A type's (or a create schema type's) tree. */
export const treeOf = (type) => propertyTree(type?.properties, type?.groups)

/** Every leaf of a tree, in order. */
export const leavesOf = (tree) => tree.flatMap((node) => (node.kind === 'leaf' ? [node] : leavesOf(node.children)))

/** A path as words: "dimensions › height". */
export const labelOf = (path) => path.replaceAll('.', ' › ')

/** The value at a path in nested values. */
export function valueAt(values, path) {
  return path.split('.').reduce((at, name) => (at === null || at === undefined ? undefined : at[name]), values)
}

/** Nested values with the value at a path set, leaving the rest as they were. */
export function withValueAt(values, path, value) {
  const [name, ...rest] = path.split('.')
  if (rest.length === 0) return { ...values, [name]: value }
  const inner = values?.[name]
  return { ...values, [name]: withValueAt(inner && typeof inner === 'object' && !Array.isArray(inner) ? inner : {}, rest.join('.'), value) }
}

/** A value as stored, without the label a controlled list's value can come with ({ value, label }). */
export function rawValue(value) {
  if (Array.isArray(value)) return value.map(rawValue)
  return value !== null && typeof value === 'object' && 'value' in value ? value.value : value
}

/** A value as words: a controlled list's by its label, several comma-separated. */
export function displayValue(value) {
  if (Array.isArray(value)) return value.map(displayValue).join(', ')
  if (value !== null && typeof value === 'object' && 'value' in value) return String(value.label ?? value.value)
  return String(value)
}

/** Whether there's a value to show: not absent, not blank, not an empty list. */
export const present = (value) => value !== null && value !== undefined && value !== '' && !(Array.isArray(value) && value.length === 0)

/** Whether a property holds several values (in order: LIST; without repeats: SET). */
export const multiValued = (property) => property?.cardinality === 'LIST' || property?.cardinality === 'SET'
