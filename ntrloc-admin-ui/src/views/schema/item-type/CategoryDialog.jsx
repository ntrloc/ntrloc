/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import './CategoryDialog.css'

/**
 * Creates (category null) or edits a category. Its scope is shown, never changed: its grants depend on it. Rendered
 * only while open, so each use starts fresh.
 */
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
