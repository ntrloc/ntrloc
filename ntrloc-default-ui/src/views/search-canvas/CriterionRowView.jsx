/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { fetchCollection } from '../../global/api'
import { criterionKey, operatorsFor, valueCountsSpec } from './searchSpec'

/**
 * One criterion: a property, an operator, a value. The value is typed in (and run with Go), or picked from the
 * property's values with how many items each gives under the other criteria: as many as wanted, any of them matching,
 * each pick or unpick searching again straight away. onChange(change, now) asks for that immediate search.
 */
function CriterionRowView({ criterion, criteria, type, onChange, onRemove }) {
  const [counts, setCounts] = useState(null)
  const property = type.properties.find((p) => p.name === criterion.property)
  const operators = operatorsFor(property?.type)
  const isBoolean = property?.type === 'BOOLEAN'
  // A select can't wait for counts once it opens, so a boolean's are fetched up front, again whenever the others change.
  const others = JSON.stringify(criteria.filter((c) => c.id !== criterion.id).map(criterionKey))
  const [booleanCounts, setBooleanCounts] = useState({})
  useEffect(() => {
    if (!isBoolean) return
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
  }, [isBoolean, type.name, criterion.property, others])

  function chooseProperty(name) {
    const next = type.properties.find((p) => p.name === name)
    onChange({ property: name, operator: operatorsFor(next?.type)[0][0], value: '', picked: [] })
    setCounts(null)
  }

  const picked = criterion.picked ?? []

  /** Picking a value searches straight away; a range or "contains" operator becomes "is", since picks are exact. */
  function togglePicked(value) {
    const next = picked.includes(value) ? picked.filter((v) => v !== value) : [...picked, value]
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
        <select value={criterion.property} onChange={(e) => chooseProperty(e.target.value)} aria-label="Property">
          {type.properties.map((p) => (
            <option key={p.name} value={p.name}>
              {p.name}
            </option>
          ))}
        </select>
        <select value={criterion.operator} onChange={(e) => onChange({ operator: e.target.value }, picked.length > 0)} aria-label="Operator">
          {operators.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
        <button type="button" className="criterion-remove" onClick={onRemove} aria-label="Remove criterion">
          ✕
        </button>
      </criterion-line>
      {isBoolean ? (
        <select value={criterion.value} onChange={(e) => onChange({ value: e.target.value }, true)} aria-label="Value">
          <option value="">choose…</option>
          {['true', 'false'].map((v) => (
            <option key={v} value={v}>
              {v} ({booleanCounts[v] ?? 0})
            </option>
          ))}
        </select>
      ) : (
        <criterion-value>
          <input
            value={criterion.value}
            placeholder={picked.length > 0 ? 'pick more, or type to replace' : 'type, or pick below'}
            type={property?.type === 'DATE' ? 'date' : 'text'}
            onChange={(e) => onChange({ value: e.target.value, picked: [] })}
            onFocus={() => !open && showCounts()}
            onClick={() => !open && showCounts()}
            onKeyDown={(e) => e.key === 'Escape' && setCounts(null)}
            aria-label="Value"
          />
          {counts && counts.length > 0 && (
            <criterion-counts>
              {counts.map((bucket) => (
                <label key={bucket.value} onPointerDown={(e) => e.preventDefault()}>
                  <input type="checkbox" checked={picked.includes(bucket.value)} onChange={() => togglePicked(bucket.value)} />
                  <span>{bucket.label}</span>
                  <span className="criterion-count">{bucket.count}</span>
                </label>
              ))}
            </criterion-counts>
          )}
          {picked.length > 0 && (
            <criterion-picked>
              {picked.map((value) => (
                <span key={value} className="criterion-chip">
                  {value}
                  <button type="button" onClick={() => togglePicked(value)} aria-label={`Remove ${value}`}>
                    ✕
                  </button>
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
