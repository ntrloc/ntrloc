/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Dot-paths as the tree CheckboxTree takes, under a root meaning every property, now and later (no restriction), unlike
// checking each one shown.
export const ALL_PROPERTIES_KEY = ''

export function buildPropertyTree(propertyPaths) {
  const root = { key: ALL_PROPERTIES_KEY, label: '(All properties)', children: [] }
  propertyPaths.forEach((path) => {
    let cursor = root
    let keyPrefix = ''
    path.split('.').forEach((segment) => {
      keyPrefix = keyPrefix ? `${keyPrefix}.${segment}` : segment
      let child = cursor.children.find((c) => c.key === keyPrefix)
      if (!child) {
        child = { key: keyPrefix, label: segment, children: [] }
        cursor.children.push(child)
      }
      cursor = child
    })
  })
  return root
}
