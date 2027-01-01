/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import CheckboxOptionList from '@ntrloc/ui-controls/option-list/CheckboxOptionList'
import Select from '@ntrloc/ui-controls/select/Select'
import TextBox from '@ntrloc/ui-controls/text-box/TextBox'
import { useRef } from 'react'
import { useCriterionRowViewModel } from './CriterionRowViewModel'

/**
 * One criterion: a property (the item's own, or across a link: the linked item's, or the link's own), an operator, a
 * value. The value is typed in (and run with Go), or, for a facetable
 * property, picked from its values with how many items each gives under the other criteria: as many as wanted, any of
 * them matching, each pick or unpick searching again straight away. onChange(change, now) asks for that immediate
 * search. Counts are never asked for on a property that isn't facetable: the server refuses them.
 */
function placeholderFor(facetable, picked) {
  if (!facetable) return 'type a value'
  return picked.length > 0 ? 'pick more, or type to replace' : 'type, or pick below'
}

function CriterionRowView({ criterion, criteria, type, onChange, onRemove }) {
  const rowRef = useRef(null)
  const vm = useCriterionRowViewModel({ criterion, criteria, type, onChange }, rowRef)
  const { property, facetable, picked, counts } = vm

  return (
    <criterion-row ref={rowRef}>
      <criterion-line>
        <Select value={criterion.property} onChange={(e) => vm.chooseProperty(e.target.value)} aria-label="Property">
          {type.criteria.map((group) => {
            const options = group.properties.map((p) => (
              <option key={p.name} value={p.name}>
                {p.label ?? p.name}
              </option>
            ))
            return group.label ? (
              <optgroup key={group.label} label={group.label}>
                {options}
              </optgroup>
            ) : (
              options
            )
          })}
        </Select>
        <Select value={criterion.operator} onChange={(e) => onChange({ operator: e.target.value }, picked.length > 0)} aria-label="Operator">
          {vm.operators.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </Select>
        <IconButton icon="x" label="Remove criterion" onClick={onRemove} />
      </criterion-line>
      {vm.isBoolean ? (
        <Select value={criterion.value} onChange={(e) => onChange({ value: e.target.value }, true)} aria-label="Value">
          <option value="">choose…</option>
          {['true', 'false'].map((v) => (
            <option key={v} value={v}>
              {facetable ? `${v} (${vm.booleanCounts[v] ?? 0})` : v}
            </option>
          ))}
        </Select>
      ) : (
        <criterion-value>
          <TextBox
            value={criterion.value}
            placeholder={placeholderFor(facetable, picked)}
            type={property?.type === 'DATE' ? 'date' : 'text'}
            onChange={(e) => onChange({ value: e.target.value, picked: [] })}
            onFocus={vm.showCounts}
            onClick={vm.showCounts}
            onKeyDown={(e) => e.key === 'Escape' && vm.closeCounts()}
            aria-label="Value"
          />
          {counts && counts.length > 0 && (
            <criterion-counts onPointerDown={(e) => e.preventDefault()}>
              <CheckboxOptionList
                options={counts.map((bucket) => ({
                  value: bucket.value,
                  label: (
                    <>
                      <span className="criterion-count-label">{bucket.label}</span>
                      <span className="criterion-count">{bucket.count}</span>
                    </>
                  ),
                }))}
                selectedValues={picked}
                onChange={vm.pick}
              />
            </criterion-counts>
          )}
          {picked.length > 0 && (
            <criterion-picked>
              {picked.map((value) => (
                <span key={value} className="criterion-chip">
                  {value}
                  <IconButton icon="x" label={`Remove ${value}`} onClick={() => vm.pick(picked.filter((v) => v !== value))} />
                </span>
              ))}
            </criterion-picked>
          )}
        </criterion-value>
      )}
    </criterion-row>
  )
}

export default CriterionRowView
