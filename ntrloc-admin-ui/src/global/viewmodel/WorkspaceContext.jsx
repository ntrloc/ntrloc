/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { fetchMe } from '../delegate/AccountDelegate'
import {
  acknowledgeLiveChange,
  attachChangeset,
  closeSandbox,
  createChangeset,
  cloneChangeset,
  createSandbox,
  fetchChangesetChanges,
  fetchChangesets,
  fetchSandboxes,
} from '../delegate/WorkspaceDelegate'
import { rememberAttachment, rememberAttachments } from '../delegate/draftAddress'
import { setUserSchemaSandbox } from '../model/UserSchemaCache'
import { WorkspaceContext } from './useWorkspace'
import { useAccessChanged } from './useAccessChanged'
import { onChangesetChanged } from '../delegate/ClusterEventDelegate'

// Where this tab is working: which changeset its changes go into (none: live, read-only where changes must go through
// a changeset), and which sandbox it's in (none: live). Two independent choices (docs/ntrloc-conformance-discussion-
// notes.md §22): a changeset is a held set of changes, for admins, applied to live as a whole; a sandbox is an
// environment overlaying live, optionally showing a changeset, where invited users work. The choice belongs to the
// tab, not the user or the server, and is held in memory only, so a reload returns the tab to live.
//
// Views take what they need from here: Access reads and changes through the changeset; Search and items read through
// the sandbox (/api/sandbox/{id}/...). A sandbox owns the changeset attached to it (docs/ntrloc-changesets-plan.md
// Phase 5): the tab works in it there and nowhere else, so entering the sandbox works in its changeset, choosing it
// from live enters its sandbox, and in a sandbox with none, the changeset chosen or started is attached to it. Closing
// the sandbox detaches it: the tab is back in live, still working in it.
//
// What the changeset changes (for an admin) is kept here too, for the marks that lead to each change; a view that
// changes something in it calls reloadChanges, or changesetEdited if other views showing it should read it again
// (changesetRevision counts these). A change to it from anywhere (another admin, another tab) does the same, pushed.
const NO_CHANGES = []

// Only the latest request's answer is kept, so quick changes can't leave an older answer showing. On failure the
// marks stay as they were; a changeset that has gone leaves the tab's choice elsewhere.
function loadChanges(changesetId, latestRequest, setChanges) {
  const request = ++latestRequest.current
  fetchChangesetChanges(changesetId)
    .then(({ groups, memberships, roles, roleAssignments, categories, pipelines, notices }) => {
      if (request === latestRequest.current) {
        setChanges({ changesetId, groups, memberships, roles, roleAssignments, categories: categories ?? [], pipelines: pipelines ?? [], notices })
      }
    })
    .catch(() => {})
}

// The sidebar's mark: 'reconcile' if live has moved underneath any change, 'notice' if live changed something since,
// 'modified' if there are changes, null if none.
function changesMarkOf(needsReconciling, notices, anyChanges) {
  if (needsReconciling > 0) return 'reconcile'
  if (notices.length > 0) return 'notice'
  return anyChanges ? 'modified' : null
}

export function WorkspaceProvider({ children }) {
  // { id, name } while working in a changeset; null while live.
  const [changeset, setChangeset] = useState(null)
  // { id, name, changesetId } while in a sandbox; null while live.
  const [sandbox, setSandbox] = useState(null)
  const [changesets, setChangesets] = useState([])
  const [sandboxes, setSandboxes] = useState([])
  // null until known.
  const [isAdmin, setIsAdmin] = useState(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)
  const [changes, setChanges] = useState({
    changesetId: null,
    groups: [],
    memberships: [],
    roles: [],
    roleAssignments: [],
    categories: [],
    pipelines: [],
    notices: [],
  })
  const [changesetRevision, setChangesetRevision] = useState(0)
  const changesRequest = useRef(0)

  // Takes the open changesets and sandboxes. A choice no longer among them (applied, discarded, closed, or the
  // invitation withdrawn) goes back to live; a sandbox is taken as listed (its changeset may have gone); and the tab
  // works in a changeset only where it may be changed: its sandbox while attached, live while detached.
  const applyLists = useCallback((openChangesets, openSandboxes) => {
    rememberAttachments(openChangesets)
    setChangesets(openChangesets)
    setSandboxes(openSandboxes)
    setSandbox((current) => {
      const listed = current && openSandboxes.find((s) => s.id === current.id)
      const next = listed ? { id: listed.id, name: listed.name, changesetId: listed.changesetId } : null
      setChangeset((working) => {
        const open = working && openChangesets.find((c) => c.id === working.id)
        return open && (open.sandbox?.id ?? null) === (next?.id ?? null) ? working : null
      })
      return next
    })
  }, [])

  const loadAll = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const [openChangesets, openSandboxes] = await Promise.all([fetchChangesets(), fetchSandboxes()])
      applyLists(openChangesets, openSandboxes)
    } catch (e) {
      setError(e.message)
    } finally {
      setLoading(false)
    }
  }, [applyLists])

  useEffect(() => {
    fetchMe()
      .then((me) => setIsAdmin(me.isAdmin))
      .catch(() => setIsAdmin(false))
    Promise.all([fetchChangesets(), fetchSandboxes()])
      .then(([openChangesets, openSandboxes]) => applyLists(openChangesets, openSandboxes))
      .catch((e) => setError(e.message))
  }, [applyLists])

  // What users see is read through the sandbox, as its changeset has it.
  useEffect(() => setUserSchemaSandbox(sandbox?.id ?? null, sandbox?.changesetId ?? null), [sandbox?.id, sandbox?.changesetId])

  const changesetId = changeset?.id ?? null
  const reloadChanges = useCallback(() => {
    if (changesetId && isAdmin === true) loadChanges(changesetId, changesRequest, setChanges)
  }, [changesetId, isAdmin])

  // Live can change underneath the changeset at any time: the server says so (accessChanged), and the changes are read
  // again then, as well as when the changeset menu opens.
  useEffect(reloadChanges, [reloadChanges])
  useAccessChanged(reloadChanges)

  const current = changes.changesetId === changesetId
  const groupChanges = current ? changes.groups : NO_CHANGES
  const membershipChanges = current ? changes.memberships : NO_CHANGES
  const notices = current ? changes.notices : NO_CHANGES
  const roleChanges = current ? changes.roles : NO_CHANGES
  const roleAssignmentChanges = current ? changes.roleAssignments : NO_CHANGES
  const categoryChanges = current ? changes.categories : NO_CHANGES
  const pipelineChanges = current ? changes.pipelines : NO_CHANGES
  const accessChanges = [...groupChanges, ...membershipChanges, ...roleChanges, ...roleAssignmentChanges]
  const schemaChanges = [...categoryChanges, ...pipelineChanges]
  // Each reason is an item to settle.
  const reasons = (changes) => changes.reduce((n, c) => n + c.reconcile.length, 0)
  const needsReconciling = reasons(accessChanges) + reasons(schemaChanges)
  // The sidebar's marks: Access for groups, memberships and roles (and live's notices); Schema for categories and
  // pipelines.
  const changesMark = changesMarkOf(reasons(accessChanges), notices, accessChanges.length > 0)
  const schemaMark = changesMarkOf(reasons(schemaChanges), NO_CHANGES, schemaChanges.length > 0)

  // After a change to the changeset made where other views can't see it (e.g. the review dialog).
  const changesetEdited = useCallback(() => {
    setChangesetRevision((n) => n + 1)
    reloadChanges()
  }, [reloadChanges])

  // Someone (another admin, another tab, or this one) changed this tab's changeset: its views read it again, so a
  // change appears as soon as it's saved (notes §51). Also on (re)connecting, when changes made meanwhile weren't sent.
  useEffect(
    () =>
      onChangesetChanged((change) => {
        if (changesetId && (change === null || change.changesetId === changesetId)) changesetEdited()
      }),
    [changesetId, changesetEdited],
  )

  // Acknowledges one live change; the notices are then read again.
  const acknowledgeNotice = useCallback(
    async (notice) => {
      await acknowledgeLiveChange(changesetId, notice.latest.elementKey, notice.latest.seq)
      reloadChanges()
    },
    [changesetId, reloadChanges],
  )

  // Enters a sandbox, working in its changeset if it has one (or, with null, leaves it for live, working in none).
  const enterSandbox = useCallback(
    (next) => {
      setSandbox(next ? { id: next.id, name: next.name, changesetId: next.changesetId ?? null } : null)
      const attached = next?.changesetId && changesets.find((c) => c.id === next.changesetId)
      setChangeset(next?.changesetId ? { id: next.changesetId, name: attached?.name ?? next.name } : null)
    },
    [changesets],
  )

  // Attaches a detached changeset to the sandbox the tab is in, which has none, and works in it there.
  const attachHere = useCallback(
    async (target) => {
      const updated = await attachChangeset(sandbox.id, target.id)
      rememberAttachment(target.id, sandbox.id)
      setSandbox({ id: updated.id, name: updated.name, changesetId: target.id })
      setChangeset({ id: target.id, name: target.name })
      setChangesets((open) => open.map((c) => (c.id === target.id ? { ...c, sandbox: { id: sandbox.id, name: sandbox.name } } : c)))
    },
    [sandbox],
  )

  // Works in a changeset: one attached to a sandbox there (entering it); a detached one in live, or attached to the
  // sandbox the tab is in when it has none. With null, works in none -- not while in a sandbox that has one. Throws
  // if it can't be attached, for the caller to show.
  const selectChangeset = useCallback(
    async (next) => {
      if (!next) {
        if (!sandbox?.changesetId) setChangeset(null)
      } else if (next.sandbox) {
        enterSandbox(sandboxes.find((s) => s.id === next.sandbox.id) ?? { id: next.sandbox.id, name: next.sandbox.name, changesetId: next.id })
      } else if (sandbox) {
        if (!sandbox.changesetId) await attachHere(next)
      } else {
        setChangeset({ id: next.id, name: next.name })
      }
    },
    [sandbox, sandboxes, enterSandbox, attachHere],
  )

  // Starts a changeset and works in it: in live, or attached to the sandbox the tab is in. Throws if it can't be
  // created or attached, for the caller to show.
  const startChangeset = useCallback(
    async (name) => {
      const created = { ...(await createChangeset(name)), sandbox: null }
      setChangesets((open) => (open.some((c) => c.id === created.id) ? open : [...open, created]))
      if (sandbox) await attachHere(created)
      else setChangeset({ id: created.id, name: created.name })
    },
    [sandbox, attachHere],
  )

  // Clones the tab's changeset (docs/ntrloc-changesets-plan.md step 5.8). The copy is detached in live: from live, the
  // tab goes on in the copy; in a sandbox, it stays there with the sandbox's changeset.
  const cloneCurrentChangeset = useCallback(
    async (name) => {
      const created = { ...(await cloneChangeset(changeset.id, name)), sandbox: null }
      setChangesets((open) => (open.some((c) => c.id === created.id) ? open : [...open, created]))
      if (!sandbox) setChangeset({ id: created.id, name: created.name })
    },
    [changeset, sandbox],
  )

  // Closes the sandbox the tab is in. Its changeset, detached, is open in live, and the tab goes on working in it
  // there.
  const closeCurrentSandbox = useCallback(async () => {
    await closeSandbox(sandbox.id)
    if (sandbox.changesetId) rememberAttachment(sandbox.changesetId, null)
    setSandbox(null)
    await loadAll()
  }, [sandbox, loadAll])

  // The tab's changeset was applied or discarded: it works in none, in live or in its sandbox (which shows live as
  // it is now).
  const changesetClosed = useCallback(() => {
    setChangeset(null)
    setSandbox((current) => (current ? { ...current, changesetId: null } : null))
    void loadAll()
  }, [loadAll])

  // Starts a sandbox with a changeset (its id) attached, or none, and enters it. Throws if it can't be created.
  const startSandbox = useCallback(
    async (name, showingChangesetId) => {
      const created = await createSandbox(name, showingChangesetId)
      setSandboxes((open) => (open.some((s) => s.id === created.id) ? open : [...open, created]))
      if (created.changesetId) {
        rememberAttachment(created.changesetId, created.id)
        setChangesets((open) => open.map((c) => (c.id === created.changesetId ? { ...c, sandbox: { id: created.id, name: created.name } } : c)))
      }
      enterSandbox(created)
    },
    [enterSandbox],
  )

  const value = useMemo(
    () => ({
      changeset,
      sandbox,
      inChangeset: changeset !== null,
      inSandbox: sandbox !== null,
      // In a sandbox with a changeset, which is the only one the tab can work in there.
      changesetLocked: Boolean(sandbox?.changesetId),
      changesets,
      sandboxes,
      // Hidden until the user is known, so a non-admin never sees it flash up. A non-admin sees only the sandbox
      // switch, and only while invited to a sandbox.
      visible: isAdmin === true || sandboxes.length > 0,
      isAdmin: isAdmin === true,
      loading,
      error,
      loadAll,
      selectChangeset,
      startChangeset,
      cloneCurrentChangeset,
      enterSandbox,
      startSandbox,
      closeCurrentSandbox,
      changesetClosed,
      groupChanges,
      membershipChanges,
      roleChanges,
      roleAssignmentChanges,
      categoryChanges,
      pipelineChanges,
      changesMark,
      schemaMark,
      notices,
      acknowledgeNotice,
      needsReconciling,
      reloadChanges,
      changesetEdited,
      changesetRevision,
    }),
    [changeset, sandbox, changesets, sandboxes, isAdmin, loading, error, loadAll, selectChangeset, startChangeset, cloneCurrentChangeset, enterSandbox,
      startSandbox, closeCurrentSandbox, changesetClosed, groupChanges, membershipChanges, roleChanges, roleAssignmentChanges, categoryChanges, pipelineChanges, notices, needsReconciling, changesMark,
      schemaMark,
      reloadChanges, changesetEdited, changesetRevision, acknowledgeNotice],
  )
  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>
}
