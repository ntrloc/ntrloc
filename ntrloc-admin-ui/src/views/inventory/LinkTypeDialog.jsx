/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import './NewItemDialog.css'

/**
 * Asks which link to make between two items, when more than one would fit. `options` are UserSchemaModel.getLinkOptions
 * entries; onChoose(option) on OK.
 */
function LinkTypeDialog({ from, to, options, onChoose, onCancel }) {
  const [chosen, setChosen] = useState(null)
  const choices = options.map((o) => {
    const back = o.reverse ? ` (and back: ${o.reverse})` : ''
    return { value: o.id, label: `${from.displayLabel} ${o.name} ${to.displayLabel}${back}` }
  })

  return (
    <Dialog
      title="Which link?"
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel}>
            Cancel
          </Button>
          <Button disabled={!chosen} onClick={() => onChoose(options.find((o) => o.id === chosen))}>
            OK
          </Button>
        </>
      }
    >
      <p className="new-item-prompt">
        More than one link can join a {from.itemType} to a {to.itemType}.
      </p>
      <div className="new-item-types">
        <OptionList options={choices} value={chosen} onChange={setChosen} />
      </div>
    </Dialog>
  )
}

export default LinkTypeDialog
