/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import TabView from '@ntrloc/ui-controls/tabview/TabView'
import LiveNotices from '../LiveNotices'
import { useGrantChanges } from '../permissions/useGrantChanges'
import HeldRolesTab from '../roles/HeldRolesTab'
import { useUserDetailViewModel } from './UserDetailViewModel'
import UserGroupsTab from './UserGroupsTab'
import UserOverviewTab from './UserOverviewTab'
import './UserDetailView.css'

const SIGN_IN_LABELS = { local: 'Local account', ldap: 'LDAP', oidc: 'OpenID Connect', saml: 'SAML' }

/** A user: who they are and their tokens, the groups they're in, and the roles they hold (onOpenRole opens one). */
function UserDetailView({ userId, allGroups, onUserChanged, onOpenRole, initialTab }) {
  const { status, detail, reload, tabKey, setTabKey } = useUserDetailViewModel(userId, initialTab)
  const changes = useGrantChanges()

  if (status === 'error') return <p className="user-detail-message user-detail-error">Failed to load this user.</p>
  if (status !== 'ready') return <p className="user-detail-message">Loading…</p>

  const { user } = detail
  const sections = [
    {
      key: 'overview',
      label: 'Info / Tokens',
      padding: 0,
      mark: changes.tabMark({ kind: 'user', id: userId }, 'overview'),
      view: <UserOverviewTab detail={detail} reload={reload} onUserChanged={onUserChanged} />,
    },
    {
      key: 'groups',
      label: 'Group membership',
      padding: 0,
      mark: changes.tabMark({ kind: 'user', id: userId }, 'membership'),
      view: <UserGroupsTab detail={detail} allGroups={allGroups} reload={reload} />,
    },
    {
      key: 'roles',
      label: 'Roles',
      padding: 0,
      view: (
        <HeldRolesTab
          principal={{ kind: 'user', id: user.id }}
          groups={allGroups}
          onOpenRole={onOpenRole}
          adminNote={
            user.isAdmin
              ? `${user.displayName} is an admin, so can do everything whatever roles they hold. These roles apply if that changes.`
              : null
          }
        />
      ),
    },
  ]

  return (
    <user-detail-view>
      <user-detail-header>
        <h2>{user.displayName}</h2>
        {user.isAdmin && <span className="user-detail-badge">Admin</span>}
        {user.signIn && <span className="user-detail-sign-in">{SIGN_IN_LABELS[user.signIn] ?? user.signIn}</span>}
      </user-detail-header>
      <LiveNotices principal={{ kind: 'user', id: userId }} />
      <TabView sections={sections} activeKey={tabKey} onActiveKeyChange={setTabKey} borderStyle="top" />
    </user-detail-view>
  )
}

export default UserDetailView
