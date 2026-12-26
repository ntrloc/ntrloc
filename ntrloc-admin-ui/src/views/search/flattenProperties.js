/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { isControlledListValue } from '../../global/model/ControlledListValue'

/** An item's properties as dot-path and value pairs; a labelled controlled-list value is kept whole. */
export function flattenProperties(properties, prefix = '') {
  return Object.entries(properties ?? {}).flatMap(([key, value]) => {
    const path = prefix ? `${prefix}.${key}` : key
    if (value !== null && typeof value === 'object' && !Array.isArray(value) && !isControlledListValue(value)) {
      return flattenProperties(value, path)
    }
    return [[path, value]]
  })
}
