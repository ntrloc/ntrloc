/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import ItemTypeLinkView from './ItemTypeLinkView'
import './ItemTypeLinksView.css'

const linkKey = (link) => `link-toggled:${link.id}`
const linkPropertiesKey = (link) => `link-properties:${link.id}`

/**
 * One ItemTypeLinkView per link. Folding is the caller's (collapsed, onToggleCollapsed); saved links start folded, new
 * ones unfolded. deletion, onEdit and propertyEditing make this type's own links editable. Binary links show the same
 * way.
 */
function ItemTypeLinksView({
  links,
  noun = 'item link',
  collapsed,
  onToggleCollapsed,
  onSelectTrait,
  onSelectItemType,
  deletion,
  onEdit,
  propertyEditing,
}) {
  if (links.length === 0) return <p>{`No ${noun}s yet.`}</p>

  return (
    <div className="item-type-links-view">
      {links.map((link) => (
        <ItemTypeLinkView
          key={link.id}
          link={link}
          noun={noun}
          expanded={collapsed.has(linkKey(link)) !== Boolean(link.isNew)}
          onToggleExpanded={() => onToggleCollapsed(linkKey(link))}
          propertiesExpanded={!collapsed.has(linkPropertiesKey(link))}
          onTogglePropertiesExpanded={() => onToggleCollapsed(linkPropertiesKey(link))}
          onSelectTrait={onSelectTrait}
          onSelectItemType={onSelectItemType}
          markedForDelete={deletion?.isMarked(link.linkId)}
          onToggleDelete={deletion && !link.inherited ? () => deletion.onToggle(link.linkId) : undefined}
          onEdit={onEdit && !link.inherited ? () => onEdit(link.id) : undefined}
          propertyEditing={link.inherited ? undefined : propertyEditing}
        />
      ))}
    </div>
  )
}

export default ItemTypeLinksView
