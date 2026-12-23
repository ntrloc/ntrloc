/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import FieldLabel from '../field-label/FieldLabel'
import ChevronDownIcon from '../chevron-icon/ChevronDownIcon'
import Icon from '../icon/Icon'
import { useWindowAnchoredPopover } from './useWindowAnchoredPopover'
import '../button/Button.css'
import './PopoverButton.css'

// A Select-like trigger that reveals arbitrary content in a popover on click (a property tree,
// Sort, Filter, item type, ...). Open/closed is this control's own internal state, never reported
// outward -- whatever's inside the popover stays fully controlled from outside. `children` may
// be a plain node (Sort/Filter's own multi-field panels, which should stay open until an outside
// click since there's more than one thing to set) or a `({ close }) => node` render function, for
// content like a single-select OptionList that should close itself immediately on pick -- the way
// a native <select> does -- without this control needing to know anything about what "a pick" means.
//
// `name` turns it into a form field: a FieldLabel above an underlined trigger, matching Input. Left
// out, it stays a compact boxed button for toolbars (Sort, Filter, ...). Not `editable`, it shows
// just its summary as plain text, the same as Input's view mode.
//
// `icon` makes the trigger an icon-and-label button (like Button's ghost-secondary) instead of a Select-like
// box: for an action that opens a picker ("Choose groups"), rather than a field showing its value.
//
// The popover is placed against the window, so a scrolling ancestor can't clip it (see
// useWindowAnchoredPopover).
function PopoverButton({ name, summary, icon, editable = true, disabled = false, children }) {
  const [open, setOpen] = useState(false)
  const containerRef = useRef(null)
  const { triggerRef, popoverRef } = useWindowAnchoredPopover(open)

  useEffect(() => {
    if (!open) return
    function handlePointerDown(e) {
      if (containerRef.current && !containerRef.current.contains(e.target)) {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', handlePointerDown)
    return () => document.removeEventListener('mousedown', handlePointerDown)
  }, [open])

  if (!editable) {
    return (
      <popover-button data-field={name ? true : undefined}>
        {name && <FieldLabel>{name}</FieldLabel>}
        <span className="popover-button-value">{summary}</span>
      </popover-button>
    )
  }

  return (
    <popover-button ref={containerRef} data-field={name ? true : undefined}>
      {name && <FieldLabel>{name}</FieldLabel>}
      <button
        ref={triggerRef}
        type="button"
        className={icon ? 'btn btn-ghost-secondary btn-with-icon' : 'popover-button-trigger'}
        disabled={disabled}
        onClick={() => setOpen((current) => !current)}
        aria-haspopup="true"
        aria-expanded={open}
      >
        {icon ? (
          <>
            <Icon name={icon} size={16} />
            {summary}
          </>
        ) : (
          <>
            <span className="popover-button-trigger-label">{summary}</span>
            <ChevronDownIcon className="popover-button-trigger-caret" />
          </>
        )}
      </button>
      {open && (
        <popover-button-popover ref={popoverRef}>
          {typeof children === 'function' ? children({ close: () => setOpen(false) }) : children}
        </popover-button-popover>
      )}
    </popover-button>
  )
}

export default PopoverButton
