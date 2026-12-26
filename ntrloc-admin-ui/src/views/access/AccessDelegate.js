/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Every call the Access screens make for users, groups and membership. Users are live's (/api/admin/users). Groups and
// memberships are read in live (/api/admin/user-groups) or as a changeset has them (/api/changesets/{id}/admin/...),
// and change only in a changeset: a group is one element, its members included, so every change to it sends the version
// it was read at (`group.version`) and answers with the new one.
import { changesetAddress } from '../../global/delegate/draftAddress'

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || body?.reason || fallback
}

async function request(method, url, what, body) {
  const res = await fetch(url, {
    method,
    credentials: 'same-origin',
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to ${what} (${res.status})`))
  return res.status === 204 ? null : res.json()
}

const get = (url, what) => request('GET', url, what)

// --- Users ---

/** signIn isn't in the API yet; until it is, it's unknown (null). */
const withSignIn = (user) => ({ signIn: null, ...user })

export async function fetchUsers() {
  const users = await get('/api/admin/users', 'fetch users')
  return users.map(withSignIn).sort((a, b) => a.displayName.localeCompare(b.displayName))
}

/**
 * Groups and memberships: each call takes the draft to work in (its id), or null for live. Users themselves are always
 * live.
 */
const groupsBase = (draftId) => (draftId ? changesetAddress(draftId, 'admin') : '/api/admin')

/**
 * One user, with what the Info / Tokens tab shows alongside: their tokens and the groups they're directly in (in the
 * draft, if any).
 */
export async function fetchUserDetail(draftId, userId) {
  const [users, tokens, memberships, groups] = await Promise.all([
    get('/api/admin/users', 'fetch the user'),
    get(`/api/admin/users/${userId}/tokens`, "fetch the user's tokens"),
    get(`${groupsBase(draftId)}/users/${userId}/user-groups`, "fetch the user's groups"),
    fetchGroups(draftId),
  ])
  const user = users.find((u) => u.id === userId)
  if (!user) throw new Error('No such user')
  const direct = new Set(memberships.map((m) => m.id))
  return { user: withSignIn(user), tokens, groups: groups.filter((g) => direct.has(g.id)) }
}

export function updateUser(userId, { displayName, email, isAdmin }) {
  return request('PUT', `/api/admin/users/${userId}`, 'update the user', { displayName, email, role: isAdmin ? 'ADMIN' : 'USER' })
}

export function resetPassword(userId, newPassword) {
  return request('PUT', `/api/admin/users/${userId}/password`, 'reset the password', { newPassword })
}

/** Returns the new token with its raw value -- the only time it's ever shown. */
export function createToken(userId, { name, expiresInDays }) {
  return request('POST', `/api/admin/users/${userId}/tokens`, 'create the token', { name, expiresInDays })
}

export function revokeToken(userId, tokenId) {
  return request('DELETE', `/api/admin/users/${userId}/tokens/${tokenId}`, 'revoke the token')
}

// --- Groups ---

const byName = (groups) => groups.sort((a, b) => a.name.localeCompare(b.name))

/**
 * The groups, each { id, name, memberCount, parentIds, version? } (version in a changeset). In a changeset, the live
 * groups it deletes are included too, marked deleted: true, where live has them, so they can be shown and restored.
 */
export async function fetchGroups(draftId) {
  if (!draftId) return byName(await get('/api/admin/user-groups', 'fetch groups'))
  const [groups, deleted] = await Promise.all([
    get(`${groupsBase(draftId)}/user-groups`, 'fetch groups'),
    get(`${groupsBase(draftId)}/user-groups/deleted`, 'fetch deleted groups'),
  ])
  return byName([...groups, ...deleted.map((g) => ({ ...g, deleted: true }))])
}

/** One group, with its direct members (none listed for a group the draft deletes). */
export async function fetchGroupDetail(draftId, groupId) {
  const groups = await fetchGroups(draftId)
  const group = groups.find((g) => g.id === groupId)
  if (!group) throw new Error('No such group')
  if (group.deleted) return { group, members: [] }
  const members = await get(`${groupsBase(draftId)}/user-groups/${groupId}/members`, 'fetch members')
  return { group, members: members.sort((a, b) => a.displayName.localeCompare(b.displayName)) }
}

/** Saves the group's name and parent together, against its version. Returns it with its new version. */
export function saveGroup(changesetId, group, { name, parentId }) {
  return request('PUT', `${groupsBase(changesetId)}/user-groups/${group.id}`, 'save the group', {
    name,
    parentUserGroupId: parentId,
    version: group.version,
  })
}

/** A new group under parentId. Returns it as { id, name, memberCount, parentIds, version }. */
export function createGroup(changesetId, name, parentId) {
  return request('POST', `${groupsBase(changesetId)}/user-groups`, 'create the group', { name, parentUserGroupId: parentId })
}

/** A group with subgroups is refused unless force is true, which deletes them too. Grants go with them. */
export function deleteGroup(changesetId, group, force) {
  return request('DELETE', `${groupsBase(changesetId)}/user-groups/${group.id}${force ? '?force=true' : ''}`, 'delete the group', {
    version: group.version,
  })
}

/** Brings back a group the changeset deletes. */
export function restoreGroup(changesetId, group) {
  return request('POST', `${groupsBase(changesetId)}/user-groups/${group.id}/restore`, 'restore the group', { version: group.version })
}

export function addUserToGroup(changesetId, userId, group) {
  return request('POST', `${groupsBase(changesetId)}/user-groups/${group.id}/members`, 'add to the group', { userId, version: group.version })
}

export function removeUserFromGroup(changesetId, userId, group) {
  return request('DELETE', `${groupsBase(changesetId)}/user-groups/${group.id}/members/${userId}`, 'remove from the group', {
    version: group.version,
  })
}
