/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'

function sortByName(nodes) {
  return [...nodes].sort((a, b) => a.name.localeCompare(b.name))
}

function propertyMatches(property, filter) {
  return property.name.toLowerCase().includes(filter) || (property.description ?? '').toLowerCase().includes(filter)
}

/**
 * One level of the tree ready to render: properties, then subgroups, each alphabetical; inherited carries down.
 * Filtering keeps matching properties and the groups holding them; collapsing is ignored while filtering.
 */
function shapeLevel(node, filter, collapsedGroupIds, inherited) {
  const properties = sortByName(node.properties)
    .filter((property) => !filter || propertyMatches(property, filter))
    .map((property) => ({ ...property, inherited: inherited || property.inherited }))
  const groups = sortByName(node.groups)
    .map((group) => {
      const groupInherited = inherited || group.inherited
      return {
        ...group,
        inherited: groupInherited,
        collapsed: !filter && collapsedGroupIds.has(group.id),
        ...shapeLevel(group, filter, collapsedGroupIds, groupInherited),
      }
    })
    .filter((group) => !filter || group.properties.length > 0 || group.groups.length > 0)
  return { properties, groups }
}

/**
 * How a view looks at a property tree it's given: which groups are collapsed and the filter, starting expanded and
 * unfiltered. externalFilter: a filter the caller owns.
 */
export function usePropertyTreeViewModel(tree, externalFilter) {
  const [collapsedGroupIds, setCollapsedGroupIds] = useState(() => new Set())
  const [ownFilter, setOwnFilter] = useState('')
  const filter = externalFilter ?? ownFilter

  const isEmpty = tree.properties.length === 0 && tree.groups.length === 0
  const normalizedFilter = filter.trim().toLowerCase()
  const root = shapeLevel(tree, normalizedFilter, collapsedGroupIds, false)
  const noMatches = normalizedFilter.length > 0 && root.properties.length === 0 && root.groups.length === 0

  function toggleGroup(groupId) {
    setCollapsedGroupIds((current) => {
      const next = new Set(current)
      if (next.has(groupId)) next.delete(groupId)
      else next.add(groupId)
      return next
    })
  }

  return { root, toggleGroup, isEmpty, noMatches, filter, setFilter: setOwnFilter }
}
