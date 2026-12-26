/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect } from 'react'
import { ItemPaneContent } from '../search/itempane/ItemPaneView'
import { useItemPaneViewModel } from '../search/itempane/ItemPaneViewModel'

/**
 * The selected node's item, as the search view's item pane shows it: its properties (editable when the user may),
 * links, states and categories; its binaries are nodes on the canvas instead. Tells the canvas when the item's label
 * changes or the item is deleted.
 */
function InventoryInspector({ node, onRelabel, onDeleted }) {
  const { status, item, groupedProperties, reload, writable } = useItemPaneViewModel(
    node.itemType,
    node.itemId,
  )

  const label = item?.displayLabel
  const displayBinary = item?.displayBinary
  useEffect(() => {
    if (label !== undefined) onRelabel(node.itemId, label, displayBinary)
  }, [label, displayBinary, node.itemId, onRelabel])

  if (status === 'loading' && !item) return <p className="inventory-inspector-message">Loading…</p>
  if (status === 'notFound') return <p className="inventory-inspector-message">Item not found.</p>
  if (status === 'error') return <p className="inventory-inspector-message">Failed to load item.</p>
  if (!item) return null

  return (
    <ItemPaneContent
      item={item}
      groupedProperties={groupedProperties}
      onItemDeleted={onDeleted}
      onSaved={reload}
      writable={writable}
      showBinaries={false}
    />
  )
}

export default InventoryInspector
