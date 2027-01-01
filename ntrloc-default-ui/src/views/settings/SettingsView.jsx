/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import { useState } from 'react'
import { useSettings } from '../../global/viewmodel/SettingsContext'
import DisplaySettingsView from './display/DisplaySettingsView'
import SearchSettingsView from './search/SearchSettingsView'
import './SettingsView.css'

const SECTIONS = [
  { id: 'search', label: 'Search', View: SearchSettingsView },
  { id: 'display', label: 'Display', View: DisplaySettingsView },
]

/**
 * This user's settings, over the whole window: a sidebar of sections, the chosen one beside it, each changing a copy of
 * the settings. Save keeps the copy, Cancel (or Escape) drops it. schema: what the sections offer settings for.
 */
function SettingsView({ schema, onClose }) {
  const { settings, save } = useSettings()
  const [draft, setDraft] = useState(settings)
  const [sectionId, setSectionId] = useState(SECTIONS[0].id)
  const { View } = SECTIONS.find((s) => s.id === sectionId)
  const [saveError, setSaveError] = useState(null)

  function keep() {
    if (save(draft)) onClose()
    else setSaveError("Your settings couldn't be saved in this browser.")
  }
  return (
    <Dialog
      title="Settings"
      size="full"
      onCancel={onClose}
      actions={
        <>
          {saveError && <span className="settings-error">{saveError}</span>}
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button onClick={keep} disabled={draft === settings}>
            Save
          </Button>
        </>
      }
    >
      <settings-view>
        <nav className="settings-sidebar" aria-label="Settings sections">
          {SECTIONS.map((s) => (
            <button
              key={s.id}
              type="button"
              className="settings-sidebar-item"
              aria-current={s.id === sectionId ? 'page' : undefined}
              onClick={() => setSectionId(s.id)}
            >
              {s.label}
            </button>
          ))}
        </nav>
        <settings-section>
          <View schema={schema} settings={draft} onChange={setDraft} />
        </settings-section>
      </settings-view>
    </Dialog>
  )
}

export default SettingsView
