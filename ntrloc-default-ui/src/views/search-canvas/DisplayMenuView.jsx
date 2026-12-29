/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { toggled } from './displayChoice'

export function Check({ checked, onChange, children, indent = false }) {
  return (
    <label className={indent ? 'display-option display-option-nested' : 'display-option'}>
      <input type="checkbox" checked={checked} onChange={onChange} />
      {children}
    </label>
  )
}

/** The Display button and the panel of choices it opens. */
export function DisplayMenu({ children }) {
  const [open, setOpen] = useState(false)
  return (
    <display-menu>
      <button type="button" className="display-menu-button" onClick={() => setOpen((o) => !o)} aria-expanded={open}>
        Display <span aria-hidden="true">▾</span>
      </button>
      {open && <display-menu-panel onPointerLeave={() => setOpen(false)}>{children}</display-menu-panel>}
    </display-menu>
  )
}

/** What to show of the items reached through one link: their image, the link's own properties, their properties. */
export function LinkChoices({ option, chosen, onChange, indent = false }) {
  return (
    <>
      <Check indent={indent} checked={chosen.image} onChange={() => onChange({ image: !chosen.image })}>
        image
      </Check>
      {option.linkProperties.map((name) => (
        <Check
          key={`link:${name}`}
          indent={indent}
          checked={chosen.linkProperties.has(name)}
          onChange={() => onChange({ linkProperties: toggled(chosen.linkProperties, name) })}
        >
          {name} <span className="display-option-kind">(link)</span>
        </Check>
      ))}
      {option.itemProperties.map((name) => (
        <Check
          key={`item:${name}`}
          indent={indent}
          checked={chosen.itemProperties.has(name)}
          onChange={() => onChange({ itemProperties: toggled(chosen.itemProperties, name) })}
        >
          {name}
        </Check>
      ))}
    </>
  )
}

/** Each link, shown or not, with what to show of the items it reaches nested under it. */
export function LinkTree({ options, links, onChange }) {
  const setLink = (name, change) => onChange({ ...links, [name]: { ...links[name], ...change } })
  return options.map((link) => {
    const chosen = links[link.name]
    return (
      <display-menu-link key={link.name}>
        <Check checked={chosen.shown} onChange={() => setLink(link.name, { shown: !chosen.shown })}>
          <strong>{link.name}</strong>
        </Check>
        {chosen.shown && <LinkChoices indent option={link} chosen={chosen} onChange={(change) => setLink(link.name, change)} />}
      </display-menu-link>
    )
  })
}

/** What each result shows, as a tree: the type's properties, then each link, with what to show of it nested under it. */
function DisplayMenuView({ options, display, onChange }) {
  return (
    <DisplayMenu>
      <Check checked={display.image} onChange={() => onChange({ ...display, image: !display.image })}>
        image
      </Check>
      {options.properties.map((name) => (
        <Check key={name} checked={display.properties.has(name)} onChange={() => onChange({ ...display, properties: toggled(display.properties, name) })}>
          {name}
        </Check>
      ))}
      <LinkTree options={options.links} links={display.links} onChange={(links) => onChange({ ...display, links })} />
    </DisplayMenu>
  )
}

export default DisplayMenuView
