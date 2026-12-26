/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSchemaStatus } from '../../../global/model/SchemaCache'
import { useItemTypeModel } from '../../../global/model/ItemTypeModel'

/** Every item type, abstract ones too, alphabetically, with unsaved new ones; nameTaken says whether a name clashes. */
export function useSchemaItemTypesViewModel(drafts) {
  const status = useSchemaStatus()
  const { getItemTypes } = useItemTypeModel()
  const itemTypes = [...getItemTypes(), ...drafts].sort((a, b) => a.name.localeCompare(b.name))
  const nameTaken = (name) => itemTypes.some((itemType) => itemType.name === name.trim())

  return { status, itemTypes, nameTaken }
}
