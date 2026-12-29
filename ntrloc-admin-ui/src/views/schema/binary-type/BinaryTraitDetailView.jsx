/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Input from '@ntrloc/ui-controls/input/Input'
import { useBinaryTypeModel } from '../../../global/model/BinaryTypeModel'
import BinaryDefinitionView, { DefinitionLinks } from './BinaryDefinitionView'

function BinaryTraitDetailView({ binaryTraitId, onSelectBinaryType, onSelectBinaryTrait, collapsed, onToggleCollapsed }) {
  const trait = useBinaryTypeModel().getBinaryTrait(binaryTraitId)
  if (!trait) return <p>Binary trait not found.</p>
  return (
    <BinaryDefinitionView
      definition={trait}
      cardPrefix="binary-trait"
      onSelectType={onSelectBinaryType}
      onSelectTrait={onSelectBinaryTrait}
      collapsed={collapsed}
      onToggleCollapsed={onToggleCollapsed}
      overview={
        <>
          <Input name="Binary trait name" editable={false} value={trait.name} />
          <Input name="Description" editable={false} value={trait.description} />
          <DefinitionLinks label="Implemented by" definitions={trait.implementedBy} onSelect={onSelectBinaryType} />
        </>
      }
    />
  )
}

export default BinaryTraitDetailView
