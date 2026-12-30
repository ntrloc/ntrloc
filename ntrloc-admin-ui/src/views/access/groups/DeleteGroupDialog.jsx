/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { deleteGroup } from '../AccessDelegate'
import './DeleteGroupDialog.css'

// Asks before deleting a group, saying what goes with it: the roles it is assigned, and every subgroup below it with
// theirs. Only a dialog that has listed subgroups asks the server to delete them (force); if some
// appeared since, the server refuses and the dialog says so. In a changeset, the draft deletes them; they
// can be restored there until it's applied.
function DeleteGroupDialog({ group, subgroups, onCancel, onDeleted }) {
  const { changeset, changesetEdited } = useWorkspace()
  const [deleting, setDeleting] = useState(false)
  const [error, setError] = useState(null)

  async function confirm() {
    setDeleting(true)
    setError(null)
    try {
      await deleteGroup(changeset.id, group, subgroups.length > 0)
      // The group stays listed, struck through, so everything showing it reads again.
      changesetEdited()
      onDeleted()
    } catch (e) {
      setError(e.message)
      setDeleting(false)
    }
  }

  return (
    <Dialog
      title={`Delete group ${group.name}?`}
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
      <p className="delete-group-consequence">Its members leave it, and lose the roles it is assigned.</p>
      {subgroups.length > 0 && (
        <>
          <p className="delete-group-consequence">
            {subgroups.length === 1 ? 'Its subgroup is' : `Its ${subgroups.length} subgroups are`} deleted too, with
            the roles they are assigned:
          </p>
          <ul className="delete-group-subgroups">
            {subgroups.map((g) => (
              <li key={g.id}>{g.name}</li>
            ))}
          </ul>
        </>
      )}
      <p className="delete-group-consequence">
        {changeset ? 'In this changeset only: live is unchanged until the changeset is applied, and you can restore it here.' : "This can't be undone."}
      </p>
      {error && (
        <p className="delete-group-error" role="alert">
          {error}
        </p>
      )}
    </Dialog>
  )
}

export default DeleteGroupDialog
