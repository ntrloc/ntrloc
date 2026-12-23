/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useLayoutEffect, useRef } from 'react'

const GAP = 4
const VIEWPORT_MARGIN = 8

// Places an open popover against the window (it's styled position: fixed), beside its trigger, so a
// scrolling ancestor -- a card list, a dialog body -- can't clip it: below the trigger, or above it
// when there's more room there, scrolling itself if it fits neither way. It follows the trigger as
// any ancestor scrolls or the window resizes. Returns the refs to put on the trigger and popover.
export function useWindowAnchoredPopover(open) {
  const triggerRef = useRef(null)
  const popoverRef = useRef(null)

  useLayoutEffect(() => {
    if (!open) return
    const place = () => placePopover(triggerRef.current, popoverRef.current)
    // Capturing, so scrolling any ancestor (not just the window) keeps it beside the trigger -- but not the
    // popover's own scrolling (a long list in it), which moves nothing it's placed against.
    const onScroll = (e) => {
      if (popoverRef.current?.contains(e.target)) return
      place()
    }
    place()
    window.addEventListener('resize', place)
    window.addEventListener('scroll', onScroll, true)
    return () => {
      window.removeEventListener('resize', place)
      window.removeEventListener('scroll', onScroll, true)
    }
  }, [open])

  return { triggerRef, popoverRef }
}

function placePopover(trigger, popover) {
  if (!trigger || !popover) return
  const rect = trigger.getBoundingClientRect()
  const below = window.innerHeight - rect.bottom - GAP - VIEWPORT_MARGIN
  const above = rect.top - GAP - VIEWPORT_MARGIN
  // Measured at its own size (its stylesheet's max-height still applies), then fitted -- keeping where its
  // own list was scrolled to, which measuring it unconstrained would otherwise reset.
  const scrollTop = popover.scrollTop
  popover.style.maxHeight = ''
  const height = popover.offsetHeight
  const flip = height > below && above > below
  const room = flip ? above : below
  if (height > room) popover.style.maxHeight = `${Math.max(room, 0)}px`
  popover.scrollTop = scrollTop
  const placedHeight = Math.min(height, room)
  popover.style.top = `${flip ? rect.top - GAP - placedHeight : rect.bottom + GAP}px`
  const left = Math.min(rect.left, window.innerWidth - popover.offsetWidth - VIEWPORT_MARGIN)
  popover.style.left = `${Math.max(left, VIEWPORT_MARGIN)}px`
}
