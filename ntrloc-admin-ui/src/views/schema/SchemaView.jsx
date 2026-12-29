/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Accordion from '@ntrloc/ui-controls/accordion/Accordion'
import { useSchemaStatus } from '../../global/model/SchemaCache'
import { useSchemaViewModel } from './SchemaViewModel'
import SchemaItemTypesView from './item-type/SchemaItemTypesView'
import ItemTypeDetailView from './item-type/ItemTypeDetailView'
import SchemaTraitsView from './trait/SchemaTraitsView'
import TraitDetailView from './trait/TraitDetailView'
import SchemaControlledListsView from './controlled-list/SchemaControlledListsView'
import ControlledListDetailView from './controlled-list/ControlledListDetailView'
import BinaryDefinitionList from './binary-type/BinaryDefinitionList'
import BinaryTypeDetailView from './binary-type/BinaryTypeDetailView'
import BinaryTraitDetailView from './binary-type/BinaryTraitDetailView'
import { useBinaryTypeModel } from '../../global/model/BinaryTypeModel'
import SchemaRemovedView from './removed/SchemaRemovedView'
import RemovalDetailView from './removed/RemovalDetailView'
import './SchemaView.css'

function SchemaView() {
  const status = useSchemaStatus()
  const {
    activeSection,
    setActiveSection,
    selectedItemTypeId,
    selectItemType,
    createItemType,
    draftItemTypes,
    draftNavigation,
    selectedTraitId,
    selectTrait,
    createTrait,
    draftTraits,
    traitDraftNavigation,
    selectedControlledListId,
    selectControlledList,
    createControlledList,
    draftControlledLists,
    controlledListNavigation,
    controlledListViewModels,
    dirtyControlledListIds,
    selectedBinaryTypeId,
    selectBinaryType,
    selectedBinaryTraitId,
    selectBinaryTrait,
    selectedRemovalId,
    selectRemoval,
    removalNavigation,
    itemTypeTabKey,
    setItemTypeTabKey,
    collapsedStructureCards,
    toggleStructureCard,
    itemTypeViewModels,
    dirtyItemTypeIds,
    traitViewModels,
    dirtyTraitIds,
  } = useSchemaViewModel()
  const { binaryTypes, binaryTraits } = useBinaryTypeModel()

  if (status === 'error') return <p className="schema-view-error">Failed to load schema.</p>
  if (status !== 'ready') return <p>Loading…</p>

  const sections = [
    {
      key: 'itemTypes',
      label: 'Item Types',
      view: (
        <SchemaItemTypesView
          selectedItemTypeId={selectedItemTypeId}
          onSelectItemType={selectItemType}
          dirtyItemTypeIds={dirtyItemTypeIds}
          drafts={draftItemTypes}
          onCreateItemType={createItemType}
        />
      ),
    },
    {
      key: 'traits',
      label: 'Traits',
      view: (
        <SchemaTraitsView
          selectedTraitId={selectedTraitId}
          onSelectTrait={selectTrait}
          dirtyTraitIds={dirtyTraitIds}
          drafts={draftTraits}
          onCreateTrait={createTrait}
        />
      ),
    },
    {
      key: 'controlledLists',
      label: 'Controlled Lists',
      view: (
        <SchemaControlledListsView
          selectedControlledListId={selectedControlledListId}
          onSelectControlledList={selectControlledList}
          dirtyControlledListIds={dirtyControlledListIds}
          drafts={draftControlledLists}
          onCreateControlledList={createControlledList}
        />
      ),
    },
    {
      key: 'binaryTypes',
      label: 'Binary Types',
      view: (
        <BinaryDefinitionList
          definitions={binaryTypes}
          noun="binary type"
          selectedId={selectedBinaryTypeId}
          onSelect={selectBinaryType}
        />
      ),
    },
    {
      key: 'binaryTraits',
      label: 'Binary Traits',
      view: (
        <BinaryDefinitionList
          definitions={binaryTraits}
          noun="binary trait"
          selectedId={selectedBinaryTraitId}
          onSelect={selectBinaryTrait}
        />
      ),
    },
    {
      key: 'removed',
      label: 'Removed',
      view: <SchemaRemovedView selectedRemovalId={selectedRemovalId} onSelectRemoval={selectRemoval} />,
    },
  ]

  return (
    <schema-view>
      <schema-view-nav>
        <Accordion sections={sections} activeKey={activeSection} onActiveKeyChange={setActiveSection} />
      </schema-view-nav>
      <schema-view-content>
        {activeSection === 'itemTypes' && selectedItemTypeId && (
          <ItemTypeDetailView
            itemTypeViewModels={itemTypeViewModels}
            itemTypeId={selectedItemTypeId}
            onSelectTrait={selectTrait}
            onSelectItemType={selectItemType}
            draftNavigation={draftNavigation}
            tabKey={itemTypeTabKey}
            onTabKeyChange={setItemTypeTabKey}
            collapsedStructureCards={collapsedStructureCards}
            onToggleStructureCard={toggleStructureCard}
          />
        )}
        {activeSection === 'traits' && selectedTraitId && (
          <TraitDetailView
            traitViewModels={traitViewModels}
            traitId={selectedTraitId}
            onSelectItemType={selectItemType}
            onSelectTrait={selectTrait}
            draftNavigation={traitDraftNavigation}
            collapsed={collapsedStructureCards}
            onToggleCollapsed={toggleStructureCard}
          />
        )}
        {activeSection === 'controlledLists' && selectedControlledListId && (
          <ControlledListDetailView
            controlledListViewModels={controlledListViewModels}
            listId={selectedControlledListId}
            navigation={controlledListNavigation}
            onSelectItemType={selectItemType}
            onSelectTrait={selectTrait}
            collapsed={collapsedStructureCards}
            onToggleCollapsed={toggleStructureCard}
          />
        )}
        {activeSection === 'binaryTypes' && selectedBinaryTypeId && (
          <BinaryTypeDetailView
            binaryTypeId={selectedBinaryTypeId}
            onSelectBinaryType={selectBinaryType}
            onSelectBinaryTrait={selectBinaryTrait}
            collapsed={collapsedStructureCards}
            onToggleCollapsed={toggleStructureCard}
          />
        )}
        {activeSection === 'binaryTraits' && selectedBinaryTraitId && (
          <BinaryTraitDetailView
            binaryTraitId={selectedBinaryTraitId}
            onSelectBinaryType={selectBinaryType}
            onSelectBinaryTrait={selectBinaryTrait}
            collapsed={collapsedStructureCards}
            onToggleCollapsed={toggleStructureCard}
          />
        )}
        {activeSection === 'removed' && selectedRemovalId && (
          <RemovalDetailView removalId={selectedRemovalId} navigation={removalNavigation} />
        )}
        {!(
          (activeSection === 'itemTypes' && selectedItemTypeId) ||
          (activeSection === 'traits' && selectedTraitId) ||
          (activeSection === 'controlledLists' && selectedControlledListId) ||
          (activeSection === 'binaryTypes' && selectedBinaryTypeId) ||
          (activeSection === 'binaryTraits' && selectedBinaryTraitId) ||
          (activeSection === 'removed' && selectedRemovalId)
        ) && (
          <p className="schema-view-placeholder">
            {placeholderFor(activeSection)}
          </p>
        )}
      </schema-view-content>
    </schema-view>
  )
}

function placeholderFor(section) {
  if (section === 'removed') return 'Select something removed.'
  if (section === 'binaryTypes') return 'Select a binary type.'
  if (section === 'binaryTraits') return 'Select a binary trait.'
  return 'Select an item type, trait, or controlled list.'
}

export default SchemaView
