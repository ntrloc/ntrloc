/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Pager from '@ntrloc/ui-controls/pager/Pager'
import Select from '@ntrloc/ui-controls/select/Select'
import { useRef, useState } from 'react'
import CriterionRowView from './CriterionRowView'
import DisplayMenuView from './DisplayMenuView'
import ResultTileView from './ResultTileView'
import { countSort } from './searchSpec'
import { dragNode } from './dragNode'
import { PAGE_SIZES, useSearchNodeViewModel } from './SearchNodeViewModel'
import { startResize, useUniformColumns } from './tileLayout'

/** Above every node however often they've been brought to the front. */
const MAXIMIZED_Z = 1_000_000

/**
 * One search on the canvas: its criteria, and once run, its results beside them. Criteria and results never part; when
 * the criteria change after a run, the results say so until the search runs again. Maximized, it covers the canvas's
 * viewport at full scale (its place and size on the canvas kept for when it's restored).
 */
function SearchNodeView({ node, schema, zoom, viewport, selected, maximized, onMove, onFocus, onClose, onPullOut, onToggleMaximize }) {
  const scrollRef = useRef(null)
  const vm = useSearchNodeViewModel(schema, scrollRef)
  const { run, display } = vm
  // Columns as wide as the widest tile's natural width, remeasured whenever what the tiles show changes.
  const { gridRef, gridStyle } = useUniformColumns(zoom, [run, vm.chosenDisplay])
  // The results area's size, set by dragging the corner grip; tiles reflow within it.
  const [size, setSize] = useState({ width: 800, height: 560 })

  // Maximized: placed at the viewport's top-left in canvas coordinates and scaled back by the zoom, so it's drawn 1:1.
  const placement = maximized
    ? {
        left: viewport.x,
        top: viewport.y,
        width: viewport.width,
        height: viewport.height,
        transform: `scale(${1 / viewport.zoom})`,
        transformOrigin: '0 0',
        zIndex: MAXIMIZED_Z,
      }
    : { left: node.x, top: node.y, zIndex: node.z }

  return (
    <search-node
      style={placement}
      onPointerDown={onFocus}
      data-ran={run ? '' : undefined}
      data-selected={selected ? '' : undefined}
      data-maximized={maximized ? '' : undefined}
    >
      <canvas-node-header onPointerDown={maximized ? undefined : (e) => dragNode(e, onFocus, onMove)} onDoubleClick={(e) => !e.target.closest('button') && onToggleMaximize()}>
        <span>
          {vm.title}
          {vm.took && <span className="search-node-took"> ({vm.took})</span>}
        </span>
        <canvas-node-buttons>
          <IconButton icon={maximized ? 'restore' : 'maximize'} label={maximized ? 'Restore search' : 'Maximize search'} onClick={onToggleMaximize} />
          <IconButton icon="x" label="Close search" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <search-node-body>
        <search-node-criteria>
          <Select value={vm.itemType} onChange={(e) => vm.chooseType(e.target.value)} aria-label="Item type">
            {vm.types.map((t) => (
              <option key={t.name} value={t.name}>
                {t.name}
              </option>
            ))}
          </Select>
          {vm.criteria.map((criterion) => (
            <CriterionRowView
              key={criterion.id}
              criterion={criterion}
              criteria={vm.criteria}
              type={vm.type}
              onChange={(change, now) => vm.updateCriterion(criterion.id, change, now)}
              onRemove={() => vm.removeCriterion(criterion.id)}
            />
          ))}
          <Button variant="ghost-secondary" icon="plus" className="search-node-add" onClick={vm.addCriterion} disabled={!vm.type}>
            Add criteria
          </Button>
          <span className="search-node-spacer" />
          {vm.error && <p className="search-node-error">{vm.error}</p>}
          <Button className="search-node-go" onClick={vm.go} disabled={!vm.type || vm.running} data-stale={vm.stale ? '' : undefined}>
            {vm.running ? 'Searching…' : 'Go'}
          </Button>
        </search-node-criteria>
        {run && (
          <search-node-results data-stale={vm.stale ? '' : undefined} style={maximized ? undefined : { width: size.width, height: size.height }}>
            <search-node-toolbar>
              <DisplayMenuView
                options={vm.options}
                display={display}
                onChange={vm.chooseDisplay}
              />
              <Select value={run.pageSize} onChange={(e) => vm.setPageSize(Number(e.target.value))} aria-label="Page size">
                {PAGE_SIZES.map((n) => (
                  <option key={n} value={n}>
                    {n} per page
                  </option>
                ))}
              </Select>
              <Select
                value={run.sort.property}
                onChange={(e) => vm.setSort({ property: e.target.value })}
                aria-label="Sort by"
              >
                <option value="">default order</option>
                {vm.resultType?.properties.map((p) => (
                  <option key={p.name} value={p.name}>
                    sort by {p.label}
                  </option>
                ))}
                {vm.resultType?.links.map((link) => (
                  <option key={link} value={countSort(link)}>
                    sort by number of {link}
                  </option>
                ))}
              </Select>
              <Select
                value={run.sort.direction}
                onChange={(e) => vm.setSort({ direction: e.target.value })}
                disabled={!run.sort.property}
                aria-label="Sort direction"
              >
                <option value="ASC">ascending</option>
                <option value="DESC">descending</option>
              </Select>
            </search-node-toolbar>
            {vm.stale && <p className="search-node-stale">The criteria have changed: press Go to see their results.</p>}
            <search-node-scroll ref={scrollRef}>
              {run.result.items.length === 0 ? (
                <p className="search-node-none">Nothing matches.</p>
              ) : (
                <search-node-grid
                  ref={gridRef}
                  style={gridStyle}
                >
                  {run.result.items.map((item) => (
                    <ResultTileView
                      key={item.itemId}
                      item={item}
                      display={display}
                      counts={vm.counted}
                      onPullOut={(pulled, linked) => onPullOut(pulled, linked ? null : display)}
                    />
                  ))}
                </search-node-grid>
              )}
            </search-node-scroll>
            <search-node-pager>
              <Pager
                pageable={{
                  currentPage: () => run.page + 1,
                  totalPages: () => vm.pageCount,
                  moveToPreviousPage: () => vm.goToPage(run.page - 1),
                  moveToNextPage: () => vm.goToPage(run.page + 1),
                  moveToPage: (page) => vm.goToPage(page - 1),
                }}
              />
            </search-node-pager>
          </search-node-results>
        )}
      </search-node-body>
      {run && !maximized && <search-node-grip
          onPointerDown={(e) => {
            onFocus()
            startResize(e, size, zoom, setSize, { width: 300, height: 240 })
          }}
          aria-label="Resize search"
        />}
    </search-node>
  )
}

export default SearchNodeView
