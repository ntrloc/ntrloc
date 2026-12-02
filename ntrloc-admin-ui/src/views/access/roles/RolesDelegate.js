// Every call the Roles tab makes: roles and who they're assigned to (/api/admin/roles). Roles are live-only for now
// (docs/ntrloc-roles-plan.md); a draft shows live's roles.

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || body?.problems?.map((p) => p.message).join('; ') || fallback
}

export async function fetchRoles() {
  const res = await fetch('/api/admin/roles', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch roles (${res.status})`))
  return res.json()
}

// What a role lets its holders reach but not see (docs/ntrloc-roles-plan.md D.2, D.3): [{ principalType, principalId,
// principalName, message, affected: [names], holders }], one per assignment and thing they can't see.
export async function fetchRoleWarnings(roleId) {
  const res = await fetch(`/api/admin/roles/${roleId}/warnings`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to check the role (${res.status})`))
  return res.json()
}

// What of an item type no viewer or editor role shows anyone (docs/ntrloc-roles-plan.md D.1): [{ kind: 'CATEGORY' |
// 'PROPERTY' | 'LINK_LIST' | 'LINK_PROPERTY', name, linkList, unheld }]; unheld: only roles nobody holds include it.
export async function fetchUnseen(itemTypeId) {
  const res = await fetch(`/api/admin/roles/unseen?itemTypeId=${itemTypeId}`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to check the item type (${res.status})`))
  return res.json()
}

// principal is { kind: 'user' | 'group', id }.
const principalType = (principal) => (principal.kind === 'group' ? 'USER_GROUP' : 'USER')

// The roles a user or group holds: [{ roleId, name, itemTypeId, kind, via: { principalType, principalId } }], one
// per way it's held -- directly, or through a group (a user's groups and the groups above them; a group's
// ancestors).
export async function fetchHeldRoles(principal) {
  const params = new URLSearchParams({ principalType: principalType(principal), principalId: principal.id })
  const res = await fetch(`/api/admin/roles/held?${params}`, { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch roles (${res.status})`))
  return res.json()
}

const assignmentUrl = (roleId, principal) =>
  `/api/admin/roles/${roleId}/assignments/${principalType(principal)}/${principal.id}`

export async function assignRole(roleId, principal) {
  const res = await fetch(assignmentUrl(roleId, principal), { method: 'PUT', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to assign the role (${res.status})`))
}

export async function unassignRole(roleId, principal) {
  const res = await fetch(assignmentUrl(roleId, principal), { method: 'DELETE', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to unassign the role (${res.status})`))
}

// Creates a role from its whole definition (RoleBody); returns it as saved, with its id.
export async function createRole(body) {
  const res = await fetch('/api/admin/roles', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to create the role (${res.status})`))
  return res.json()
}

// Deletes a role, and with it who it's assigned to and what it grants.
export async function deleteRole(roleId) {
  const res = await fetch(`/api/admin/roles/${roleId}`, { method: 'DELETE', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to delete the role (${res.status})`))
}

// Replaces the role's definition: body is the whole role (RoleBody), not just what changed.
export async function updateRole(roleId, body) {
  const res = await fetch(`/api/admin/roles/${roleId}`, {
    method: 'PUT',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to save the role (${res.status})`))
  return res.json()
}
