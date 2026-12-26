/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCategoryModel } from '../../../global/model/CategoryModel'

/** The categories scoped to this item type. */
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
