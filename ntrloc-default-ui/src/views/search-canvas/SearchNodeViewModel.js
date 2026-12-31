/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { fetchCollection } from '../../global/delegate/ProjectionDelegate'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { defaultDisplay, displayOptions } from './displayChoice'
import { labelOf, leavesOf, treeOf } from './propertyTree'
import { NO_SORT, criterionKey, isComplete, operatorsFor, searchSpec } from './searchSpec'

let nextCriterionId = 1

export const PAGE_SIZES = [5, 10, 25, 50, 100]

/**
 * A type as a search sees it: every property it can be searched or sorted by, nested ones by their dot-path (`name`)
 * with how to say it (`label`: "dimensions › height").
 */
function searchable(type) {
  if (!type) return null
  return { name: type.name, properties: leavesOf(treeOf(type)).map((leaf) => ({ ...leaf.property, name: leaf.path, label: labelOf(leaf.path) })) }
}

/** What a search was run with: changes to it mean the results shown are no longer the criteria's. */
function runKey(itemType, criteria) {
  return JSON.stringify([itemType, criteria.filter(isComplete).map(criterionKey)])
}

/**
 * One search: the item type and criteria being put together, and its run (the criteria it was run with, the page, its
 * size, the sort, and the result), stale once the criteria change. What the results show is chosen per result type.
 * scrollRef: the results' scroller, back to the top with each page. It reads from the tab's workspace, and runs again
 * when that changes.
 */
export function useSearchNodeViewModel(schema, scrollRef) {
  const types = schema?.items.filter((t) => !t.abstractType) ?? []
  const [itemType, setItemType] = useState(types[0]?.name ?? '')
  const [criteria, setCriteria] = useState([])
  const [run, setRun] = useState(null)
  const [running, setRunning] = useState(false)
  const [error, setError] = useState(null)
  // What the results show, for the type they're of; a run of another type starts from the default.
  const [chosenDisplay, setChosenDisplay] = useState(null)
  const { sandboxId, key } = useWorkspace()
  const ranIn = useRef(key)

  const type = searchable(types.find((t) => t.name === itemType))
  const stale = run && run.key !== runKey(itemType, criteria)
  const resultSchemaType = run ? types.find((t) => t.name === run.itemType) : null
  const resultType = searchable(resultSchemaType)
  const options = displayOptions(schema, resultSchemaType)
  const display = chosenDisplay && chosenDisplay.typeName === resultType?.name ? chosenDisplay.display : defaultDisplay(options)
  const pageCount = run ? Math.max(1, Math.ceil(run.result.totalCount / run.pageSize)) : 1

  function chooseType(name) {
    setItemType(name)
    setCriteria([])
  }

  function addCriterion() {
    const property = type?.properties[0]
    setCriteria((all) => [...all, { id: nextCriterionId++, property: property?.name ?? '', operator: operatorsFor(property?.type)[0][0], value: '' }])
  }

  /** Changes a criterion; picking or unpicking a value (now) searches again straight away with the change. */
  function updateCriterion(id, change, now = false) {
    const next = criteria.map((c) => (c.id === id ? { ...c, ...change } : c))
    setCriteria(next)
    if (now) search(next)
  }

  const removeCriterion = (id) => setCriteria((all) => all.filter((c) => c.id !== id))

  /** One page of a run's results. A run keeps the criteria it was made with: paging and sorting never pick up unrun edits. */
  async function load(base, page, pageSize, sort) {
    setRunning(true)
    setError(null)
    try {
      const result = await fetchCollection(searchSpec(base.itemType, base.criteria, { offset: page * pageSize, limit: pageSize, sort }), sandboxId)
      setRun({ ...base, page, pageSize, sort, result })
      if (scrollRef.current) scrollRef.current.scrollTop = 0
    } catch (e) {
      setError(e.message)
    } finally {
      setRunning(false)
    }
  }

  function search(withCriteria) {
    // A new search of the same type keeps its order; of another type, the old property may not exist.
    const sort = run?.itemType === itemType ? run.sort : NO_SORT
    void load({ key: runKey(itemType, withCriteria), itemType, criteria: withCriteria }, 0, run?.pageSize ?? 25, sort)
  }

  const go = () => search(criteria)

  // Another workspace, or someone else acted as: what was run runs again.
  useEffect(() => {
    if (ranIn.current === key) return
    ranIn.current = key
    if (run) void load(run, run.page, run.pageSize, run.sort)
    // Only a change of workspace calls for this.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key])

  function goToPage(page) {
    const target = Math.min(pageCount - 1, Math.max(0, page))
    if (run && target !== run.page) void load(run, target, run.pageSize, run.sort)
  }

  const setPageSize = (pageSize) => load(run, 0, pageSize, run.sort)
  const setSort = (change) => load(run, 0, run.pageSize, { ...run.sort, ...change })
  const chooseDisplay = (next) => setChosenDisplay({ typeName: resultType?.name, display: next })

  return {
    types,
    itemType,
    type,
    criteria,
    run,
    running,
    error,
    stale,
    resultType,
    options,
    display,
    chosenDisplay,
    pageCount,
    title: run ? `${run.itemType} · ${run.result.totalCount} found` : itemType || 'Search',
    chooseType,
    addCriterion,
    updateCriterion,
    removeCriterion,
    go,
    goToPage,
    setPageSize,
    setSort,
    chooseDisplay,
  }
}
