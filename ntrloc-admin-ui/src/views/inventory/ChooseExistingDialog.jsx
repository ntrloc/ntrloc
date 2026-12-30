/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import { useWorkspace } from '../../global/viewmodel/useWorkspace'
import { fetchCollectionProjection } from '../search/searchpane/SearchDelegate'
import './NewItemDialog.css'

/**
 * PROTOTYPE: guided assembly. Picks an existing item of `itemType` to link to: those the user can see, in one of
 * `categories` when the server asks for some. onChoose(item) with { itemId, itemType, displayLabel }.
 */
function ChooseExistingDialog({ itemType, categories, onChoose, onCancel }) {
  const [items, setItems] = useState(null)
  const [chosen, setChosen] = useState(null)
  const [error, setError] = useState(null)
  const sandboxId = useWorkspace().sandbox?.id ?? null

  useEffect(() => {
    fetchCollectionProjection(sandboxId, { itemTypeName: itemType, offset: 0, limit: 200, properties: [], categories })
      .then((result) => setItems(result.items))
      .catch((e) => setError(e.message))
  }, [sandboxId, itemType, categories])

  const options = (items ?? []).map((item) => ({ value: item.itemId, label: item.displayLabel }))
  let body = <p className="new-item-prompt">Looking…</p>
  if (error) body = <p className="new-item-prompt">{error}</p>
  else if (items?.length === 0)
    body = <p className="new-item-prompt">There's no {itemType} you can see{categories && ` in ${categories.join(' or ')}`}.</p>
  else if (items)
    body = (
      <div className="new-item-types">
        <OptionList options={options} value={chosen} onChange={setChosen} />
      </div>
    )

  const inCategories = categories ? ` in ${categories.join(' or ')}` : ''
  return (
    <Dialog
      title={`Choose a ${itemType}${inCategories}`}
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel}>
            Cancel
          </Button>
          <Button disabled={!chosen} onClick={() => onChoose(items.find((i) => i.itemId === chosen))}>
            OK
          </Button>
        </>
      }
    >
      {body}
    </Dialog>
  )
}

export default ChooseExistingDialog
