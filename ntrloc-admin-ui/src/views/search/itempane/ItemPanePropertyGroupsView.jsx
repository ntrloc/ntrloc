/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Input from '../../../controls/input/Input'
import { controlledListDisplayValue } from '../../../global/model/ControlledListValue'
import { isWideLeaf } from './ItemPaneViewModel'
import './ItemPanePropertyGroupsView.css'

// A SET/LIST controlled-list leaf is an array of {value,label} objects; a SINGLE one is just one
// (or, for an unlabeled list or a non-controlled-list property, the bare value is returned as-is
// either way -- see ControlledListValue.js's own comment).
function formatLeafValue(value) {
  if (Array.isArray(value)) return value.map((v) => controlledListDisplayValue(v)).join(', ')
  return String(controlledListDisplayValue(value))
}

// Experimental alternative to PropertyTreeView, item-pane-only for now: rather than indenting each
// nesting level, a group's full dot-path becomes a single header line, and that group's own leaf
// values lay out as a wrapping row of compact columns beneath it. Purely a renderer -- the grouping
// itself (order, path flattening) is ItemPaneViewModel's own groupProperties, not this component's
// concern (see its own comment for why). Each leaf is the shared Input control, same one
// ItemPanePropertyGroupsEditView uses in edit mode -- not `editable` here, so a leaf always renders
// as plain text, never the underlined field.
function ItemPanePropertyGroupsView({ groups }) {
  return (
    <item-pane-property-groups>
      {groups.map((group) => (
        <div key={group.path ?? '\0root'} className="item-pane-property-group">
          {group.path && <div className="item-pane-property-group-path">{group.path}</div>}
          <div className="item-pane-property-group-leaves">
            {group.leaves.map((leaf) => {
              const formatted = formatLeafValue(leaf.value)
              const className = isWideLeaf(leaf.name, formatted)
                ? 'item-pane-property-group-leaf wide'
                : 'item-pane-property-group-leaf'
              return (
                <div key={leaf.name} className={className}>
                  <Input name={leaf.name} editable={false} value={formatted} />
                </div>
              )
            })}
          </div>
        </div>
      ))}
    </item-pane-property-groups>
  )
}

export default ItemPanePropertyGroupsView
