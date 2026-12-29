/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Input from '@ntrloc/ui-controls/input/Input'
import Switch from '@ntrloc/ui-controls/switch/Switch'
import { useBinaryTypeModel } from '../../../global/model/BinaryTypeModel'
import BinaryDefinitionView, { DefinitionLinks } from './BinaryDefinitionView'

function BinaryTypeDetailView({ binaryTypeId, onSelectBinaryType, onSelectBinaryTrait, collapsed, onToggleCollapsed }) {
  const type = useBinaryTypeModel().getBinaryType(binaryTypeId)
  if (!type) return <p>Binary type not found.</p>
  return (
    <BinaryDefinitionView
      definition={type}
      cardPrefix="binary-type"
      onSelectType={onSelectBinaryType}
      onSelectTrait={onSelectBinaryTrait}
      collapsed={collapsed}
      onToggleCollapsed={onToggleCollapsed}
      overview={
        <>
          <Input name="Binary type name" editable={false} value={type.name} />
          <Input name="Description" editable={false} value={type.description} />
          <Switch name="Abstract type" editable={false} on={type.abstractType} />
          <DefinitionLinks label="Parent type" definitions={type.supertype ? [type.supertype] : []} onSelect={onSelectBinaryType} />
          <DefinitionLinks label="Traits" definitions={type.traits} onSelect={onSelectBinaryTrait} />
          <Input name="MIME types" editable={false} value={type.mimeTypes.length ? type.mimeTypes.join(', ') : 'None'} />
          <DefinitionLinks label="Subtypes" definitions={type.subtypes} onSelect={onSelectBinaryType} />
        </>
      }
    />
  )
}

export default BinaryTypeDetailView
