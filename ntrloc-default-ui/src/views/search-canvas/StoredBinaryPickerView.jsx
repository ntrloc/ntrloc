/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import { useEffect, useState } from 'react'
import { fetchAttachableBinaries } from '../../global/delegate/ProjectionDelegate'
import { BinaryTile } from './BinaryTileView'

const PAGE = 20

/** The stored binaries offered, a page at a time, newest first, leaving out those already there (exclude: binaryIds). */
function StoredBinaries({ itemType, binaryLink, exclude, onPick }) {
  const [found, setFound] = useState([])
  const [more, setMore] = useState(false)
  const [error, setError] = useState(null)

  function load(offset) {
    fetchAttachableBinaries({ itemTypeName: itemType, binaryLink, offset, limit: PAGE }).then(
      (page) => {
        setFound((all) => (offset === 0 ? page.binaries : [...all, ...page.binaries]))
        setMore(page.more)
      },
      (e) => setError(e.message),
    )
  }

  // Once, when opened.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => load(0), [])

  const offered = found.filter((b) => !exclude.has(b.binaryId))
  return (
    <stored-binaries role="listbox" aria-label={`Stored binaries for ${binaryLink}`}>
      {error && <p className="change-reason">{error}</p>}
      {offered.map((binary) => (
        <button key={binary.binaryId} type="button" role="option" aria-selected="false" className="stored-binary" onClick={() => onPick(binary)}>
          <BinaryTile binary={binary} />
        </button>
      ))}
      {!error && offered.length === 0 && !more && <p className="binary-slot-hint">Nothing stored to attach.</p>}
      {more && (
        <Button variant="ghost-secondary" onClick={() => load(found.length)}>
          More
        </Button>
      )}
    </stored-binaries>
  )
}

/** "Choose stored…": the binaries the user could attach through this binary link, one picked to attach. */
export function StoredBinaryPicker({ itemType, binaryLink, exclude, onPick }) {
  return (
    <PopoverButton summary="Choose stored…" portal>
      {({ close }) => (
        <StoredBinaries
          itemType={itemType}
          binaryLink={binaryLink}
          exclude={exclude}
          onPick={(binary) => {
            onPick(binary)
            close()
          }}
        />
      )}
    </PopoverButton>
  )
}
