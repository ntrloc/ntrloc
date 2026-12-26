/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewNamedDialog from './NewNamedDialog'

/** Starts a changeset and works in it: what's changed from then on is held there, out of live, until it's applied. */
function NewChangesetDialog({ onClose }) {
  const { startChangeset } = useWorkspace()
  return (
    <NewNamedDialog title="New changeset" what="changeset" create={startChangeset} onClose={onClose}>
      <p className="new-draft-hint">What you change while working in it stays out of live until it's applied.</p>
    </NewNamedDialog>
  )
}

export default NewChangesetDialog
