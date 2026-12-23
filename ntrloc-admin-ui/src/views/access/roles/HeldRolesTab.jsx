/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useState } from 'react'
import { useSchemaSnapshot } from '../../../global/model/SchemaCache'
import { useAccessChanged } from '../../../global/viewmodel/useAccessChanged'
import { fetchHeldRoles } from './RolesDelegate'
import './HeldRolesTab.css'

const KIND_LABELS = { CREATOR: 'Creator', VIEWER: 'Viewer', EDITOR: 'Editor' }
const KIND_ORDER = ['CREATOR', 'VIEWER', 'EDITOR']

// The roles a user or group holds, by item type: each role's kind, and how it's held -- directly, or through a
// group (for a user, its groups and the groups above them; for a group, the groups above it). A role's name
// opens it in the Roles tab (onOpenRole({ itemTypeId, kind, roleId })). `groups` names the groups a role comes
// through; `adminNote`, when set, says that roles don't limit an admin.
function HeldRolesTab({ principal, groups, adminNote, onOpenRole }) {
  const schema = useSchemaSnapshot()
  const [held, setHeld] = useState(null)
  const [error, setError] = useState(null)

  const { kind, id } = principal
  const load = useCallback(
    () =>
      fetchHeldRoles({ kind, id })
        .then(setHeld)
        .catch((e) => setError(e.message)),
    [kind, id],
  )
  useEffect(() => {
    void load()
  }, [load])
  useAccessChanged(() => void load())

  if (error) return <p className="held-roles-message held-roles-error">{error}</p>
  if (!held || !schema) return <p className="held-roles-message">Loading…</p>

  const typeName = (id) => schema.items.find((i) => i.id === id)?.name ?? id
  const groupName = (id) => groups.find((g) => g.id === id)?.name ?? id
  const how = (via) => (via.principalId === principal.id ? 'Directly' : `Through ${groupName(via.principalId)}`)

  // One row per role, however many ways it's held; by item type, then kind, then name.
  const rows = new Map()
  for (const h of held) {
    const row = rows.get(h.roleId) ?? { ...h, ways: [] }
    row.ways.push(how(h.via))
    rows.set(h.roleId, row)
  }
  const byType = Map.groupBy(
    [...rows.values()].sort(
      (a, b) =>
        typeName(a.itemTypeId).localeCompare(typeName(b.itemTypeId)) ||
        KIND_ORDER.indexOf(a.kind) - KIND_ORDER.indexOf(b.kind) ||
        a.name.localeCompare(b.name),
    ),
    (r) => r.itemTypeId,
  )

  return (
    <held-roles>
      {adminNote && <p className="held-roles-admin-note">{adminNote}</p>}
      {byType.size === 0 && <p className="held-roles-message">No roles.</p>}
      {byType.size > 0 && (
        // One table, so the columns line up across item types; each type's rows under its name.
        <table className="held-roles-table">
          {[...byType].map(([itemTypeId, roles]) => (
            <tbody key={itemTypeId} className="held-roles-type">
              <tr>
                <th colSpan={3}>
                  <h3>{typeName(itemTypeId)}</h3>
                </th>
              </tr>
              {roles.map((r) => (
                <tr key={r.roleId}>
                  <td>
                    <button
                      type="button"
                      className="held-roles-name"
                      onClick={() => onOpenRole({ itemTypeId, kind: r.kind, roleId: r.roleId })}
                    >
                      {r.name}
                    </button>
                  </td>
                  <td className="held-roles-kind">{KIND_LABELS[r.kind]}</td>
                  <td className="held-roles-how">{r.ways.sort((x, y) => x.localeCompare(y)).join(', ')}</td>
                </tr>
              ))}
            </tbody>
          ))}
        </table>
      )}
    </held-roles>
  )
}

export default HeldRolesTab
