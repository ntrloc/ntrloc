/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { controlledListDisplayValue, isControlledListValue } from '../../global/model/ControlledListValue'
import './PropertyTreeView.css'

/**
 * An item's properties as a tree by dot-path, each group said once: at each level leaves before subtrees, each
 * alphabetical.
 */
function PropertyTreeView({ properties }) {
  return (
    <property-tree-view>
      <PropertyTreeLevel properties={properties} />
    </property-tree-view>
  )
}

function PropertyTreeLevel({ properties }) {
  const keys = Object.keys(properties ?? {}).sort((a, b) => {
    const aIsGroup = isGroup(properties[a])
    const bIsGroup = isGroup(properties[b])
    if (aIsGroup !== bIsGroup) return aIsGroup ? 1 : -1
    return a.localeCompare(b)
  })

  return (
    <ul className="property-tree-level">
      {keys.map((key) => {
        const value = properties[key]
        return (
          <li key={key} className="property-tree-node">
            {isGroup(value) ? (
              <>
                <span className="property-tree-group-name">{key}</span>
                <PropertyTreeLevel properties={value} />
              </>
            ) : (
              <div className="property-tree-leaf">
                <span className="property-tree-leaf-name">{key}</span>
                <span className="property-tree-leaf-value">{formatLeafValue(value)}</span>
              </div>
            )}
          </li>
        )
      })}
    </ul>
  )
}

// Same leaf/group split flattenProperties.js already uses: a plain object is a nested group to
// recurse into, everything else (including arrays) is a leaf value as-is -- except a
// {value,label} controlled-list leaf, which is a leaf's own value, not a group (see
// ControlledListValue.js's own comment).
function isGroup(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value) && !isControlledListValue(value)
}

/** A SET/LIST controlled-list leaf is an array of {value,label} objects; a SINGLE one is just one. */
function formatLeafValue(value) {
  if (Array.isArray(value)) return value.map((v) => controlledListDisplayValue(v)).join(', ')
  return String(controlledListDisplayValue(value))
}

export default PropertyTreeView
