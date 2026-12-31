/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { BinarySections } from './BinarySectionsView'
import { ItemFacts } from './ItemFactsView'
import LinkBoxView from './LinkBoxView'
import { displayValue, labelOf, present, valueAt } from './propertyTree'
import { typeColor } from './typeColor'

/** An item's display image, through this server (the dev proxy included); nothing if it has none or it isn't an image. */
function DisplayImage({ item, className }) {
  const binary = item.displayBinary
  if (!binary?.mimeType?.startsWith('image/')) return null
  return <img className={className} src={new URL(binary.url, window.location.href).pathname} alt={item.displayLabel} loading="lazy" />
}

function Rows({ entries }) {
  return entries.map(([name, value]) => (
    <result-row key={name}>
      <span className="result-row-name">{name}</span>
      <span className="result-row-value">{displayValue(value)}</span>
    </result-row>
  ))
}

/** Values (nested: a group's under its name) at these paths, as rows: what ItemDetails shows of properties. */
export function ValueRows({ values, paths }) {
  const shown = paths.filter((p) => present(valueAt(values, p)))
  return shown.length > 0 ? (
    <result-rows>
      <PropertyRows values={values} paths={shown} />
    </result-rows>
  ) : null
}

/**
 * The values at these paths that have one, as rows; those in a group under its name, indented, a group within a group
 * again. paths come in the type's order, a group's together.
 */
function PropertyRows({ values, paths, prefix = '' }) {
  const here = paths.filter((p) => present(valueAt(values, p)))
  const rows = []
  const seen = new Set()
  for (const path of here) {
    const rest = prefix ? path.slice(prefix.length + 1) : path
    const [first, ...deeper] = rest.split('.')
    if (deeper.length === 0) {
      rows.push(<Rows key={path} entries={[[first, valueAt(values, path)]]} />)
      continue
    }
    const group = prefix ? `${prefix}.${first}` : first
    if (seen.has(group)) continue
    seen.add(group)
    rows.push(
      <result-group key={group}>
        <span className="result-group-name">{first}</span>
        <result-rows>
          <PropertyRows values={values} paths={here.filter((p) => p.startsWith(`${group}.`))} prefix={group} />
        </result-rows>
      </result-group>,
    )
  }
  return rows
}

/** Lets a tile be dragged out onto the canvas, without the tile it sits in being dragged instead. */
function pullable(itemId, onPullOut) {
  if (!onPullOut) return {}
  return {
    draggable: 'true',
    onDragStart: (e) => {
      e.stopPropagation()
      e.dataTransfer.setData('application/x-ntrloc-item', itemId)
      e.dataTransfer.effectAllowed = 'copy'
      onPullOut()
    },
  }
}

/**
 * An item's links chosen to show, each its linked items as mini-tiles; pullOut(linkedItem) drags one out. linkEdit, on
 * an item node: its type, its links' pending changes, whether it's being edited, and what to do with a change.
 */
function LinkSections({ item, links: chosenLinks, pullOut, linkEdit }) {
  const links = Object.entries(item.links ?? {}).filter(([name, list]) => chosenLinks[name]?.shown && list.length > 0)
  return links.map(([name, list]) => (
    <result-tile-link key={name}>
      <span className="result-row-name">{name}</span>
      <linked-tiles>
        {list.map((link) => (
          <LinkedTile
            key={link.linkId}
            link={link}
            name={name}
            chosen={chosenLinks[name]}
            onPullOut={pullOut && (() => pullOut(link.item))}
            linkEdit={linkEdit}
          />
        ))}
      </linked-tiles>
    </result-tile-link>
  ))
}

/**
 * A linked item as a small tile of its own (its type, its chosen properties or its label), under a box of what the link
 * itself says (LinkBoxView). Given the item in full and chosen.links, its own links nest inside it too.
 */
export function LinkedTile({ link, name, chosen, onPullOut, full, pullOutLinked, linkEdit }) {
  const itemRows = [...chosen.itemProperties].map((p) => [labelOf(p), valueAt(link.item.properties, p)]).filter(([, v]) => present(v))
  const change = linkEdit?.changes[link.linkId]
  return (
    <linked-link data-removed={change?.removed || linkEdit?.deletes?.[link.item.itemId] ? '' : undefined}>
      <LinkBoxView
        names={[...chosen.linkProperties]}
        defs={(linkEdit?.type?.links?.[name]?.properties ?? []).filter((p) => chosen.linkProperties.has(p.name))}
        values={link.properties ?? {}}
        change={change}
        editing={linkEdit?.editing}
        label={name}
        onValue={(property, value, original) => linkEdit.onValue(link, name, property, value, original)}
        onRemove={() => linkEdit.onRemove(link, name)}
        onRestore={() => linkEdit.onRestore(link.linkId)}
      />
      <LinkedTileBody link={link} chosen={chosen} itemRows={itemRows} onPullOut={onPullOut} full={full} pullOutLinked={pullOutLinked} />
    </linked-link>
  )
}

function LinkedTileBody({ link, chosen, itemRows, onPullOut, full, pullOutLinked }) {
  return (
    <linked-tile {...pullable(link.item.itemId, onPullOut)}>
      <result-tile-type style={{ background: typeColor(link.item.itemType) }}>{link.item.itemType}</result-tile-type>
      {chosen.image && <DisplayImage item={link.item} className="linked-tile-image" />}
      <linked-tile-body>
        {itemRows.length > 0 ? <Rows entries={itemRows} /> : <span className="linked-tile-label">{link.item.displayLabel}</span>}
        {full && chosen.links && <LinkSections item={full} links={chosen.links} pullOut={pullOutLinked} />}
      </linked-tile-body>
    </linked-tile>
  )
}

/**
 * One result: its type, its label, the properties chosen to show, and the items it's linked to through the links chosen.
 * Given onPullOut, it and each linked item can be dragged out onto the canvas: onPullOut(item) or onPullOut(item, true)
 * for a linked one, which came without links of its own.
 */
function ResultTileView({ item, display, onPullOut }) {
  return (
    <result-tile {...pullable(item.itemId, onPullOut && (() => onPullOut(item)))}>
      <result-tile-type style={{ background: typeColor(item.itemType) }}>{item.itemType}</result-tile-type>
      <result-tile-body>
        <ItemDetails
          item={item}
          display={display}
          title={<result-tile-title>{item.displayLabel}</result-tile-title>}
          pullOutLinked={onPullOut && ((linked) => onPullOut(linked, true))}
        />
      </result-tile-body>
    </result-tile>
  )
}

/**
 * What an item shows, without a frame of its own: its image, title (if given), the properties chosen to show, and its
 * links chosen to show as mini-tiles; pullOutLinked(linkedItem) drags a linked one out.
 */
export function ItemDetails({ item, display, title, pullOutLinked, linkEdit, binaryEdit, onPreview, onPullOutBinary, facts }) {
  const paths = [...display.properties].filter((p) => present(valueAt(item.properties, p)))
  return (
    <>
      {display.image && <DisplayImage item={item} className="result-tile-image" />}
      {title}
      {paths.length > 0 && (
        <result-rows>
          <PropertyRows values={item.properties} paths={paths} />
        </result-rows>
      )}
      <ItemFacts item={item} display={display} facts={facts} />
      <LinkSections item={item} links={display.links} pullOut={pullOutLinked} linkEdit={linkEdit} />
      <BinarySections item={item} display={display} binaryEdit={binaryEdit} onPreview={onPreview} onPullOut={onPullOutBinary} />
    </>
  )
}

export default ResultTileView
