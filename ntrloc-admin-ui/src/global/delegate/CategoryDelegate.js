/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Owns every call to the category API. Categories are read in live (/api/admin/categories) or as a changeset has
// them (/api/changesets/{id}/categories), and change only in a changeset (docs/ntrloc-changesets-plan.md Phase 3):
// each one an element, read with its version and changed sending that version back.
import { changesetAddress, idSegment } from './draftAddress'

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || fallback
}

const categoriesAddress = (changesetId) => (changesetId ? changesetAddress(changesetId, 'categories') : '/api/admin/categories')

function send(url, method, body) {
  return fetch(url, {
    method,
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
}

// [{ id, name, description, scopeKind, scopeId, version? }]; version only in a changeset.
export async function fetchCategories(changesetId) {
  const res = await fetch(categoriesAddress(changesetId), { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch categories (${res.status})`))
  return res.json()
}

export async function createCategory(changesetId, { name, description, scopeKind, scopeId }) {
  const res = await send(categoriesAddress(changesetId), 'POST', { name, description, scopeKind, scopeId })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to create category (${res.status})`))
  return res.json()
}

// Refused (409) if the category has changed in the changeset since `version`.
export async function updateCategory(changesetId, id, { name, description, version }) {
  const res = await send(`${categoriesAddress(changesetId)}/${idSegment(id)}`, 'PUT', { name, description, version })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to update category (${res.status})`))
  return res.json()
}

export async function deleteCategory(changesetId, id, version) {
  const res = await send(`${categoriesAddress(changesetId)}/${idSegment(id)}`, 'DELETE', { version })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to delete category (${res.status})`))
}
