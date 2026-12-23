/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Owns every call behind the workspace (docs/ntrloc-changesets-plan.md): changesets -- held sets of changes, for
// admins, applied to live as a whole -- and sandboxes -- environments overlaying live, optionally showing a changeset,
// where invited users work. Neither needs the other (notes §22). Each list is for the current user: an admin sees
// every one; a non-admin sees no changesets, and only the sandboxes they're invited to.
import { changesetAddress, idSegment, sandboxAddress } from './draftAddress'

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || fallback
}

// The open sandboxes: [{ id, name, changesetId }].
export async function fetchSandboxes() {
  const res = await fetch('/api/sandbox', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch sandboxes (${res.status})`))
  return (await res.json()).map((s) => ({ id: s.id, name: s.name, changesetId: s.changesetId ?? null }))
}

// How far a sandbox has got working out its own categories (docs/ntrloc-changesets-plan.md step 5.7):
// { evaluating, itemsLeft, types: [{ itemTypeId, itemTypeName, starting, itemsLeft, itemsDiffering }] }, one type per
// pipeline its changeset changes.
export async function fetchSandboxCategoryStatus(sandboxId) {
  const res = await fetch(sandboxAddress(sandboxId, 'categories', 'status'), { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch the sandbox's categories (${res.status})`))
  return res.json()
}

// The open (unapplied) changesets: [{ id, name, sandbox: { id, name } | null, ... }], sandbox being the one it's
// attached to; none for a non-admin.
export async function fetchChangesets() {
  const res = await fetch('/api/changesets', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch changesets (${res.status})`))
  return res.json()
}

async function post(url, body, what) {
  const res = await fetch(url, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to ${what} (${res.status})`))
  return res.json()
}

// Starts a changeset (admins only): { id, name, ... }.
export async function createChangeset(name) {
  return post('/api/changesets', { name }, 'create the changeset')
}

// Clones a changeset (admins only), from where it's worked on: the copy, detached in live: { id, name, ... }.
export async function cloneChangeset(changesetId, name) {
  return post(changesetAddress(changesetId, 'clone'), { name }, 'clone the changeset')
}

// Starts a sandbox (admins only), showing the changeset (its id) or, with none, live as it is: { id, name, changesetId }.
export async function createSandbox(name, changesetId) {
  const s = await post('/api/sandbox', { name, changesetId: changesetId ?? null }, 'create the sandbox')
  return { id: s.id, name: s.name, changesetId: s.changesetId ?? null }
}

// Attaches a changeset to a sandbox that has none (admins only): { id, name, changesetId }.
export async function attachChangeset(sandboxId, changesetId) {
  const res = await fetch(sandboxAddress(sandboxId, 'changeset'), {
    method: 'PUT',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ changesetId }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to attach the changeset (${res.status})`))
  const s = await res.json()
  return { id: s.id, name: s.name, changesetId: s.changesetId ?? null }
}

// Closes a sandbox (admins only); its changeset is detached, open in live.
export async function closeSandbox(sandboxId) {
  return post(sandboxAddress(sandboxId, 'close'), {}, 'close the sandbox')
}

// Writes the changeset's changes to live and closes it (admins only). Returns { changeset, roles, groups, memberships }, each
// grant with its outcome: APPLIED or ALREADY_LIVE. Refused while any change needs reconciling with live.
export async function applyChangeset(changesetId) {
  const res = await fetch(changesetAddress(changesetId, 'apply'), { method: 'POST', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to apply the changeset (${res.status})`))
  return res.json()
}

// Closes the changeset without changing live (admins only).
export async function discardChangeset(changesetId) {
  const res = await fetch(changesetAddress(changesetId, 'discard'), { method: 'POST', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to discard the changeset (${res.status})`))
  return res.json()
}

// What the changeset changes against live as it is now (admins only), by family: { groups, memberships,
// grants, notices }. Each change's reconcile lists why live has put it in question; empty if it hasn't.
// A group or membership reason is { kind, field, changeset, live, base, groups, choices, liveChanges }.
export async function fetchChangesetChanges(changesetId) {
  const res = await fetch(changesetAddress(changesetId, 'changes'), { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch the changeset's changes (${res.status})`))
  return res.json()
}

// Settles one item on a group change (docs/ntrloc-system-model-notes.md §13.4.1): `field` is the
// reason's (name, parent, created, deleted, or null for the change as a whole); `resolution` one of its
// choices (KEEP, USE_LIVE, ABANDON, DELETE_SUBGROUPS).
// `field` null: the group as a whole. `version`: the group's, as read (from the change).
export async function reconcileGroupChange(changesetId, groupId, field, resolution, version) {
  await postReconcile(changesetId, { groupId, field, resolution, version })
}

// Settles a membership change live has orphaned: USE_LIVE drops it.
export async function reconcileMembershipChange(changesetId, groupId, userId, resolution, version) {
  await postReconcile(changesetId, { groupId, userId, resolution, version })
}

async function postReconcile(changesetId, body) {
  const res = await fetch(changesetAddress(changesetId, 'reconcile'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to reconcile the change (${res.status})`))
}

// Acknowledges one live change the changeset was told about (admins only): the element's changes up to `seq`.
// What applying the changeset would do, in access terms: { people: [{ userId, name, gains, losses }], warningsAdded,
// warningsCleared }, each a list of sentences.
export async function fetchChangesetImpact(changesetId) {
  const res = await fetch(changesetAddress(changesetId, 'impact'), { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to work out what the changeset would do (${res.status})`))
  return res.json()
}

// Settles a role change (no principal) or an assignment change with live: KEEP, USE_LIVE or ABANDON. A change to the
// role, so the body names the role's version as read; resolves to its new one.
export async function reconcileRoleChange(changesetId, body) {
  const res = await fetch(changesetAddress(changesetId, 'reconcile-role'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to settle the change (${res.status})`))
  return (await res.json()).version
}

// Settles a category change ({ categoryId }) or a pipeline change ({ itemTypeId }) against live (admins only):
// resolution KEEP | USE_LIVE | ABANDON, with the version it was read at. Returns { version }.
export async function reconcileOverride(changesetId, body) {
  const res = await fetch(changesetAddress(changesetId, 'reconcile-override'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to reconcile (${res.status})`))
  return res.json()
}

export async function acknowledgeLiveChange(changesetId, elementKey, seq) {
  const res = await fetch(changesetAddress(changesetId, 'acknowledge'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ elementKey, seq }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to acknowledge the change (${res.status})`))
}

// The sandbox's participants (admins only): the non-admins invited to work in it, as
// { id, displayName, email, addedAt }.
export async function fetchParticipants(sandboxId) {
  const res = await fetch(sandboxAddress(sandboxId, 'participants'), { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch the participants (${res.status})`))
  return res.json()
}

// Users who could be invited: every non-admin (admins reach every sandbox without an invitation).
export async function fetchInvitableUsers() {
  const res = await fetch('/api/admin/users', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch users (${res.status})`))
  const users = await res.json()
  return users.filter((u) => !u.isAdmin).sort((a, b) => a.displayName.localeCompare(b.displayName))
}

export async function inviteParticipant(sandboxId, userId) {
  const res = await fetch(sandboxAddress(sandboxId, 'participants'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ userId }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to invite the user (${res.status})`))
}

export async function uninviteParticipant(sandboxId, userId) {
  const res = await fetch(sandboxAddress(sandboxId, 'participants', idSegment(userId)), { method: 'DELETE', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to remove the user (${res.status})`))
}
