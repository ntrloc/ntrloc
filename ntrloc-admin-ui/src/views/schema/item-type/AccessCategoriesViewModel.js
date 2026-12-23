/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCategoryModel } from '../../../global/model/CategoryModel'

// Item-type-scoped categories only (scopeKind === 'ITEM_TYPE') -- a category's scope determines which
// item instances it's eligible to be assigned to, so a category scoped to a trait wouldn't belong
// on any one item type's own panel (same reasoning as the old vanilla-JS admin UI's
// categoriesForItem). Trait-scoped categories get their own panel on the trait editor when that's
// built; not yet.
export function useAccessCategoriesViewModel(itemTypeId) {
  const { getCategoriesForItemType, createCategory, updateCategory, deleteCategory, inChangeset } = useCategoryModel()
  const categories = [...getCategoriesForItemType(itemTypeId)].sort((a, b) => a.name.localeCompare(b.name))

  function create({ name, description }) {
    return createCategory({ name, description, scopeKind: 'ITEM_TYPE', scopeId: itemTypeId })
  }

  function update(id, { name, description }) {
    return updateCategory(id, { name, description })
  }

  // Categories change only in a changeset: while live, a change first asks for one.
  return { categories, createCategory: create, updateCategory: update, deleteCategory, inChangeset }
}
