/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import PropertyTree from '../search/itempane/PropertyTree'
import '../search/itempane/ItemPaneView.css'

function End({ role, node }) {
  return (
    <tr>
      <td className="inventory-link-end-name">{role}</td>
      <td>
        <span className="inventory-link-end-label">{node.displayLabel}</span>
        <span className="inventory-link-end-type">
          {node.kind === 'binary' ? (node.binary.mimeType ?? 'binary') : node.itemType}
        </span>
      </td>
    </tr>
  )
}

/**
 * A binary link on the canvas: an item's to a binary it holds, or one binary's to another (a keyframe, a rendition…),
 * with the name its from end gives it and its properties. Read-only.
 */
function BinaryLinkInspector({ link, from, to }) {
  const hasProperties = Object.keys(link.properties ?? {}).length > 0
  return (
    <item-pane-view>
      <table className="inventory-link-ends">
        <thead>
          <tr>
            <th>
              {from.displayLabel}&apos;s {link.fromName}
            </th>
          </tr>
        </thead>
        <tbody>
          <End node={from} />
          <End node={to} />
        </tbody>
      </table>
      <p className="inventory-inspector-note">
        {link.kind === 'item' ? 'An item holding a binary.' : 'A link the system made between two binaries.'}
      </p>
      {link.properties == null && (
        <p className="inventory-inspector-note">Expand the item's binary link to see its properties.</p>
      )}
      {link.properties != null &&
        (hasProperties ? (
          <PropertyTree properties={link.properties} />
        ) : (
          <p className="inventory-inspector-note">This link has no properties.</p>
        ))}
    </item-pane-view>
  )
}

export default BinaryLinkInspector
