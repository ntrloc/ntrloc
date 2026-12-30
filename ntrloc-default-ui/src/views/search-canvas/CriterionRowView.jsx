/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import CheckboxOptionList from '@ntrloc/ui-controls/option-list/CheckboxOptionList'
import Select from '@ntrloc/ui-controls/select/Select'
import TextBox from '@ntrloc/ui-controls/text-box/TextBox'
import { useEffect, useRef, useState } from 'react'
import { fetchCollection } from '../../global/api'
import { criterionKey, operatorsFor, valueCountsSpec } from './searchSpec'

/**
 * One criterion: a property, an operator, a value. The value is typed in (and run with Go), or, for a facetable
 * property, picked from its values with how many items each gives under the other criteria: as many as wanted, any of
 * them matching, each pick or unpick searching again straight away. onChange(change, now) asks for that immediate
 * search. Counts are never asked for on a property that isn't facetable: the server refuses them.
 */
function CriterionRowView({ criterion, criteria, type, onChange, onRemove }) {
  const [counts, setCounts] = useState(null)
  const property = type.properties.find((p) => p.name === criterion.property)
  const operators = operatorsFor(property?.type)
  const isBoolean = property?.type === 'BOOLEAN'
  const facetable = property?.facetable === true
  // A select can't wait for counts once it opens, so a boolean's are fetched up front, again whenever the others change.
  const others = JSON.stringify(criteria.filter((c) => c.id !== criterion.id).map(criterionKey))
  const [booleanCounts, setBooleanCounts] = useState({})
  useEffect(() => {
    if (!isBoolean || !facetable) return
    let current = true
    fetchCollection(valueCountsSpec(type.name, criteria, criterion.property, criterion.id)).then(
      (result) => current && setBooleanCounts(Object.fromEntries((result.facets?.[criterion.property] ?? []).map((b) => [b.value, b.count]))),
      () => current && setBooleanCounts({}),
    )
    return () => {
      current = false
    }
    // criteria matter only through the others' values, which `others` stands for.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isBoolean, facetable, type.name, criterion.property, others])

  function chooseProperty(name) {
    const next = type.properties.find((p) => p.name === name)
    onChange({ property: name, operator: operatorsFor(next?.type)[0][0], value: '', picked: [] })
    setCounts(null)
  }

  const picked = criterion.picked ?? []

  /** Picking values searches straight away; a range or "contains" operator becomes "is", since picks are exact. */
  function pick(next) {
    const operator = criterion.operator === 'NOT_EQUALS' ? 'NOT_EQUALS' : 'EQUALS'
    onChange({ picked: next, value: '', operator }, true)
  }

  // The value list stays open while values are picked (each pick re-runs the search) until a click outside the row or
  // Escape: never closed by losing focus, which a re-run or a click on a checkbox can cause.
  const rowRef = useRef(null)
  const open = counts !== null
  useEffect(() => {
    if (!open) return
    const outside = (e) => !rowRef.current?.contains(e.target) && setCounts(null)
    document.addEventListener('pointerdown', outside, true)
    return () => document.removeEventListener('pointerdown', outside, true)
  }, [open])

  async function showCounts() {
    if (!facetable) return
    try {
      const result = await fetchCollection(valueCountsSpec(type.name, criteria, criterion.property, criterion.id))
      setCounts(result.facets?.[criterion.property] ?? [])
    } catch {
      setCounts([])
    }
  }

  return (
    <criterion-row ref={rowRef}>
      <criterion-line>
        <Select value={criterion.property} onChange={(e) => chooseProperty(e.target.value)} aria-label="Property">
          {type.properties.map((p) => (
            <option key={p.name} value={p.name}>
              {p.name}
            </option>
          ))}
        </Select>
        <Select value={criterion.operator} onChange={(e) => onChange({ operator: e.target.value }, picked.length > 0)} aria-label="Operator">
          {operators.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </Select>
        <IconButton icon="x" label="Remove criterion" onClick={onRemove} />
      </criterion-line>
      {isBoolean ? (
        <Select value={criterion.value} onChange={(e) => onChange({ value: e.target.value }, true)} aria-label="Value">
          <option value="">choose…</option>
          {['true', 'false'].map((v) => (
            <option key={v} value={v}>
              {facetable ? `${v} (${booleanCounts[v] ?? 0})` : v}
            </option>
          ))}
        </Select>
      ) : (
        <criterion-value>
          <TextBox
            value={criterion.value}
            placeholder={!facetable ? 'type a value' : picked.length > 0 ? 'pick more, or type to replace' : 'type, or pick below'}
            type={property?.type === 'DATE' ? 'date' : 'text'}
            onChange={(e) => onChange({ value: e.target.value, picked: [] })}
            onFocus={() => !open && showCounts()}
            onClick={() => !open && showCounts()}
            onKeyDown={(e) => e.key === 'Escape' && setCounts(null)}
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
                onChange={pick}
              />
            </criterion-counts>
          )}
          {picked.length > 0 && (
            <criterion-picked>
              {picked.map((value) => (
                <span key={value} className="criterion-chip">
                  {value}
                  <IconButton icon="x" label={`Remove ${value}`} onClick={() => pick(picked.filter((v) => v !== value))} />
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
