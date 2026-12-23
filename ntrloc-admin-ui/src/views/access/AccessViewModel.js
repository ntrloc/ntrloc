/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useAccessChanged } from '../../global/viewmodel/useAccessChanged'
import { useWorkspace } from '../../global/viewmodel/useWorkspace'
import { useShowing } from '../../global/viewmodel/useShowing'
import { fetchGroups, fetchUsers } from './AccessDelegate'

// The Access screen's own state: which tab is showing (users, groups, or permissions by item type),
// what's selected in each, and the users and groups to list: in a changeset, the draft's groups.
// `groups` are the groups there are; `listedGroups` add those the draft deletes (deleted: true), which
// the list shows struck through so they can be restored.
export function useAccessViewModel() {
  const [activeSection, setActiveSection] = useState('users')
  const [selectedUserId, setSelectedUserId] = useState(null)
  const [selectedGroupId, setSelectedGroupId] = useState(null)
  const [focusTab, setFocusTab] = useState(null)

  // Shown from elsewhere (a draft's review dialog): navigation state { focus: { kind, id, tab } } selects that
  // user or group, on that tab. Taken once, then cleared, so going back doesn't repeat it.
  const location = useLocation()
  const navigate = useNavigate()
  const focus = location.state?.focus
  const [focusTaken, setFocusTaken] = useState(null)
  if (focus && focusTaken !== location.key) {
    setFocusTaken(location.key)
    setActiveSection(focus.kind === 'user' ? 'users' : 'groups')
    if (focus.kind === 'user') setSelectedUserId(focus.id)
    else setSelectedGroupId(focus.id)
    setFocusTab(focus.tab)
  }
  useEffect(() => {
    if (focus) void navigate(location.pathname, { replace: true, state: null })
  }, [focus, location.pathname, navigate])
  const [users, setUsers] = useState([])
  const [listedGroups, setListedGroups] = useState([])
  const [status, setStatus] = useState('loading')
  const { changeset, changesetRevision } = useWorkspace()
  const draftId = changeset?.id ?? null

  // Answers for a changeset the tab has since left are dropped (see useShowing).
  const showing = useShowing(draftId)
  useEffect(() => {
    Promise.all([fetchUsers(), fetchGroups(draftId)])
      .then(([loadedUsers, loadedGroups]) => {
        if (showing.current !== draftId) return
        setUsers(loadedUsers)
        setListedGroups(loadedGroups)
        setStatus('ready')
      })
      .catch(() => showing.current === draftId && setStatus('error'))
  }, [draftId, changesetRevision, showing])

  // After a user's details change (their name or admin flag show in the list).
  const reloadUsers = useCallback(() => fetchUsers().then(setUsers), [])
  // After a group is renamed or moved (the list, and every group tree, show those).
  const reloadGroups = useCallback(
    () =>
      fetchGroups(draftId)
        .then((groups) => showing.current === draftId && setListedGroups(groups))
        .catch(() => {}),
    [draftId, showing],
  )
  // Another tab or admin changed users or groups.
  useAccessChanged(() => {
    void reloadUsers()
    void reloadGroups()
  })

  return {
    status,
    reloadUsers,
    reloadGroups,
    activeSection,
    setActiveSection,
    users,
    groups: listedGroups.filter((g) => !g.deleted),
    listedGroups,
    selectedUserId,
    focusTab,
    selectUser: (id) => {
      setFocusTab(null)
      setSelectedUserId(id)
    },
    // A selected group that isn't there any more (one the changeset made, after it's discarded or the tab goes live)
    // shows as nothing selected.
    selectedGroupId: status === 'ready' && !listedGroups.some((g) => g.id === selectedGroupId) ? null : selectedGroupId,
    selectGroup: (id) => {
      setFocusTab(null)
      setSelectedGroupId(id)
    },
  }
}
