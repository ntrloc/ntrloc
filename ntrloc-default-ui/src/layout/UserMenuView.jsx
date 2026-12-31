/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import TextBox from '@ntrloc/ui-controls/text-box/TextBox'
import { useEffect } from 'react'
import { csrfToken } from '../global/csrf'

/** Loads the users to act as when the menu opens. */
function OnOpen({ run }) {
  // Once, when opened.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => void run(), [])
  return null
}

/**
 * Who's signed in (by display name, or email without one), as a menu: Sign out, always; for an admin, the users who aren't admins, to act as one (everything
 * then shown, and changed, is as that user, until they stop). While acting, the menu says so, and offers Stop. Neither
 * changes while a change is pending (workspace.locked).
 */
function UserMenuView({ me, users, filter, setFilter, loadUsers, workspace }) {
  const { actingFor, actAs, locked } = workspace
  return (
    <user-menu data-acting={actingFor ? '' : undefined}>
      <PopoverButton
        portal
        summary={
          actingFor ? (
            <>
              <span className="layout-acting">Acting as</span> <span className="layout-user">{actingFor.displayName}</span>
            </>
          ) : (
            <span className="layout-user">{me?.displayName || me?.email || ''}</span>
          )
        }
      >
        {({ close }) => (
          <user-menu-panel>
            {me?.isAdmin && <OnOpen run={loadUsers} />}
            <p className="user-menu-who">
              Signed in as {me?.displayName} ({me?.email})
              {actingFor && (
                <>
                  , acting as {actingFor.displayName} ({actingFor.email})
                </>
              )}
            </p>
            {locked && <p className="user-menu-note">Save or discard your changes first.</p>}
            {actingFor && (
              <Button
                variant="secondary"
                disabled={locked}
                onClick={() => {
                  actAs(null)
                  close()
                }}
              >
                Stop acting as {actingFor.displayName}
              </Button>
            )}
            {me?.isAdmin && (
              <user-menu-act-as>
                <span className="user-menu-heading">Act as</span>
                <TextBox value={filter} onChange={(e) => setFilter(e.target.value)} placeholder="find a user" aria-label="Find a user to act as" />
                <ul role="listbox" aria-label="Users to act as">
                  {users.map((u) => (
                    <li key={u.id} role="option" aria-selected={actingFor?.id === u.id}>
                      <button
                        type="button"
                        disabled={locked || actingFor?.id === u.id}
                        onClick={() => {
                          actAs(u)
                          close()
                        }}
                      >
                        {u.displayName} <span className="user-menu-email">{u.email}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              </user-menu-act-as>
            )}
            {/* A POST, so another site can't sign someone out by linking to it; it ends any identity provider's session too. */}
            <form method="post" action="/logout">
              <input type="hidden" name="_csrf" value={csrfToken() ?? ''} />
              <button type="submit" className="layout-sign-out">
                Sign out
              </button>
            </form>
          </user-menu-panel>
        )}
      </PopoverButton>
    </user-menu>
  )
}

export default UserMenuView
