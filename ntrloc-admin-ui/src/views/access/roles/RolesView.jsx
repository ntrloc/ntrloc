/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { createContext, useContext, useEffect, useMemo, useState } from 'react'
import Button from '../../../controls/button/Button'
import CheckboxTree from '../../../controls/checkbox-tree/CheckboxTree'
import Dialog from '../../../controls/dialog/Dialog'
import { selectEach } from '../../../controls/checkbox-tree/checkboxTreeSelection'
import Input from '../../../controls/input/Input'
import CheckboxOptionList from '../../../controls/option-list/CheckboxOptionList'
import OptionList from '../../../controls/option-list/OptionList'
import PopoverButton from '../../../controls/popover-button/PopoverButton'
import Switch from '../../../controls/switch/Switch'
import TabView from '../../../controls/tabview/TabView'
import AccessList from '../AccessList'
import { groupHierarchy } from '../permissions/grantModel'
import { useControlledListValues } from '../../../global/model/ControlledListModel'
import { useRolesViewModel } from './RolesViewModel'
import { fetchRoleWarnings, fetchUnseen } from './RolesDelegate'
import ModifiedDot from '../../../controls/modified-dot/ModifiedDot'
import ChooseChangesetDialog from '../../../layout/ChooseChangesetDialog'
import './RolesView.css'

// The Roles tab (docs/ntrloc-roles-plan.md C.3): an item type on the left; its creator, viewer and editor
// roles in tabs; a role's list beside the selected role's detail. Roles are created, edited and deleted here;
// editing handles all but an editor's transitions and state machine starts.

// What everything below shares: principals (users and groups by id, { kind: 'user' | 'group', name }), the
// users and groups themselves (for the pickers), saveRole(role, draft) -- see draftOf -- and removeRole(role).
const RolesContext = createContext({ principals: {} })

const KINDS = [
  {
    key: 'CREATOR',
    label: 'Creators',
    blurb: 'Who can create these items, and with what.',
  },
  {
    key: 'VIEWER',
    label: 'Viewers',
    blurb: 'Who can see which of these items, and which parts of them.',
  },
  {
    key: 'EDITOR',
    label: 'Editors',
    blurb: 'Who can change which of these items, and how.',
  },
]

function principalName(principals, id) {
  const p = principals[id]
  return p ? p.name : id
}

// Each assignee as a pill marked G (group) or U (user); groups first, since roles are mostly held by groups,
// then each kind by name.
function groupsFirst(principals, assignees) {
  return [...assignees].sort((a, b) => {
    const kindA = principals[a]?.kind === 'group' ? 0 : 1
    const kindB = principals[b]?.kind === 'group' ? 0 : 1
    return kindA - kindB || principalName(principals, a).localeCompare(principalName(principals, b))
  })
}

function AssigneeChips({ assignees }) {
  const { principals } = useContext(RolesContext)
  const sorted = groupsFirst(principals, assignees)
  return (
    <roles-chips>
      {sorted.map((id) => {
        const group = principals[id]?.kind === 'group'
        return (
          <span key={id} className="roles-chip roles-assignee" data-kind={group ? 'group' : 'user'}>
            <span
              className="roles-assignee-kind"
              title={group ? 'Group' : 'User'}
              aria-label={group ? 'Group' : 'User'}
            >
              {group ? 'G' : 'U'}
            </span>
            {principalName(principals, id)}
          </span>
        )
      })}
    </roles-chips>
  )
}

const off = () => {}

// A property tree (properties, and property groups with their own) as rows, each { node, depth, inherited }:
// inherited when a group above it is granted, which grants everything inside it.
function flattenTree(nodes, isGranted, depth = 0, inherited = false) {
  return nodes.flatMap((node) => [
    { node, depth, inherited },
    ...(node.group ? flattenTree(node.children, isGranted, depth + 1, inherited || isGranted(node.id)) : []),
  ])
}

const indent = (depth) => (depth ? { paddingLeft: `${depth * 20}px` } : undefined)

// A role's properties: every property of the type, on where the role grants it -- `granted`, the ids of the
// properties and property groups it includes (the draft's while editing). For a creator, required properties are
// always on and can't be turned off (the schema implies them), and Selected shows a pre-fill; an editor must
// include required properties like any other (nothing is implied for an edit) and has no pre-fills; a viewer
// has neither available values nor pre-fills. A granted group grants everything inside it. While editing,
// every other switch toggles (onToggle(id, on)), and a granted controlled-list property's Available values --
// `available`, by property id -- can narrow (onAvailable(id, values)), and a creator's Selected values --
// `selected`, by property id -- be chosen from them (onSelected(id, values)).
// A controlled-list property's Available values: which of its list's values the role may choose from (`allowed`,
// raw values -- the server's allowed values; none means any). While editing, a picker of the list's values,
// shown by label.
function AvailableCell({ property, allowed, editing, onChange }) {
  const { values } = useControlledListValues(property.listId)
  const options = values.map((v) => ({ value: String(v.value), label: v.label ?? String(v.value) }))
  const labelOf = (value) => options.find((o) => o.value === value)?.label ?? value
  // In the list's own order: the server keeps allowed values as a set.
  const ordered = [
    ...options.map((o) => o.value).filter((v) => allowed.includes(v)),
    ...allowed.filter((v) => !options.some((o) => o.value === v)),
  ]
  const summary = ordered.length ? ordered.map(labelOf).join(', ') : 'Any'
  if (!editing) return allowed.length ? <>{summary}</> : <span className="roles-muted">Any</span>
  return (
    <PopoverButton summary={summary}>
      <CheckboxOptionList
        options={options}
        selectedValues={allowed}
        onChange={(next) => onChange(options.map((o) => o.value).filter((v) => next.includes(v)))}
      />
    </PopoverButton>
  )
}

// A creator's Selected values for a property: what it's pre-filled with (`values`, raw). A controlled-list
// property chooses from its Available values (`allowed`; all of its list's where none) -- one or none for a
// single-value property, any number for a set or list; nothing chosen shows nothing. Any other property shows
// what it's pre-filled with, unchanged here.
function SelectedCell({ property, allowed, values, editing, onChange }) {
  const { values: listValues } = useControlledListValues(property.listId)
  if (!property.listId) return values.join(', ')
  const options = listValues
    .map((v) => ({ value: String(v.value), label: v.label ?? String(v.value) }))
    .filter((o) => !allowed.length || allowed.includes(o.value))
  const labelOf = (value) => listValues.find((v) => String(v.value) === value)?.label ?? value
  const summary = values.map(labelOf).join(', ')
  if (!editing) return summary
  return (
    <PopoverButton summary={summary || 'None'}>
      {property.many ? (
        <CheckboxOptionList
          options={options}
          selectedValues={values}
          onChange={(next) => onChange(options.map((o) => o.value).filter((v) => next.includes(v)))}
        />
      ) : (
        ({ close }) => (
          <OptionList
            options={[{ value: '', label: 'None' }, ...options]}
            value={values[0] ?? ''}
            onChange={(value) => {
              close()
              onChange(value ? [value] : [])
            }}
          />
        )
      )}
    </PopoverButton>
  )
}

function PropertyGrants({
  role,
  type,
  granted,
  available,
  selected,
  editing = false,
  onToggle = off,
  onAvailable = off,
  onSelected = off,
}) {
  const creator = role.kind === 'CREATOR'
  const viewer = role.kind === 'VIEWER'
  return (
    <roles-section>
      <h3>Properties</h3>
      <table className="roles-table roles-property-table">
        <thead>
          <tr>
            <th>Name</th>
            <th>Description</th>
            {!viewer && <th>Available</th>}
            {creator && <th>Selected</th>}
            <th>Granted</th>
          </tr>
        </thead>
        <tbody>
          {flattenTree(type.properties, (id) => granted.has(id)).map(({ node: property, depth, inherited }) => {
            const lockedReason = propertyLockReason(inherited, creator && property.required)
            const locked = Boolean(lockedReason)
            const on = locked || granted.has(property.id)
            return (
              <tr key={property.id} data-group={property.group || undefined}>
                <td style={indent(depth)}>{property.name}</td>
                <td>{property.description}</td>
                {!viewer && (
                  <td>
                    {on && property.listId && (
                      <AvailableCell
                        property={property}
                        allowed={available[property.id] ?? []}
                        editing={editing}
                        onChange={(values) => onAvailable(property.id, values)}
                      />
                    )}
                  </td>
                )}
                {creator && (
                  <td>
                    {on && !property.group && (
                      <SelectedCell
                        property={property}
                        allowed={available[property.id] ?? []}
                        values={selected[property.id] ?? []}
                        editing={editing}
                        onChange={(values) => onSelected(property.id, values)}
                      />
                    )}
                  </td>
                )}
                <td>
                  <Switch
                    on={on}
                    label={`${property.name} granted`}
                    editable={editing && !locked}
                    lockedReason={editing ? lockedReason : undefined}
                    onChange={(next) => onToggle(property.id, next)}
                  />
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </roles-section>
  )
}

// A property tree as rows, each { node, depth, groups }: `groups` the ids of the property groups above it.
function treeRows(nodes, depth = 0, groups = []) {
  return nodes.flatMap((node) => [
    { node, depth, groups },
    ...(node.group ? treeRows(node.children, depth + 1, [...groups, node.id]) : []),
  ])
}

const noLinkGrant = {
  add: false,
  edit: false,
  remove: false,
  farCategories: new Set(),
  properties: new Set(),
  addProperties: new Set(),
  available: {},
  addAvailable: {},
  selected: {},
}

// One link list of a role, as a block: its name, what it links to, its Categories (those the item at the other
// end must carry, if any; a viewer has none) and the link's own switches, then its properties with a switch for
// each of the link's that has properties -- and, for a controlled-list property a creator or editor grants, its
// Available values beside it.
//
// What the switches are depends on the kind. A viewer's View sees the link and the properties turned on. A
// creator's Add creates the item with this link -- always on for a required link -- setting the properties
// turned on, and a link's required properties always. An editor's Add adds links, setting the properties
// turned on in its Add column (required ones always); Edit changes those in its Edit column on existing links
// (only offered where the link has properties); Remove removes links. A property's switch can only be turned on
// while its link's is on; a granted group grants everything inside it.
//
// `grant` is what the role grants on this link list: { add, edit, remove, farCategories, properties, addProperties,
// available, addAvailable } (farCategories a Set of category ids; properties and addProperties Sets of property
// and group ids: `properties` a viewer's, a creator's, or an editor's Edit column, `addProperties` an editor's Add
// column; available and addAvailable each column's available values by property id), or undefined for none.
// While editing, onChange(grant) changes it, null taking it away.
function LinkBlock({ role, list, grant, editing, onChange }) {
  const creator = role.kind === 'CREATOR'
  const editor = role.kind === 'EDITOR'
  const viewer = role.kind === 'VIEWER'
  const hasProperties = list.properties.length > 0
  const requiredLink = creator && list.min > 0
  const current = grant ?? noLinkGrant
  // An editor's grant goes when it neither adds, edits nor removes.
  const update = (changes) => {
    const next = { ...current, ...changes }
    onChange(editor && !next.add && !next.edit && !next.remove ? null : next)
  }

  const linkSwitches = editor
    ? [
        { label: 'Add', on: current.add, toggle: (on) => update({ add: on, addProperties: new Set() }) },
        hasProperties && {
          label: 'Edit',
          on: current.edit,
          toggle: (on) => update({ edit: on, properties: new Set() }),
        },
        { label: 'Remove', on: current.remove, toggle: (on) => update({ remove: on }) },
      ].filter(Boolean)
    : [
        {
          label: creator ? 'Add' : 'View',
          on: requiredLink || Boolean(grant),
          lockedReason: requiredLink ? 'Creator roles always add required links' : undefined,
          toggle: (on) => onChange(on ? noLinkGrant : null),
        },
      ]

  // Each property column: which link switch it follows, the set it edits, whether required properties
  // come with the link switch, and where its available values are kept (none for a viewer).
  const column = (label, enabled, field, impliesRequired, availableField) => ({
    label,
    enabled,
    field,
    impliesRequired,
    availableField,
  })
  const columns = editor
    ? [
        column('Add', current.add, 'addProperties', true, 'addAvailable'),
        ...(hasProperties ? [column('Edit', current.edit, 'properties', false, 'available')] : []),
      ]
    : // A creator's Available and Selected have columns of their own, as on its Properties table.
      [column(creator ? 'Add' : 'View', requiredLink || Boolean(grant), 'properties', creator, null)]

  // Why a property's switch in a column can't change, if it can't, and whether it's on.
  const lockOf = (col, property, groups) => {
    if (!col.enabled) return `Turn on ${col.label} for this link first`
    if (groups.some((id) => current[col.field].has(id))) return 'Granted with its group'
    return col.impliesRequired && property.required ? 'Always set when adding a link' : undefined
  }
  const isOn = (col, property, groups) =>
    col.enabled && (Boolean(lockOf(col, property, groups)) || current[col.field].has(property.id))

  // Choosing a creator's Available or Selected values grants the property explicitly, a required one included.
  const choose = (field, property) => (values) =>
    update({
      properties: new Set(current.properties).add(property.id),
      [field]: { ...current[field], [property.id]: values },
    })

  const propertySwitch = (col, property, groups) => {
    const chosen = current[col.field]
    const lockedReason = lockOf(col, property, groups)
    const on = isOn(col, property, groups)
    const toggle = (next) => {
      const ids = new Set(chosen)
      if (next) ids.add(property.id)
      else ids.delete(property.id)
      update({ [col.field]: ids })
    }
    // Narrowing a property's values makes it an explicit grant, a required one included.
    const narrow = (values) =>
      update({
        [col.field]: new Set(chosen).add(property.id),
        [col.availableField]: { ...current[col.availableField], [property.id]: values },
      })
    return (
      <roles-link-cell>
        {on && col.availableField && property.listId && (
          <AvailableCell
            property={property}
            allowed={current[col.availableField][property.id] ?? []}
            editing={editing}
            onChange={narrow}
          />
        )}
        <Switch
          on={on}
          label={`${list.name} ${property.name} ${col.label.toLowerCase()}`}
          editable={editing && !lockedReason}
          lockedReason={editing ? lockedReason : undefined}
          onChange={toggle}
        />
      </roles-link-cell>
    )
  }

  // Categories only mean something once the role includes the link list.
  const included = Boolean(grant) || requiredLink
  const categoryName = (id) => list.farCategories.find((c) => c.id === id)?.name ?? id
  const categoryLabel = (c) => (c.from ? `${c.name} (${c.from})` : c.name)

  return (
    <roles-link data-link={list.name}>
      <roles-link-header>
        <roles-link-title>
          <span className="roles-link-name">{list.name}</span> <span className="roles-muted">→ {list.target}</span>
          {list.description && <span className="roles-muted roles-link-description">{list.description}</span>}
        </roles-link-title>
        {!viewer && included && !list.binary && (
          <roles-link-categories title={`Only links to ${list.target} items in these categories`}>
            <span className="roles-muted">Categories</span>
            {current.farCategories.size > 0 ? (
              <roles-chips>
                {[...current.farCategories]
                  .map(categoryName)
                  .sort((a, b) => a.localeCompare(b))
                  .map((name) => (
                    <span key={name} className="roles-chip" data-kind="category">
                      {name}
                    </span>
                  ))}
              </roles-chips>
            ) : (
              <span className="roles-muted">Any</span>
            )}
            {editing && (
              <PopoverButton icon="tag" summary="Choose categories">
                <CheckboxOptionList
                  options={list.farCategories.map((c) => ({ value: c.id, label: categoryLabel(c) }))}
                  selectedValues={[...current.farCategories]}
                  onChange={(next) => update({ farCategories: new Set(next) })}
                />
              </PopoverButton>
            )}
          </roles-link-categories>
        )}
        <roles-link-switches>
          {linkSwitches.map((s) => (
            <roles-link-switch key={s.label}>
              <span>{s.label}</span>
              <Switch
                on={s.on}
                label={`${list.name} ${s.label.toLowerCase()}`}
                editable={editing && !s.lockedReason}
                lockedReason={editing ? s.lockedReason : undefined}
                onChange={s.toggle}
              />
            </roles-link-switch>
          ))}
        </roles-link-switches>
      </roles-link-header>
      {hasProperties && (
        <table className="roles-table roles-property-table">
          <thead>
            <tr>
              <th>Name</th>
              <th>Description</th>
              {creator && <th>Available</th>}
              {creator && <th>Selected</th>}
              {columns.map((c) => (
                <th key={c.label}>{c.label}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {treeRows(list.properties).map(({ node: property, depth, groups }) => (
              <tr key={property.id} data-group={property.group || undefined}>
                <td style={indent(depth)}>{property.name}</td>
                <td>{property.description}</td>
                {creator && (
                  <td>
                    {isOn(columns[0], property, groups) && property.listId && (
                      <AvailableCell
                        property={property}
                        allowed={current.available[property.id] ?? []}
                        editing={editing}
                        onChange={choose('available', property)}
                      />
                    )}
                  </td>
                )}
                {creator && (
                  <td>
                    {isOn(columns[0], property, groups) && !property.group && (
                      <SelectedCell
                        property={property}
                        allowed={current.available[property.id] ?? []}
                        values={current.selected[property.id] ?? []}
                        editing={editing}
                        onChange={choose('selected', property)}
                      />
                    )}
                  </td>
                )}
                {columns.map((c) => (
                  <td key={c.label}>{propertySwitch(c, property, groups)}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </roles-link>
  )
}

// A role's links, or its binary links (`binary`): every such list of the type, each a LinkBlock. `links` is what the
// role grants, by list id (the draft's while editing); onChange(listId, grant) changes one.
function LinkGrants({ role, type, links, binary = false, editing = false, onChange = off }) {
  return (
    <roles-section>
      <h3>{binary ? 'Binary links' : 'Links'}</h3>
      {(binary ? type.binaryLinkLists : type.linkLists).map((list) => (
        <LinkBlock
          key={list.id}
          role={role}
          list={list}
          grant={links[list.id]}
          editing={editing}
          onChange={(grant) => onChange(list.id, grant)}
        />
      ))}
    </roles-section>
  )
}

// Who the role is assigned to, while editing: the assignees as pills, and pickers to choose groups (from the group tree;
// choosing a group says nothing about the groups above or below it) and users.
function AssigneeEditor({ assignees, onChange }) {
  const { principals, users, groups } = useContext(RolesContext)
  const isGroup = (id) => principals[id]?.kind === 'group'
  const chosenGroups = new Set([...assignees].filter(isGroup))
  const chosenUsers = [...assignees].filter((id) => !isGroup(id))
  return (
    <>
      <AssigneeChips assignees={[...assignees]} />
      <roles-section-actions>
        <PopoverButton icon="users" summary="Choose groups">
          <roles-picker>
            <CheckboxTree
              nodes={groupHierarchy(groups)}
              selectedKeys={chosenGroups}
              selection={selectEach}
              onChange={(next) => onChange(new Set([...chosenUsers, ...next]))}
            />
          </roles-picker>
        </PopoverButton>
        <PopoverButton icon="user" summary="Choose users">
          <CheckboxOptionList
            options={users.map((u) => ({ value: u.id, label: u.displayName }))}
            selectedValues={chosenUsers}
            onChange={(next) => onChange(new Set([...chosenGroups, ...next]))}
          />
        </PopoverButton>
      </roles-section-actions>
    </>
  )
}

// A role's categories as pills, by name; one from a trait or supertype says which.
function CategoryChips({ type, categoryIds }) {
  const categories = categoryIds
    .map((id) => type.categories.find((c) => c.id === id) ?? { id, name: id })
    .sort((a, b) => a.name.localeCompare(b.name))
  return (
    <roles-chips>
      {categories.map((c) => (
        <span key={c.id} className="roles-chip" data-kind="category">
          {c.from ? `${c.name} (${c.from})` : c.name}
        </span>
      ))}
    </roles-chips>
  )
}

// Each selected value of a granted property that isn't among its available values, as a problem.
function unavailableSelections(granted, selected, available, nameOf) {
  return Object.entries(selected)
    .filter(([id]) => granted.has(id) && available[id]?.length)
    .flatMap(([id, values]) =>
      values
        .filter((v) => !available[id].includes(v))
        .map((v) => `${nameOf(id)}'s selected value, ${v}, isn't one of its available values.`),
    )
}

function nodeName(nodes, id) {
  const find = (list) =>
    list.flatMap((n) => {
      if (n.id === id) return [n]
      return n.group ? find(n.children) : []
    })
  return find(nodes)[0]?.name ?? id
}

function propertyName(type, id) {
  return nodeName(type.properties, id)
}

// What a role grants on each link list (or binary link list) it includes, by list id (LinkGrants' `links`).
const linksOf = (grants) =>
  Object.fromEntries(
    grants.map((l) => [
      l.id,
      {
        add: l.add,
        edit: l.edit,
        remove: l.remove,
        farCategories: new Set(l.farCategories),
        properties: new Set(l.properties),
        addProperties: new Set(l.addProperties),
        available: l.available,
        addAvailable: l.addAvailable,
        selected: l.selected,
      },
    ]),
  )

// A role's allowed values by property id, for the properties that name any.
// A creator role's Selected (pre-filled) values by property id.
const selectedOf = (role) => Object.fromEntries(role.properties.map((c) => [c.id, c.selected]))

const availableOf = (role) => Object.fromEntries(role.properties.filter((c) => c.allowed).map((c) => [c.id, c.allowed]))

// While editing, what the role will be: { name, description, assignees, categories, properties, available,
// selected, links, binaryLinks, canDelete } -- assignees, categories and properties Sets of ids (properties: of the
// properties and property groups it grants), available and selected each property's available (allowed) and Selected
// (pre-filled) values by id, links and binaryLinks what it grants on each link list and binary link list (linksOf).
function draftOf(role) {
  return {
    name: role.name,
    description: role.description ?? '',
    categories: new Set(role.categories),
    properties: new Set(role.properties.map((c) => c.id)),
    available: availableOf(role),
    selected: selectedOf(role),
    assignees: new Set(role.assignees),
    links: linksOf(role.links),
    binaryLinks: linksOf(role.binaryLinks),
    canDelete: Boolean(role.canDelete),
    // The version editing started from: what saving is made against.
    version: role.version ?? null,
  }
}

// A role not yet saved, of this kind on this type: nothing granted, nobody assigned.
const blankRole = (type, kind) => ({
  id: null,
  itemType: type.id,
  kind,
  name: '',
  description: '',
  assignees: [],
  categories: [],
  properties: [],
  links: [],
  binaryLinks: [],
  canDelete: false,
})

// Why a property's switch can't change, if it can't: granted with its group, or required for a creator.
function propertyLockReason(inherited, requiredForCreator) {
  if (inherited) return 'Granted with its group'
  return requiredForCreator ? 'Creator roles always grant required properties' : undefined
}

// What keeps a role's draft from being saved: the server's rules too (RoleValidator), checked here so Save
// can wait until they're met.
function draftProblems(draft, kind, type) {
  return [
    !draft.name.trim() && 'A role needs a name.',
    kind !== 'CREATOR' &&
      draft.categories.size === 0 &&
      `${kind === 'EDITOR' ? 'An editor' : 'A viewer'} role needs at least one category.`,
    // A selected (pre-filled) value must be one of the available values.
    ...unavailableSelections(draft.properties, draft.selected, draft.available, (id) => propertyName(type, id)),
    ...linkProblems(type.linkLists, draft.links),
    ...linkProblems(type.binaryLinkLists, draft.binaryLinks),
  ].filter(Boolean)
}

// The same for the grants on link lists (or binary link lists): selected values must be available, and editing links
// needs something to change.
function linkProblems(lists, grants) {
  return [
    ...lists.flatMap((l) => {
      const grant = grants[l.id]
      return grant
        ? unavailableSelections(grant.properties, grant.selected, grant.available, (id) => `${l.name} ${nodeName(l.properties, id)}`)
        : []
    }),
    ...lists
      .filter((l) => grants[l.id]?.edit && grants[l.id].properties.size === 0)
      .map((l) => `${l.name}: Edit is on, but none of its properties can be changed.`),
  ]
}

// A role, shown -- or, while editing, its draft (draftOf). A new role (no id yet) starts editing and stays so
// until it's saved (onCreated(id, error), the error if not everything landed) or cancelled (onCancelNew).
function RoleDetail({ role, type, onCreated, onCancelNew, initialError = null }) {
  const { saveRole, changesetId, askForChangeset } = useContext(RolesContext)
  const isNew = !role.id
  const [draft, setDraft] = useState(isNew ? draftOf(role) : null)
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState(initialError)
  const [confirmingDelete, setConfirmingDelete] = useState(false)
  const editing = draft !== null
  const change = (field) => (value) => setDraft((d) => ({ ...d, [field]: value }))
  const creator = role.kind === 'CREATOR'
  const editor = role.kind === 'EDITOR'
  const problems = editing ? draftProblems(draft, role.kind, type) : []

  async function save() {
    setSaving(true)
    setSaveError(null)
    try {
      const id = await saveRole(role, { ...draft, name: draft.name.trim(), description: draft.description.trim() })
      if (isNew) onCreated(id)
      else setDraft(null)
    } catch (e) {
      if (isNew && e.roleId) onCreated(e.roleId, e.message)
      else setSaveError(e.message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <roles-detail>
      <roles-detail-header>
        <roles-detail-fields>
          <Input
            name="Name"
            editable={editing}
            value={editing ? draft.name : role.name}
            onChange={(e) => change('name')(e.target.value)}
          />
          <Input
            name="Description"
            editable={editing}
            value={editing ? draft.description : role.description}
            onChange={(e) => change('description')(e.target.value)}
          />
        </roles-detail-fields>
        {editing ? (
          <roles-detail-actions>
            <Button
              variant="ghost-secondary"
              disabled={saving}
              onClick={() => {
                if (isNew) return onCancelNew()
                setDraft(null)
                setSaveError(null)
              }}
            >
              Cancel
            </Button>
            <Button variant="secondary" disabled={saving || problems.length > 0} onClick={() => void save()}>
              Save
            </Button>
          </roles-detail-actions>
        ) : (
          <roles-detail-actions>
            <Button variant="ghost-secondary" icon="edit" onClick={() => (changesetId ? setDraft(draftOf(role)) : askForChangeset())}>
              Edit
            </Button>
            <Button variant="ghost-danger" icon="trash" onClick={() => (changesetId ? setConfirmingDelete(true) : askForChangeset())}>
              Delete
            </Button>
          </roles-detail-actions>
        )}
        {confirmingDelete && <DeleteRoleDialog role={role} onCancel={() => setConfirmingDelete(false)} />}
      </roles-detail-header>
      {problems.map((p) => (
        <p key={p} className="roles-error">
          {p}
        </p>
      ))}
      {saveError && <p className="roles-error">{saveError}</p>}

      {!editing && role.reconcile?.length > 0 && <RoleReconcile role={role} />}
      {editing && !isNew && draft.version !== role.version && (
        <roles-section>
          <p className="roles-warnings roles-changed-meanwhile">
            This role has changed in the changeset since you started editing it (someone else saved it, or another tab
            did). Saving now would be refused.{' '}
            <span className="roles-reconcile-choices">
              <Button variant="ghost-secondary" onClick={() => setDraft(draftOf(role))}>
                Take their changes
              </Button>
              <Button variant="ghost-secondary" onClick={() => setDraft((d) => ({ ...d, version: role.version }))}>
                Keep mine
              </Button>
            </span>
          </p>
        </roles-section>
      )}

      <roles-section>
        <h3>Assigned To</h3>
        {editing ? (
          <AssigneeEditor assignees={draft.assignees} onChange={change('assignees')} />
        ) : (
          <AssigneeChips assignees={role.assignees} />
        )}
        {editing && draft.assignees.size === 0 && <p className="roles-muted">Nobody will be assigned this role.</p>}
      </roles-section>

      {!editing && <RoleWarnings role={role} />}

      {!creator && (
        <roles-section>
          <h3>Categories</h3>
          <CategoryChips type={type} categoryIds={editing ? [...draft.categories] : role.categories} />
          {editing && (
            <roles-section-actions>
              <PopoverButton icon="tag" summary="Choose categories">
                <CheckboxOptionList
                  options={type.categories.map((c) => ({
                    value: c.id,
                    label: c.from ? `${c.name} (${c.from})` : c.name,
                  }))}
                  selectedValues={[...draft.categories]}
                  onChange={(next) => change('categories')(new Set(next))}
                />
              </PopoverButton>
            </roles-section-actions>
          )}
        </roles-section>
      )}

      <PropertyGrants
        role={role}
        type={type}
        granted={editing ? draft.properties : new Set(role.properties.map((c) => c.id))}
        available={editing ? draft.available : availableOf(role)}
        selected={editing ? draft.selected : selectedOf(role)}
        editing={editing}
        onSelected={(id, values) =>
          setDraft((d) => ({
            ...d,
            selected: { ...d.selected, [id]: values },
            properties: new Set(d.properties).add(id),
          }))
        }
        onAvailable={(id, values) => {
          // Narrowing a required property a creator only implies makes it an explicit grant.
          setDraft((d) => ({
            ...d,
            available: { ...d.available, [id]: values },
            properties: new Set(d.properties).add(id),
          }))
        }}
        onToggle={(id, on) => {
          const next = new Set(draft.properties)
          if (on) next.add(id)
          else next.delete(id)
          change('properties')(next)
        }}
      />

      {type.linkLists.length > 0 && (
        <LinkGrants
          role={role}
          type={type}
          links={editing ? draft.links : linksOf(role.links)}
          editing={editing}
          onChange={(id, grant) =>
            setDraft((d) => {
              const links = { ...d.links }
              if (grant) links[id] = grant
              else delete links[id]
              return { ...d, links }
            })
          }
        />
      )}

      {type.binaryLinkLists.length > 0 && (
        <LinkGrants
          role={role}
          type={type}
          binary
          links={editing ? draft.binaryLinks : linksOf(role.binaryLinks)}
          editing={editing}
          onChange={(id, grant) =>
            setDraft((d) => {
              const binaryLinks = { ...d.binaryLinks }
              if (grant) binaryLinks[id] = grant
              else delete binaryLinks[id]
              return { ...d, binaryLinks }
            })
          }
        />
      )}

      {editor && (
        <roles-section>
          <h3>Delete</h3>
          <roles-toggle-row>
            <Switch
              on={editing ? draft.canDelete : Boolean(role.canDelete)}
              label="Can delete"
              editable={editing}
              onChange={change('canDelete')}
            />
            <span>Can delete these {type.name}s</span>
          </roles-toggle-row>
        </roles-section>
      )}

      {editor && role.transitions && (
        <roles-section>
          <h3>Transitions</h3>
          <p>{role.transitions.join(', ')}</p>
        </roles-section>
      )}
    </roles-detail>
  )
}

const SETTLE_LABELS = { KEEP: 'Keep changeset change', USE_LIVE: 'Preserve live change', ABANDON: 'Abandon changeset change' }

// What the changeset's change to the role (or one of its assignments) needs before it can be applied, now that live
// has moved: each with its choices.
function RoleReconcile({ role }) {
  const { settleRole, principals } = useContext(RolesContext)
  const [error, setError] = useState(null)
  return (
    <roles-section>
      <h3>Needs reconciling</h3>
      <ul className="roles-warnings roles-reconcile">
        {role.reconcile.map((item) => (
          <li key={`${item.principalId ?? ''}|${item.reason.kind}`}>
            {item.principalId && <strong>{principalName(principals, item.principalId)}: </strong>}
            {item.reason.message}
            <span className="roles-reconcile-choices">
              {item.reason.choices.map((choice) => (
                <Button
                  key={choice}
                  variant="ghost-secondary"
                  onClick={() => settleRole(role, item, choice).catch((e) => setError(e.message))}
                >
                  {SETTLE_LABELS[choice]}
                </Button>
              ))}
            </span>
          </li>
        ))}
      </ul>
      {error && <p className="roles-error">{error}</p>}
    </roles-section>
  )
}

// What the role lets its holders reach but not see (docs/ntrloc-roles-plan.md D.2, D.3), as the server finds it:
// checked again whenever the roles change, since another role (a viewer's) can settle it.
function RoleWarnings({ role }) {
  const { changesetId } = useContext(RolesContext)
  const [fetched, setFetched] = useState(null)
  useEffect(() => {
    if (!role.id) return undefined
    let current = true
    fetchRoleWarnings(changesetId, role.id)
      .then((warnings) => current && setFetched({ role, warnings }))
      .catch(() => {})
    return () => {
      current = false
    }
  }, [role, changesetId])
  const warnings = fetched?.role === role ? fetched.warnings : []
  if (warnings.length === 0) return null
  return (
    <roles-section>
      <h3>Warnings</h3>
      <ul className="roles-warnings">
        {warnings.map((w) => (
          <li key={`${w.principalId}|${w.message}`}>
            <strong>{who(w)}</strong> {w.message}.
          </li>
        ))}
      </ul>
    </roles-section>
  )
}

// What of the type no one sees (docs/ntrloc-roles-plan.md D.1), checked again whenever the roles change.
function UnseenNotice({ type, roles }) {
  const { changesetId } = useContext(RolesContext)
  const [fetched, setFetched] = useState(null)
  useEffect(() => {
    let current = true
    fetchUnseen(changesetId, type.id)
      .then((unseen) => current && setFetched({ type, roles, unseen }))
      .catch(() => {})
    return () => {
      current = false
    }
  }, [type, roles, changesetId])
  const unseen = fetched?.type === type && fetched.roles === roles ? fetched.unseen : []
  const nobody = unseen.filter((u) => !u.unheld)
  const unheld = unseen.filter((u) => u.unheld)
  if (unseen.length === 0) return null
  return (
    <ul className="roles-warnings roles-unseen">
      {nobody.length > 0 && <li>No one sees {unseenWords(nobody)}: no viewer or editor role includes it.</li>}
      {unheld.length > 0 && <li>No one sees {unseenWords(unheld)} yet: only roles no one is assigned include it.</li>}
    </ul>
  )
}

// "items in 'Education Product', the property owner, the link list 'cover'".
function unseenWords(unseen) {
  return unseen
    .map((u) => {
      if (u.kind === 'CATEGORY') return `items in '${u.name}'`
      if (u.kind === 'PROPERTY') return `the property ${u.name}`
      if (u.kind === 'LINK_LIST') return `the link list '${u.name}'`
      if (u.kind === 'BINARY_LINK') return `the binary link '${u.name}'`
      if (u.kind === 'BINARY_LINK_PROPERTY') return `the '${u.linkList}' binary link property ${u.name}`
      return `the '${u.linkList}' link property ${u.name}`
    })
    .join(', ')
}

// "Pat", "All 3 members of Cover makers", "1 of 2 members of Cover makers (Pat)".
function who({ principalType, principalName, affected, holders }) {
  if (principalType === 'USER') return principalName
  if (affected.length === holders) return holders === 1 ? `${affected[0]} (in ${principalName})` : `All ${holders} members of ${principalName}`
  return `${affected.length} of ${holders} members of ${principalName} (${affected.join(', ')})`
}

// Deleting a role: asks first, saying who loses it, then deletes it straight away; shows why if the server refuses.
function DeleteRoleDialog({ role, onCancel }) {
  const { principals, removeRole } = useContext(RolesContext)
  const [deleting, setDeleting] = useState(false)
  const [error, setError] = useState(null)
  const assignees = groupsFirst(principals, role.assignees).map((id) => principalName(principals, id))

  async function confirm() {
    setDeleting(true)
    setError(null)
    try {
      await removeRole(role) // once it's gone, this dialog goes with its role
    } catch (e) {
      setError(e.message)
      setDeleting(false)
    }
  }

  return (
    <Dialog
      title={`Delete role ${role.name}?`}
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel} disabled={deleting}>
            Cancel
          </Button>
          <Button variant="danger" onClick={confirm} disabled={deleting}>
            {deleting ? 'Deleting…' : 'Delete'}
          </Button>
        </>
      }
    >
      <p>
        {assignees.length
          ? `${assignees.join(', ')} will lose what it grants, unless another role grants it too.`
          : 'Nobody is assigned it.'}
      </p>
      <p>This can't be undone.</p>
      {error && (
        <p className="roles-error" role="alert">
          {error}
        </p>
      )}
    </Dialog>
  )
}

// `focusRoleId`, when given, is the role to open on.
function KindPanel({ type, kind, roles, focusRoleId }) {
  const { principals, changesetId, askForChangeset } = useContext(RolesContext)
  const kindRoles = roles.filter((r) => r.itemType === type.id && r.kind === kind.key)
  const [selectedId, setSelectedId] = useState(focusRoleId ?? kindRoles[0]?.id ?? null)
  // A new role being set up, until it's saved or cancelled; then the error, if its save didn't all land.
  const [creating, setCreating] = useState(false)
  const [createError, setCreateError] = useState(null)
  // A deleted role's place goes to the first one left.
  const selected = kindRoles.find((r) => r.id === selectedId) ?? kindRoles[0]
  let detail = <p className="roles-muted roles-placeholder">Select a role.</p>
  if (creating) {
    detail = (
      <RoleDetail
        key="new"
        role={blankRole(type, kind.key)}
        type={type}
        onCancelNew={() => setCreating(false)}
        onCreated={(id, error) => {
          setSelectedId(id)
          setCreateError(error ?? null)
          setCreating(false)
        }}
      />
    )
  } else if (selected) {
    detail = <RoleDetail key={selected.id} role={selected} type={type} initialError={createError} />
  }

  return (
    <roles-kind>
      <roles-list>
        <p className="roles-muted roles-blurb">{kind.blurb}</p>
        <Button variant="ghost-secondary" icon="plus" disabled={creating} onClick={() => (changesetId ? setCreating(true) : askForChangeset())}>
          New {kind.label.toLowerCase().replace(/s$/, '')} role
        </Button>
        {kindRoles.length === 0 && <p className="roles-muted">No {kind.label.toLowerCase()} yet.</p>}
        <ul>
          {kindRoles.map((r) => (
            <li key={r.id}>
              <button
                type="button"
                className="roles-list-item"
                aria-current={(!creating && r.id === selected?.id) || undefined}
                onClick={() => {
                  setCreating(false)
                  setCreateError(null)
                  setSelectedId(r.id)
                }}
              >
                <span className="roles-list-name">
                  {r.name}
                  {r.reconcile.length > 0 ? <ModifiedDot kind="reconcile" /> : r.changed && <ModifiedDot />}
                </span>
                <span className="roles-list-assignees">
                  {groupsFirst(principals, r.assignees)
                    .map((id) => principalName(principals, id))
                    .join(', ')}
                </span>
              </button>
            </li>
          ))}
        </ul>
      </roles-list>
      {detail}
    </roles-kind>
  )
}

// `focus`, when given ({ itemTypeId, kind, roleId }), is a role to open on -- e.g. from a user's Roles tab.
function RolesView({ focus }) {
  const { status, itemTypes, principals, roles, users, groups, saveRole, removeRole, settleRole, changesetId } = useRolesViewModel()
  const [chosenTypeId, setChosenTypeId] = useState(focus?.itemTypeId ?? null)
  const [kindKey, setKindKey] = useState(focus?.kind ?? 'CREATOR')
  // Asking which changeset to work in, before a change made while live.
  const [choosing, setChoosing] = useState(false)
  const context = useMemo(
    () => ({ principals, users, groups, saveRole, removeRole, settleRole, changesetId, askForChangeset: () => setChoosing(true) }),
    [principals, users, groups, saveRole, removeRole, settleRole, changesetId],
  )

  if (status === 'error') return <p className="access-view-error">Failed to load roles.</p>
  if (status !== 'ready') return <p className="access-view-loading">Loading…</p>
  if (itemTypes.length === 0) return <p className="access-view-placeholder">There are no item types yet.</p>

  const type = itemTypes.find((t) => t.id === chosenTypeId) ?? itemTypes[0]
  const typeId = type.id
  const count = (k) => roles.filter((r) => r.itemType === typeId && r.kind === k).length

  return (
    <RolesContext.Provider value={context}>
      {choosing && <ChooseChangesetDialog what="Roles" onClose={() => setChoosing(false)} />}
      <access-view-split>
        <access-view-nav data-fit="">
          <AccessList
            items={itemTypes.map((t) => ({ id: t.id, label: t.name }))}
            selectedId={typeId}
            onSelect={setChosenTypeId}
          />
        </access-view-nav>
        <access-view-content>
          <UnseenNotice type={type} roles={roles} />
          <TabView
            key={typeId}
            sections={KINDS.map((k) => ({
              key: k.key,
              label: `${k.label} (${count(k.key)})`,
              padding: 0,
              view: (
                <KindPanel
                  key={`${typeId}-${k.key}`}
                  type={type}
                  kind={k}
                  roles={roles}
                  focusRoleId={focus?.itemTypeId === typeId && focus.kind === k.key ? focus.roleId : undefined}
                />
              ),
            }))}
            activeKey={kindKey}
            onActiveKeyChange={setKindKey}
            borderStyle="top"
          />
        </access-view-content>
      </access-view-split>
    </RolesContext.Provider>
  )
}

export default RolesView
