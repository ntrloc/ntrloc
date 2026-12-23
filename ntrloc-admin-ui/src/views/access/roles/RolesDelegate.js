/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Every call the Roles tab makes: roles and who they're assigned to. Each read takes the changeset to read them as
// (its id), or null for live (/api/admin/roles). Every change goes into a changeset (/api/changesets/{id}/roles,
// docs/ntrloc-changesets-plan.md Phase 1). A role there is one element, who holds it included, read with its version
// and saved whole with that version (docs/ntrloc-conformance-discussion-notes.md §51).
import { changesetAddress } from '../../../global/delegate/draftAddress'

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || body?.problems?.map((p) => p.message).join('; ') || fallback
}

const rolesBase = (changesetId) => (changesetId ? changesetAddress(changesetId, 'roles') : '/api/admin/roles')

export async function fetchRoles(changesetId) {
  const res = await fetch(rolesBase(changesetId), { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch roles (${res.status})`))
  return res.json()
}

// What a role lets its holders reach but not see (docs/ntrloc-roles-plan.md D.2, D.3): [{ principalType, principalId,
// principalName, message, affected: [names], holders }], one per assignment and thing they can't see.
export async function fetchRoleWarnings(changesetId, roleId) {
  const res = await fetch(`${rolesBase(changesetId)}/${roleId}/warnings`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to check the role (${res.status})`))
  return res.json()
}

// What of an item type no viewer or editor role shows anyone (docs/ntrloc-roles-plan.md D.1): [{ kind: 'CATEGORY' |
// 'PROPERTY' | 'LINK_LIST' | 'LINK_PROPERTY' | 'BINARY_LINK' | 'BINARY_LINK_PROPERTY', name, linkList, unheld }]; unheld: only roles nobody holds include it.
export async function fetchUnseen(changesetId, itemTypeId) {
  const res = await fetch(`${rolesBase(changesetId)}/unseen?itemTypeId=${itemTypeId}`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to check the item type (${res.status})`))
  return res.json()
}

// principal is { kind: 'user' | 'group', id }.
const principalType = (principal) => (principal.kind === 'group' ? 'USER_GROUP' : 'USER')

// The roles a user or group holds in live: [{ roleId, name, itemTypeId, kind, via: { principalType, principalId } }],
// one per way it's held -- directly, or through a group (a user's groups and the groups above them; a group's
// ancestors).
export async function fetchHeldRoles(principal) {
  const params = new URLSearchParams({ principalType: principalType(principal), principalId: principal.id })
  const res = await fetch(`/api/admin/roles/held?${params}`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch roles (${res.status})`))
  return res.json()
}

// Creates a role in the changeset from its whole definition and who holds it (RoleBody with assignments); returns it
// as saved, with its id and version.
export async function createRole(changesetId, body) {
  const res = await fetch(changesetAddress(changesetId, 'roles'), {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to create the role (${res.status})`))
  return res.json()
}

// Saves a role in the changeset whole -- its definition and who holds it -- with the version it was read at (in the
// body); refused if the role has changed in the changeset since. Returns it as saved, with its new version.
export async function saveRole(changesetId, roleId, body) {
  const res = await fetch(changesetAddress(changesetId, 'roles', roleId), {
    method: 'PUT',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to save the role (${res.status})`))
  return res.json()
}

// Deletes a role in the changeset, with the version it was read at; and with it who it's assigned to and what it grants.
export async function deleteRole(changesetId, roleId, version) {
  const res = await fetch(changesetAddress(changesetId, 'roles', roleId), {
    method: 'DELETE',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ version }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to delete the role (${res.status})`))
}
