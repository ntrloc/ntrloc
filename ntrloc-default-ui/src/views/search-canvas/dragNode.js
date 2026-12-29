/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/** Moves a node by its title bar: reports each pointer step, in screen pixels, until the button is released. */
export function dragNode(event, onFocus, onMove) {
  if (event.button !== 0 || event.target.closest('button')) return
  event.preventDefault()
  onFocus()
  let last = { x: event.clientX, y: event.clientY }
  const move = (e) => {
    onMove(e.clientX - last.x, e.clientY - last.y)
    last = { x: e.clientX, y: e.clientY }
  }
  const up = () => {
    window.removeEventListener('pointermove', move)
    window.removeEventListener('pointerup', up)
  }
  window.addEventListener('pointermove', move)
  window.addEventListener('pointerup', up)
}
