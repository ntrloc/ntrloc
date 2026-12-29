/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { selectDownward } from './checkboxTreeSelection'
import './CheckboxTree.css'

/**
 * A generic checkbox tree. nodes: { key, label, children?, disabled? }; selectedKeys: what's selected; onChange: the
 * new selection. What a selection means is the selection model's (checkboxTreeSelection.js). defaultExpanded: which
 * branches start open (all, unless given).
 */
function CheckboxTree({ nodes, selectedKeys, onChange, selection = selectDownward, defaultExpanded = () => true }) {
  function handleToggle(node, ancestors) {
    onChange(selection.toggle(node, ancestors, selectedKeys))
  }

  return (
    <ul className="checkbox-tree">
      {nodes.map((node) => (
        <CheckboxTreeNode
          key={node.key}
          node={node}
          ancestors={[]}
          selectedKeys={selectedKeys}
          selection={selection}
          defaultExpanded={defaultExpanded}
          onToggle={handleToggle}
        />
      ))}
    </ul>
  )
}

function CheckboxTreeNode({ node, ancestors, selectedKeys, selection, defaultExpanded, onToggle }) {
  const [expanded, setExpanded] = useState(() => defaultExpanded(node))
  const checkboxRef = useRef(null)
  const isLeaf = !node.children || node.children.length === 0
  const { checked, indeterminate, implied, disabled } = selection.stateOf(node, ancestors, selectedKeys)

  // The DOM's indeterminate state has no JSX/HTML attribute equivalent -- it can only be set
  // imperatively on the element itself.
  useEffect(() => {
    if (checkboxRef.current) checkboxRef.current.indeterminate = indeterminate
  }, [indeterminate])

  return (
    <li className="checkbox-tree-node">
      <div className="checkbox-tree-row" data-implied={implied || undefined}>
        {isLeaf ? (
          <span className="checkbox-tree-toggle-spacer" aria-hidden="true" />
        ) : (
          <button
            type="button"
            className="checkbox-tree-toggle"
            onClick={() => setExpanded((current) => !current)}
            aria-label={expanded ? 'Collapse' : 'Expand'}
            aria-expanded={expanded}
          >
            {expanded ? '▼' : '▶'}
          </button>
        )}
        <label className="checkbox-tree-label" data-disabled={disabled || undefined}>
          <input
            type="checkbox"
            ref={checkboxRef}
            checked={checked}
            disabled={disabled}
            onChange={() => onToggle(node, ancestors)}
          />
          {node.label}
        </label>
      </div>
      {!isLeaf && expanded && (
        <ul className="checkbox-tree-children">
          {node.children.map((child) => (
            <CheckboxTreeNode
              key={child.key}
              node={child}
              ancestors={[...ancestors, node]}
              selectedKeys={selectedKeys}
              selection={selection}
              defaultExpanded={defaultExpanded}
              onToggle={onToggle}
            />
          ))}
        </ul>
      )}
    </li>
  )
}

export default CheckboxTree
