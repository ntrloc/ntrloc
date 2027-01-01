/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Select from '@ntrloc/ui-controls/select/Select'
import { typeStyleIn } from '../../search-canvas/typeColor'
import { useSearchSettingsViewModel } from './SearchSettingsViewModel'

/** Defaults a search starts with, per item type: for now, the order its results come in. */
function SearchSettingsView({ schema, settings, onChange }) {
  const vm = useSearchSettingsViewModel(schema, settings, onChange)
  return (
    <>
      <h4 className="settings-section-title">Search</h4>
      <p className="settings-section-note">Defaults a new search starts with, for each item type.</p>
      <table className="settings-table">
        <thead>
          <tr>
            <th>Item type</th>
            <th>Default order</th>
          </tr>
        </thead>
        <tbody>
          {vm.types.map((type) => {
            const sort = vm.sortOf(type)
            return (
              <tr key={type.name} data-type={type.name}>
                <td>
                  <span className="settings-type" style={typeStyleIn(settings, type.name)}>
                    {type.name}
                  </span>
                </td>
                <td>
                  <search-settings-sort>
                    <Select value={sort.property} onChange={(e) => vm.setSort(type, { property: e.target.value })} aria-label={`${type.name} sort by`}>
                      <option value="">default order</option>
                      {type.properties.map((p) => (
                        <option key={p.name} value={p.name}>
                          sort by {p.label}
                        </option>
                      ))}
                    </Select>
                    <Select
                      value={sort.direction}
                      onChange={(e) => vm.setSort(type, { direction: e.target.value })}
                      disabled={!sort.property}
                      aria-label={`${type.name} sort direction`}
                    >
                      <option value="ASC">ascending</option>
                      <option value="DESC">descending</option>
                    </Select>
                  </search-settings-sort>
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </>
  )
}

export default SearchSettingsView
