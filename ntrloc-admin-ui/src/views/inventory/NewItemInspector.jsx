import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import ItemPanePropertyGroupsEditView from '../search/itempane/ItemPanePropertyGroupsEditView'
import '../search/itempane/ItemPaneView.css'

// The properties of an item not created yet, to fill in; they're kept with its node (onChange), and
// sent with everything else waiting when the canvas is saved. Remove drops the item, and the links
// drawn to it.
function NewItemInspector({ node, onChange, onRemove }) {
  // Only what may be set when creating.
  const { getCreatePropertyGroups } = useUserSchemaModel()

  return (
    <item-pane-view>
      <p className="inventory-inspector-note">Not created yet: saved with the canvas.</p>
      <ItemPanePropertyGroupsEditView
        groups={getCreatePropertyGroups(node.itemType)}
        draft={node.draft}
        onChange={(key, value) => onChange(node.itemId, key, value)}
      />
      <item-pane-actions>
        <div className="item-pane-actions-left">
          <button type="button" className="item-pane-action-btn" onClick={() => onRemove(node.itemId)}>
            <span aria-hidden="true">✕</span> Remove
          </button>
        </div>
      </item-pane-actions>
    </item-pane-view>
  )
}

export default NewItemInspector
