/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useState } from 'react'
import { useSchemaSnapshot, useSchemaStatus } from '../../../global/model/SchemaCache'
import { useCategoryModel, useCategoryStatus } from '../../../global/model/CategoryModel'
import { useAccessChanged } from '../../../global/viewmodel/useAccessChanged'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { useShowing } from '../../../global/viewmodel/useShowing'
import { fetchGroups, fetchUsers } from '../AccessDelegate'
import { createRole, deleteRole, fetchRoles, saveRole as saveRoleWhole } from './RolesDelegate'
import { reconcileRoleChange } from '../../../global/delegate/WorkspaceDelegate'

// The Roles tab's data: the roles -- live's, or in a sandbox, its changeset's (whose changes are its own) -- resolved
// against the schema, the categories, and the users and groups, into what the screens read: item types with their
// properties, property groups, link lists and binary link lists; assignees by id; and each role with what it includes, keyed by those
// ids, and how the changeset changes it (`changed`). Roles change only in a changeset (docs/ntrloc-changesets-plan.md
// Phase 1): with none, the screen reads live and asks for one before any change.

// A property group's tree, each node { id, name, description, group: true, children }; properties are
// leaves { id, name, description, required }.
function propertyTree(properties = [], groups = []) {
  return [
    ...properties.map((p) => ({
      id: p.id,
      name: p.name,
      description: p.description,
      required: p.usage === 'REQUIRED' || p.usage === 'REQUIRED_ON_CREATE',
      listId: p.controlledListId ?? null,
      many: p.cardinality !== 'SINGLE',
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
  return categoriesIn(scopesOf(item, schema), item.id, allCategories)
}

// The scopes an item's categories come from, into `scopes` (scope id -> its name): the item, its traits, and its
// supertypes and their traits.
function scopesOf(item, schema, scopes = new Map()) {
  const items = new Map(schema.items.map((i) => [i.id, i]))
  for (let current = item; current && !scopes.has(current.id); current = items.get(current.supertypeId)) {
    scopes.set(current.id, current.name)
    current.traits.forEach((t) => scopes.set(t.id, t.name))
  }
  return scopes
}

// The categories in those scopes, each { id, name, from }: `from` names the scope, except for `ownId`'s own.
function categoriesIn(scopes, ownId, allCategories) {
  return allCategories
    .filter((c) => c.scopeKind !== 'LINK_PERSPECTIVE' && scopes.has(c.scopeId))
    .map((c) => ({ id: c.id, name: c.name, from: c.scopeId === ownId ? null : scopes.get(c.scopeId) }))
    .sort((a, b) => (a.from ?? '').localeCompare(b.from ?? '') || a.name.localeCompare(b.name))
}

// The categories a role may require of the item at a link's other end -- the server's rule (RoleValidator): a
// target item type's categories as above; a target trait's own, and those of every item type implementing it.
function farCategoriesFor(perspective, schema, allCategories) {
  const scopes = new Map()
  for (const target of perspective.targets) {
    const item = target.kind === 'item' && schema.items.find((i) => i.name === target.name)
    const trait = !item && (schema.traits ?? []).find((t) => t.name === target.name)
    if (item) scopesOf(item, schema, scopes)
    if (trait) {
      scopes.set(trait.id, trait.name)
      schema.items.filter((i) => i.traits.some((t) => t.id === trait.id)).forEach((i) => scopesOf(i, schema, scopes))
    }
  }
  const sole = perspective.targets.length === 1 && schema.items.find((i) => i.name === perspective.targets[0].name)
  return categoriesIn(scopes, sole ? sole.id : null, allCategories)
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
        farCategories: farCategoriesFor(p, schema, allCategories),
      }
    }),
  )
  // A binary link has no categories at its far end: a binary has none.
  const binaryLinkTypes = new Map((schema.binaryLinks ?? []).map((l) => [l.id, l]))
  const binaryLinkLists = Object.entries(item.binaryLinks ?? {}).map(([name, p]) => {
    const linkType = binaryLinkTypes.get(p.linkId)
    return {
      id: p.id,
      name,
      description: p.description,
      target: p.accepts ?? 'any binary',
      min: p.minCardinality ?? 0,
      max: p.maxCardinality,
      properties: propertyTree(linkType?.properties, linkType?.groups),
      farCategories: [],
      binary: true,
    }
  })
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
    binaryLinkLists,
    categories: categoriesFor(item, schema, allCategories),
    transitionName: (id) => transitions.get(id) ?? id,
  }
}

const rolePropertyId = (roleProperty) => roleProperty.propertyId ?? roleProperty.propertyGroupId

function findNode(nodes, id) {
  for (const n of nodes) {
    if (n.id === id) return n
    const inside = n.group && findNode(n.children, id)
    if (inside) return inside
  }
  return null
}

// A pre-fill (Selected) as the server keeps it -- one value, or a list for a set or list property -- as a list
// of values, and back.
export function selectedValues(prefill) {
  if (prefill == null) return []
  return (Array.isArray(prefill) ? prefill : [prefill]).map(String)
}

function prefillOf(values, property) {
  if (!values?.length) return null
  return property?.many ? values : values[0]
}

// The role's properties for the server (PropertyBody): each granted id's saved one, or a plain new one for
// a property or group just granted -- `tree` being the property tree the ids are from -- each property with the
// draft's available values (`available`, by property id: the server's allowed values; none means any value) and,
// where given, its Selected values (`selected`, by property id: its pre-fill).
function propertyBodies(savedProperties, granted, tree, available, selected) {
  return [...granted].map((id) => {
    const node = findNode(tree, id)
    const roleProperty =
      savedProperties.find((p) => rolePropertyId(p) === id) ??
      (node?.group
        ? { propertyId: null, propertyGroupId: id, allowedValues: [], prefill: null }
        : { propertyId: id, propertyGroupId: null, allowedValues: [], prefill: null })
    if (!roleProperty.propertyId) return roleProperty
    return {
      ...roleProperty,
      allowedValues: available[id] ?? [],
      ...(selected && { prefill: prefillOf(selected[id], node) }),
    }
  })
}

// The role's links for the server (LinkBody): each granted link list's saved one, keeping its far
// with the draft's switches, categories, properties, their available values and (a creator's) Selected values.
function linkBodies(savedLinks, links, type) {
  return Object.entries(links).map(([perspectiveId, grant]) => {
    const saved = savedLinks.find((l) => l.perspectiveId === perspectiveId)
    const tree = type.linkLists.find((l) => l.id === perspectiveId)?.properties ?? []
    return {
      perspectiveId,
      canAdd: grant.add,
      canEdit: grant.edit,
      canRemove: grant.remove,
      farCategoryIds: [...grant.farCategories],
      properties: propertyBodies(saved?.properties ?? [], grant.properties, tree, grant.available, grant.selected),
      addProperties: propertyBodies(saved?.addProperties ?? [], grant.addProperties, tree, grant.addAvailable),
    }
  })
}

// The role's binary links for the server (BinaryLinkBody), as linkBodies, with no far categories.
function binaryLinkBodies(savedLinks, links, type) {
  return Object.entries(links).map(([perspectiveId, grant]) => {
    const saved = savedLinks.find((l) => l.perspectiveId === perspectiveId)
    const tree = type.binaryLinkLists.find((l) => l.id === perspectiveId)?.properties ?? []
    return {
      perspectiveId,
      canAdd: grant.add,
      canEdit: grant.edit,
      canRemove: grant.remove,
      properties: propertyBodies(saved?.properties ?? [], grant.properties, tree, grant.available, grant.selected),
      addProperties: propertyBodies(saved?.addProperties ?? [], grant.addProperties, tree, grant.addAvailable),
    }
  })
}

// Selected values by property id, for the role properties that pre-fill any.
const selectedOf = (roleProperties) =>
  Object.fromEntries(
    roleProperties
      .filter((c) => c.propertyId && c.prefill != null)
      .map((c) => [c.propertyId, selectedValues(c.prefill)]),
  )

// Allowed values by property id, for the role properties that name any.
const allowedOf = (roleProperties) =>
  Object.fromEntries(
    roleProperties.filter((c) => c.propertyId && c.allowedValues?.length).map((c) => [c.propertyId, c.allowedValues]),
  )

// A role's grant on a link list or binary link list, as the screens read it.
const shapeLinkGrant = (l) => ({
  id: l.perspectiveId,
  add: l.canAdd,
  edit: l.canEdit,
  remove: l.canRemove,
  farCategories: l.farCategoryIds ?? [],
  properties: (l.properties ?? []).map(rolePropertyId),
  addProperties: (l.addProperties ?? []).map(rolePropertyId),
  available: allowedOf(l.properties ?? []),
  addAvailable: allowedOf(l.addProperties ?? []),
  selected: selectedOf(l.properties ?? []),
})

function shapeRole(role, type) {
  return {
    id: role.id,
    itemType: role.itemTypeId,
    kind: role.kind,
    name: role.name,
    description: role.description,
    // Its version in the changeset (null in live): what a save of it is made against.
    version: role.version ?? null,
    assignees: role.assignments.map((a) => a.principalId),
    categories: role.categoryIds,
    properties: role.properties.map((p) => ({
      id: rolePropertyId(p),
      allowed: p.allowedValues?.length ? p.allowedValues : undefined,
      selected: selectedValues(p.prefill),
    })),
    links: role.links.map(shapeLinkGrant),
    binaryLinks: (role.binaryLinks ?? []).map(shapeLinkGrant),
    canDelete: role.canDelete,
    transitions: role.transitionIds.length ? role.transitionIds.map((id) => type?.transitionName(id) ?? id) : undefined,
  }
}

export function useRolesViewModel() {
  const schema = useSchemaSnapshot()
  const schemaStatus = useSchemaStatus()
  const categoryStatus = useCategoryStatus()
  const { getAllCategories } = useCategoryModel()
  const { changeset, changesetRevision, reloadChanges, roleChanges, roleAssignmentChanges } = useWorkspace()
  const changesetId = changeset?.id ?? null
  const [loaded, setLoaded] = useState(null) // { changesetId, roles, users, groups }
  const [error, setError] = useState(null)
  // The changeset (or live, null) the screen is showing now. An answer for another -- one just applied or discarded,
  // whose roles are gone, read because live announced the apply before the tab left the sandbox -- is dropped, so it
  // can't leave an error over the screen that's now right.
  const showing = useShowing(changesetId)

  const reload = useCallback(
    () =>
      Promise.all([fetchRoles(changesetId), fetchUsers(), fetchGroups(changesetId)])
        .then(([roles, users, groups]) => {
          if (showing.current !== changesetId) return
          setLoaded({ changesetId, roles, users, groups })
          setError(null)
        })
        .catch((e) => {
          if (showing.current === changesetId) setError(e)
        }),
    [changesetId, showing],
  )
  useEffect(() => {
    void reload()
  }, [reload, changesetRevision])
  useAccessChanged(() => void reload())

  // Shaped on every render: it's small, and the categories it reads have no snapshot of their own to key on.
  let shaped = null
  if (schema && loaded?.changesetId === changesetId && categoryStatus === 'ready') {
    const itemTypes = schema.items
      .filter((i) => !i.abstractType)
      .map((i) => shapeItemType(i, schema, getAllCategories()))
      .sort((a, b) => a.name.localeCompare(b.name))
    const principals = Object.fromEntries([
      ...loaded.groups.map((g) => [g.id, { kind: 'group', name: g.name }]),
      ...loaded.users.map((u) => [u.id, { kind: 'user', name: u.displayName }]),
    ])
    const changed = new Map(roleChanges.map((c) => [c.roleId, c]))
    const assignmentsChanged = new Set(roleAssignmentChanges.map((c) => c.roleId))
    const roles = loaded.roles
      .map((r) => ({
        ...shapeRole(
          r,
          itemTypes.find((t) => t.id === r.itemTypeId),
        ),
        changed: changed.has(r.id) || assignmentsChanged.has(r.id),
        // What needs settling against live: { reason, principalType, principalId } (no principal: the role itself).
        reconcile: [
          ...(changed.get(r.id)?.reconcile ?? []).map((reason) => ({ reason })),
          ...roleAssignmentChanges
            .filter((c) => c.roleId === r.id)
            .flatMap((c) => c.reconcile.map((reason) => ({ reason, principalType: c.principalType, principalId: c.principalId }))),
        ],
      }))
      .sort((a, b) => a.name.localeCompare(b.name))
    shaped = { itemTypes, principals, roles, users: loaded.users, groups: loaded.groups, changesetId }
  }

  let status = shaped ? 'ready' : 'loading'
  if (error || schemaStatus === 'error' || categoryStatus === 'error') status = 'error'
  // Saves an edit to a role (RoleDetail's changeset), or creates a new one (a role with no id yet): its definition
  // first, sent whole as the server has it with the draft's name, description, categories and properties, then
  // who it's assigned to -- assigning those added, unassigning those removed. A refused definition stops there,
  // changing nothing; once it's saved, reloads either way, so a partial save still shows what landed. Returns
  // the role's id.
  async function saveRole(
    role,
    { name, description, categories, properties, available, selected, links, binaryLinks, canDelete, assignees, version },
  ) {
    const same = (set, ids) => set.size === ids.length && ids.every((id) => set.has(id))
    // Values by property id (available or selected); none and an empty list alike.
    const sameAvailable = (draft, saved) =>
      [...new Set([...Object.keys(draft), ...Object.keys(saved)])].every((id) =>
        same(new Set(draft[id] ?? []), saved[id] ?? []),
      )
    // Whether the draft's grants on these link lists differ from the role's saved ones.
    const linksChanged = (draft, saved) =>
      !same(
        new Set(Object.keys(draft)),
        saved.map((l) => l.id),
      ) ||
      saved.some((l) => {
        const grant = draft[l.id]
        return (
          grant &&
          (grant.add !== l.add ||
            grant.edit !== l.edit ||
            grant.remove !== l.remove ||
            !same(grant.properties, l.properties) ||
            !same(grant.addProperties, l.addProperties) ||
            !same(grant.farCategories, l.farCategories) ||
            !sameAvailable(grant.available, l.available) ||
            !sameAvailable(grant.addAvailable, l.addAvailable) ||
            !sameAvailable(grant.selected, l.selected))
        )
      })
    const definitionChanged =
      name !== role.name ||
      description !== (role.description ?? '') ||
      !same(categories, role.categories) ||
      !same(
        properties,
        role.properties.map((c) => c.id),
      ) ||
      role.properties.some((c) => !same(new Set(available[c.id] ?? []), c.allowed ?? [])) ||
      !sameAvailable(selected, Object.fromEntries(role.properties.map((c) => [c.id, c.selected]))) ||
      canDelete !== Boolean(role.canDelete) ||
      linksChanged(links, role.links) ||
      linksChanged(binaryLinks, role.binaryLinks)
    const type = shaped.itemTypes.find((t) => t.id === role.itemType)
    const principalType = (id) => (shaped.principals[id]?.kind === 'group' ? 'USER_GROUP' : 'USER')
    const assignments = [...assignees].map((id) => ({ principalType: principalType(id), principalId: id }))
    const before = new Set(role.assignees)
    const assigneesChanged = before.size !== assignees.size || [...assignees].some((id) => !before.has(id))
    try {
      // A role is saved whole, who holds it included, with the version it was read at (`version`, from when editing
      // started): one change, refused if someone else has changed the role in the changeset since.
      if (!role.id) {
        const empty = { properties: [], links: [], binaryLinks: [], transitionIds: [], stateMachineStartIds: [] }
        const created = await createRole(changesetId, {
          ...empty,
          itemTypeId: role.itemType,
          kind: role.kind,
          name,
          description: description || null,
          categoryIds: [...categories],
          properties: propertyBodies([], properties, type.properties, available, selected),
          links: linkBodies([], links, type),
          binaryLinks: binaryLinkBodies([], binaryLinks, type),
          canDelete,
          assignments,
        })
        return created.id
      }
      if (definitionChanged || assigneesChanged) {
        // eslint-disable-next-line no-unused-vars
        const { id, assignments: saved, version: read, ...definition } = loaded.roles.find((r) => r.id === role.id)
        await saveRoleWhole(changesetId, role.id, {
          ...definition,
          name,
          description: description || null,
          categoryIds: [...categories],
          properties: propertyBodies(definition.properties, properties, type.properties, available, selected),
          links: linkBodies(definition.links, links, type),
          binaryLinks: binaryLinkBodies(definition.binaryLinks ?? [], binaryLinks, type),
          canDelete,
          assignments,
          version,
        })
      }
      return role.id
    } finally {
      await reload()
      reloadChanges()
    }
  }

  // Settles one of a role's reconcile items (see `reconcile` above) with a resolution: KEEP, USE_LIVE or ABANDON.
  async function settleRole(role, item, resolution) {
    await reconcileRoleChange(changesetId, {
      roleId: role.id,
      principalType: item.principalType,
      principalId: item.principalId,
      resolution,
      version: role.version,
    })
    await reload()
    reloadChanges()
  }

  // Deletes a role in the changeset, then reloads.
  async function removeRole(role) {
    await deleteRole(changesetId, role.id, role.version)
    await reload()
    reloadChanges()
  }

  return { status, ...shaped, reload, saveRole, removeRole, settleRole }
}
