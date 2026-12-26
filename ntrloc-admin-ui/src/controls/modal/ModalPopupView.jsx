/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect } from 'react'
import Button from '../button/Button'
import './ModalPopupView.css'

/**
 * A confirmation dialog: a message, OK and Cancel. Cancel has focus, so a stray Enter doesn't confirm something
 * destructive; Escape and a backdrop click cancel too. Controlled.
 */
function ModalPopupView({ open, message, onConfirm, onCancel }) {
  useEffect(() => {
    if (!open) return
    function handleKeyDown(e) {
      if (e.key === 'Escape') onCancel()
    }
    document.addEventListener('keydown', handleKeyDown)
    return () => document.removeEventListener('keydown', handleKeyDown)
  }, [open, onCancel])

  if (!open) return null

  return (
    <modal-popup-backdrop
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onCancel()
      }}
    >
      <modal-popup-view role="alertdialog" aria-modal="true">
        <p className="modal-popup-message">{message}</p>
        <modal-popup-actions>
          <Button variant="secondary" autoFocus onClick={onCancel}>
            Cancel
          </Button>
          <Button variant="primary" onClick={onConfirm}>
            OK
          </Button>
        </modal-popup-actions>
      </modal-popup-view>
    </modal-popup-backdrop>
  )
}

export default ModalPopupView
