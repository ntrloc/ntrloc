/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { addAsBinary, fileLabel } from './binaryModel'
import BinarySlotView from './BinarySlotView'
import { BinaryTile } from './BinaryTileView'
import { heldLineId, viaOf } from './canvasModel'
import LinkBoxView from './LinkBoxView'
import { ExplodeButtons, outness, SectionName, SectionTypes } from './ExplodeButtonsView'

const NO_RIGHTS = { attach: false, detach: false, properties: [] }

/**
 * An item's binaries, one section per binary link the display shows: each held binary as a tile (clicked: onPreview)
 * under its link's own box (LinkBoxView), and those pending, to attach. binaryEdit, on an item node: the type (its
 * binary links' definitions), whether it's being edited, the item's rights per binary link (item.edit.binaryLinks),
 * the pending adds by binary link and the held binaries' pending changes by linkId, and what to do with a change. Editing,
 * a held binary's box edits its properties and detaches it (as the rights allow), and the binary link takes more while
 * there's room (BinarySlotView). onPullOut(binary, name): a held binary dragged out, to be a binary node of its own.
 * Each section says how many it holds and what they are (SectionTypes). sections, on an item node: every binary link it
 * holds through is a section, those not open folded, and opening one reads it (as LinkSections).
 */
export function BinarySections({ item, display, binaryEdit, onPreview, onPullOut, outLinks = new Set(), explode, sections }) {
  const chosen = display.binaryLinks ?? {}
  return Object.keys(chosen)
    .filter((name) => (sections ? chosen[name].shown || sections.counts.binary[name] > 0 : chosen[name].shown))
    .map((name) => {
      const isOpen = sections ? sections.isOpen('binary', name) : true
      const held = isOpen ? (item.binaries?.[name] ?? []) : []
      const count = held.length || sections?.counts.binary[name] || 0
      const definition = binaryEdit?.type?.binaryLinks?.[name]
      const rights = binaryEdit?.rights?.[name] ?? NO_RIGHTS
      const editing = Boolean(binaryEdit?.editing)
      const adds = binaryEdit?.adds?.[name] ?? []
      const changes = binaryEdit?.changes ?? {}
      if (count === 0 && adds.length === 0 && !(editing && rights.attach)) return null
      const kept = held.filter((h) => !changes[h.link.linkId]?.removed).length
      const room = definition?.max == null ? null : definition.max - kept - adds.length
      const fields = (definition?.properties ?? []).filter((p) => chosen[name].linkProperties.has(p.name) && rights.properties.includes(p.name))
      const via = viaOf('binary', name)
      const out = explode && held.length > 0 ? outness(held.map((h) => heldLineId(h.link.linkId)), outLinks, explode) : null
      const allOut = out !== null && !out.anyIn
      const folded = !isOpen || (explode ? explode.folds.folded(via, allOut) : false)
      const accepted = sections?.types('binary', name) ?? []
      const heldTypes = [...new Set(held.map((h) => h.binaryType).filter(Boolean))]
      // What the binary link accepts, open or folded, so it never changes on opening ("image", though what's held is "raster").
      const types = accepted.length > 0 ? accepted : heldTypes.length > 0 ? heldTypes : ['Binary']
      const toggle = () => {
        if (isOpen) return explode.folds.toggle(via, allOut)
        explode.folds.open(via)
        sections.open('binary', name)
      }
      return (
        <binary-section key={name} role="group" aria-label={name} data-folded={folded ? '' : undefined}>
          <result-tile-link-name>
            <SectionName name={name} count={count} folded={folded} onToggle={explode ? toggle : null} />
            {out && <ExplodeButtons what={name} {...out} onExpand={() => explode.onExpand(via)} onCollapse={() => explode.onCollapse(via)} />}
            <SectionTypes types={types} />
          </result-tile-link-name>
          {!folded && held.length === 0 && count > 0 && sections?.loading && <span className="section-loading">Loading…</span>}
          {!folded && (
            <binary-tiles>
              {held.map((h) => {
                const change = changes[h.link.linkId]
                const pulledOut = outLinks.has(heldLineId(h.link.linkId))
                return (
                  <binary-held key={h.link.linkId} data-removed={change?.removed ? '' : undefined} data-out={pulledOut ? '' : undefined}>
                    <LinkBoxView
                      names={[...chosen[name].linkProperties]}
                      defs={fields}
                      values={h.link.properties ?? {}}
                      change={change}
                      editing={editing}
                      label={name}
                      removable={rights.detach}
                      onValue={(property, value, original) => binaryEdit.onValue(name, h, property, value, original)}
                      onRemove={() => binaryEdit.onDetach(name, h)}
                      onRestore={() => binaryEdit.onKeep(h.link.linkId)}
                    />
                    <binary-tile
                      role="button"
                      tabIndex={0}
                      aria-label={`Preview ${name}: ${fileLabel(h)}`}
                      onClick={() => onPreview?.(h, name)}
                      draggable={onPullOut && !pulledOut ? 'true' : undefined}
                      onDragStart={(e) => {
                        if (!onPullOut || pulledOut) return
                        e.stopPropagation()
                        e.dataTransfer.setData('application/x-ntrloc-binary', h.binaryId)
                        e.dataTransfer.effectAllowed = 'copy'
                        onPullOut(h, name)
                      }}
                    >
                      <BinaryTile binary={h} label={name} />
                    </binary-tile>
                  </binary-held>
                )
              })}
              {!editing &&
                adds.map((add) => (
                  <binary-held key={add.key} data-pending="">
                    <binary-tile>
                      <BinaryTile binary={addAsBinary(add)} label={add.file?.name} />
                    </binary-tile>
                  </binary-held>
                ))}
            </binary-tiles>
          )}
          {!folded && editing && rights.attach && (
            <BinarySlotView
              name={name}
              link={definition}
              itemType={item.itemType}
              adds={adds}
              room={room}
              exclude={new Set([...held.map((h) => h.binaryId), ...adds.filter((a) => a.binary).map((a) => a.binary.binaryId)])}
              onAdd={(added) => binaryEdit.onAdd(name, added)}
              onRemove={(key) => binaryEdit.onRemoveAdd(name, key)}
              onValue={(key, path, value) => binaryEdit.onAddValue(name, key, path, value)}
            />
          )}
        </binary-section>
      )
    })
}
