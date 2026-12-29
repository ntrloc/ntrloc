/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import ModifiedDot from '@ntrloc/ui-controls/modified-dot/ModifiedDot'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewChangesetDialog from './NewChangesetDialog'
import CloneChangesetDialog from './CloneChangesetDialog'
import NewSandboxDialog from './NewSandboxDialog'
import CloseDraftDialog from './CloseDraftDialog'
import ParticipantsDialog from './ParticipantsDialog'
import ReconcileDialog from './ReconcileDialog'
import './WorkspaceSwitch.css'

const LIVE = 'live'

/** A popover's action, closing it first. */
const then = (close, action) => () => {
  close()
  action()
}

/**
 * What the changeset switch offers. In live: none, and every open changeset (one attached to a sandbox enters it). In a
 * sandbox: its changeset only, once it has one; until then none, or a detached one to attach.
 */
function changesetChoices({ changeset, changesets, sandbox, changesetLocked }) {
  if (changesetLocked) {
    const attached = changesets.filter((c) => c.id === changeset?.id)
    return attached.length > 0 || !changeset ? attached.map((c) => ({ value: c.id, label: c.name })) : [{ value: changeset.id, label: changeset.name }]
  }
  if (sandbox) return [{ value: LIVE, label: 'No changeset' }, ...changesets.filter((c) => !c.sandbox).map((c) => ({ value: c.id, label: c.name }))]
  return [
    { value: LIVE, label: 'Live' },
    ...changesets.map((c) => ({ value: c.id, label: c.sandbox ? `${c.name} (in sandbox “${c.sandbox.name}”)` : c.name })),
  ]
}

/**
 * The changeset switch's popover: the changesets this tab can work in; for the one it works in, what it changes (with
 * anything to review), applying it (from live) and discarding it; and starting a new one. The lists are read again each
 * time it opens.
 */
function ChangesetOptions({ close, onNew, onClone, onClose, onReview }) {
  const workspace = useWorkspace()
  const { changeset, changesets, sandbox, changesetLocked, loading, error, loadAll, selectChangeset, reloadChanges, needsReconciling, notices } =
    workspace
  const [chooseError, setChooseError] = useState(null)
  useEffect(() => {
    void loadAll()
    reloadChanges()
  }, [loadAll, reloadChanges])
  const toReview = needsReconciling + notices.length

  async function choose(value) {
    setChooseError(null)
    try {
      await selectChangeset(value === LIVE ? null : changesets.find((c) => c.id === value))
      close()
    } catch (e) {
      setChooseError(e.message)
    }
  }

  return (
    <draft-mode-options>
      <OptionList options={changesetChoices(workspace)} value={changeset?.id ?? LIVE} onChange={(value) => void choose(value)} />
      {loading && <p className="draft-mode-note">Loading changesets…</p>}
      {(error || chooseError) && <p className="draft-mode-note draft-mode-error">{error ?? chooseError}</p>}
      {changeset && (
        <draft-mode-actions>
          {toReview > 0 && (
            <Button variant="ghost-secondary" onClick={then(close, onReview)}>
              Review… ({toReview})
            </Button>
          )}
          {!sandbox && (
            <Button variant="ghost-secondary" onClick={then(close, () => onClose('apply'))}>
              Apply changeset…
            </Button>
          )}
          <Button variant="ghost-secondary" onClick={then(close, onClone)}>
            Clone changeset…
          </Button>
          <Button variant="ghost-secondary" onClick={then(close, () => onClose('discard'))}>
            Discard changeset…
          </Button>
        </draft-mode-actions>
      )}
      {changeset && sandbox && <p className="draft-mode-note">To apply it to live, close the sandbox: it's then back in live.</p>}
      {!changesetLocked && (
        <draft-mode-actions>
          <Button variant="ghost-secondary" icon="plus" onClick={then(close, onNew)}>
            New changeset
          </Button>
        </draft-mode-actions>
      )}
    </draft-mode-options>
  )
}

// What the changeset switch shows: the changeset (with a mark if it needs attention), or where the tab is without one.
function changesetSummary(changeset, sandbox, changesMark) {
  if (!changeset) return <span className="draft-mode-summary">{sandbox ? 'No changeset' : 'Live'}</span>
  return (
    <span className="draft-mode-summary">
      <span className="changeset-badge">Changeset</span>
      {changeset.name}
      {(changesMark === 'reconcile' || changesMark === 'notice') && <ModifiedDot kind={changesMark} />}
    </span>
  )
}

// Which changeset this tab's changes go into (admins only), and its menu.
function ChangesetSwitch() {
  const { changeset, changesets, sandbox, changesMark } = useWorkspace()
  const [creating, setCreating] = useState(false)
  const [cloning, setCloning] = useState(false)
  // 'apply' | 'discard' while asking
  const [closing, setClosing] = useState(null)
  const [reviewing, setReviewing] = useState(false)
  const summary = changesetSummary(changeset, sandbox, changesMark)
  return (
    <changeset-switch data-active={changeset ? true : undefined}>
      {!changeset && changesets.length > 0 && (
        <output className="changeset-count">
          {changesets.length === 1 ? '1 unapplied changeset' : `${changesets.length} unapplied changesets`}
        </output>
      )}
      <PopoverButton summary={summary}>
        {({ close }) => (
          <ChangesetOptions
            close={close}
            onNew={() => setCreating(true)}
            onClone={() => setCloning(true)}
            onClose={setClosing}
            onReview={() => setReviewing(true)}
          />
        )}
      </PopoverButton>
      {creating && <NewChangesetDialog onClose={() => setCreating(false)} />}
      {cloning && <CloneChangesetDialog onClose={() => setCloning(false)} />}
      {closing && (
        <CloseDraftDialog
          action={closing}
          onClose={() => setClosing(null)}
          onReconcile={() => {
            setClosing(null)
            setReviewing(true)
          }}
        />
      )}
      {reviewing && <ReconcileDialog onClose={() => setReviewing(false)} />}
    </changeset-switch>
  )
}

// The sandbox switch's popover: none, plus every sandbox this user can work in; for admins, the current sandbox's
// participants and closing it, and starting a new one.
function SandboxOptions({ close, onNew, onParticipants }) {
  const { sandbox, sandboxes, isAdmin, loading, error, loadAll, enterSandbox, closeCurrentSandbox } = useWorkspace()
  const [closeError, setCloseError] = useState(null)
  useEffect(() => {
    void loadAll()
  }, [loadAll])

  function choose(value) {
    enterSandbox(value === LIVE ? null : sandboxes.find((s) => s.id === value))
    close()
  }

  // Its changeset, if any, is then back in live, where the tab goes on working in it.
  async function closeCurrent() {
    try {
      await closeCurrentSandbox()
      close()
    } catch (e) {
      setCloseError(e.message)
    }
  }

  const options = [{ value: LIVE, label: 'No sandbox' }, ...sandboxes.map((s) => ({ value: s.id, label: s.name }))]
  return (
    <draft-mode-options>
      <OptionList options={options} value={sandbox?.id ?? LIVE} onChange={choose} />
      {loading && <p className="draft-mode-note">Loading sandboxes…</p>}
      {(error || closeError) && <p className="draft-mode-note draft-mode-error">{error ?? closeError}</p>}
      {isAdmin && sandbox && (
        <draft-mode-actions>
          <Button variant="ghost-secondary" onClick={then(close, onParticipants)}>
            Participants…
          </Button>
          <Button variant="ghost-secondary" onClick={() => void closeCurrent()}>
            Close sandbox
          </Button>
        </draft-mode-actions>
      )}
      {isAdmin && (
        <draft-mode-actions>
          <Button variant="ghost-secondary" icon="plus" onClick={then(close, onNew)}>
            New sandbox
          </Button>
        </draft-mode-actions>
      )}
    </draft-mode-options>
  )
}

// Which sandbox this tab is in: admins, and a non-admin while invited to one.
function SandboxSwitch() {
  const { sandbox } = useWorkspace()
  const [creating, setCreating] = useState(false)
  const [managingParticipants, setManagingParticipants] = useState(false)
  const summary = sandbox ? (
    <span className="draft-mode-summary">
      <span className="draft-mode-badge">Sandbox</span>
      {sandbox.name}
    </span>
  ) : (
    'No sandbox'
  )
  return (
    <sandbox-switch data-active={sandbox ? true : undefined}>
      <PopoverButton summary={summary}>
        {({ close }) => <SandboxOptions close={close} onNew={() => setCreating(true)} onParticipants={() => setManagingParticipants(true)} />}
      </PopoverButton>
      {creating && <NewSandboxDialog onClose={() => setCreating(false)} />}
      {managingParticipants && <ParticipantsDialog onClose={() => setManagingParticipants(false)} />}
    </sandbox-switch>
  )
}

// Where this tab works (WorkspaceContext): the changeset its changes go into, and the sandbox it's in.
function WorkspaceSwitch() {
  const { visible, isAdmin, inChangeset, inSandbox } = useWorkspace()
  if (!visible) return null
  return (
    <draft-mode-switch data-draft={inChangeset || inSandbox ? true : undefined}>
      {isAdmin && <ChangesetSwitch />}
      <SandboxSwitch />
    </draft-mode-switch>
  )
}

export default WorkspaceSwitch
