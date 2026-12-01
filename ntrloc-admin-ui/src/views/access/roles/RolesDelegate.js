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

// principal is { kind: 'user' | 'group', id }.
const assignmentUrl = (roleId, principal) =>
  `/api/admin/roles/${roleId}/assignments/${principal.kind === 'group' ? 'USER_GROUP' : 'USER'}/${principal.id}`

export async function assignRole(roleId, principal) {
  const res = await fetch(assignmentUrl(roleId, principal), { method: 'PUT', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to assign the role (${res.status})`))
}

export async function unassignRole(roleId, principal) {
  const res = await fetch(assignmentUrl(roleId, principal), { method: 'DELETE', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to unassign the role (${res.status})`))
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
