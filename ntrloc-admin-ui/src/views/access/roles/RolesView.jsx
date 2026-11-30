import { createContext, useContext, useState } from 'react'
import Button from '../../../controls/button/Button'
import Switch from '../../../controls/switch/Switch'
import TabView from '../../../controls/tabview/TabView'
import AccessList from '../AccessList'
import { useRolesViewModel } from './RolesViewModel'
import './RolesView.css'

// The Roles tab (docs/ntrloc-roles-plan.md C.3), read-only for now: an item type on the left; its creator,
// viewer and editor roles in tabs; a role's list beside the selected role's detail.

// Users and groups by id, { kind: 'user' | 'group', name }, for naming holders anywhere below.
const Principals = createContext({})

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

function holderName(principals, id) {
  const p = principals[id]
  return p ? p.name : id
}

// Each holder as a pill marked G (group) or U (user); groups first, since roles are mostly held by groups,
// then each kind by name.
function groupsFirst(principals, holders) {
  return [...holders].sort((a, b) => {
    const kindA = principals[a]?.kind === 'group' ? 0 : 1
    const kindB = principals[b]?.kind === 'group' ? 0 : 1
    return kindA - kindB || holderName(principals, a).localeCompare(holderName(principals, b))
  })
}

function HolderChips({ holders }) {
  const principals = useContext(Principals)
  const sorted = groupsFirst(principals, holders)
  return (
    <roles-chips>
      {sorted.map((id) => {
        const group = principals[id]?.kind === 'group'
        return (
          <span key={id} className="roles-chip roles-holder" data-kind={group ? 'group' : 'user'}>
            <span className="roles-holder-kind" title={group ? 'Group' : 'User'} aria-label={group ? 'Group' : 'User'}>
              {group ? 'G' : 'U'}
            </span>
            {holderName(principals, id)}
          </span>
        )
      })}
    </roles-chips>
  )
}

// A role's properties: every property of the type, on where the role grants it. For a creator, required
// properties are always on and can't be turned off, in edit mode either (the schema implies them), and Select
// shows a pre-fill; an editor must cover required properties like any other (nothing is implied for an edit)
// and has no pre-fills; a viewer has neither limits nor pre-fills. Not editable until the role is (edit mode,
// to come).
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

function PropertyGrants({ role, type, editing = false }) {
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
            {!viewer && <th>Limit</th>}
            {creator && <th>Select</th>}
            <th>Granted</th>
          </tr>
        </thead>
        <tbody>
          {flattenTree(type.properties, (id) => role.properties.some((c) => c.id === id)).map(
            ({ node: property, depth, inherited }) => {
              const cover = role.properties.find((c) => c.id === property.id)
              const locked = (creator && property.required) || inherited
              const granted = locked || Boolean(cover)
              return (
                <tr key={property.id} data-group={property.group || undefined}>
                  <td style={indent(depth)}>{property.name}</td>
                  <td>{property.description}</td>
                  {!viewer && <td>{cover?.allowed ? `only ${cover.allowed.join(', ')}` : ''}</td>}
                  {creator && <td>{cover?.prefill ?? ''}</td>}
                  <td>
                    <Switch
                      on={granted}
                      label={`${property.name} granted`}
                      editable={editing && !locked}
                      onChange={() => {}}
                    />
                  </td>
                </tr>
              )
            },
          )}
        </tbody>
      </table>
    </roles-section>
  )
}

// A role's links: every link list of the type, each followed by its link properties. Granted on a link list
// means the role covers it at all; an editor's Add and Remove say whether it changes membership (a role can
// cover a link list for its properties only). Limit names the far categories, where the role restricts which
// items it links to. For a creator, a required link (minimum > 0) is always on, as required properties are.
function LinkGrants({ role, type, editing = false }) {
  const creator = role.kind === 'CREATOR'
  const editor = role.kind === 'EDITOR'
  const viewer = role.kind === 'VIEWER'
  const toggle = (on, label, locked = false) => (
    <Switch on={on} label={label} editable={editing && !locked} onChange={off} />
  )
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
            const cover = role.links.find((l) => l.id === list.id)
            const locked = creator && list.min > 0
            const granted = locked || Boolean(cover)
            return [
              <tr key={list.id} className="roles-link-row">
                <td>
                  {list.name} <span className="roles-muted">→ {list.target}</span>
                </td>
                <td>{list.description}</td>
                {!viewer && (
                  <td>
                    <roles-chips>
                      {(cover?.farCategories ?? []).map((n) => (
                        <span key={n} className="roles-chip" data-kind="category">
                          {n}
                        </span>
                      ))}
                    </roles-chips>
                  </td>
                )}
                {editor && <td>{toggle(Boolean(cover?.add), `${list.name} add`)}</td>}
                {editor && <td>{toggle(Boolean(cover?.remove), `${list.name} remove`)}</td>}
                <td>{toggle(granted, `${list.name} granted`, locked)}</td>
              </tr>,
              ...flattenTree(list.properties, (id) => Boolean(cover?.properties?.includes(id)), 1).map(
                ({ node: property, depth, inherited }) => (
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
                      {toggle(
                        inherited || Boolean(cover?.properties?.includes(property.id)),
                        `${list.name} ${property.name} granted`,
                        inherited,
                      )}
                    </td>
                  </tr>
                ),
              ),
            ]
          })}
        </tbody>
      </table>
    </roles-section>
  )
}

function RoleDetail({ role, type }) {
  const categoryNames = (role.categories ?? []).map((id) => type.categories.find((c) => c.id === id)?.name ?? id)
  const creator = role.kind === 'CREATOR'
  const editor = role.kind === 'EDITOR'
  return (
    <roles-detail>
      <roles-detail-header>
        <h2>{role.name}</h2>
        <Button variant="ghost-secondary" icon="edit">
          Edit
        </Button>
      </roles-detail-header>
      <p className="roles-description">{role.description}</p>

      <roles-section>
        <h3>Held by</h3>
        <HolderChips holders={role.holders} />
      </roles-section>

      {!creator && (
        <roles-section>
          <h3>Categories</h3>
          <roles-chips>
            {categoryNames.map((n) => (
              <span key={n} className="roles-chip" data-kind="category">
                {n}
              </span>
            ))}
          </roles-chips>
        </roles-section>
      )}

      <PropertyGrants role={role} type={type} />

      {type.linkLists.length > 0 && <LinkGrants role={role} type={type} />}

      {editor && (
        <roles-section>
          <h3>Delete</h3>
          <roles-toggle-row>
            <Switch on={Boolean(role.canDelete)} label="Can delete" editable={false} onChange={() => {}} />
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
  const principals = useContext(Principals)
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
                <span className="roles-list-holders">
                  {groupsFirst(principals, r.holders)
                    .map((id) => holderName(principals, id))
                    .join(', ')}
                </span>
              </button>
            </li>
          ))}
        </ul>
      </roles-list>
      {selected ? (
        <RoleDetail role={selected} type={type} />
      ) : (
        <p className="roles-muted roles-placeholder">Select a role.</p>
      )}
    </roles-kind>
  )
}

function RolesView() {
  const { status, itemTypes, principals, roles } = useRolesViewModel()
  const [chosenTypeId, setTypeId] = useState(null)
  const [kindKey, setKindKey] = useState('CREATOR')

  if (status === 'error') return <p className="access-view-error">Failed to load roles.</p>
  if (status !== 'ready') return <p className="access-view-loading">Loading…</p>
  if (itemTypes.length === 0) return <p className="access-view-placeholder">There are no item types yet.</p>

  const type = itemTypes.find((t) => t.id === chosenTypeId) ?? itemTypes[0]
  const typeId = type.id
  const count = (k) => roles.filter((r) => r.itemType === typeId && r.kind === k).length

  return (
    <Principals.Provider value={principals}>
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
    </Principals.Provider>
  )
}

export default RolesView
