import { createContext, useContext, useState } from 'react'
import Button from '../../../controls/button/Button'
import CheckboxTree from '../../../controls/checkbox-tree/CheckboxTree'
import { selectEach } from '../../../controls/checkbox-tree/checkboxTreeSelection'
import Input from '../../../controls/input/Input'
import CheckboxOptionList from '../../../controls/option-list/CheckboxOptionList'
import PopoverButton from '../../../controls/popover-button/PopoverButton'
import Switch from '../../../controls/switch/Switch'
import TabView from '../../../controls/tabview/TabView'
import AccessList from '../AccessList'
import { groupHierarchy } from '../permissions/grantModel'
import { useControlledListValues } from '../../../global/model/ControlledListModel'
import { useRolesViewModel } from './RolesViewModel'
import './RolesView.css'

// The Roles tab (docs/ntrloc-roles-plan.md C.3): an item type on the left; its creator, viewer and editor
// roles in tabs; a role's list beside the selected role's detail. In edit mode, so far its name, description,
// who it's assigned to, its categories and which properties it grants can change.

// What everything below shares: principals (users and groups by id, { kind: 'user' | 'group', name }), the
// users and groups themselves (for the pickers), and saveRole(role, draft) -- see RoleDetail's draft.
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
// properties and property groups it covers (the draft's while editing). For a creator, required properties are
// always on and can't be turned off (the schema implies them), and Selected shows a pre-fill; an editor must
// cover required properties like any other (nothing is implied for an edit) and has no pre-fills; a viewer
// has neither available values nor pre-fills. A granted group grants everything inside it. While editing,
// every other switch toggles (onToggle(id, on)), and a granted controlled-list property's Available values --
// `available`, by property id -- can narrow (onAvailable(id, values)). Only those properties have them.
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
  if (!editing) return allowed.length ? summary : <span className="roles-muted">Any</span>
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

function PropertyGrants({ role, type, granted, available, editing = false, onToggle = off, onAvailable = off }) {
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
            // Pre-fills are the saved ones, shown while the property stays granted.
            const cover = granted.has(property.id) ? role.properties.find((c) => c.id === property.id) : undefined
            const lockedReason = inherited
              ? 'Granted with its group'
              : creator && property.required
                ? 'Creator roles always grant required properties'
                : undefined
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
                {creator && <td>{cover?.prefill ?? ''}</td>}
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

// A role's links: every link list of the type, each followed by its link properties. Granted on a link list
// means the role covers it at all; an editor's Add and Remove say whether it changes membership (a role can
// cover a link list for its properties only). Limit names the far categories, where the role restricts which
// items it links to. For a creator, a required link (minimum > 0) is always on, as required properties are, and
// a granted link's required properties are too -- the server implies them (RoleChecks). `links` is what the role
// grants, by link list id: { add, remove, properties: Set of property and group ids } (the draft's while editing).
// While editing, onChange(listId, grant) changes one link list's grant, null to take it away; turning on Add,
// Remove or a property grants the link list too.
function LinkGrants({ role, type, links, editing = false, onChange = off }) {
  const creator = role.kind === 'CREATOR'
  const editor = role.kind === 'EDITOR'
  const viewer = role.kind === 'VIEWER'
  const toggle = (on, label, lockedReason, onToggle) => (
    <Switch
      on={on}
      label={label}
      editable={editing && !lockedReason}
      lockedReason={editing ? lockedReason : undefined}
      onChange={onToggle}
    />
  )
  const none = { add: false, remove: false, properties: new Set() }
  return (
    <roles-section>
      <h3>Links</h3>
      <table className="roles-table roles-property-table">
        <thead>
          <tr>
            <th>Name</th>
            <th>Description</th>
            {!viewer && <th>Limit</th>}
            {editor && <th>Add</th>}
            {editor && <th>Remove</th>}
            <th>Granted</th>
          </tr>
        </thead>
        <tbody>
          {type.linkLists.flatMap((list) => {
            const grant = links[list.id]
            // Far categories aren't edited yet: the saved ones show.
            const saved = role.links.find((l) => l.id === list.id)
            const locked = creator && list.min > 0
            const granted = locked || Boolean(grant)
            const lockedReason = locked ? 'Creator roles always grant required links' : undefined
            const update = (changes) => onChange(list.id, { ...(grant ?? none), ...changes })
            const hasProperty = (id) => Boolean(grant?.properties.has(id))
            const setProperty = (id, on) => {
              const properties = new Set(grant?.properties)
              if (on) properties.add(id)
              else properties.delete(id)
              update({ properties })
            }
            return [
              <tr key={list.id} className="roles-link-row">
                <td>
                  {list.name} <span className="roles-muted">→ {list.target}</span>
                </td>
                <td>{list.description}</td>
                {!viewer && (
                  <td>
                    <roles-chips>
                      {(saved?.farCategories ?? []).map((n) => (
                        <span key={n} className="roles-chip" data-kind="category">
                          {n}
                        </span>
                      ))}
                    </roles-chips>
                  </td>
                )}
                {editor && (
                  <td>{toggle(Boolean(grant?.add), `${list.name} add`, undefined, (on) => update({ add: on }))}</td>
                )}
                {editor && (
                  <td>
                    {toggle(Boolean(grant?.remove), `${list.name} remove`, undefined, (on) => update({ remove: on }))}
                  </td>
                )}
                <td>
                  {toggle(granted, `${list.name} granted`, lockedReason, (on) =>
                    on ? update({}) : onChange(list.id, null),
                  )}
                </td>
              </tr>,
              ...flattenTree(list.properties, hasProperty, 1).map(({ node: property, depth, inherited }) => {
                const lockedReason = inherited
                  ? 'Granted with its group'
                  : creator && granted && property.required
                    ? "Creator roles always grant a granted link's required properties"
                    : undefined
                const on = Boolean(lockedReason) || hasProperty(property.id)
                return (
                  <tr
                    key={`${list.id}-${property.id}`}
                    className="roles-link-property"
                    data-group={property.group || undefined}
                  >
                    <td style={indent(depth)}>{property.name}</td>
                    <td>{property.description}</td>
                    {!viewer && <td />}
                    {editor && <td />}
                    {editor && <td />}
                    <td>
                      {toggle(on, `${list.name} ${property.name} granted`, lockedReason, (next) =>
                        setProperty(property.id, next),
                      )}
                    </td>
                  </tr>
                )
              }),
            ]
          })}
        </tbody>
      </table>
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

function propertyName(type, id) {
  const find = (nodes) => nodes.flatMap((n) => (n.id === id ? [n] : n.group ? find(n.children) : []))
  return find(type.properties)[0]?.name ?? id
}

// What a role grants on each link list it covers, by link list id (LinkGrants' `links`).
const linksOf = (role) =>
  Object.fromEntries(
    role.links.map((l) => [
      l.id,
      { add: Boolean(l.add), remove: Boolean(l.remove), properties: new Set(l.properties) },
    ]),
  )

// A role's allowed values by property id, for the properties that name any.
const availableOf = (role) => Object.fromEntries(role.properties.filter((c) => c.allowed).map((c) => [c.id, c.allowed]))

function RoleDetail({ role, type }) {
  const { saveRole } = useContext(RolesContext)
  // While editing, what the role will be: { name, description, assignees, categories, properties, available, links,
  // canDelete } -- assignees, categories and properties Sets of ids (properties: of the properties and property
  // groups it grants), available each property's available (allowed) values by id, links what it grants on each
  // link list (linksOf). Null otherwise.
  const [draft, setDraft] = useState(null)
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState(null)
  const editing = draft !== null
  const change = (field) => (value) => setDraft((d) => ({ ...d, [field]: value }))
  const creator = role.kind === 'CREATOR'
  const editor = role.kind === 'EDITOR'
  // The server's rules too (RoleValidator); checked here so Save can wait until they're met.
  const problems = editing
    ? [
        !draft.name.trim() && 'A role needs a name.',
        !creator &&
          draft.categories.size === 0 &&
          `${editor ? 'An editor' : 'A viewer'} role needs at least one category.`,
        // A selected (pre-filled) value must be one of the available values.
        ...role.properties
          .filter((c) => c.prefill !== undefined && draft.properties.has(c.id) && draft.available[c.id]?.length)
          .filter((c) => !draft.available[c.id].includes(c.prefill))
          .map((c) => `${propertyName(type, c.id)}'s selected value, ${c.prefill}, isn't one of its available values.`),
      ].filter(Boolean)
    : []

  async function save() {
    setSaving(true)
    setSaveError(null)
    try {
      await saveRole(role, { ...draft, name: draft.name.trim(), description: draft.description.trim() })
      setDraft(null)
    } catch (e) {
      setSaveError(e.message)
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
          <Button
            variant="ghost-secondary"
            icon="edit"
            onClick={() =>
              setDraft({
                name: role.name,
                description: role.description ?? '',
                categories: new Set(role.categories),
                properties: new Set(role.properties.map((c) => c.id)),
                available: availableOf(role),
                assignees: new Set(role.assignees),
                links: linksOf(role),
                canDelete: Boolean(role.canDelete),
              })
            }
          >
            Edit
          </Button>
        )}
      </roles-detail-header>
      {problems.map((p) => (
        <p key={p} className="roles-error">
          {p}
        </p>
      ))}
      {saveError && <p className="roles-error">{saveError}</p>}

      <roles-section>
        <h3>Assigned To</h3>
        {editing ? (
          <AssigneeEditor assignees={draft.assignees} onChange={change('assignees')} />
        ) : (
          <AssigneeChips assignees={role.assignees} />
        )}
        {editing && draft.assignees.size === 0 && <p className="roles-muted">Nobody will be assigned this role.</p>}
      </roles-section>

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
        editing={editing}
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
          links={editing ? draft.links : linksOf(role)}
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

function KindPanel({ type, kind, roles }) {
  const { principals } = useContext(RolesContext)
  const kindRoles = roles.filter((r) => r.itemType === type.id && r.kind === kind.key)
  const [selectedId, setSelectedId] = useState(kindRoles[0]?.id ?? null)
  const selected = kindRoles.find((r) => r.id === selectedId)

  return (
    <roles-kind>
      <roles-list>
        <p className="roles-muted roles-blurb">{kind.blurb}</p>
        <Button variant="ghost-secondary" icon="plus">
          New {kind.label.toLowerCase().replace(/s$/, '')} role
        </Button>
        {kindRoles.length === 0 && <p className="roles-muted">No {kind.label.toLowerCase()} yet.</p>}
        <ul>
          {kindRoles.map((r) => (
            <li key={r.id}>
              <button
                type="button"
                className="roles-list-item"
                aria-current={r.id === selectedId || undefined}
                onClick={() => setSelectedId(r.id)}
              >
                <span className="roles-list-name">{r.name}</span>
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
      {selected ? (
        <RoleDetail key={selected.id} role={selected} type={type} />
      ) : (
        <p className="roles-muted roles-placeholder">Select a role.</p>
      )}
    </roles-kind>
  )
}

function RolesView() {
  const { status, itemTypes, principals, roles, users, groups, saveRole } = useRolesViewModel()
  const [chosenTypeId, setTypeId] = useState(null)
  const [kindKey, setKindKey] = useState('CREATOR')

  if (status === 'error') return <p className="access-view-error">Failed to load roles.</p>
  if (status !== 'ready') return <p className="access-view-loading">Loading…</p>
  if (itemTypes.length === 0) return <p className="access-view-placeholder">There are no item types yet.</p>

  const type = itemTypes.find((t) => t.id === chosenTypeId) ?? itemTypes[0]
  const typeId = type.id
  const count = (k) => roles.filter((r) => r.itemType === typeId && r.kind === k).length

  return (
    <RolesContext.Provider value={{ principals, users, groups, saveRole }}>
      <access-view-split>
        <access-view-nav data-fit="">
          <AccessList
            items={itemTypes.map((t) => ({ id: t.id, label: t.name }))}
            selectedId={typeId}
            onSelect={setTypeId}
          />
        </access-view-nav>
        <access-view-content>
          <TabView
            key={typeId}
            sections={KINDS.map((k) => ({
              key: k.key,
              label: `${k.label} (${count(k.key)})`,
              padding: 0,
              view: <KindPanel key={`${typeId}-${k.key}`} type={type} kind={k} roles={roles} />,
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
