/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import './item-type/PropertyEditDialog.css'
import './DefinitionActions.css'

/**
 * An editor header's actions: Edit and (once saved) Delete, which asks first; while editing, Cancel and Save. vm: the
 * editor's view model. onEdit replaces vm.startEditing. edit and remove false leave that part out.
 */
function DefinitionActions({ vm, name, onEdit = vm.startEditing, edit = true, remove = true }) {
  const [confirming, setConfirming] = useState(false)
  if (vm.editing) {
    if (!edit) return null
    return (
      <definition-actions>
        <Button variant="ghost-secondary" icon="x" onClick={vm.cancel} disabled={vm.saving}>
          Cancel
        </Button>
        <Button variant="ghost-secondary" icon="check" onClick={vm.save} disabled={vm.saving || vm.conflicts.length > 0 || Boolean(vm.invalid)}>
          {vm.saving ? 'Saving…' : 'Save'}
        </Button>
      </definition-actions>
    )
  }
  return (
    <definition-actions>
      {edit && (
        <Button variant="ghost-secondary" icon="edit" onClick={onEdit}>
          Edit
        </Button>
      )}
      {remove && vm.deletion && (
        <Button variant="ghost-danger" icon="trash" onClick={() => setConfirming(true)}>
          Delete
        </Button>
      )}
      {confirming && (
        <DeleteDialog noun={vm.noun} name={name} deletion={vm.deletion} onCancel={() => setConfirming(false)} />
      )}
    </definition-actions>
  )
}

/**
 * Says what else goes with it, and shows why the server refused, if it does -- e.g. while there are still items of an
 * item type. Once deleted, the view model has already moved on from it.
 */
function DeleteDialog({ noun, name, deletion, onCancel }) {
  const [deleting, setDeleting] = useState(false)
  const [error, setError] = useState(null)

  async function confirm() {
    setDeleting(true)
    setError(null)
    try {
      await deletion.confirm()
    } catch (e) {
      setError(e.message)
      setDeleting(false)
    }
  }

  return (
    <Dialog
      title={`Delete ${noun} ${name}?`}
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel} disabled={deleting}>
            Cancel
          </Button>
          <Button variant="danger" onClick={confirm} disabled={deleting}>
            {deleting ? 'Deleting…' : 'Delete'}
          </Button>
        </>
      }
    >
      {deletion.consequence && <p className="definition-delete-consequence">{deletion.consequence}</p>}
      <p className="definition-delete-consequence">
        {deletion.restorable ? 'It can be restored from Removed.' : "This can't be undone."}
      </p>
      {error && (
        <p className="property-edit-error" role="alert">
          {error}
        </p>
      )}
    </Dialog>
  )
}

export default DefinitionActions
