/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import ModalPopupView from '@ntrloc/ui-controls/modal/ModalPopupView'
import CollapsiblePanel from '@ntrloc/ui-controls/collapsible-panel/CollapsiblePanel'
import { useCollapsiblePanel } from '@ntrloc/ui-controls/collapsible-panel/useCollapsiblePanel'
import CategoryDialog from './CategoryDialog'
import ChooseChangesetDialog from '../../../layout/ChooseChangesetDialog'
import CategoryPipelineView from './category-pipeline/CategoryPipelineView'
import { useAccessCategoriesViewModel } from './AccessCategoriesViewModel'
import './AccessCategoriesView.css'

/**
 * A collapsible list of the type's categories, beside its category decision pipeline (read-only). Selecting a category
 * doesn't affect the pipeline shown.
 */
function AccessCategoriesView({ itemTypeId, itemTypeName }) {
  const { categories, createCategory, updateCategory, deleteCategory, inChangeset } = useAccessCategoriesViewModel(itemTypeId)
  // Asking for a changeset, while live: categories change only in one.
  const [choosing, setChoosing] = useState(false)
  const inChangesetOrAsk = (action) => () => (inChangeset ? action() : setChoosing(true))
  const panel = useCollapsiblePanel(true)
  // Each item type's pan and zoom, remembered across the pipeline view's remounts; edits aren't.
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
