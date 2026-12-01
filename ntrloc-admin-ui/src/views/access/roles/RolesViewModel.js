import { useCallback, useEffect, useState } from 'react'
import { useSchemaSnapshot, useSchemaStatus } from '../../../global/model/SchemaCache'
import { useCategoryModel, useCategoryStatus } from '../../../global/model/CategoryModel'
import { useAccessChanged } from '../../../global/viewmodel/useAccessChanged'
import { fetchGroups, fetchUsers } from '../AccessDelegate'
import { assignRole, fetchRoles, unassignRole, updateRole } from './RolesDelegate'

// The Roles tab's data: the roles (GET /api/admin/roles, ids only) resolved against the schema, the
// categories, and the users and groups, into what the screens read -- item types with their properties,
// property groups and link lists; assignees by id; and each role with its covers keyed by those ids.

// A property group's tree, each node { id, name, description, group: true, children }; properties are
// leaves { id, name, description, required }.
function propertyTree(properties = [], groups = []) {
  return [
    ...properties.map((p) => ({
      id: p.id,
      name: p.name,
      description: p.description,
      required: p.usage === 'REQUIRED',
      listId: p.controlledListId ?? null,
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

// The categories a role on this item type may use -- the server's rule (RoleValidator): the type's own, its
// traits', and its supertypes' and their traits'. Each { id, name, from }, `from` naming the trait or supertype
// a category comes from (null for the type's own).
function categoriesFor(item, schema, allCategories) {
  const items = new Map(schema.items.map((i) => [i.id, i]))
  const scopes = new Map() // scope id -> its name
  for (let current = item; current && !scopes.has(current.id); current = items.get(current.supertypeId)) {
    scopes.set(current.id, current.name)
    current.traits.forEach((t) => scopes.set(t.id, t.name))
  }
  return allCategories
    .filter((c) => c.scopeKind !== 'LINK_PERSPECTIVE' && scopes.has(c.scopeId))
    .map((c) => ({ id: c.id, name: c.name, from: c.scopeId === item.id ? null : scopes.get(c.scopeId) }))
    .sort((a, b) => (a.from ?? '').localeCompare(b.from ?? '') || a.name.localeCompare(b.name))
}

function shapeItemType(item, schema, allCategories) {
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
    categories: categoriesFor(item, schema, allCategories),
    transitionName: (id) => transitions.get(id) ?? id,
  }
}

const coverId = (cover) => cover.propertyId ?? cover.propertyGroupId

function isGroup(nodes, id) {
  return nodes.some((n) => (n.id === id && n.group) || (n.group && isGroup(n.children, id)))
}

// The role's property covers for the server (PropertyBody): each granted id's saved cover, keeping its pre-fill,
// or a plain new one for a property or group just granted -- `tree` being the property tree the ids are from. With
// `available` (by property id, the server's allowed values; none means any value), each property takes the draft's
// available values; without, the saved ones stay.
function propertyBodies(savedCovers, granted, tree, available) {
  return [...granted].map((id) => {
    const cover =
      savedCovers.find((c) => coverId(c) === id) ??
      (isGroup(tree, id)
        ? { propertyId: null, propertyGroupId: id, allowedValues: [], prefill: null }
        : { propertyId: id, propertyGroupId: null, allowedValues: [], prefill: null })
    return cover.propertyId && available ? { ...cover, allowedValues: available[id] ?? [] } : cover
  })
}

// The role's link covers for the server (LinkBody): each granted link list's saved cover, keeping its far
// categories and its properties' allowed values and pre-fills, with the draft's add, remove and properties.
function linkBodies(savedLinks, links, type) {
  return Object.entries(links).map(([perspectiveId, { add, remove, properties }]) => {
    const saved = savedLinks.find((l) => l.perspectiveId === perspectiveId)
    const list = type.linkLists.find((l) => l.id === perspectiveId)
    return {
      perspectiveId,
      canAdd: add,
      canRemove: remove,
      farCategoryIds: saved?.farCategoryIds ?? [],
      properties: propertyBodies(saved?.properties ?? [], properties, list?.properties ?? []),
    }
  })
}

// categoryName resolves any category, not just the role's type's: a link's far categories are the far type's.
function shapeRole(role, type, categoryName) {
  return {
    id: role.id,
    itemType: role.itemTypeId,
    kind: role.kind,
    name: role.name,
    description: role.description,
    assignees: role.assignments.map((a) => a.principalId),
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
  const { getAllCategories } = useCategoryModel()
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
      .map((i) => shapeItemType(i, schema, getAllCategories()))
      .sort((a, b) => a.name.localeCompare(b.name))
    const categoryNames = new Map(getAllCategories().map((c) => [c.id, c.name]))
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
  // Saves an edit to a role (RoleDetail's draft): its definition first, sent whole as the server has it with the
  // draft's name, description, categories and properties, then who it's assigned to -- assigning those added,
  // unassigning those removed. A refused definition stops there, changing nothing; once it's saved, reloads
  // either way, so a partial save still shows what landed.
  async function saveRole(role, { name, description, categories, properties, available, links, canDelete, assignees }) {
    const same = (set, ids) => set.size === ids.length && ids.every((id) => set.has(id))
    const definitionChanged =
      name !== role.name ||
      description !== (role.description ?? '') ||
      !same(categories, role.categories) ||
      !same(
        properties,
        role.properties.map((c) => c.id),
      ) ||
      role.properties.some((c) => !same(new Set(available[c.id] ?? []), c.allowed ?? [])) ||
      canDelete !== Boolean(role.canDelete) ||
      !same(
        new Set(Object.keys(links)),
        role.links.map((l) => l.id),
      ) ||
      role.links.some((l) => {
        const grant = links[l.id]
        return (
          grant &&
          (grant.add !== Boolean(l.add) || grant.remove !== Boolean(l.remove) || !same(grant.properties, l.properties))
        )
      })
    if (definitionChanged) {
      // eslint-disable-next-line no-unused-vars
      const { id, assignments, ...definition } = loaded.roles.find((r) => r.id === role.id)
      const type = shaped.itemTypes.find((t) => t.id === role.itemType)
      await updateRole(role.id, {
        ...definition,
        name,
        description: description || null,
        categoryIds: [...categories],
        properties: propertyBodies(definition.properties, properties, type.properties, available),
        links: linkBodies(definition.links, links, type),
        canDelete,
      })
    }
    const before = new Set(role.assignees)
    const principal = (id) => ({ kind: shaped.principals[id]?.kind ?? 'user', id })
    const added = [...assignees].filter((id) => !before.has(id))
    const removed = [...before].filter((id) => !assignees.has(id))
    try {
      await Promise.all([
        ...added.map((id) => assignRole(role.id, principal(id))),
        ...removed.map((id) => unassignRole(role.id, principal(id))),
      ])
    } finally {
      await reload()
    }
  }

  return { status, ...shaped, reload, saveRole }
}
