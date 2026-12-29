/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import Input from '@ntrloc/ui-controls/input/Input'
import './NewDraftDialog.css'

/**
 * Asks for a name and creates something with it (`create(name)`, which throws to say why it couldn't); closes once it's
 * made. `children` go under the name (more choices, a hint).
 */
function NewNamedDialog({ title, what, create, onClose, initialName = '', actionLabel = 'Create', children }) {
  const [name, setName] = useState(initialName)
  const [touched, setTouched] = useState(false)
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState(null)
  const trimmed = name.trim()
  const nameError = trimmed === '' ? `A ${what} needs a name.` : null

  async function save() {
    setSaving(true)
    setSaveError(null)
    try {
      await create(trimmed)
      onClose()
    } catch (e) {
      setSaveError(e.message)
      setSaving(false)
    }
  }

  return (
    <Dialog
      title={title}
      onCancel={onClose}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button variant="secondary" disabled={Boolean(nameError) || saving} onClick={save}>
            {actionLabel}
          </Button>
        </>
      }
    >
      <Input
        name="Name"
        autoFocus
        value={name}
        onChange={(e) => {
          setTouched(true)
          setName(e.target.value)
        }}
      />
      {nameError && touched && <p className="new-draft-message">{nameError}</p>}
      {saveError && <p className="new-draft-message new-draft-error">{saveError}</p>}
      {children}
    </Dialog>
  )
}

export default NewNamedDialog
