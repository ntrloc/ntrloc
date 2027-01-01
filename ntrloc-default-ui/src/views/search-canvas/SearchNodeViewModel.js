/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { fetchCollection } from '../../global/delegate/ProjectionDelegate'
import { useSettings } from '../../global/viewmodel/SettingsContext'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { displayOptions, startingDisplay } from './displayChoice'
import { countedLink, countName, criterionKey, defaultSort, isComplete, operatorsFor, searchable, searchSpec } from './searchSpec'

let nextCriterionId = 1

export const PAGE_SIZES = [5, 10, 25, 50, 100]

/** The links a display shows, by name. */
const shownLinks = (display) => Object.entries(display.links).filter(([, chosen]) => chosen.shown).map(([name]) => name)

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
  const { settings } = useSettings()
  const ranIn = useRef(key)

  const type = searchable(types.find((t) => t.name === itemType), schema)
  const stale = run && run.key !== runKey(itemType, criteria)
  const resultSchemaType = run ? types.find((t) => t.name === run.itemType) : null
  const resultType = searchable(resultSchemaType)
  const options = displayOptions(schema, resultSchemaType)
  const display = displayFor(run?.itemType)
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

  /** What results of this type show: as chosen in this search, else as the user's settings say. */
  function displayFor(typeName) {
    if (chosenDisplay && chosenDisplay.typeName === typeName) return chosenDisplay.display
    return startingDisplay(settings, typeName, displayOptions(schema, types.find((t) => t.name === typeName)))
  }

  /**
   * One page of a run's results, with only the links its display shows (links). A run keeps the criteria it was made
   * with: paging and sorting never pick up unrun edits.
   */
  async function load(base, page, pageSize, sort, links = base.links) {
    setRunning(true)
    setError(null)
    try {
      const spec = searchSpec(base.itemType, base.criteria, { offset: page * pageSize, limit: pageSize, sort, links })
      const started = performance.now()
      const result = await fetchCollection(spec, sandboxId)
      const seconds = (performance.now() - started) / 1000
      setRun({ ...base, links, page, pageSize, sort, result, seconds })
      if (scrollRef.current) scrollRef.current.scrollTop = 0
    } catch (e) {
      setError(e.message)
    } finally {
      setRunning(false)
    }
  }

  function search(withCriteria) {
    // A new search of the same type keeps its order; of another type, it starts in that type's default order.
    const sort = run?.itemType === itemType ? run.sort : defaultSort(settings, type)
    void load({ key: runKey(itemType, withCriteria), itemType, criteria: withCriteria }, 0, run?.pageSize ?? 25, sort, shownLinks(displayFor(itemType)))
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
  /** Shows what's chosen; a link the results came without is fetched, this page again. */
  function chooseDisplay(next) {
    setChosenDisplay({ typeName: resultType?.name, display: next })
    const links = shownLinks(next)
    if (run && links.some((name) => !run.links.includes(name))) void load(run, run.page, run.pageSize, run.sort, links)
  }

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
    // The count the run is sorted by, which each result shows: { name (in item.aggregates), link }; null if none.
    counted: run && countedLink(run.sort.property) ? { name: countName(countedLink(run.sort.property)), link: countedLink(run.sort.property) } : null,
    // How long the run's last page took to come back, as the user waited for it.
    took: run ? `${run.seconds.toFixed(2)} s` : null,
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
