/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchItem } from '../../global/delegate/ProjectionDelegate'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { defaultDisplay, displayOptions } from './displayChoice'

/**
 * A group of one link's items: what its tiles show (starting from what the expanded item showed of that link, with
 * none of the linked items' own links), and those items in full (`full`, by itemId), loaded the first time one of their
 * own links is chosen, since they came one hop deep without links of their own.
 */
export function useGroupNodeViewModel(node, schema) {
  const targetType = schema?.items.find((t) => t.name === node.links[0].item.itemType)
  const targetLinks = displayOptions(schema, targetType).links
  const [chosen, setChosen] = useState(() => ({
    ...node.chosen,
    links: Object.fromEntries(Object.entries(defaultDisplay(displayOptions(schema, targetType)).links).map(([name, c]) => [name, { ...c, shown: false }])),
  }))
  const [full, setFull] = useState(null)
  const { sandboxId, key } = useWorkspace()
  const wantsLinks = Object.values(chosen.links).some((c) => c.shown)

  useEffect(() => {
    if (!wantsLinks || full) return
    Promise.all(node.links.map((link) => fetchItem(link.item.itemType, link.item.itemId, sandboxId))).then(
      (items) => setFull(Object.fromEntries(items.filter(Boolean).map((item) => [item.itemId, item]))),
      () => setFull({}),
    )
  }, [wantsLinks, full, node.links, sandboxId, key])

  return { targetLinks, chosen, setChosen, full, loading: wantsLinks && !full }
}
