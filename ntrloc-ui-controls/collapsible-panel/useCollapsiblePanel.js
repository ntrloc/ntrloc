/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'

/** A collapsible panel's state: locked (default), collapsed, or floating while the collapsed rail is hovered. */
export function useCollapsiblePanel(initialLocked = true) {
  const [locked, setLocked] = useState(initialLocked)
  const [hovering, setHovering] = useState(false)
  const floating = !locked && hovering

  function toggleLocked() {
    setLocked((prev) => !prev)
    // Reset hover tracking on every toggle -- otherwise collapsing while the cursor happens to
    // still be over the (now-narrower) rail immediately re-triggers floating, producing a
    // shrink-then-expand flicker right after the click. This makes floating only ever the result
    // of a deliberate hover that starts after the toggle, never a side effect of it.
    setHovering(false)
  }

  return {
    locked,
    collapsed: !locked,
    floating,
    toggleLocked,
    onMouseEnter: () => setHovering(true),
    onMouseLeave: () => setHovering(false),
  }
}
