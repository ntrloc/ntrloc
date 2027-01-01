/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useId } from 'react'
import './Dialog.css'

/**
 * A modal dialog with a title, body and action buttons. Escape cancels; a backdrop click doesn't, so typing isn't lost.
 * Shown by rendering it, so each opening starts fresh. size: 'medium', 'large' or 'full' (the whole window).
 */
function Dialog({ title, onCancel, actions, size, children }) {
  const titleId = useId()

  useEffect(() => {
    function handleKeyDown(e) {
      if (e.key === 'Escape') onCancel()
    }
    document.addEventListener('keydown', handleKeyDown)
    return () => document.removeEventListener('keydown', handleKeyDown)
  }, [onCancel])

  return (
    <dialog-backdrop>
      <dialog-view role="dialog" aria-modal="true" aria-labelledby={titleId} data-size={size}>
        <h3 id={titleId} className="dialog-title">
          {title}
        </h3>
        <dialog-body>{children}</dialog-body>
        <dialog-actions>{actions}</dialog-actions>
      </dialog-view>
    </dialog-backdrop>
  )
}

export default Dialog
