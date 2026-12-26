/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import PropertyEditDialog from './PropertyEditDialog'
import GroupEditDialog from './GroupEditDialog'
import LinkEditDialog from './LinkEditDialog'
import BinaryLinkEditDialog from './BinaryLinkEditDialog'

/**
 * Whichever of the property, group, link and binary link editors is open on an item type or a trait. `vm` is that
 * editor's view model.
 */
function StructureDialogs({ vm }) {
  return (
    <>
      {vm.groupEditor && (
        <GroupEditDialog
          group={vm.groupEditor.group}
          isNew={vm.groupEditor.isNew}
          onApply={vm.groupEditor.apply}
          onCancel={vm.groupEditor.cancel}
        />
      )}
      {vm.linkEditor && (
        <LinkEditDialog
          isNew={vm.linkEditor.isNew}
          sourceName={vm.linkEditor.sourceName}
          sourceId={vm.linkEditor.sourceId}
          symmetric={vm.linkEditor.symmetric}
          targetOptions={vm.linkEditor.targetOptions}
          targetId={vm.linkEditor.targetId}
          targetName={vm.linkEditor.targetName}
          forward={vm.linkEditor.forward}
          reverse={vm.linkEditor.reverse}
          onApply={vm.linkEditor.apply}
          onCancel={vm.linkEditor.cancel}
        />
      )}
      {vm.binaryLinkEditor && (
        <BinaryLinkEditDialog
          isNew={vm.binaryLinkEditor.isNew}
          acceptOptions={vm.binaryLinkEditor.acceptOptions}
          values={vm.binaryLinkEditor.values}
          onApply={vm.binaryLinkEditor.apply}
          onCancel={vm.binaryLinkEditor.cancel}
        />
      )}
      {vm.propertyEditor && (
        <PropertyEditDialog
          property={vm.propertyEditor.property}
          isNew={vm.propertyEditor.isNew}
          controlledLists={vm.propertyEditor.controlledLists}
          onApply={vm.propertyEditor.apply}
          onCancel={vm.propertyEditor.cancel}
        />
      )}
    </>
  )
}

export default StructureDialogs
