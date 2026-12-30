/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import ModalPopupView from '@ntrloc/ui-controls/modal/ModalPopupView'
import PropertyTreeView from '../PropertyTreeView'
import './SearchResultItemView.css'

/** The MIME type a dragged result carries, for whatever it's dropped on (the Inventory canvas). */
export const ITEM_DRAG_TYPE = 'application/x-ntrloc-item'

/** `draggable` lets the card be dragged, carrying the item's id, type and label as ITEM_DRAG_TYPE. */
function SearchResultItemView({ item, onOpen, onDelete, draggable = false }) {
  const [confirmingDelete, setConfirmingDelete] = useState(false)

  function handleConfirmDelete() {
    setConfirmingDelete(false)
    onDelete(item.itemId)
  }

  return (
    <search-result-item-view
      draggable={draggable || undefined}
      onDragStart={
        draggable
          ? (event) => {
              const { itemId, itemType, displayLabel, displayBinary } = item
              event.dataTransfer.setData(ITEM_DRAG_TYPE, JSON.stringify({ itemId, itemType, displayLabel, displayBinary }))
              event.dataTransfer.effectAllowed = 'copy'
            }
          : undefined
      }
    >
      <search-result-item-header>
        <search-result-item-identity>
          <span className="search-result-item-label">{item.displayLabel}</span>
          <span className="search-result-item-type">{item.itemType}</span>
        </search-result-item-identity>
        <search-result-item-actions>
          {onDelete && item.permissions?.delete && (
            <button
              type="button"
              className="search-result-item-delete-btn"
              title="Delete"
              onClick={() => setConfirmingDelete(true)}
            >
              🗑
            </button>
          )}
          {onOpen && (
            <button type="button" className="search-result-item-open-btn" title="Open" onClick={() => onOpen(item)}>
              ↗
            </button>
          )}
        </search-result-item-actions>
      </search-result-item-header>
      <PropertyTreeView properties={item.properties} />
      <ModalPopupView
        open={confirmingDelete}
        message={`Delete "${item.displayLabel}"? This can't be undone.`}
        onConfirm={handleConfirmDelete}
        onCancel={() => setConfirmingDelete(false)}
      />
    </search-result-item-view>
  )
}

export default SearchResultItemView
