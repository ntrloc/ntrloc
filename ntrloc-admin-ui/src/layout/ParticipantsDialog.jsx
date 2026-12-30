/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import {
  fetchInvitableUsers,
  fetchParticipants,
  inviteParticipant,
  uninviteParticipant,
} from '../global/delegate/WorkspaceDelegate'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import './ParticipantsDialog.css'

/**
 * Who may work in this tab's sandbox besides admins: an admin invites non-admins and removes them. Each change is made
 * at once; there's nothing to save.
 */
function ParticipantsDialog({ onClose }) {
  // Kept from when the dialog opened, in case the tab leaves the sandbox meanwhile.
  const { sandbox: current } = useWorkspace()
  const [sandbox] = useState(() => current)
  const [participants, setParticipants] = useState(null)
  const [users, setUsers] = useState([])
  const [error, setError] = useState(null)
  // Bumped after each change, to load the list again.
  const [version, setVersion] = useState(0)

  useEffect(() => {
    Promise.all([fetchParticipants(sandbox.id), fetchInvitableUsers()])
      .then(([loaded, invitable]) => {
        setParticipants(loaded)
        setUsers(invitable)
      })
      .catch((e) => setError(e.message))
  }, [sandbox.id, version])

  async function change(action) {
    setError(null)
    try {
      await action()
    } catch (e) {
      setError(e.message)
    }
    setVersion((v) => v + 1)
  }

  const invitable = users.filter((u) => !participants?.some((p) => p.id === u.id))

  return (
    <Dialog
      title={`Participants: ${sandbox.name}`}
      onCancel={onClose}
      actions={
        <Button variant="secondary" onClick={onClose}>
          Done
        </Button>
      }
    >
      <p className="participants-hint">Admins can work in every sandbox. Invite other users to let them work in this one.</p>
      <participants-header>
        <h4>Invited</h4>
        {invitable.length > 0 && (
          <PopoverButton summary="Invite">
            {({ close }) => (
              <OptionList
                options={invitable.map((u) => ({ value: u.id, label: u.displayName }))}
                value={null}
                onChange={(userId) => {
                  close()
                  void change(() => inviteParticipant(sandbox.id, userId))
                }}
              />
            )}
          </PopoverButton>
        )}
      </participants-header>
      {participants === null && !error && <p className="participants-muted">Loading…</p>}
      {participants?.length === 0 && <p className="participants-muted">No one is invited.</p>}
      {participants?.length > 0 && (
        <ul className="participants-rows">
          {participants.map((p) => (
            <li key={p.id}>
              <span className="participants-row-main">
                <span>{p.displayName}</span>
                <span className="participants-muted">{p.email}</span>
              </span>
              <IconButton
                icon="x"
                label={`Remove ${p.displayName}`}
                onClick={() => void change(() => uninviteParticipant(sandbox.id, p.id))}
              />
            </li>
          ))}
        </ul>
      )}
      {error && <p className="participants-error">{error}</p>}
    </Dialog>
  )
}

export default ParticipantsDialog
