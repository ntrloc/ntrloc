/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { TriangleIcon } from '@ntrloc/ui-controls/collapsible-card/CollapsibleCard'
import Filter from '@ntrloc/ui-controls/filter/Filter'
import Icon from '@ntrloc/ui-controls/icon/Icon'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import PropertyTreeView from '../PropertyTreeView'
import './ItemTypeLinkView.css'

/**
 * max unset means "any" -- nothing meaningful to show alongside min then except the range itself. "(1)" when min and
 * max are the same, "(0-1)" when they differ, "(0-any)" with no max.
 */
function formatCardinality({ min, max }) {
  if (max == null) return `${min}-any`
  return min === max ? `${max}` : `${min}-${max}`
}

/**
 * Limits that apply going forward, on a line of their own: kept to the arrows' width, so a long note never runs into
 * the target's box.
 */
function LimitsNote({ cardinality, className }) {
  const notes = [
    cardinality.minimumOnCreate && 'minimum for new items only',
    cardinality.maximumGoingForward && 'maximum for new links only',
  ].filter(Boolean)
  if (notes.length === 0) return null
  return <span className={className ? `item-type-link-limits-note ${className}` : 'item-type-link-limits-note'}>{notes.join('; ')}</span>
}

/**
 * A perspective's name and cardinality, then -- when it has a description -- an (i) that shows it on hover, and gives
 * it to screen readers.
 */
function ArrowLabel({ perspective }) {
  return (
    <span className="item-type-link-arrow-label" data-edited={perspective.edited || undefined}>
      <span className="item-type-link-name">{perspective.name}</span> ({formatCardinality(perspective.cardinality)})
      {perspective.description && (
        <span
          className="item-type-link-description"
          role="img"
          aria-label={perspective.description}
          title={perspective.description}
        >
          <Icon name="info" size={18} />
        </span>
      )}
    </span>
  )
}

/**
 * One link: the arrow to its target with this type's name for it, the arrow back with the target's (or that it's
 * symmetric), then its properties. An inherited link says where it's from. A binary link has one arrow. Expansion is
 * the caller's; onToggleDelete, onEdit and propertyEditing make it editable.
 */
function ItemTypeLinkView({
  link,
  noun = 'item link',
  expanded,
  onToggleExpanded,
  propertiesExpanded,
  onTogglePropertiesExpanded,
  onSelectTrait,
  onSelectItemType,
  markedForDelete = false,
  onToggleDelete,
  onEdit,
  propertyEditing,
}) {
  const [filter, setFilter] = useState('')
  const targetName = link.target?.name ?? 'Unknown'
  const editing = propertyEditing && !markedForDelete
  const { source } = link
  const openSource = source?.id && (source.kind === 'trait' ? onSelectTrait : onSelectItemType)

  return (
    <item-type-link-view data-marked-for-delete={markedForDelete || undefined}>
      <div className="item-type-link-top">
        <button
          type="button"
          className="item-type-link-toggle"
          aria-expanded={expanded}
          aria-label={`${link.name} ${noun}`}
          onClick={onToggleExpanded}
        >
          <TriangleIcon expanded={expanded} />
        </button>
        <ArrowLabel perspective={link} />
        {source && (
          <span className="item-type-link-source">
            (
            {openSource ? (
              <button
                type="button"
                className="property-tree-trait-link"
                aria-label={`Open ${source.kind} ${source.name}`}
                onClick={() => openSource(source.id)}
              >
                {source.kind}
              </button>
            ) : (
              source.kind
            )}
            )
          </span>
        )}
        {onToggleDelete && (
          <span className="item-type-link-actions">
            <IconButton
              icon={markedForDelete ? 'undo' : 'trash'}
              label={markedForDelete ? `Keep ${link.name}` : `Delete ${link.name}`}
              variant="secondary"
              onClick={onToggleDelete}
            />
          </span>
        )}
      </div>
      <LimitsNote cardinality={link.cardinality} className="item-type-link-limits-note-top" />
      <div className="item-type-link-diagram">
        <div className="item-type-link-arrows">
          <div className="item-type-link-arrow item-type-link-arrow-forward" />
          <div className="item-type-link-arrow-middle">
            {onEdit && !markedForDelete && (
              <IconButton icon="edit" label={`Edit ${noun} ${link.name}`} variant="secondary" onClick={onEdit} />
            )}
          </div>
          {link.reverse && (
            <>
              <div className="item-type-link-arrow item-type-link-arrow-backward" />
              <ArrowLabel perspective={link.reverse} />
              <LimitsNote cardinality={link.reverse.cardinality} />
            </>
          )}
          {link.symmetric && (
            <>
              <div className="item-type-link-arrow item-type-link-arrow-backward" />
              <span className="item-type-link-arrow-label">
                both sides call it <span className="item-type-link-name">{link.name}</span> (symmetric)
              </span>
            </>
          )}
        </div>
        <div className="item-type-link-box">
          {targetName}
          {link.target?.kind === 'trait' && <span className="item-type-link-box-kind"> (trait)</span>}
          {link.target?.kind === 'binary' && <span className="item-type-link-box-kind"> (binary)</span>}
        </div>
      </div>
      {expanded && (
        <PropertyTreeView
          tree={link.propertyTree}
          filter={filter}
          collapsed={!propertiesExpanded}
          heading={
            <div className="item-type-link-properties-header">
              <button
                type="button"
                className="item-type-link-properties-toggle"
                aria-expanded={propertiesExpanded}
                onClick={onTogglePropertiesExpanded}
              >
                <TriangleIcon expanded={propertiesExpanded} />
                Properties
              </button>
              {propertiesExpanded && (
                <Filter name="link-property-filter" value={filter} onChange={setFilter} placeholder="Filter properties" />
              )}
            </div>
          }
          onSelectTrait={onSelectTrait}
          onSelectItemType={onSelectItemType}
          deletion={editing ? propertyEditing.deletion : undefined}
          onEdit={editing ? propertyEditing.onEdit : undefined}
          onAddProperty={editing ? (parentId) => propertyEditing.onAddProperty(parentId ?? link.linkId) : undefined}
          onAddGroup={editing ? (parentId) => propertyEditing.onAddGroup(parentId ?? link.linkId) : undefined}
        />
      )}
    </item-type-link-view>
  )
}

export default ItemTypeLinkView
