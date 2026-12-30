/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import CheckboxTree from '@ntrloc/ui-controls/checkbox-tree/CheckboxTree'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import Select from '@ntrloc/ui-controls/select/Select'
import TextBox from '@ntrloc/ui-controls/text-box/TextBox'
import { FILTER_OPERATORS, PAGE_SIZE_OPTIONS, useSearchPaneControlsViewModel } from './SearchPaneControlsViewModel'
import './SearchPaneControlsView.css'

function itemTypeSummaryFor(schemaStatus, showSchemaSpinner, selectedItemType) {
  if (schemaStatus === 'loading') return showSchemaSpinner ? 'Loading…' : ''
  if (schemaStatus === 'error') return 'Failed to load item types'
  return selectedItemType?.name || 'Select item type'
}

/**
 * A search's controls: item type, properties, sort and filter as popover triggers (the item type and sort pickers close
 * on pick), with page size and Search inline. Sort is one property and direction; the filter one condition.
 */
function SearchPaneControlsView({ onSearch }) {
  const {
    schemaStatus,
    itemTypes,
    selectedItemTypeId,
    setSelectedItemTypeId,
    propertyTree,
    selectedPropertyKeys,
    setSelectedPropertyKeys,
    selectedPropertyPaths,
    selectedPropertySummary,
    showSchemaSpinner,
    sortableFields,
    sortField,
    setSortField,
    sortDirection,
    setSortDirection,
    filterableFields,
    filterProperty,
    setFilterProperty,
    filterOperator,
    setFilterOperator,
    filterValue,
    setFilterValue,
    searchFilter,
    sortSummary,
    filterSummary,
    pageSize,
    setPageSize,
  } = useSearchPaneControlsViewModel()

  function handleSearchClick() {
    const itemType = itemTypes.find((it) => it.id === selectedItemTypeId)
    if (itemType) {
      onSearch(itemType.name, selectedPropertyPaths, {
        sortField: sortField || null,
        sortDirection,
        filter: searchFilter,
        limit: pageSize,
      })
    }
  }

  const disabled = schemaStatus !== 'ready'

  const selectedItemType = itemTypes.find((it) => it.id === selectedItemTypeId)
  const itemTypeSummary = itemTypeSummaryFor(schemaStatus, showSchemaSpinner, selectedItemType)
  const itemTypeOptions = itemTypes.map((it) => ({ value: it.id, label: it.name }))

  return (
    <search-pane-controls-view>
      <PopoverButton summary={itemTypeSummary} disabled={disabled}>
        {({ close }) => (
          <OptionList
            options={itemTypeOptions}
            value={selectedItemTypeId}
            onChange={(id) => {
              setSelectedItemTypeId(id)
              close()
            }}
          />
        )}
      </PopoverButton>
      <search-pane-properties>
        <PopoverButton summary={selectedPropertySummary} disabled={disabled}>
          <CheckboxTree nodes={[propertyTree]} selectedKeys={selectedPropertyKeys} onChange={setSelectedPropertyKeys} />
        </PopoverButton>
      </search-pane-properties>
      <PopoverButton summary={sortSummary} disabled={disabled}>
        <PopoverButton summary={sortField || 'None'} disabled={disabled}>
          {({ close }) => (
            <OptionList
              options={[{ value: '', label: 'None' }, ...sortableFields.map((f) => ({ value: f.name, label: f.name }))]}
              value={sortField}
              onChange={(value) => {
                setSortField(value)
                close()
              }}
            />
          )}
        </PopoverButton>
        <PopoverButton summary={sortDirection === 'DESC' ? 'Descending' : 'Ascending'} disabled={disabled || !sortField}>
          {({ close }) => (
            <OptionList
              options={[
                { value: 'ASC', label: 'Ascending' },
                { value: 'DESC', label: 'Descending' },
              ]}
              value={sortDirection}
              onChange={(value) => {
                setSortDirection(value)
                close()
              }}
            />
          )}
        </PopoverButton>
      </PopoverButton>
      <PopoverButton summary={filterSummary} disabled={disabled}>
        <Select
          name="filter-property"
          value={filterProperty}
          onChange={(e) => setFilterProperty(e.target.value)}
          disabled={disabled}
        >
          <option value="">None</option>
          {filterableFields.map((f) => (
            <option key={f.name} value={f.name}>
              {f.name}
            </option>
          ))}
        </Select>
        <Select
          name="filter-operator"
          value={filterOperator}
          onChange={(e) => setFilterOperator(e.target.value)}
          disabled={disabled || !filterProperty}
        >
          {FILTER_OPERATORS.map((op) => (
            <option key={op.value} value={op.value}>
              {op.label}
            </option>
          ))}
        </Select>
        <TextBox
          className="search-pane-filter-value"
          value={filterValue}
          onChange={(e) => setFilterValue(e.target.value)}
          placeholder={filterOperator === 'LIKE' ? '%pattern%' : 'Value'}
          disabled={disabled || !filterProperty}
        />
      </PopoverButton>
      <Select
        name="page-size"
        value={pageSize}
        onChange={(e) => setPageSize(Number(e.target.value))}
        disabled={disabled}
        aria-label="Page size"
      >
        {PAGE_SIZE_OPTIONS.map((size) => (
          <option key={size} value={size}>
            {size} / page
          </option>
        ))}
      </Select>
      <Button disabled={disabled} onClick={handleSearchClick}>
        Search
      </Button>
    </search-pane-controls-view>
  )
}

export default SearchPaneControlsView
