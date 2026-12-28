/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { typeColor } from './typeColor'

const present = ([, v]) => v !== null && v !== undefined && v !== ''

/** An item's display image, through this server (the dev proxy included); nothing if it has none or it isn't an image. */
function DisplayImage({ item, className }) {
  const binary = item.displayBinary
  if (!binary?.mimeType?.startsWith('image/')) return null
  return <img className={className} src={new URL(binary.url, window.location.href).pathname} alt={item.displayLabel} loading="lazy" />
}

function Rows({ entries, link = false }) {
  return entries.map(([name, value]) => (
    <result-row key={name} data-link={link ? '' : undefined}>
      <span className="result-row-name">{name}</span>
      <span className="result-row-value">{String(value)}</span>
    </result-row>
  ))
}

/** A linked item as a small tile of its own: its type, its chosen properties (or its label), and what the link says. */
function LinkedTile({ link, chosen }) {
  const itemRows = Object.entries(link.item.properties ?? {}).filter(([p]) => chosen.itemProperties.has(p)).filter(present)
  const linkRows = Object.entries(link.properties ?? {}).filter(([p]) => chosen.linkProperties.has(p)).filter(present)
  return (
    <linked-tile>
      <result-tile-type style={{ background: typeColor(link.item.itemType) }}>{link.item.itemType}</result-tile-type>
      {chosen.image && <DisplayImage item={link.item} className="linked-tile-image" />}
      <linked-tile-body>
        {itemRows.length > 0 ? <Rows entries={itemRows} /> : <span className="linked-tile-label">{link.item.displayLabel}</span>}
        <Rows entries={linkRows} link />
      </linked-tile-body>
    </linked-tile>
  )
}

/** One result: its type, its label, the properties chosen to show, and the items it's linked to through the links chosen. */
function ResultTileView({ item, display }) {
  const properties = Object.entries(item.properties).filter(([name]) => display.properties.has(name)).filter(present)
  const links = Object.entries(item.links ?? {}).filter(([name, list]) => display.links[name]?.shown && list.length > 0)
  return (
    <result-tile>
      <result-tile-type style={{ background: typeColor(item.itemType) }}>{item.itemType}</result-tile-type>
      <result-tile-body>
        {display.image && <DisplayImage item={item} className="result-tile-image" />}
        <result-tile-title>{item.displayLabel}</result-tile-title>
        {properties.length > 0 && (
          <result-rows>
            <Rows entries={properties} />
          </result-rows>
        )}
        {links.map(([name, list]) => (
          <result-tile-link key={name}>
            <span className="result-row-name">{name}</span>
            <linked-tiles>
              {list.map((link) => (
                <LinkedTile key={link.linkId} link={link} chosen={display.links[name]} />
              ))}
            </linked-tiles>
          </result-tile-link>
        ))}
      </result-tile-body>
    </result-tile>
  )
}

export default ResultTileView
