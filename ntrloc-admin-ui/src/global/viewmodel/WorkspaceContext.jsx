import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { fetchMe } from '../delegate/AccountDelegate'
import {
  acknowledgeLiveChange,
  createChangeset,
  createSandbox,
  fetchChangesetChanges,
  fetchChangesets,
  fetchSandboxes,
} from '../delegate/WorkspaceDelegate'
import { WorkspaceContext } from './useWorkspace'
import { useAccessChanged } from './useAccessChanged'
import { onChangesetChanged } from '../delegate/ClusterEventDelegate'

// Where this tab is working: which changeset its changes go into (none: live, read-only where changes must go through
// a changeset), and which sandbox it's in (none: live). Two independent choices (docs/ntrloc-conformance-discussion-
// notes.md §22): a changeset is a held set of changes, for admins, applied to live as a whole; a sandbox is an
// environment overlaying live, optionally showing a changeset, where invited users work. The choice belongs to the
// tab, not the user or the server, and is held in memory only, so a reload returns the tab to live.
//
// Views take what they need from here: Access reads and changes through the changeset (/api/changesets/{id}/...);
// Search and items read through the sandbox (/api/sandbox/{id}/...). Entering a sandbox that shows a changeset also
// works in that changeset.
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
  // invitation withdrawn) goes back to live.
  const applyLists = useCallback((openChangesets, openSandboxes) => {
    setChangesets(openChangesets)
    setSandboxes(openSandboxes)
    setChangeset((current) => (current && openChangesets.some((c) => c.id === current.id) ? current : null))
    setSandbox((current) => (current && openSandboxes.some((s) => s.id === current.id) ? current : null))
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

  // Works in a changeset (or, with null, live).
  const selectChangeset = useCallback((next) => {
    setChangeset(next ? { id: next.id, name: next.name } : null)
  }, [])

  // Enters a sandbox (or, with null, leaves it for live); one showing a changeset works in that changeset too.
  const enterSandbox = useCallback(
    (next) => {
      setSandbox(next ? { id: next.id, name: next.name, changesetId: next.changesetId ?? null } : null)
      if (next?.changesetId) {
        const shown = changesets.find((c) => c.id === next.changesetId)
        setChangeset({ id: next.changesetId, name: shown?.name ?? next.name })
      }
    },
    [changesets],
  )

  // Starts a changeset and works in it. Throws if it can't be created, for the caller to show.
  const startChangeset = useCallback(async (name) => {
    const created = await createChangeset(name)
    setChangesets((open) => (open.some((c) => c.id === created.id) ? open : [...open, created]))
    setChangeset({ id: created.id, name: created.name })
  }, [])

  // Starts a sandbox, showing a changeset (its id) or live as it is, and enters it. Throws if it can't be created.
  const startSandbox = useCallback(
    async (name, showingChangesetId) => {
      const created = await createSandbox(name, showingChangesetId)
      setSandboxes((open) => (open.some((s) => s.id === created.id) ? open : [...open, created]))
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
      enterSandbox,
      startSandbox,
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
    [changeset, sandbox, changesets, sandboxes, isAdmin, loading, error, loadAll, selectChangeset, startChangeset, enterSandbox,
      startSandbox, groupChanges, membershipChanges, roleChanges, roleAssignmentChanges, categoryChanges, pipelineChanges, notices, needsReconciling, changesMark,
      schemaMark,
      reloadChanges, changesetEdited, changesetRevision, acknowledgeNotice],
  )
  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>
}
