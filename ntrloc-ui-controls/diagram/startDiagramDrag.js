/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * Starts a drag from a pointerdown: onMove gets the distance in diagram units, onEnd whether it moved. Listens on the
 * window and stops the event. threshold: pixels before it's a drag, not a click.
 */
export function startDiagramDrag(event, zoom, onMove, onEnd, { threshold = 0 } = {}) {
  if (event.button !== 0) return
  event.preventDefault()
  event.stopPropagation()
  const startX = event.clientX
  const startY = event.clientY
  let moved = false

  function move(e) {
    if (!moved && Math.hypot(e.clientX - startX, e.clientY - startY) < threshold) return
    moved = true
    onMove((e.clientX - startX) / zoom, (e.clientY - startY) / zoom)
  }
  function end() {
    window.removeEventListener('pointermove', move)
    window.removeEventListener('pointerup', end)
    window.removeEventListener('pointercancel', end)
    onEnd?.(moved)
  }
  window.addEventListener('pointermove', move)
  window.addEventListener('pointerup', end)
  window.addEventListener('pointercancel', end)
}
