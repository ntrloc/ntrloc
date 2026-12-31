/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchLinkedBinaries, fetchLinkedItems } from '../../global/delegate/ProjectionDelegate'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'

const PAGE = 20

/** A binary property's values, as the paths of what they hold (a nested object is a group). */
function pathsOf(values, prefix = '') {
  return Object.entries(values ?? {}).flatMap(([name, value]) => {
    const path = prefix ? `${prefix}.${name}` : name
    return value !== null && typeof value === 'object' && !Array.isArray(value) && !('value' in value) ? pathsOf(value, path) : [path]
  })
}

/**
 * A binary node: the items holding the binary, as far as the user may see (a page at a time: `more` while there are
 * others); the binaries linked to it, by each link its binary type has (schema), read through the path it was reached
 * by; both read again when the tab's workspace or whom it acts as changes. And the paths of its properties.
 */
export function useBinaryNodeViewModel(node, schema) {
  const [holders, setHolders] = useState([])
  const [total, setTotal] = useState(0)
  const [error, setError] = useState(null)
  const [linked, setLinked] = useState({})
  const { key, sandboxId } = useWorkspace()
  const names = Object.keys(schema?.binaryTypes?.find((t) => t.name === node.binary.binaryType)?.links ?? {})

  function load(offset) {
    fetchLinkedItems({ binaryId: node.binary.binaryId, offset, limit: PAGE }).then(
      (page) => {
        setHolders((all) => (offset === 0 ? page.items : [...all, ...page.items]))
        setTotal(page.totalCount)
        setError(null)
      },
      (e) => setError(e.message),
    )
  }

  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => load(0), [node.binary.binaryId, key])

  const namesKey = names.join(',')
  useEffect(() => {
    if (!node.path || names.length === 0) return
    fetchLinkedBinaries(node.path, node.binary.binaryId, names, sandboxId).then(setLinked, (e) => setError(e.message))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [node.binary.binaryId, namesKey, key])

  return {
    holders,
    total,
    more: holders.length < total,
    loadMore: () => load(holders.length),
    error,
    linked: names.filter((n) => (linked[n] ?? []).length > 0).map((n) => ({ name: n, links: linked[n] })),
    pathVia: (name) => ({ ...node.path, hops: [...node.path.hops, name] }),
    propertyPaths: pathsOf(node.binary.properties),
  }
}
