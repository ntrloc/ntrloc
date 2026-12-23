/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '../controls/button/Button'
import Dialog from '../controls/dialog/Dialog'
import { applyChangeset, discardChangeset, fetchChangesetImpact } from '../global/delegate/WorkspaceDelegate'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import './CloseDraftDialog.css'

// What applying would do (docs/ntrloc-changesets-plan.md Phases 2 and 3): who gains and loses what, the configuration
// warnings it adds or clears, and how many items a changed pipeline would categorize differently (they move in the
// background once it's applied, step 5.6). Read when the Apply dialog opens.

// "Cover: 2 would gain 'Approved', 1 would lose 'Draft'" (of the first N, for a type with more).
function itemLine({ itemType, examined, total, moves }) {
  const parts = moves.flatMap((m) => [
    ...(m.gains > 0 ? [`${m.gains} would gain '${m.category}'`] : []),
    ...(m.losses > 0 ? [`${m.losses} would lose '${m.category}'`] : []),
  ])
  const of = total > examined ? ` (of the first ${examined} of ${total})` : ''
  return `${itemType}: ${parts.length === 0 ? 'no item would change category' : parts.join(', ')}${of}`
}

function ImpactSummary({ changesetId }) {
  const [impact, setImpact] = useState(null)
  const [error, setError] = useState(null)
  useEffect(() => {
    let current = true
    fetchChangesetImpact(changesetId)
      .then((result) => current && setImpact(result))
      .catch((e) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [changesetId])
  if (error) return <p className="close-draft-text close-draft-error">{error}</p>
  if (!impact) return <p className="close-draft-text">Working out what it would change…</p>
  const { people, warningsAdded, warningsCleared } = impact
  const items = impact.items ?? []
  if (people.length + warningsAdded.length + warningsCleared.length + items.length === 0) {
    return <p className="close-draft-text">It changes no one's access.</p>
  }
  return (
    <close-draft-impact>
      {people.length > 0 && <h4 className="close-draft-heading">What it changes for people</h4>}
      <ul className="close-draft-impact-people">
        {people.map((p) => (
          <li key={p.userId}>
            <strong>{p.name}</strong>
            <ul className="close-draft-facts">
              {p.gains.map((g) => (
                <li key={`+${g}`} className="close-draft-gain">
                  {g}
                </li>
              ))}
              {p.losses.map((l) => (
                <li key={`-${l}`} className="close-draft-loss">
                  no longer {l}
                </li>
              ))}
            </ul>
          </li>
        ))}
      </ul>
      {warningsAdded.length > 0 && (
        <>
          <h4 className="close-draft-heading">Warnings it adds</h4>
          <ul className="close-draft-facts">
            {warningsAdded.map((w) => (
              <li key={w} className="close-draft-warning">
                {w}
              </li>
            ))}
          </ul>
        </>
      )}
      {warningsCleared.length > 0 && (
        <>
          <h4 className="close-draft-heading">Warnings it clears</h4>
          <ul className="close-draft-facts">
            {warningsCleared.map((w) => (
              <li key={w}>{w}</li>
            ))}
          </ul>
        </>
      )}
      {items.length > 0 && (
        <>
          <h4 className="close-draft-heading">Items its pipelines would categorize differently</h4>
          <p className="close-draft-text">Once it's applied, existing items are recalculated in the background; Operations shows the progress.</p>
          <ul className="close-draft-facts close-draft-items">
            {items.map((i) => (
              <li key={i.itemTypeId}>{itemLine(i)}</li>
            ))}
          </ul>
        </>
      )}
    </close-draft-impact>
  )
}

// What applying did, by family and outcome.
const LABELS = { APPLIED: 'made in live', ALREADY_LIVE: 'already in live', DROPPED: 'dropped (what it named was gone)' }
const OUTCOMES = [
  { family: 'categories', one: 'category change', many: 'category changes' },
  { family: 'roles', one: 'role change', many: 'role changes' },
  { family: 'pipelines', one: 'pipeline change', many: 'pipeline changes' },
  { family: 'groups', one: 'group change', many: 'group changes' },
  { family: 'memberships', one: 'membership change', many: 'membership changes' },
]

function outcomeLines(applied) {
  return OUTCOMES.flatMap(({ family, one, many }) =>
    Object.entries(LABELS)
      .map(([outcome, label]) => {
        const count = (applied[family] ?? []).filter((c) => c.outcome === outcome).length
        if (count === 0) return null
        const noun = count === 1 ? one : many
        return `${count} ${noun} ${label}`
      })
      .filter(Boolean),
  )
}

// Applies or discards this tab's changeset, after asking. Applying (from live: a changeset attached to a sandbox is
// applied once the sandbox is closed) shows first what it would change, then what happened to its changes. Discarding
// in a sandbox leaves the sandbox showing live as it is. Either way the tab works in no changeset after. A changeset
// with changes live has moved underneath can't be applied until they're reconciled (the server checks too).
function CloseDraftDialog({ action, onClose, onReconcile }) {
  const { changeset, sandbox, changesetClosed, needsReconciling } = useWorkspace()
  // Kept from when the dialog opened: closing the changeset leaves it, and changeset becomes null.
  const [{ id: changesetId, name }] = useState(() => changeset)
  const [working, setWorking] = useState(false)
  const [error, setError] = useState(null)
  const [applied, setApplied] = useState(null)
  const applying = action === 'apply'
  const blocked = applying && needsReconciling > 0
  const sandboxNote = sandbox ? ' The sandbox stays, showing live as it is.' : ''
  const question = applying
    ? `Apply “${name}”? Its changes go into live for everyone, and it closes.`
    : `Discard “${name}”? Its changes are thrown away, and it closes. Live is unchanged.${sandboxNote}`

  async function confirm() {
    setWorking(true)
    setError(null)
    try {
      if (applying) setApplied(await applyChangeset(changesetId))
      else await discardChangeset(changesetId)
      changesetClosed()
      if (!applying) onClose()
    } catch (e) {
      setError(e.message)
      setWorking(false)
    }
  }

  if (applied) {
    const lines = outcomeLines(applied)
    return (
      <Dialog
        title="Changeset applied"
        onCancel={onClose}
        actions={
          <Button variant="secondary" onClick={onClose}>
            Done
          </Button>
        }
      >
        <p className="close-draft-text">“{name}” is applied and closed. You're back in live.</p>
        {lines.length === 0 ? (
          <p className="close-draft-text">It didn't change anything.</p>
        ) : (
          <ul className="close-draft-outcomes">
            {lines.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
        )}
      </Dialog>
    )
  }

  return (
    <Dialog
      title={applying ? 'Apply changeset' : 'Discard changeset'}
      onCancel={onClose}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onClose} disabled={working}>
            Cancel
          </Button>
          {blocked && (
            <Button variant="ghost-secondary" onClick={onReconcile}>
              Reconcile…
            </Button>
          )}
          <Button variant={applying ? 'secondary' : 'danger'} onClick={confirm} disabled={working || blocked}>
            {applying ? 'Apply' : 'Discard'}
          </Button>
        </>
      }
    >
      <p className="close-draft-text">{question}</p>
      {applying && <ImpactSummary changesetId={changesetId} />}
      {blocked && (
        <p className="close-draft-text close-draft-error">
          {needsReconciling === 1 ? '1 change needs' : `${needsReconciling} changes need`} reconciling with live before
          this changeset can be applied.
        </p>
      )}
      {error && <p className="close-draft-text close-draft-error">{error}</p>}
    </Dialog>
  )
}

export default CloseDraftDialog
