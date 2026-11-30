import { useCallback, useEffect, useState } from 'react'
import { useSchemaSnapshot, useSchemaStatus } from '../../../global/model/SchemaCache'
import { useCategoryModel, useCategoryStatus } from '../../../global/model/CategoryModel'
import { useAccessChanged } from '../../../global/viewmodel/useAccessChanged'
import { fetchGroups, fetchUsers } from '../AccessDelegate'
import { assignRole, fetchRoles, unassignRole } from './RolesDelegate'

// The Roles tab's data: the roles (GET /api/admin/roles, ids only) resolved against the schema, the
// categories, and the users and groups, into what the screens read -- item types with their properties,
// property groups and link lists; holders by id; and each role with its covers keyed by those ids.

// A property group's tree, each node { id, name, description, group: true, children }; properties are
// leaves { id, name, description, required }.
function propertyTree(properties = [], groups = []) {
  return [
    ...properties.map((p) => ({
      id: p.id,
      name: p.name,
      description: p.description,
      required: p.usage === 'REQUIRED',
    })),
    ...groups.map((g) => ({
      id: g.id,
      name: g.name,
      description: g.description,
      group: true,
      children: propertyTree(g.properties, g.groups),
    })),
  ]
}

function shapeItemType(item, schema, categoriesFor) {
  const linkTypes = new Map((schema.links ?? []).map((l) => [l.id, l]))
  const linkLists = Object.entries(item.links ?? {}).flatMap(([name, perspectives]) =>
    perspectives.map((p) => {
      const linkType = linkTypes.get(p.linkId)
      return {
        id: p.id,
        name,
        description: p.description,
        target: p.targets.map((t) => t.name).join(', '),
        min: p.minCardinality ?? 0,
        max: p.maxCardinality,
        properties: propertyTree(linkType?.properties, linkType?.groups),
      }
    }),
  )
  const transitions = new Map(
    (item.stateMachines ?? []).flatMap((m) =>
      m.states.flatMap((s) => (s.transitions ?? []).map((t) => [t.id, t.name])),
    ),
  )
  return {
    id: item.id,
    name: item.name,
    properties: propertyTree(item.properties, item.groups),
    linkLists,
    categories: categoriesFor(item.id).map((c) => ({ id: c.id, name: c.name })),
    transitionName: (id) => transitions.get(id) ?? id,
  }
}

const coverId = (cover) => cover.propertyId ?? cover.propertyGroupId

// categoryName resolves any category, not just the role's type's: a link's far categories are the far type's.
function shapeRole(role, type, categoryName) {
  return {
    id: role.id,
    itemType: role.itemTypeId,
    kind: role.kind,
    name: role.name,
    description: role.description,
    holders: role.assignments.map((a) => a.principalId),
    categories: role.categoryIds,
    properties: role.properties.map((p) => ({
      id: coverId(p),
      allowed: p.allowedValues?.length ? p.allowedValues : undefined,
      prefill:
        p.prefill == null ? undefined : typeof p.prefill === 'object' ? JSON.stringify(p.prefill) : String(p.prefill),
    })),
    links: role.links.map((l) => ({
      id: l.perspectiveId,
      add: l.canAdd,
      remove: l.canRemove,
      farCategories: l.farCategoryIds?.length ? l.farCategoryIds.map(categoryName) : undefined,
      properties: (l.properties ?? []).map(coverId),
    })),
    canDelete: role.canDelete,
    transitions: role.transitionIds.length ? role.transitionIds.map((id) => type?.transitionName(id) ?? id) : undefined,
  }
}

export function useRolesViewModel() {
  const schema = useSchemaSnapshot()
  const schemaStatus = useSchemaStatus()
  const categoryStatus = useCategoryStatus()
  const { getCategoriesForItemType } = useCategoryModel()
  const [loaded, setLoaded] = useState(null) // { roles, users, groups }
  const [error, setError] = useState(null)

  const reload = useCallback(
    () =>
      Promise.all([fetchRoles(), fetchUsers(), fetchGroups(null)])
        .then(([roles, users, groups]) => setLoaded({ roles, users, groups }))
        .catch(setError),
    [],
  )
  useEffect(() => {
    void reload()
  }, [reload])
  useAccessChanged(() => void reload())

  // Shaped on every render: it's small, and the categories it reads have no snapshot of their own to key on.
  let shaped = null
  if (schema && loaded && categoryStatus === 'ready') {
    const itemTypes = schema.items
      .filter((i) => !i.abstractType)
      .map((i) => shapeItemType(i, schema, getCategoriesForItemType))
      .sort((a, b) => a.name.localeCompare(b.name))
    const categoryNames = new Map(itemTypes.flatMap((t) => t.categories.map((c) => [c.id, c.name])))
    const categoryName = (id) => categoryNames.get(id) ?? id
    const principals = Object.fromEntries([
      ...loaded.groups.map((g) => [g.id, { kind: 'group', name: g.name }]),
      ...loaded.users.map((u) => [u.id, { kind: 'user', name: u.displayName }]),
    ])
    const roles = loaded.roles
      .map((r) =>
        shapeRole(
          r,
          itemTypes.find((t) => t.id === r.itemTypeId),
          categoryName,
        ),
      )
      .sort((a, b) => a.name.localeCompare(b.name))
    shaped = { itemTypes, principals, roles, users: loaded.users, groups: loaded.groups }
  }

  const status =
    error || schemaStatus === 'error' || categoryStatus === 'error' ? 'error' : shaped ? 'ready' : 'loading'
  // Saves who holds a role: assigns those added, unassigns those removed, then reloads.
  async function saveHolders(role, holders) {
    const before = new Set(role.holders)
    const principal = (id) => ({ kind: shaped.principals[id]?.kind ?? 'user', id })
    const added = [...holders].filter((id) => !before.has(id))
    const removed = [...before].filter((id) => !holders.has(id))
    try {
      await Promise.all([
        ...added.map((id) => assignRole(role.id, principal(id))),
        ...removed.map((id) => unassignRole(role.id, principal(id))),
      ])
    } finally {
      await reload()
    }
  }

  return { status, ...shaped, reload, saveHolders }
}
