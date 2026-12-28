/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchCollection } from '../../global/api'
import { operatorsFor, valueCountsSpec } from './searchSpec'

/**
 * One criterion: a property, an operator, a value. The value is typed in, or picked from the property's values with
 * how many items each gives under the other criteria.
 */
function CriterionRowView({ criterion, criteria, type, onChange, onRemove }) {
  const [counts, setCounts] = useState(null)
  const property = type.properties.find((p) => p.name === criterion.property)
  const operators = operatorsFor(property?.type)
  const isBoolean = property?.type === 'BOOLEAN'
  // A select can't wait for counts once it opens, so a boolean's are fetched up front, again whenever the others change.
  const others = JSON.stringify(criteria.filter((c) => c.id !== criterion.id).map(({ property, operator, value }) => [property, operator, value]))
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
    onChange({ property: name, operator: operatorsFor(next?.type)[0][0], value: '' })
    setCounts(null)
  }

  async function showCounts() {
    try {
      const result = await fetchCollection(valueCountsSpec(type.name, criteria, criterion.property, criterion.id))
      setCounts(result.facets?.[criterion.property] ?? [])
    } catch {
      setCounts([])
    }
  }

  return (
    <criterion-row>
      <criterion-line>
        <select value={criterion.property} onChange={(e) => chooseProperty(e.target.value)} aria-label="Property">
          {type.properties.map((p) => (
            <option key={p.name} value={p.name}>
              {p.name}
            </option>
          ))}
        </select>
        <select value={criterion.operator} onChange={(e) => onChange({ operator: e.target.value })} aria-label="Operator">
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
        <select value={criterion.value} onChange={(e) => onChange({ value: e.target.value })} aria-label="Value">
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
            placeholder="type, or pick below"
            type={property?.type === 'DATE' ? 'date' : 'text'}
            onChange={(e) => onChange({ value: e.target.value })}
            onFocus={showCounts}
            onBlur={() => setTimeout(() => setCounts(null), 150)}
            aria-label="Value"
          />
          {counts && counts.length > 0 && (
            <criterion-counts>
              {counts.map((bucket) => (
                <button
                  type="button"
                  key={bucket.value}
                  onPointerDown={(e) => e.preventDefault()}
                  onClick={() => {
                    onChange({ value: bucket.value })
                    setCounts(null)
                  }}
                >
                  <span>{bucket.label}</span>
                  <span className="criterion-count">{bucket.count}</span>
                </button>
              ))}
            </criterion-counts>
          )}
        </criterion-value>
      )}
    </criterion-row>
  )
}

export default CriterionRowView
