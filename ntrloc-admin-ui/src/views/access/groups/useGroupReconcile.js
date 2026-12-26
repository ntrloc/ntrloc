/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { reconcileGroupChange, reconcileMembershipChange } from '../../../global/delegate/WorkspaceDelegate'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'

/**
 * Settling group and membership items from wherever they're shown; every view showing the draft's groups then reads
 * them again (changesetEdited).
 */
export function useGroupReconcile() {
  const { changeset, changesetEdited } = useWorkspace()
  const [working, setWorking] = useState(false)
  const [error, setError] = useState(null)

  async function run(action) {
    setWorking(true)
    setError(null)
    try {
      await action()
      changesetEdited()
    } catch (e) {
      setError(e.message)
    }
    setWorking(false)
  }

  return {
    working,
    error,
    // `change`: the group change ({ groupId, version }) the reason belongs to.
    chooseForGroup: (change, reason, resolution) =>
      run(() => reconcileGroupChange(changeset.id, change.groupId, reason.field, resolution, change.version)),
    chooseForMembership: (change, resolution) =>
      run(() => reconcileMembershipChange(changeset.id, change.groupId, change.userId, resolution, change.version)),
  }
}
