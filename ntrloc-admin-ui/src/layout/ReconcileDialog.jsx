import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import Button from '../controls/button/Button'
import Dialog from '../controls/dialog/Dialog'
import ModifiedDot from '../controls/modified-dot/ModifiedDot'
import { useDraftMode } from '../global/viewmodel/useDraftMode'
import { fetchGroups, fetchUsers } from '../views/access/AccessDelegate'
import ReconcileItems from '../views/access/groups/ReconcileItems'
import { useGroupReconcile } from '../views/access/groups/useGroupReconcile'
import { describeNotice, describeNoticeOrigin, noticeFocus } from '../views/access/permissions/grantModel'
import './ReconcileDialog.css'

// Everything live has done that this draft should know about (docs/ntrloc-system-model-notes.md §13.4,
// §13.6), in two lists:
// - Needs reconciling: group and membership changes in the draft that live has moved underneath, each
//   item with its choices. The draft can't be applied until this list is empty.
// - Changed in live: everything else live changed since the draft started, each acknowledged on its own.
// Show goes to the place in Access it concerns. Group and membership items also show there, beside what
// they're about; here they're listed with the same choices.
function ReconcileDialog({ onClose }) {
  const { draft, groupChanges, membershipChanges, notices, needsReconciling, acknowledgeNotice, draftRevision } = useDraftMode()
  const groupReconcile = useGroupReconcile()
  const navigate = useNavigate()
  const [names, setNames] = useState(null)
  const [error, setError] = useState(null)
  const [working, setWorking] = useState(false)
  const groupItems = groupChanges.filter((c) => c.reconcile.length > 0)
  const membershipItems = membershipChanges.filter((c) => c.reconcile.length > 0)

  useEffect(() => {
    Promise.all([fetchUsers(), fetchGroups(draft.id)])
      .then(([users, groups]) => setNames({ users, groups }))
      .catch((e) => setError(e.message))
  }, [draft.id, draftRevision])

  async function act(action) {
    setWorking(true)
    setError(null)
    try {
      await action()
    } catch (e) {
      setError(e.message)
    }
    setWorking(false)
  }

  function show(focus) {
    onClose()
    void navigate('/access', { state: { focus } })
  }

  return (
    <Dialog
      title={`Review: ${draft.name}`}
      onCancel={onClose}
      actions={
        <Button variant="secondary" onClick={onClose}>
          Done
        </Button>
      }
    >
      {names === null && !error && <p className="reconcile-muted">Loading…</p>}
      {names !== null && (
        <>
          <h4 className="reconcile-heading">
            <ModifiedDot kind="reconcile" />
            Needs reconciling ({needsReconciling})
          </h4>
          {groupItems.length + membershipItems.length > 0 && (
            <ul className="reconcile-rows">
              {groupItems.map((change) => {
                const group = names.groups.find((g) => g.id === change.groupId)
                return (
                  <li key={change.groupId} className="reconcile-group-row">
                    <span className="reconcile-row-main">
                      <span>Group {group?.name ?? change.name ?? 'deleted in live'}</span>
                      <ReconcileItems
                        reasons={change.reconcile}
                        working={groupReconcile.working}
                        onChoose={(reason, choice) => void groupReconcile.chooseForGroup(change.groupId, reason, choice)}
                      />
                    </span>
                    {group && (
                      <reconcile-actions>
                        <Button variant="ghost-secondary" onClick={() => show({ kind: 'group', id: change.groupId, tab: 'overview' })}>
                          Show
                        </Button>
                      </reconcile-actions>
                    )}
                  </li>
                )
              })}
              {membershipItems.map((change) => (
                <li key={`${change.groupId}|${change.userId}`} className="reconcile-group-row">
                  <span className="reconcile-row-main">
                    <span>
                      {names.users.find((u) => u.id === change.userId)?.displayName ?? 'A deleted user'} added to{' '}
                      {names.groups.find((g) => g.id === change.groupId)?.name ?? 'a deleted group'}
                    </span>
                    <ReconcileItems
                      reasons={change.reconcile}
                      working={groupReconcile.working}
                      onChoose={(_, choice) => void groupReconcile.chooseForMembership(change, choice)}
                    />
                  </span>
                </li>
              ))}
            </ul>
          )}
          {groupReconcile.error && <p className="reconcile-error">{groupReconcile.error}</p>}
          {needsReconciling === 0 && <p className="reconcile-muted">Nothing needs reconciling.</p>}

          <h4 className="reconcile-heading">
            <ModifiedDot kind="notice" />
            Changed in live ({notices.length})
          </h4>
          {notices.length === 0 ? (
            <p className="reconcile-muted">Nothing to review.</p>
          ) : (
            <ul className="reconcile-rows">
              {notices.map((notice) => {
                const focus = noticeFocus(notice)
                return (
                  <li key={notice.latest.elementKey}>
                    <span className="reconcile-row-main">
                      <span>{describeNotice(notice)}</span>
                      <span className="reconcile-muted">{describeNoticeOrigin(notice)}</span>
                    </span>
                    <reconcile-actions>
                      {focus && (
                        <Button variant="ghost-secondary" onClick={() => show(focus)}>
                          Show
                        </Button>
                      )}
                      <Button variant="ghost-secondary" disabled={working} onClick={() => void act(() => acknowledgeNotice(notice))}>
                        Acknowledge
                      </Button>
                    </reconcile-actions>
                  </li>
                )
              })}
            </ul>
          )}
        </>
      )}
      {error && <p className="reconcile-error">{error}</p>}
    </Dialog>
  )
}

export default ReconcileDialog
