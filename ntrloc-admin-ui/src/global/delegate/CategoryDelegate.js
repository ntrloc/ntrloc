// Owns every call to the category API -- categories aren't part of /api/admin/schema's own payload
// (they live outside the schema-mutation batch system entirely, same reasoning as the old
// vanilla-JS admin UI's category-service.js), so this is a separate delegate from SchemaDelegate,
// feeding CategoryModel's own cache instead of SchemaCache.

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || fallback
}

export async function fetchCategories() {
  const res = await fetch('/api/admin/categories', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch categories (${res.status})`))
  return res.json()
}

export async function createCategory({ name, description, scopeKind, scopeId }) {
  const res = await fetch('/api/admin/categories', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, description, scopeKind, scopeId }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to create category (${res.status})`))
  return res.json()
}

export async function updateCategory(id, { name, description }) {
  const res = await fetch(`/api/admin/categories/${id}`, {
    method: 'PUT',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, description }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to update category (${res.status})`))
  return res.json()
}

export async function deleteCategory(id) {
  const res = await fetch(`/api/admin/categories/${id}`, { method: 'DELETE', credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to delete category (${res.status})`))
}
