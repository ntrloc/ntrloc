import { useEffect, useState } from 'react'
import Button from '../controls/button/Button'
import PopoverButton from '../controls/popover-button/PopoverButton'
import OptionList from '../controls/option-list/OptionList'
import ModifiedDot from '../controls/modified-dot/ModifiedDot'
import { closeSandbox } from '../global/delegate/WorkspaceDelegate'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewChangesetDialog from './NewChangesetDialog'
import NewSandboxDialog from './NewSandboxDialog'
import CloseDraftDialog from './CloseDraftDialog'
import ParticipantsDialog from './ParticipantsDialog'
import ReconcileDialog from './ReconcileDialog'
import './WorkspaceSwitch.css'

const LIVE = 'live'

// A popover's action, closing it first.
const then = (close, action) => () => {
  close()
  action()
}

// The changeset switch's popover: live, plus every open changeset; for the one this tab works in, what it changes
// (with anything to review), applying and discarding it; and starting a new one. The lists are read again each time
// it opens.
function ChangesetOptions({ close, onNew, onClose, onReview }) {
  const { changeset, changesets, loading, error, loadAll, selectChangeset, reloadChanges, needsReconciling, notices } = useWorkspace()
  useEffect(() => {
    void loadAll()
    reloadChanges()
  }, [loadAll, reloadChanges])
  const toReview = needsReconciling + notices.length

  function choose(value) {
    selectChangeset(value === LIVE ? null : changesets.find((c) => c.id === value))
    close()
  }

  const options = [{ value: LIVE, label: 'Live' }, ...changesets.map((c) => ({ value: c.id, label: c.name }))]
  return (
    <draft-mode-options>
      <OptionList options={options} value={changeset?.id ?? LIVE} onChange={choose} />
      {loading && <p className="draft-mode-note">Loading changesets…</p>}
      {error && <p className="draft-mode-note draft-mode-error">{error}</p>}
      {changeset && (
        <draft-mode-actions>
          {toReview > 0 && (
            <Button variant="ghost-secondary" onClick={then(close, onReview)}>
              Review… ({toReview})
            </Button>
          )}
          <Button variant="ghost-secondary" onClick={then(close, () => onClose('apply'))}>
            Apply changeset…
          </Button>
          <Button variant="ghost-secondary" onClick={then(close, () => onClose('discard'))}>
            Discard changeset…
          </Button>
        </draft-mode-actions>
      )}
      <draft-mode-actions>
        <Button variant="ghost-secondary" icon="plus" onClick={then(close, onNew)}>
          New changeset
        </Button>
      </draft-mode-actions>
    </draft-mode-options>
  )
}

// Which changeset this tab's changes go into (admins only), and its menu.
function ChangesetSwitch() {
  const { changeset, changesets, changesMark } = useWorkspace()
  const [creating, setCreating] = useState(false)
  // 'apply' | 'discard' while asking
  const [closing, setClosing] = useState(null)
  const [reviewing, setReviewing] = useState(false)
  const summary = changeset ? (
    <span className="draft-mode-summary">
      <span className="changeset-badge">Changeset</span>
      {changeset.name}
      {(changesMark === 'reconcile' || changesMark === 'notice') && <ModifiedDot kind={changesMark} />}
    </span>
  ) : (
    'Live'
  )
  return (
    <changeset-switch data-active={changeset ? true : undefined}>
      {!changeset && changesets.length > 0 && (
        <span className="changeset-count" role="status">
          {changesets.length === 1 ? '1 unapplied changeset' : `${changesets.length} unapplied changesets`}
        </span>
      )}
      <PopoverButton summary={summary}>
        {({ close }) => (
          <ChangesetOptions close={close} onNew={() => setCreating(true)} onClose={setClosing} onReview={() => setReviewing(true)} />
        )}
      </PopoverButton>
      {creating && <NewChangesetDialog onClose={() => setCreating(false)} />}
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
  const { sandbox, sandboxes, isAdmin, loading, error, loadAll, enterSandbox } = useWorkspace()
  const [closeError, setCloseError] = useState(null)
  useEffect(() => {
    void loadAll()
  }, [loadAll])

  function choose(value) {
    enterSandbox(value === LIVE ? null : sandboxes.find((s) => s.id === value))
    close()
  }

  async function closeCurrent() {
    try {
      await closeSandbox(sandbox.id)
      enterSandbox(null)
      void loadAll()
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
