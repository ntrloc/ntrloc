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

/**
 * A trigger opening a popover of any content; whether it's open is its own. children: a node, or ({ close }) => node
 * for content that closes itself on a pick. name: a form field, labelled like Input. icon: an icon-and-label action
 * button. The popover is placed against the window, so it isn't clipped.
 */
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
