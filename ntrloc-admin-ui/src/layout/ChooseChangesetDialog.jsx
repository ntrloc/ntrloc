/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '../controls/button/Button'
import Dialog from '../controls/dialog/Dialog'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewChangesetDialog from './NewChangesetDialog'
import './NewDraftDialog.css'

// Asked when an admin starts changing something that changes only through a changeset while this tab works in none
// (docs/ntrloc-changesets-plan.md step 1.6): work in an open changeset, or start one. Either way the tab then shows
// things as the changeset has them, to make the change there. In live, one attached to a sandbox is worked on there,
// so choosing it enters the sandbox; in a sandbox, the one chosen (or started) is attached to it (Phase 5).
function ChooseChangesetDialog({ what, onClose }) {
  const { changesets, sandbox, loadAll, selectChangeset } = useWorkspace()
  const [error, setError] = useState(null)
  useEffect(() => {
    void loadAll()
  }, [loadAll])

  const choices = sandbox ? changesets.filter((c) => !c.sandbox) : changesets
  if (choices.length === 0) return <NewChangesetDialog onClose={onClose} />

  async function choose(c) {
    try {
      await selectChangeset(c)
      onClose()
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <Dialog
      title="Choose a changeset"
      onCancel={onClose}
      actions={
        <Button variant="ghost-secondary" onClick={onClose}>
          Cancel
        </Button>
      }
    >
      <p className="new-draft-hint">
        {what} change only through a changeset, and reach live when it's applied. Work in one; you'll then see {what.toLowerCase()} as it
        has them, to make your change there.
        {sandbox && ` It's then this sandbox's changeset.`}
      </p>
      {choices.map((c) => (
        <Button key={c.id} variant="secondary" onClick={() => void choose(c)}>
          {c.sandbox ? `Work in “${c.name}” (in sandbox “${c.sandbox.name}”)` : `Work in “${c.name}”`}
        </Button>
      ))}
      {error && <p className="new-draft-hint draft-mode-error">{error}</p>}
    </Dialog>
  )
}

export default ChooseChangesetDialog
