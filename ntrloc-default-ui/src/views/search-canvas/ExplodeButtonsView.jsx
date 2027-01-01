/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import ChevronIcon from '@ntrloc/ui-controls/chevron-icon/ChevronIcon'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { useState } from 'react'
import { useTypeStyle } from './typeColor'

/**
 * Explode and collapse for some of an item node's links (what): expand while any of their items aren't on the canvas
 * yet, collapse while any are.
 */
export function ExplodeButtons({ what, anyIn, anyOut, onExpand, onCollapse }) {
  return (
    <explode-buttons>
      {anyIn && <IconButton icon="expand" label={`Expand ${what}`} onClick={onExpand} />}
      {anyOut && <IconButton icon="collapse" label={`Collapse ${what}`} onClick={onCollapse} />}
    </explode-buttons>
  )
}

/**
 * Of these line ids (a link's linkId, a held binary's heldLineId): whether any aren't on the canvas yet, and whether
 * the item node broke any out itself (explode.owned), so has something to collapse.
 */
export function outness(ids, outLinks, explode) {
  return { anyIn: ids.some((id) => !outLinks.has(id)), anyOut: ids.some((id) => explode.owned.has(id)) }
}

/**
 * Which of an item node's link sections are folded, by viaOf: each folds of itself once all its items are out on the
 * canvas, unless folded or opened by hand since.
 */
export function useFolds() {
  const [chosen, setChosen] = useState({})
  const folded = (via, allOut) => chosen[via] ?? allOut
  return {
    folded,
    toggle: (via, allOut) => setChosen((c) => ({ ...c, [via]: !folded(via, allOut) })),
    open: (via) => setChosen((c) => ({ ...c, [via]: false })),
  }
}

/** A section's name and how many it holds ("contributors (2)"); given onToggle, it folds or opens the section. */
export function SectionName({ name, count, folded, onToggle }) {
  const label = (
    <span className="result-row-name">
      {name}
      {count != null && <span className="section-count"> ({count})</span>}
    </span>
  )
  if (!onToggle) return label
  return (
    <button type="button" className="section-toggle" aria-expanded={!folded} onClick={onToggle}>
      <ChevronIcon expanded={!folded} />
      {label}
    </button>
  )
}

/** What a section's items are, as type chips in each type's colour: said once here rather than on every tile. */
export function SectionTypes({ types }) {
  const typeStyle = useTypeStyle()
  return (
    <section-types>
      {types.map((t) => (
        <span key={t} className="section-type" style={typeStyle(t)}>
          {t}
        </span>
      ))}
    </section-types>
  )
}
