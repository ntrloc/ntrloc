/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchCollection } from '../../global/delegate/ProjectionDelegate'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { criterionKey, operatorsFor, valueCountsSpec } from './searchSpec'

/**
 * One criterion's property and operator, and for a facetable property its values with how many items each gives under
 * the other criteria: a boolean's fetched up front (a select can't wait once open), again whenever the others change;
 * anything else's when its value list opens. Counts are never asked for on a property that isn't facetable: the server
 * refuses them. onChange(change, now): `now` asks for an immediate search. rowRef: the row, outside which a press closes
 * the value list.
 */
export function useCriterionRowViewModel({ criterion, criteria, type, onChange }, rowRef) {
  const [counts, setCounts] = useState(null)
  const [booleanCounts, setBooleanCounts] = useState({})
  const { sandboxId, key } = useWorkspace()
  const choices = type.criteria.flatMap((group) => group.properties)
  const property = choices.find((p) => p.name === criterion.property)
  const isBoolean = property?.type === 'BOOLEAN'
  const facetable = property?.facetable === true
  const picked = criterion.picked ?? []
  const open = counts !== null
  const others = JSON.stringify(criteria.filter((c) => c.id !== criterion.id).map(criterionKey))

  useEffect(() => {
    if (!isBoolean || !facetable) return
    let current = true
    fetchCollection(valueCountsSpec(type.name, criteria, criterion.property, criterion.id), sandboxId).then(
      (result) => current && setBooleanCounts(Object.fromEntries((result.facets?.[criterion.property] ?? []).map((b) => [b.value, b.count]))),
      () => current && setBooleanCounts({}),
    )
    return () => {
      current = false
    }
    // criteria matter only through the others' values, which `others` stands for.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isBoolean, facetable, type.name, criterion.property, others, sandboxId, key])

  // The value list stays open while values are picked (each pick re-runs the search) until a press outside the row or
  // Escape: never closed by losing focus, which a re-run or a click on a checkbox can cause.
  useEffect(() => {
    if (!open) return
    const outside = (e) => !rowRef.current?.contains(e.target) && setCounts(null)
    document.addEventListener('pointerdown', outside, true)
    return () => document.removeEventListener('pointerdown', outside, true)
  }, [open, rowRef])

  function chooseProperty(name) {
    const next = choices.find((p) => p.name === name)
    onChange({ property: name, operator: operatorsFor(next?.type)[0][0], value: '', picked: [] })
    setCounts(null)
  }

  /** Picking values searches straight away; a range or "contains" operator becomes "is", since picks are exact. */
  function pick(next) {
    const operator = criterion.operator === 'NOT_EQUALS' ? 'NOT_EQUALS' : 'EQUALS'
    onChange({ picked: next, value: '', operator }, true)
  }

  async function showCounts() {
    if (!facetable || open) return
    try {
      const result = await fetchCollection(valueCountsSpec(type.name, criteria, criterion.property, criterion.id), sandboxId)
      setCounts(result.facets?.[criterion.property] ?? [])
    } catch {
      setCounts([])
    }
  }

  return {
    property,
    operators: operatorsFor(property?.type),
    isBoolean,
    facetable,
    picked,
    counts,
    booleanCounts,
    chooseProperty,
    pick,
    showCounts,
    closeCounts: () => setCounts(null),
  }
}
