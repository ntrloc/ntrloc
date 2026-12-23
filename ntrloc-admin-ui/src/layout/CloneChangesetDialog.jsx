/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewNamedDialog from './NewNamedDialog'

// Clones the tab's changeset (docs/ntrloc-changesets-plan.md step 5.8): a copy with the same changes, open in live
// beside it, to try an alternative. From then on the two are separate; applying one makes the other reconcile.
function CloneChangesetDialog({ onClose }) {
  const { changeset, sandbox, cloneCurrentChangeset } = useWorkspace()
  return (
    <NewNamedDialog
      title="Clone changeset"
      what="changeset"
      actionLabel="Clone"
      initialName={`Copy of ${changeset.name}`}
      create={cloneCurrentChangeset}
      onClose={onClose}
    >
      <p className="new-draft-hint">
        {sandbox
          ? 'The copy opens in live, beside this sandbox, which keeps its changeset.'
          : 'You then work in the copy; this changeset stays open as it is.'}{' '}
        Applying either one later makes the other reconcile with live.
      </p>
    </NewNamedDialog>
  )
}

export default CloneChangesetDialog
