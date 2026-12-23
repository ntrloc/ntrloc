/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import Button from '../controls/button/Button'
import Dialog from '../controls/dialog/Dialog'
import ModifiedDot from '../controls/modified-dot/ModifiedDot'
import { reconcileOverride, reconcileRoleChange } from '../global/delegate/WorkspaceDelegate'
import { useItemTypeModel } from '../global/model/ItemTypeModel'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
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
const ROLE_CHOICES = { KEEP: 'Keep changeset change', USE_LIVE: 'Preserve live change', ABANDON: 'Abandon changeset change' }

function ReconcileDialog({ onClose }) {
  const {
    changeset,
    groupChanges,
    membershipChanges,
    roleChanges,
    roleAssignmentChanges,
    categoryChanges,
    pipelineChanges,
    notices,
    needsReconciling,
    acknowledgeNotice,
    changesetRevision,
    changesetEdited,
  } = useWorkspace()
  const groupReconcile = useGroupReconcile()
  const { getItemTypes } = useItemTypeModel()
  const typeName = (id) => getItemTypes().find((t) => t.id === id)?.name ?? 'a deleted item type'
  const navigate = useNavigate()
  const [names, setNames] = useState(null)
  const [error, setError] = useState(null)
  const [working, setWorking] = useState(false)
  const groupItems = groupChanges.filter((c) => c.reconcile.length > 0)
  const membershipItems = membershipChanges.filter((c) => c.reconcile.length > 0)
  // Role, assignment, category and pipeline items: one row per reason, each with its choices and how to settle it.
  const roleItems = [
    ...roleChanges.flatMap((c) =>
      c.reconcile.map((reason) => ({
        key: `${c.roleId}|${reason.kind}`,
        label: `Role ${c.name}`,
        reason,
        settle: (choice) => reconcileRoleChange(changeset.id, { roleId: c.roleId, resolution: choice, version: c.version }),
      })),
    ),
    ...roleAssignmentChanges.flatMap((c) =>
      c.reconcile.map((reason) => ({
        key: `${c.roleId}|${c.principalId}|${reason.kind}`,
        label: `Role ${c.roleName}, ${c.assigned ? 'assigned' : 'unassigned'}`,
        reason,
        settle: (choice) =>
          reconcileRoleChange(changeset.id, {
            roleId: c.roleId,
            principalType: c.principalType,
            principalId: c.principalId,
            resolution: choice,
            version: c.version,
          }),
      })),
    ),
    ...categoryChanges.flatMap((c) =>
      c.reconcile.map((reason) => ({
        key: `${c.categoryId}|${reason.kind}`,
        label: `Category ${c.name}`,
        reason,
        settle: (choice) => reconcileOverride(changeset.id, { categoryId: c.categoryId, resolution: choice, version: c.version }),
      })),
    ),
    ...pipelineChanges.flatMap((c) =>
      c.reconcile.map((reason) => ({
        key: `${c.itemTypeId}|${reason.kind}`,
        label: `Pipeline of ${typeName(c.itemTypeId)}`,
        reason,
        settle: (choice) => reconcileOverride(changeset.id, { itemTypeId: c.itemTypeId, resolution: choice, version: c.version }),
      })),
    ),
  ]

  useEffect(() => {
    Promise.all([fetchUsers(), fetchGroups(changeset.id)])
      .then(([users, groups]) => setNames({ users, groups }))
      .catch((e) => setError(e.message))
  }, [changeset.id, changesetRevision])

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
      title={`Review: ${changeset.name}`}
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
                        onChoose={(reason, choice) => void groupReconcile.chooseForGroup(change, reason, choice)}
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
          {roleItems.length > 0 && (
            <ul className="reconcile-rows">
              {roleItems.map((item) => (
                <li key={item.key}>
                  <span className="reconcile-row-main">
                    <span>{item.label}</span>
                    <span className="reconcile-muted">{item.reason.message}</span>
                  </span>
                  <reconcile-actions>
                    {item.reason.choices.map((choice) => (
                      <Button
                        key={choice}
                        variant="ghost-secondary"
                        disabled={working}
                        onClick={() =>
                          void act(async () => {
                            await item.settle(choice)
                            changesetEdited()
                          })
                        }
                      >
                        {ROLE_CHOICES[choice]}
                      </Button>
                    ))}
                  </reconcile-actions>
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
