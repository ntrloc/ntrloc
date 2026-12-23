/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import ItemPanePropertyGroupsEditView from '../search/itempane/ItemPanePropertyGroupsEditView'
import { EditTarget, ItemPaneLinkConformance } from '../search/itempane/ItemPaneView'
import { editableGroupsFor, editTargets } from '../search/itempane/ItemPaneViewModel'
import '../search/itempane/ItemPaneView.css'

// A link drawn on the canvas: the two items it joins, what each calls it, and its properties to
// edit (onChange). Changes wait, like a new link does, until the canvas is saved. A link not created
// yet can be removed (onRemove). A saved link is edited by its own edit (docs/ntrloc-schema-evolution-plan.md step
// 5.7): at its own revision, or towards a newer one (onTarget), as the item pane does.
function LinkInspector({ link, from, to, changed, onChange, onTarget, onRemove }) {
  const { getLinkCreatePropertyGroups } = useUserSchemaModel()
  // Until it's saved, what may be set when adding it; then its own edit, at the revision the edit aims at.
  const groups = link.saved
    ? editableGroupsFor({ edit: link.edit, properties: link.properties ?? {} }, link.target ?? null)
    : getLinkCreatePropertyGroups(link.fromType, link.fromName)
  const targets = link.saved ? editTargets(link.edit) : []

  return (
    <item-pane-view>
      <table className="inventory-link-ends">
        <thead>
          <tr>
            <th>Item</th>
            <th>Calls this link</th>
          </tr>
        </thead>
        <tbody>
          <LinkEnd node={from} name={link.fromName} />
          <LinkEnd node={to} name={link.toName} />
        </tbody>
      </table>
      {!link.saved && <p className="inventory-inspector-note">New link: created when the canvas is saved.</p>}
      {changed && <p className="inventory-inspector-note">Changed: saved with the canvas.</p>}
      {link.saved && <ItemPaneLinkConformance conformance={link.conformance} toMeet={link.edit?.toMeet ?? []} />}
      {targets.length > 0 && (
        <EditTarget targets={targets} own={link.edit.revision} value={link.target ?? link.edit.revision} onChange={(r) => onTarget(link.id, r)} />
      )}
      {groups.length === 0 ? (
        <p className="inventory-inspector-note">This link has no properties.</p>
      ) : (
        <ItemPanePropertyGroupsEditView
          groups={groups}
          draft={link.draft}
          onChange={(key, value) => onChange(link.id, key, value)}
        />
      )}
      {!link.saved && (
        <item-pane-actions>
          <div className="item-pane-actions-left">
            <button type="button" className="item-pane-action-btn" onClick={() => onRemove(link.id)}>
              <span aria-hidden="true">✕</span> Remove
            </button>
          </div>
        </item-pane-actions>
      )}
    </item-pane-view>
  )
}

function LinkEnd({ node, name }) {
  return (
    <tr>
      <td>
        <span className="inventory-link-end-label">{node.displayLabel}</span>
        <span className="inventory-link-end-type">{node.itemType}</span>
      </td>
      <td className="inventory-link-end-name">{name}</td>
    </tr>
  )
}

export default LinkInspector
