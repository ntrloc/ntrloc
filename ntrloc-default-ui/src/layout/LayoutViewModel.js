/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchActableUsers, fetchMe } from '../global/delegate/AccountDelegate'
import { useWorkspace } from '../global/viewmodel/WorkspaceContext'
import { fetchBranding } from './LayoutDelegate'

/**
 * Which system this is and its environment ({ name, environment }), and who's signed in (themselves, not whoever they act as: { displayName, email, isAdmin }),
 * once loaded; for an admin, the users they may act as (loaded when asked, `loadUsers`), filtered by `filter`; and the
 * tab's workspace (where, and as whom).
 */
export function useLayoutViewModel() {
  const [system, setSystem] = useState(null)
  const [me, setMe] = useState(null)
  const [users, setUsers] = useState([])
  const [filter, setFilter] = useState('')
  const workspace = useWorkspace()

  useEffect(() => {
    let current = true
    void fetchBranding().then((branding) => current && setSystem(branding))
    void fetchMe().then((found) => current && setMe(found))
    return () => {
      current = false
    }
  }, [])

  // Each time the menu opens, so users added since are there.
  const loadUsers = () => me?.isAdmin && fetchActableUsers().then(setUsers)
  const words = filter.trim().toLowerCase()
  const shown = users.filter((u) => !words || `${u.displayName} ${u.email}`.toLowerCase().includes(words))

  return { system, me, users: shown, filter, setFilter, loadUsers, workspace }
}
