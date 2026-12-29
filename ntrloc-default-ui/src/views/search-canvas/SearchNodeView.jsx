/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useLayoutEffect, useRef, useState } from 'react'
import { fetchCollection } from '../../global/api'
import CriterionRowView from './CriterionRowView'
import DisplayMenuView from './DisplayMenuView'
import ResultTileView from './ResultTileView'
import { defaultDisplay, displayOptions } from './displayChoice'
import { dragNode } from './dragNode'
import { NO_SORT, isComplete, operatorsFor, searchSpec } from './searchSpec'

let nextCriterionId = 1

const PAGE_SIZES = [5, 10, 25, 50, 100]

/** The widest a tile's natural width counts as: past it, a tile wraps its linked items and long values. */
const MAX_COLUMN_WIDTH = 380

/** What a search was run with: changes to it mean the results shown are no longer the criteria's. */
function runKey(itemType, criteria) {
  return JSON.stringify([itemType, criteria.filter(isComplete).map(({ property, operator, value }) => [property, operator, value])])
}

function MaximizeIcon({ maximized }) {
  return (
    <svg width="11" height="11" viewBox="0 0 11 11" fill="none" stroke="currentColor" strokeWidth="1.2" aria-hidden="true">
      {maximized ? (
        <>
          <rect x="0.6" y="3" width="7.4" height="7.4" />
          <path d="M3 3V0.6h7.4V8H8" />
        </>
      ) : (
        <rect x="0.6" y="0.6" width="9.8" height="9.8" />
      )}
    </svg>
  )
}

/**
 * One search on the canvas: its criteria, and once run, its results beside them. Criteria and results never part; when
 * the criteria change after a run, the results say so until the search runs again. Maximized, it covers the canvas's
 * viewport at full scale (its place and size on the canvas kept for when it's restored).
 */
function SearchNodeView({ node, schema, zoom, viewport, selected, maximized, onMove, onFocus, onClose, onPullOut, onToggleMaximize }) {
  const types = schema?.items.filter((t) => !t.abstractType) ?? []
  const [itemType, setItemType] = useState(types[0]?.name ?? '')
  const [criteria, setCriteria] = useState([])
  const [run, setRun] = useState(null)
  const [running, setRunning] = useState(false)
  const [error, setError] = useState(null)
  // What the results show, for the type they're of; a run of another type starts from the default.
  const [chosenDisplay, setChosenDisplay] = useState(null)
  // The results area's size, set by dragging the corner grip; tiles reflow within it.
  const [size, setSize] = useState({ width: 800, height: 560 })
  // Columns as wide as the widest tile's natural width: measured before paint whenever what the tiles show changes.
  const gridRef = useRef(null)
  const scrollRef = useRef(null)
  const [columnWidth, setColumnWidth] = useState(null)
  useLayoutEffect(() => {
    const grid = gridRef.current
    if (!grid) return
    const tiles = [...grid.children]
    tiles.forEach((t) => (t.style.width = 'max-content'))
    const widest = Math.max(0, ...tiles.map((t) => t.getBoundingClientRect().width / zoom))
    tiles.forEach((t) => (t.style.width = ''))
    setColumnWidth(Math.ceil(Math.min(widest, MAX_COLUMN_WIDTH)))
    // zoom only scales the measurement; it doesn't change the natural width.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [run, chosenDisplay])

  const type = types.find((t) => t.name === itemType)
  const stale = run && run.key !== runKey(itemType, criteria)
  const resultType = run ? types.find((t) => t.name === run.itemType) : null
  const options = displayOptions(schema, resultType)
  const display = chosenDisplay && chosenDisplay.typeName === resultType?.name ? chosenDisplay.display : defaultDisplay(options)

  function chooseType(name) {
    setItemType(name)
    setCriteria([])
  }

  function addCriterion() {
    const property = type?.properties[0]
    setCriteria((all) => [
      ...all,
      { id: nextCriterionId++, property: property?.name ?? '', operator: operatorsFor(property?.type)[0][0], value: '' },
    ])
  }

  function updateCriterion(id, change) {
    setCriteria((all) => all.map((c) => (c.id === id ? { ...c, ...change } : c)))
  }

  /** One page of a run's results. A run keeps the criteria it was made with: paging and sorting never pick up unrun edits. */
  async function load(base, page, pageSize, sort) {
    setRunning(true)
    setError(null)
    try {
      const result = await fetchCollection(searchSpec(base.itemType, base.criteria, { offset: page * pageSize, limit: pageSize, sort }))
      setRun({ ...base, page, pageSize, sort, result })
      if (scrollRef.current) scrollRef.current.scrollTop = 0
    } catch (e) {
      setError(e.message)
    } finally {
      setRunning(false)
    }
  }

  function go() {
    // A new search of the same type keeps its order; of another type, the old property may not exist.
    const sort = run?.itemType === itemType ? run.sort : NO_SORT
    load({ key: runKey(itemType, criteria), itemType, criteria }, 0, run?.pageSize ?? 25, sort)
  }

  const pageCount = run ? Math.max(1, Math.ceil(run.result.totalCount / run.pageSize)) : 1

  function goToPage(page) {
    const target = Math.min(pageCount - 1, Math.max(0, page))
    if (run && target !== run.page) load(run, target, run.pageSize, run.sort)
  }

  function startResize(event) {
    if (event.button !== 0) return
    event.preventDefault()
    event.stopPropagation()
    const start = { x: event.clientX, y: event.clientY, size }
    const move = (e) =>
      setSize({
        width: Math.max(300, start.size.width + (e.clientX - start.x) / zoom),
        height: Math.max(240, start.size.height + (e.clientY - start.y) / zoom),
      })
    const up = () => {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', up)
    }
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', up)
  }

  const title = run ? `${run.itemType} · ${run.result.totalCount} found` : itemType || 'Search'

  // Maximized: placed at the viewport's top-left in canvas coordinates and scaled back by the zoom, so it's drawn 1:1.
  const placement = maximized
    ? {
        left: viewport.x,
        top: viewport.y,
        width: viewport.width,
        height: viewport.height,
        transform: `scale(${1 / viewport.zoom})`,
        transformOrigin: '0 0',
      }
    : { left: node.x, top: node.y }

  return (
    <search-node
      style={placement}
      onPointerDown={onFocus}
      data-ran={run ? '' : undefined}
      data-selected={selected ? '' : undefined}
      data-maximized={maximized ? '' : undefined}
    >
      <canvas-node-header onPointerDown={maximized ? undefined : (e) => dragNode(e, onFocus, onMove)} onDoubleClick={(e) => !e.target.closest('button') && onToggleMaximize()}>
        <span>{title}</span>
        <canvas-node-buttons>
          <button type="button" onClick={onToggleMaximize} aria-label={maximized ? 'Restore search' : 'Maximize search'} title={maximized ? 'Restore' : 'Maximize'}>
            <MaximizeIcon maximized={maximized} />
          </button>
          <button type="button" onClick={onClose} aria-label="Close search" title="Close">
            ✕
          </button>
        </canvas-node-buttons>
      </canvas-node-header>
      <search-node-body>
        <search-node-criteria>
          <select className="search-node-type" value={itemType} onChange={(e) => chooseType(e.target.value)} aria-label="Item type">
            {types.map((t) => (
              <option key={t.name} value={t.name}>
                {t.name}
              </option>
            ))}
          </select>
          {criteria.map((criterion) => (
            <CriterionRowView
              key={criterion.id}
              criterion={criterion}
              criteria={criteria}
              type={type}
              onChange={(change) => updateCriterion(criterion.id, change)}
              onRemove={() => setCriteria((all) => all.filter((c) => c.id !== criterion.id))}
            />
          ))}
          <button type="button" className="search-node-add" onClick={addCriterion} disabled={!type}>
            + Add criteria
          </button>
          <span className="search-node-spacer" />
          {error && <p className="search-node-error">{error}</p>}
          <button type="button" className="search-node-go" onClick={go} disabled={!type || running} data-stale={stale ? '' : undefined}>
            {running ? 'Searching…' : 'Go'}
          </button>
        </search-node-criteria>
        {run && (
          <search-node-results data-stale={stale ? '' : undefined} style={maximized ? undefined : { width: size.width, height: size.height }}>
            <search-node-toolbar>
              <DisplayMenuView
                options={options}
                display={display}
                onChange={(next) => setChosenDisplay({ typeName: resultType?.name, display: next })}
              />
              <select
                className="search-node-page-size"
                value={run.pageSize}
                onChange={(e) => load(run, 0, Number(e.target.value), run.sort)}
                aria-label="Page size"
              >
                {PAGE_SIZES.map((n) => (
                  <option key={n} value={n}>
                    {n} per page
                  </option>
                ))}
              </select>
              <select
                className="search-node-sort"
                value={run.sort.property}
                onChange={(e) => load(run, 0, run.pageSize, { ...run.sort, property: e.target.value })}
                aria-label="Sort by"
              >
                <option value="">default order</option>
                {resultType?.properties.map((p) => (
                  <option key={p.name} value={p.name}>
                    sort by {p.name}
                  </option>
                ))}
              </select>
              <select
                className="search-node-sort"
                value={run.sort.direction}
                onChange={(e) => load(run, 0, run.pageSize, { ...run.sort, direction: e.target.value })}
                disabled={!run.sort.property}
                aria-label="Sort direction"
              >
                <option value="ASC">ascending</option>
                <option value="DESC">descending</option>
              </select>
            </search-node-toolbar>
            {stale && <p className="search-node-stale">The criteria have changed: press Go to see their results.</p>}
            <search-node-scroll ref={scrollRef}>
              {run.result.items.length === 0 ? (
                <p className="search-node-none">Nothing matches.</p>
              ) : (
                <search-node-grid
                  ref={gridRef}
                  style={columnWidth ? { gridTemplateColumns: `repeat(auto-fill, minmax(min(${columnWidth}px, 100%), 1fr))` } : undefined}
                >
                  {run.result.items.map((item) => (
                    <ResultTileView key={item.itemId} item={item} display={display} onPullOut={(pulled, linked) => onPullOut(pulled, linked ? null : display)} />
                  ))}
                </search-node-grid>
              )}
            </search-node-scroll>
            <search-node-pager>
              <button type="button" onClick={() => goToPage(run.page - 1)} disabled={run.page === 0 || running} aria-label="Previous page">
                ‹
              </button>
              <span>Page</span>
              <input
                key={run.page}
                defaultValue={run.page + 1}
                aria-label="Page"
                onKeyDown={(e) => e.key === 'Enter' && goToPage(Number(e.currentTarget.value) - 1)}
                onBlur={(e) => goToPage(Number(e.currentTarget.value) - 1)}
              />
              <span>of {pageCount}</span>
              <button type="button" onClick={() => goToPage(run.page + 1)} disabled={run.page >= pageCount - 1 || running} aria-label="Next page">
                ›
              </button>
            </search-node-pager>
          </search-node-results>
        )}
      </search-node-body>
      {run && !maximized && <search-node-grip onPointerDown={startResize} aria-label="Resize search" />}
    </search-node>
  )
}

export default SearchNodeView
