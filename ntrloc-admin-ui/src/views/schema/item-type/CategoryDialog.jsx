/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '../../../controls/button/Button'
import './CategoryDialog.css'

// Create and edit share one dialog -- category is null for create, the category being edited
// otherwise. Scope is fixed by the caller (whichever item type's Access Categories tab this was
// opened from) and only ever shown as a readout, never editable here: a category's scope is what
// its own grants are validated against, so changing it after grants exist would silently
// invalidate them (same reasoning as the old vanilla-JS admin UI's edit dialog).
//
// Deliberately NOT always-mounted the way ModalPopupView is (open/return-null) -- a plain confirm
// dialog has no state of its own to worry about, but this one does (name/description), and the
// caller only ever renders an instance of this while there's an active create-or-edit in
// progress, so a fresh mount (fresh state) is exactly what reopening it for a different category --
// or for create right after an edit -- needs.
function CategoryDialog({ category, scopeLabel, onSave, onCancel }) {
  const [name, setName] = useState(category?.name ?? '')
  const [description, setDescription] = useState(category?.description ?? '')
  const [error, setError] = useState(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    function handleKeyDown(e) {
      if (e.key === 'Escape') onCancel()
    }
    document.addEventListener('keydown', handleKeyDown)
    return () => document.removeEventListener('keydown', handleKeyDown)
  }, [onCancel])

  async function handleSave() {
    const trimmedName = name.trim()
    if (!trimmedName) {
      setError('Name is required.')
      return
    }
    setSaving(true)
    setError(null)
    try {
      await onSave({ name: trimmedName, description: description.trim() || null })
    } catch (e) {
      setError(e.message || 'Failed to save category.')
      setSaving(false)
    }
  }

  return (
    <category-dialog-backdrop
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onCancel()
      }}
    >
      <category-dialog-view role="dialog" aria-modal="true">
        <h3 className="category-dialog-title">{category ? 'Edit Category' : 'New Category'}</h3>
        <div className="category-dialog-field">
          <label htmlFor="category-name-input">Name</label>
          <input
            id="category-name-input"
            autoFocus
            value={name}
            placeholder="e.g. Confidential"
            onChange={(e) => setName(e.target.value)}
          />
        </div>
        <div className="category-dialog-field">
          <label htmlFor="category-description-input">Description</label>
          <input
            id="category-description-input"
            value={description}
            placeholder="Optional"
            onChange={(e) => setDescription(e.target.value)}
          />
        </div>
        <div className="category-dialog-field">
          {/* Not a <label> -- there's no form control to associate it with, just a readout. */}
          <span className="category-dialog-field-label">Scope</span>
          <div className="category-dialog-scope-readout">{scopeLabel}</div>
        </div>
        {error && <p className="category-dialog-error">{error}</p>}
        <category-dialog-actions>
          <Button variant="secondary" onClick={onCancel} disabled={saving}>
            Cancel
          </Button>
          <Button variant="primary" onClick={handleSave} disabled={saving}>
            {category ? 'Save' : 'Create'}
          </Button>
        </category-dialog-actions>
      </category-dialog-view>
    </category-dialog-backdrop>
  )
}

export default CategoryDialog
