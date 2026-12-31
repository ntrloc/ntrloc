/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import { fetchMe } from '../global/delegate/AccountDelegate'
import './UserMenu.css'
import { signOut } from '../global/csrf'

// Who's signed in; opened: Logout. Acting as another user happens in the default UI, where users' views are.
function UserMenu() {
  const [me, setMe] = useState(null)

  useEffect(() => {
    fetchMe()
      .then(setMe)
      .catch(() => setMe(null))
  }, [])

  if (!me) return null
  return (
    <user-menu>
      <PopoverButton summary={me.displayName}>
        {() => (
          <user-menu-options>
            <user-menu-actions>
              <Button variant="ghost-secondary" onClick={signOut}>
                Logout
              </Button>
            </user-menu-actions>
          </user-menu-options>
        )}
      </PopoverButton>
    </user-menu>
  )
}

export default UserMenu
