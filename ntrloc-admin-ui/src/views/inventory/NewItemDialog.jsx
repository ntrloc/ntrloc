/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import './NewItemDialog.css'

/** Asks what type of item to create, among those the user may create. onCreate(itemTypeName) on OK. */
function NewItemDialog({ onCreate, onCancel }) {
  const { getCreatableItemTypes } = useUserSchemaModel()
  const [itemType, setItemType] = useState(null)
  const options = getCreatableItemTypes().map((t) => ({ value: t.name, label: t.name }))

  return (
    <Dialog
      title="New item"
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel}>
            Cancel
          </Button>
          <Button disabled={!itemType} onClick={() => onCreate(itemType)}>
            OK
          </Button>
        </>
      }
    >
      <p className="new-item-prompt">What type of item?</p>
      <div className="new-item-types">
        <OptionList options={options} value={itemType} onChange={setItemType} />
      </div>
    </Dialog>
  )
}

export default NewItemDialog
