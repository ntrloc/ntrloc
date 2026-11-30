// Every call the Roles tab makes: roles (/api/admin/roles). Roles are live-only for now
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
