/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '../../../controls/button/Button'
import ModalPopupView from '../../../controls/modal/ModalPopupView'
import CollapsiblePanel from '../../../controls/collapsible-panel/CollapsiblePanel'
import { useCollapsiblePanel } from '../../../controls/collapsible-panel/useCollapsiblePanel'
import CategoryDialog from './CategoryDialog'
import ChooseChangesetDialog from '../../../layout/ChooseChangesetDialog'
import CategoryPipelineView from './category-pipeline/CategoryPipelineView'
import { useAccessCategoriesViewModel } from './AccessCategoriesViewModel'
import './AccessCategoriesView.css'

// Two panes: a collapsible category list (own lock/collapse/float state, independent of the page
// nav sidebar's) and a main area showing every category decision pipeline bound to this item type
// (read-only; see CategoryPipelineView). There's no category-to-pipeline relationship decided yet
// (a pipeline isn't owned by one category -- it's bound to an item type, and its own carrier blocks
// can each reference several categories), so selecting a category here doesn't drive the main area yet.
function AccessCategoriesView({ itemTypeId, itemTypeName }) {
  const { categories, createCategory, updateCategory, deleteCategory, inChangeset } = useAccessCategoriesViewModel(itemTypeId)
  // Asking for a changeset, while live: categories change only in one.
  const [choosing, setChoosing] = useState(false)
  const inChangesetOrAsk = (action) => () => (inChangeset ? action() : setChoosing(true))
  const panel = useCollapsiblePanel(true)
  // One remembered pan/zoom per item type, surviving CategoryPipelineView's own key={itemTypeId}
  // remount below -- this component (unlike that one) never itself remounts just because
  // itemTypeId changes (same instance across the whole accordion/tab's lifetime), so a stable Map
  // outlives switching away and back. useState purely for the stable identity (never calling the
  // setter -- mutated in place instead, via .set() in onViewChange below), not because its own
  // value needs to drive a re-render here: a useRef would do the same job, but reading ref.current
  // during render (for initialView below) is exactly the hazard that pattern warns against, where
  // this is just a plain object read. Deliberately separate from CategoryPipelineView's own
  // reset-on-remount state (edit mode, draft positions/edge bends) -- pan/zoom is just "where am I
  // looking," worth remembering, while a draft edit is real pending state nobody would want
  // silently following them to a different pipeline.
  const [viewByItemTypeId] = useState(() => new Map())
  // null = no dialog, 'create', or the category object being edited.
  const [dialogState, setDialogState] = useState(null)
  const [pendingDelete, setPendingDelete] = useState(null)
  const [deleteError, setDeleteError] = useState(null)

  const scopeLabel = `Item type: ${itemTypeName}`

  async function handleSave({ name, description }) {
    if (dialogState === 'create') {
      await createCategory({ name, description })
    } else {
      await updateCategory(dialogState.id, { name, description })
    }
    setDialogState(null)
  }

  async function confirmDelete() {
    const category = pendingDelete
    setPendingDelete(null)
    try {
      await deleteCategory(category.id)
    } catch (e) {
      setDeleteError(e.message || 'Failed to delete category.')
    }
  }

  return (
    <access-categories-view>
      <CollapsiblePanel
        title="Categories"
        locked={panel.locked}
        collapsed={panel.collapsed}
        floating={panel.floating}
        onToggleLocked={panel.toggleLocked}
        onMouseEnter={panel.onMouseEnter}
        onMouseLeave={panel.onMouseLeave}
      >
        <Button variant="secondary" className="access-categories-new-button" onClick={inChangesetOrAsk(() => setDialogState('create'))}>
          + New Category
        </Button>
        {categories.length === 0 ? (
          <p className="status">No categories defined.</p>
        ) : (
          <ul className="access-categories-list">
            {categories.map((category) => (
              <li key={category.id}>
                <span className="access-category-name">{category.name}</span>
                <span className="access-category-actions">
                  <button type="button" className="access-category-action" onClick={inChangesetOrAsk(() => setDialogState(category))}>
                    Edit
                  </button>
                  <button type="button" className="access-category-action" onClick={inChangesetOrAsk(() => setPendingDelete(category))}>
                    Delete
                  </button>
                </span>
              </li>
            ))}
          </ul>
        )}
        {deleteError && <p className="access-categories-error">{deleteError}</p>}
      </CollapsiblePanel>

      <access-categories-pipeline-area>
        {/* key={itemTypeId} forces a fresh CategoryPipelineView (and its ViewModel) per item type --
            without it, switching item types reuses the same component instance, so mid-edit draft
            positions/edge bends (were someone to switch away mid-edit) would otherwise leak from
            whichever pipeline was viewed previously. initialView/onViewChange thread pan/zoom
            through viewByItemTypeIdRef above instead, so that one piece of state survives the
            remount -- each pipeline comes back exactly where it was left, not re-fit from scratch. */}
        <CategoryPipelineView
          key={itemTypeId}
          itemTypeId={itemTypeId}
          itemTypeName={itemTypeName}
          initialView={viewByItemTypeId.get(itemTypeId) ?? null}
          onViewChange={(view) => viewByItemTypeId.set(itemTypeId, view)}
        />
      </access-categories-pipeline-area>

      {choosing && <ChooseChangesetDialog what="Categories" onClose={() => setChoosing(false)} />}

      {dialogState && (
        <CategoryDialog
          category={dialogState === 'create' ? null : dialogState}
          scopeLabel={scopeLabel}
          onSave={handleSave}
          onCancel={() => setDialogState(null)}
        />
      )}

      <ModalPopupView
        open={!!pendingDelete}
        message={pendingDelete ? `Delete category "${pendingDelete.name}" in this changeset? When it's applied, items lose it.` : ''}
        onConfirm={confirmDelete}
        onCancel={() => setPendingDelete(null)}
      />
    </access-categories-view>
  )
}

export default AccessCategoriesView
