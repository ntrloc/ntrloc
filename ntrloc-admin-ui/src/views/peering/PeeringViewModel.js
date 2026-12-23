/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useState } from 'react'
import {
  beginMaintenance,
  checkRelationship,
  decideChange,
  decideRelationship,
  endMaintenance,
  fetchAbout,
  fetchOverview,
  fetchRevocationPreview,
  moveTarget,
  proposeChange,
  removeSelf,
  requestRelationship,
  saveSelf,
} from './PeeringDelegate'
import {
  choiceFromLends,
  confirmationFor,
  describeChanges,
  describeChoice,
  describeRelease,
  copiesNote,
  lendProblems,
  lendsFromChoice,
  sendOptions,
  sameGrants,
  shapeOverview,
  validateUrl,
} from './PeeringModel'

const REFRESH_MS = 5000

// The Peering screen: this domain's relationships in both directions, kept fresh by polling (a peer's decision or
// request arrives without anything here changing), adding a peer, changing what's lent to one (§11.13: the same dialog,
// filled in with what it lends now; they decide), and deciding on what's asked of this domain -- relationships and
// changes. Revoking asks first with what it would remove, then says what it did.
function peerOf(editing, about, typedUrl) {
  if (editing) return { name: editing.name, holdsCopies: editing.holdsCopies }
  return about && about.url === typedUrl ? about : { name: null, holdsCopies: null }
}

export function usePeeringViewModel() {
  const [overview, setOverview] = useState(null)
  const [status, setStatus] = useState('loading')
  // The add/edit dialog: null, or { relationship (null to add a peer), url, choice: { [type]: { send, access } }, busy, error }
  const [editor, setEditor] = useState(null)
  const [pending, setPending] = useState(null) // { decision, relationship, release } awaiting confirmation
  const [busyId, setBusyId] = useState(null)
  const [actionError, setActionError] = useState(null)
  const [actionMessage, setActionMessage] = useState(null)
  const [pastExpanded, setPastExpanded] = useState(false)
  // Taking peering down for maintenance: null, or { until (a datetime-local value, '' if not known), note, busy, error }
  const [maintenanceForm, setMaintenanceForm] = useState(null)
  // Changing this domain's name and URL: null, or { name, url, busy, error }. Open whenever they aren't set yet.
  const [selfForm, setSelfForm] = useState(null)
  // Where a peer this domain sends to is reached: null, or { relationship, url, busy, error }
  const [moveForm, setMoveForm] = useState(null)

  const reload = useCallback(async () => {
    try {
      setOverview(shapeOverview(await fetchOverview()))
      setStatus('ready')
    } catch {
      setStatus((current) => (current === 'ready' ? current : 'error'))
    }
  }, [])

  useEffect(() => {
    void reload()
    const timer = setInterval(() => void reload(), REFRESH_MS)
    return () => clearInterval(timer)
  }, [reload])

  const choice = editor?.choice ?? {}
  const editing = editor?.relationship ?? null
  const urlError = editor && !editing ? validateUrl(editor.url) : null
  // What the peer says of itself: for a relationship, as it said in its signed answers; for a new peer, as it says when
  // asked (unsigned, so only a hint -- it refuses what it can't hold anyway).
  const [about, setAbout] = useState(null) // { url, name, holdsCopies } for the URL being typed
  const typedUrl = editor && !editing && !urlError ? editor.url.trim() : null
  useEffect(() => {
    if (!typedUrl) return
    let current = true
    const timer = setTimeout(async () => {
      const said = await fetchAbout(typedUrl)
      if (current) setAbout(said ? { url: typedUrl, ...said } : null)
    }, 400)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [typedUrl])
  const peer = peerOf(editing, about, typedUrl)
  const lends = lendsFromChoice(choice)
  const unchanged = editing != null && sameGrants(lends, editing.rawLends)
  const updateChoice = (update) => setEditor((e) => ({ ...e, choice: update(e.choice) }))

  async function submit() {
    setEditor((e) => ({ ...e, busy: true, error: null }))
    try {
      if (editing) await proposeChange(editing.id, lends)
      // Lookups are offered whenever something is lent with access (§11.12), which is what they're for.
      else await requestRelationship(editor.url.trim(), lends.some((l) => l.access), lends)
      setEditor(null)
      await reload()
    } catch (e) {
      setEditor((current) => current && { ...current, busy: false, error: e.message })
    }
  }

  async function run(id, action) {
    setBusyId(id)
    setActionError(null)
    setActionMessage(null)
    try {
      const result = await action()
      await reload()
      return result
    } catch (e) {
      setActionError(e.message)
      return null
    } finally {
      setBusyId(null)
    }
  }

  async function submitSelf() {
    const form = selfForm ?? { name: '', url: '' }
    setSelfForm({ ...form, busy: true, error: null })
    try {
      await saveSelf(form.name.trim(), form.url.trim())
      setSelfForm(null)
      await reload()
    } catch (e) {
      setSelfForm({ ...form, busy: false, error: e.message })
    }
  }

  async function submitMove() {
    setMoveForm((f) => ({ ...f, busy: true, error: null }))
    try {
      await moveTarget(moveForm.relationship.id, moveForm.url.trim())
      setMoveForm(null)
      await reload()
    } catch (e) {
      setMoveForm((f) => f && { ...f, busy: false, error: e.message })
    }
  }

  // Peers are told until when as an instant: the time typed is the admin's own.
  async function takeDown() {
    const { until, note } = maintenanceForm
    setMaintenanceForm((f) => ({ ...f, busy: true, error: null }))
    try {
      await beginMaintenance(until ? new Date(until).toISOString() : null, note.trim() || null)
      setMaintenanceForm(null)
      await reload()
    } catch (e) {
      setMaintenanceForm((f) => f && { ...f, busy: false, error: e.message })
    }
  }

  async function askToDecide(decision, relationship) {
    if (decision !== 'revoke') {
      setPending({ decision, relationship })
      return
    }
    const release = await run(relationship.id, () => fetchRevocationPreview(relationship.id))
    if (release) setPending({ decision, relationship, release })
  }

  async function confirm() {
    const { decision, relationship } = pending
    setPending(null)
    const result = await run(relationship.id, () =>
      decision.endsWith('-change') ? decideChange(relationship.id, decision.replace('-change', '')) : decideRelationship(relationship.id, decision),
    )
    if (result && decision === 'revoke') {
      setActionMessage(`Revoked the relationship with "${relationship.name}" and removed ${describeRelease(result.released)}.`)
    }
  }

  // Unset, the form is always open, empty: there's nothing else to show.
  const editingSelf = selfForm != null || (overview != null && !overview.ready)
  const selfValues = selfForm ?? { name: '', url: '', busy: false, error: null }
  const selfUrlError = editingSelf ? validateUrl(selfValues.url) : null
  const moveUrlError = moveForm ? validateUrl(moveForm.url) : null

  return {
    status,
    overview,
    // This domain's name and URL
    editingSelf,
    selfName: selfValues.name,
    selfUrl: selfValues.url,
    setSelfName: (name) => setSelfForm((f) => ({ ...(f ?? { url: '', busy: false, error: null }), name })),
    setSelfUrl: (url) => setSelfForm((f) => ({ ...(f ?? { name: '', busy: false, error: null }), url })),
    selfUrlError,
    selfError: selfValues.error ?? null,
    selfBusy: selfValues.busy ?? false,
    canSaveSelf: !selfValues.busy && selfValues.name.trim() !== '' && selfValues.url.trim() !== '' && !selfUrlError,
    changeSelf: () => setSelfForm({ name: overview.domain, url: overview.url, busy: false, error: null }),
    cancelSelf: () => setSelfForm(null),
    saveSelf: () => void submitSelf(),
    removeSelf: () => run('self', removeSelf),
    // Where a peer is reached
    moveOpen: moveForm != null,
    moving: moveForm?.relationship ?? null,
    moveUrl: moveForm?.url ?? '',
    setMoveUrl: (url) => setMoveForm((f) => ({ ...f, url })),
    moveUrlError,
    moveError: moveForm?.error ?? null,
    canMove: moveForm != null && !moveForm.busy && moveForm.url.trim() !== '' && !moveUrlError && moveForm.url.trim() !== moveForm.relationship.url,
    openMove: (relationship) => setMoveForm({ relationship, url: relationship.url, busy: false, error: null }),
    closeMove: () => setMoveForm(null),
    submitMove: () => void submitMove(),
    // The add/edit dialog
    editorOpen: editor != null,
    editing,
    openAdd: () => setEditor({ relationship: null, url: '', choice: {}, busy: false, error: null }),
    openEdit: (relationship) =>
      setEditor({ relationship, url: relationship.url, choice: choiceFromLends(relationship.rawLends), busy: false, error: null }),
    closeEditor: () => setEditor(null),
    url: editor?.url ?? '',
    setUrl: (url) => setEditor((e) => ({ ...e, url })),
    urlError,
    canSubmit:
      editor != null &&
      !editor.busy &&
      (editing ? !unchanged : editor.url.trim() !== '' && !urlError) &&
      lends.length > 0 &&
      lendProblems(choice, overview?.brought, peer.holdsCopies).length === 0,
    submitting: editor?.busy ?? false,
    editorError: editor?.error ?? null,
    lendProblems: lendProblems(choice, overview?.brought, peer.holdsCopies),
    sendOptions: sendOptions(peer.holdsCopies),
    copiesNote: copiesNote(peer.name, peer.holdsCopies),
    // What the edit would do, type by type (nothing for a new peer: everything's new).
    changes: editing ? describeChanges(editing.rawLends, lends, 'outbound') : [],
    unchanged,
    submit: () => void submit(),
    sendOf: (type) => choice[type]?.send ?? 'NONE',
    accessOf: (type) => choice[type]?.access ?? false,
    choiceOf: (type) => describeChoice(choice[type]?.send ?? 'NONE', choice[type]?.access ?? false, overview?.brought?.[type]),
    // Placeholders need access, so choosing them turns it on; it can still be turned off, and the problem is shown.
    setSend: (type, send) =>
      updateChoice((c) => {
        const current = c[type] ?? { send: 'NONE', access: false }
        return { ...c, [type]: { send, access: send === 'PLACEHOLDER' ? true : current.access } }
      }),
    toggleAccess: (type) =>
      updateChoice((c) => {
        const current = c[type] ?? { send: 'NONE', access: false }
        return { ...c, [type]: { ...current, access: !current.access } }
      }),
    busyId,
    actionError,
    actionMessage,
    check: (relationship) => run(relationship.id, () => checkRelationship(relationship.id)),
    askToDecide: (decision, relationship) => void askToDecide(decision, relationship),
    confirmation: pending ? confirmationFor(pending.decision, pending.relationship, pending.release) : null,
    confirm: () => void confirm(),
    cancelDecision: () => setPending(null),
    pastExpanded,
    togglePast: () => setPastExpanded((expanded) => !expanded),
    // Maintenance
    maintenanceFormOpen: maintenanceForm != null,
    openMaintenance: () => setMaintenanceForm({ until: '', note: '', busy: false, error: null }),
    closeMaintenance: () => setMaintenanceForm(null),
    maintenanceUntil: maintenanceForm?.until ?? '',
    setMaintenanceUntil: (until) => setMaintenanceForm((f) => ({ ...f, until })),
    maintenanceNote: maintenanceForm?.note ?? '',
    setMaintenanceNote: (note) => setMaintenanceForm((f) => ({ ...f, note })),
    maintenanceBusy: maintenanceForm?.busy ?? false,
    maintenanceError: maintenanceForm?.error ?? null,
    takeDown: () => void takeDown(),
    bringBack: () => run('maintenance', endMaintenance),
  }
}
