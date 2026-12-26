/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
const isNode = (value) => value !== null && typeof value === 'object'

/**
 * Properties as found, structure and all: each scalar as a row, each group or list (a list's entries by position) as a
 * collapsed section to open.
 */
function PropertyTree({ properties }) {
  const entries = Array.isArray(properties) ? properties.map((value, i) => [`[${i}]`, value]) : Object.entries(properties)
  return entries.map(([name, value]) =>
    isNode(value) ? (
      <details key={name} className="item-pane-property-tree">
        <summary className="item-pane-property-name">{name}</summary>
        <PropertyTree properties={value} />
      </details>
    ) : (
      <div key={name} className="item-pane-property">
        <span className="item-pane-property-name">{name}</span>
        <span className="item-pane-property-value">{String(value)}</span>
      </div>
    ),
  )
}

export default PropertyTree
