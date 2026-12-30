/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import { fetchMe } from '../global/delegate/AccountDelegate'
import { changeActingFor, useActingFor } from '../global/viewmodel/actingFor'
import { fetchUsers } from '../views/access/AccessDelegate'
import './UserMenu.css'
import { signOut } from '../global/csrf'

// Who's signed in -- or, while an admin impersonates someone, who they're acting as. Opened: Logout
// (Stop impersonation while impersonating), and for an admin the users who aren't admins, to
// impersonate one. What's impersonated is the user's schema, projections and mutations; schema
// management and Access stay the admin's own.
function UserMenu() {
  const actingFor = useActingFor()
  const [me, setMe] = useState(null)

  useEffect(() => {
    fetchMe()
      .then(setMe)
      .catch(() => setMe(null))
  }, [])

  if (!me) return null
  const summary = actingFor ? (
    <span className="user-menu-summary">
      {actingFor.displayName} <span className="user-menu-email">{actingFor.email}</span>
      <span className="user-menu-badge">Impersonated</span>
    </span>
  ) : (
    me.displayName
  )

  return (
    <user-menu data-impersonating={actingFor ? true : undefined}>
      <PopoverButton summary={summary}>
        {({ close }) => <UserMenuOptions me={me} actingFor={actingFor} close={close} />}
      </PopoverButton>
    </user-menu>
  )
}

function UserMenuOptions({ me, actingFor, close }) {
  const [users, setUsers] = useState(null)
  const [error, setError] = useState(null)

  // Fetched each time it opens, so users added since show up.
  useEffect(() => {
    if (!me.isAdmin) return
    fetchUsers()
      .then((all) => setUsers(all.filter((u) => !u.isAdmin)))
      .catch((e) => setError(e.message))
  }, [me.isAdmin])

  function impersonate(id) {
    close()
    changeActingFor(users.find((u) => u.id === id))
  }

  return (
    <user-menu-options>
      <user-menu-actions>
        {actingFor ? (
          <Button
            variant="ghost-secondary"
            onClick={() => {
              close()
              changeActingFor(null)
            }}
          >
            Stop impersonation
          </Button>
        ) : (
          <Button variant="ghost-secondary" onClick={signOut}>
            Logout
          </Button>
        )}
      </user-menu-actions>
      {me.isAdmin && (
        <>
          <h3 className="user-menu-heading">Impersonate</h3>
          {error && <p className="user-menu-note">{error}</p>}
          {!error && users === null && <p className="user-menu-note">Loading users…</p>}
          {users?.length === 0 && <p className="user-menu-note">No users who aren't admins.</p>}
          {users?.length > 0 && (
            <OptionList
              options={users.map((u) => ({ value: u.id, label: `${u.displayName} (${u.email})` }))}
              value={actingFor?.id ?? null}
              onChange={impersonate}
            />
          )}
        </>
      )}
    </user-menu-options>
  )
}

export default UserMenu
