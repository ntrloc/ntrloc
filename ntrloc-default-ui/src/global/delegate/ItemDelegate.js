/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from '../csrf'

/**
 * Has the item's type's pipelines decide its categories again (an admin's): { added, removed }, the categories' names.
 * For an item last changed before a pipeline existed or changed, which a pipeline otherwise leaves as it was.
 */
export async function recalculateCategories(itemId) {
  const res = await fetch(`/api/admin/items/${itemId}/categories/recalculate`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'X-XSRF-TOKEN': csrfToken() ?? '' },
  })
  if (!res.ok) throw new Error(`Couldn't recalculate its categories (${res.status})`)
  return res.json()
}
