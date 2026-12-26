/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { addUserToGroup, removeUserFromGroup } from '../AccessDelegate'
import { groupHierarchy } from '../permissions/grantModel'

const EVERYONE = 'everyone'

/**
 * The Group membership tab: the whole group hierarchy, ticked where the user was added directly. CheckboxTree's
 * selectUpward shows the groups above those as implied. In a changeset, the draft's groups and memberships.
 */
export function useUserGroupsViewModel({ detail, allGroups, reload }) {
  const { user, groups } = detail
  const { changeset, reloadChanges } = useWorkspace()
  const changesetId = changeset?.id ?? null
  const [error, setError] = useState(null)

  const directGroupIds = groups.map((g) => g.id)
  const directGroupKeys = new Set(directGroupIds)
  // Everyone is in everyone.
  const groupTree = groupHierarchy(allGroups, (g) => ({ disabled: g.name === EVERYONE }))

  async function run(action) {
    setError(null)
    try {
      await action()
      await reload()
      reloadChanges()
    } catch (e) {
      setError(e.message)
    }
  }

  // A click changes one membership, against that group's version; find which and make that call. Only in a changeset
  // (`inChangesetOr` asks for one while live).
  function setDirectGroups(next, inChangesetOr) {
    const joined = [...next].find((id) => !directGroupKeys.has(id))
    const left = directGroupIds.find((id) => !next.has(id))
    const group = (id) => allGroups.find((g) => g.id === id)
    inChangesetOr(() => {
      if (joined) void run(() => addUserToGroup(changesetId, user.id, group(joined)))
      else if (left) void run(() => removeUserFromGroup(changesetId, user.id, group(left)))
    })
  }

  return { groupTree, directGroupKeys, setDirectGroups, error }
}
