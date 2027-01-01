/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { defaultSort, searchable } from '../../search-canvas/searchSpec'

/**
 * The search defaults in these settings, per item type a search can be of: the order its results start in (sortOf), and
 * setSort(typeName, change) to change it, handing onChange the settings changed.
 */
export function useSearchSettingsViewModel(schema, settings, onChange) {
  const types = (schema?.items ?? [])
    .filter((t) => !t.abstractType)
    .map(searchable)
    .toSorted((a, b) => a.name.localeCompare(b.name))

  const sortOf = (type) => defaultSort(settings, type)

  function setSort(type, change) {
    const next = { ...sortOf(type), ...change }
    const sorts = { ...settings.search?.sorts }
    if (next.property) sorts[type.name] = next
    else delete sorts[type.name]
    onChange({ ...settings, search: { ...settings.search, sorts } })
  }

  return { types, sortOf, setSort }
}
