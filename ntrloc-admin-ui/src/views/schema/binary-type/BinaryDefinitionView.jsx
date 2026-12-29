/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import CollapsibleCard from '@ntrloc/ui-controls/collapsible-card/CollapsibleCard'
import FieldLabel from '@ntrloc/ui-controls/field-label/FieldLabel'
import Filter from '@ntrloc/ui-controls/filter/Filter'
import PropertyTreeView from '../PropertyTreeView'
import ItemTypeLinksView from '../item-type/ItemTypeLinksView'
import '../EntityOverviewList.css'
import '../item-type/ItemTypeOverviewView.css'
import '../trait/TraitDetailView.css'

/**
 * A binary type or trait as an item type's Structure tab shows one -- Overview, Properties and Binary links -- read
 * only, since they're declared in code. Inherited properties and links say where they come from, opening the binary
 * type (onSelectType) or trait (onSelectTrait) there. cardPrefix keeps which cards are folded apart from other kinds'.
 */
function BinaryDefinitionView({ definition, cardPrefix, overview, onSelectType, onSelectTrait, collapsed, onToggleCollapsed }) {
  const [propertyFilter, setPropertyFilter] = useState('')
  const cardKey = (key) => `${cardPrefix}-${key}`
  const cards = [
    { key: 'overview', label: 'Overview', view: <item-type-overview>{overview}</item-type-overview> },
    {
      key: 'properties',
      label: 'Properties',
      actions: !collapsed.has(cardKey('properties')) && (
        <Filter name="property-filter" value={propertyFilter} onChange={setPropertyFilter} placeholder="Filter properties" />
      ),
      view: (
        <PropertyTreeView
          tree={definition.propertyTree}
          filter={propertyFilter}
          onSelectItemType={onSelectType}
          onSelectTrait={onSelectTrait}
        />
      ),
    },
    {
      key: 'links',
      label: 'Binary links',
      view: (
        <ItemTypeLinksView
          links={definition.links}
          noun="binary link"
          collapsed={collapsed}
          onToggleCollapsed={onToggleCollapsed}
          onSelectItemType={onSelectType}
          onSelectTrait={onSelectTrait}
        />
      ),
    },
  ]

  return (
    <trait-detail-view>
      <trait-detail-header>
        <h2>{definition.name}</h2>
        {definition.description && <p className="trait-detail-description">{definition.description}</p>}
      </trait-detail-header>
      <trait-detail-cards>
        {cards.map((card) => (
          <CollapsibleCard
            key={card.key}
            title={card.label}
            actions={card.actions}
            expanded={!collapsed.has(cardKey(card.key))}
            onToggle={() => onToggleCollapsed(cardKey(card.key))}
          >
            {card.view}
          </CollapsibleCard>
        ))}
      </trait-detail-cards>
    </trait-detail-view>
  )
}

/** A labeled list of binary types or traits, each opening its own page; "None" when there are none. */
export function DefinitionLinks({ label, definitions, onSelect }) {
  return (
    <input-control>
      <FieldLabel>{label}</FieldLabel>
      {definitions.length === 0 ? (
        <span className="input-control-value">None</span>
      ) : (
        <ul className="entity-overview-link-list">
          {definitions.map((d) => (
            <li key={d.id}>
              <button type="button" className="entity-overview-link" onClick={() => onSelect(d.id)}>
                {d.name}
              </button>
            </li>
          ))}
        </ul>
      )}
    </input-control>
  )
}

export default BinaryDefinitionView
