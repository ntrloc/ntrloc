/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useLayoutEffect, useRef, useState } from 'react'

/** The widest a tile's natural width counts as: past it, a tile wraps its linked items and long values. */
const MAX_COLUMN_WIDTH = 380

/**
 * Uniform columns as wide as the widest tile's natural width, as many as fit: measured before paint whenever `changes`
 * (whatever alters what the tiles show) does. Returns the grid's ref, its style, and the column width once measured.
 */
export function useUniformColumns(zoom, changes) {
  const gridRef = useRef(null)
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
  }, changes)
  const gridStyle = columnWidth ? { gridTemplateColumns: `repeat(auto-fill, minmax(min(${columnWidth}px, 100%), 1fr))` } : undefined
  return { gridRef, gridStyle, columnWidth }
}

/** Resizes by the corner grip, from `from` (the size when the drag starts), never below `min`. */
export function startResize(event, from, zoom, setSize, min) {
  if (event.button !== 0) return
  event.preventDefault()
  event.stopPropagation()
  const start = { x: event.clientX, y: event.clientY }
  const move = (e) =>
    setSize({
      width: Math.max(min.width, from.width + (e.clientX - start.x) / zoom),
      height: Math.max(min.height, from.height + (e.clientY - start.y) / zoom),
    })
  const up = () => {
    window.removeEventListener('pointermove', move)
    window.removeEventListener('pointerup', up)
  }
  window.addEventListener('pointermove', move)
  window.addEventListener('pointerup', up)
}
