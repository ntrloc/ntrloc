/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { onBackgroundWorkChanged, onChangesetChanged } from '../global/delegate/ClusterEventDelegate'
import { fetchSandboxCategoryStatus } from '../global/delegate/WorkspaceDelegate'
import { useWorkspace } from '../global/viewmodel/useWorkspace'

/**
 * The sandbox's own categories, read again as background work moves on and as its changeset changes. Null outside a
 * sandbox, for non-admins, and until loaded.
 */
export function useSandboxCategoryNoticeViewModel() {
  const { sandbox, isAdmin } = useWorkspace()
  const sandboxId = isAdmin ? (sandbox?.id ?? null) : null
  const changesetId = sandbox?.changesetId ?? null
  const key = sandboxId && `${sandboxId}:${changesetId}`
  // Kept with the sandbox and changeset it was read for, so another's never shows.
  const [loaded, setLoaded] = useState({ key: null, status: null })

  useEffect(() => {
    if (!sandboxId) return undefined
    let current = true
    const forKey = `${sandboxId}:${changesetId}`
    const load = () =>
      fetchSandboxCategoryStatus(sandboxId)
        .then((status) => current && setLoaded({ key: forKey, status }))
        .catch(() => current && setLoaded({ key: forKey, status: null }))
    void load()
    const stopWork = onBackgroundWorkChanged(load)
    const stopChangeset = onChangesetChanged(load)
    return () => {
      current = false
      stopWork()
      stopChangeset()
    }
  }, [sandboxId, changesetId])

  const status = loaded.key === key ? loaded.status : null
  if (!status || status.types.length === 0) return null
  const differing = status.types.filter((t) => t.itemsDiffering > 0)
  return {
    evaluating: status.evaluating,
    itemsLeft: status.itemsLeft,
    evaluatingTypes: status.types.filter((t) => t.starting || t.itemsLeft > 0).map((t) => t.itemTypeName),
    itemsDiffering: differing.reduce((sum, t) => sum + t.itemsDiffering, 0),
    differingTypes: differing.map((t) => t.itemTypeName),
  }
}
