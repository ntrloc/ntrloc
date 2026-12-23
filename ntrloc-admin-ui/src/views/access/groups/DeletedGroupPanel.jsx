/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '../../../controls/button/Button'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { restoreGroup } from '../AccessDelegate'
import { useGrantChanges } from '../permissions/useGrantChanges'
import ReconcileItems from './ReconcileItems'
import { useGroupReconcile } from './useGroupReconcile'
import '../AccessPanels.css'
import './DeletedGroupPanel.css'

// A group the draft deletes: that, with Restore, and what live has done to it since (§13.4.1), each with
// its choices. Live still has it until the draft is applied.
function DeletedGroupPanel({ group }) {
  const { changeset, changesetEdited } = useWorkspace()
  const reconcile = useGroupReconcile()
  const groupChanges = useGrantChanges().groups
  // What live has done to it: changed it since (the group as a whole), or added subgroups under it.
  const reasons = [...groupChanges.reasonsFor(group.id, null), ...groupChanges.reasonsFor(group.id, 'deleted')]
  const change = groupChanges.groupChange(group.id) ?? { groupId: group.id, version: group.version }
  const [error, setError] = useState(null)
  const [working, setWorking] = useState(false)

  async function restore() {
    setWorking(true)
    setError(null)
    try {
      await restoreGroup(changeset.id, group)
      changesetEdited()
    } catch (e) {
      setError(e.message)
    }
    setWorking(false)
  }

  return (
    <deleted-group-panel>
      <p className="access-draft-note">
        Deleted in this changeset. Live keeps it, with its members and grants, until the changeset is applied.
      </p>
      <ReconcileItems
        reasons={reasons}
        working={reconcile.working || working}
        onChoose={(reason, choice) => void reconcile.chooseForGroup(change, reason, choice)}
      />
      {reasons.length === 0 && (
        <div>
          <Button variant="ghost-secondary" disabled={working} onClick={() => void restore()}>
            Restore
          </Button>
        </div>
      )}
      {(error || reconcile.error) && <p className="deleted-group-error">{error || reconcile.error}</p>}
    </deleted-group-panel>
  )
}

export default DeletedGroupPanel
