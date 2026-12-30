/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'

/**
 * The ways out of what the pending change needs of an item, as the server offers them, each a button: link an existing
 * item through the link that's short (EXISTING), or delete this item (DELETE). Other kinds aren't offered here yet.
 */
export function WaysView({ ways, itemType, onLink, onDelete }) {
  const buttons = (ways ?? []).flatMap(({ link, ways: offered }) =>
    offered.flatMap((way) => {
      if (way.kind === 'EXISTING') return [{ key: `link:${link}`, label: `Link ${link}`, icon: 'plus', onClick: () => onLink(link) }]
      if (way.kind === 'DELETE') return [{ key: 'delete', label: `Delete this ${itemType}`, icon: 'trash', onClick: onDelete }]
      return []
    }),
  )
  const unique = [...new Map(buttons.map((b) => [b.key, b])).values()]
  if (unique.length === 0) return null
  return (
    <item-node-ways>
      {unique.map((b) => (
        <Button key={b.key} variant="ghost-secondary" icon={b.icon} onClick={b.onClick}>
          {b.label}
        </Button>
      ))}
    </item-node-ways>
  )
}
