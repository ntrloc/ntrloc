import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import ItemPanePropertyGroupsEditView from '../search/itempane/ItemPanePropertyGroupsEditView'
import '../search/itempane/ItemPaneView.css'

// A link drawn on the canvas: the two items it joins, what each calls it, and its properties to
// edit (onChange). Changes wait, like a new link does, until the canvas is saved. A link not created
// yet can be removed (onRemove).
function LinkInspector({ link, from, to, changed, onChange, onRemove }) {
  const { getLinkPropertyGroups } = useUserSchemaModel()
  // Until it's saved, what may be set when adding it; then what can be seen of it.
  const groups = getLinkPropertyGroups(link.fromType, link.fromName, { creating: !link.saved })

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
