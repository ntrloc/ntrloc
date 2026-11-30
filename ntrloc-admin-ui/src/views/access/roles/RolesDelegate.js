// Every call the Roles tab makes: roles and who holds them (/api/admin/roles). Roles are live-only for now
// (docs/ntrloc-roles-plan.md); a draft shows live's roles.

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || body?.problems?.map((p) => `${p.path}: ${p.message}`).join('; ') || fallback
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
