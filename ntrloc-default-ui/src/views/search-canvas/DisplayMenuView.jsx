/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { toggled } from './displayChoice'

function Check({ checked, onChange, children, indent = false }) {
  return (
    <label className={indent ? 'display-option display-option-nested' : 'display-option'}>
      <input type="checkbox" checked={checked} onChange={onChange} />
      {children}
    </label>
  )
}

/** What each result shows, as a tree: the type's properties, then each link, with what to show of it nested under it. */
function DisplayMenuView({ options, display, onChange }) {
  const [open, setOpen] = useState(false)

  function setLink(name, change) {
    onChange({ ...display, links: { ...display.links, [name]: { ...display.links[name], ...change } } })
  }

  return (
    <display-menu>
      <button type="button" className="display-menu-button" onClick={() => setOpen((o) => !o)} aria-expanded={open}>
        Display <span aria-hidden="true">▾</span>
      </button>
      {open && (
        <display-menu-panel onPointerLeave={() => setOpen(false)}>
          <Check checked={display.image} onChange={() => onChange({ ...display, image: !display.image })}>
            image
          </Check>
          {options.properties.map((name) => (
            <Check key={name} checked={display.properties.has(name)} onChange={() => onChange({ ...display, properties: toggled(display.properties, name) })}>
              {name}
            </Check>
          ))}
          {options.links.map((link) => {
            const chosen = display.links[link.name]
            return (
              <display-menu-link key={link.name}>
                <Check checked={chosen.shown} onChange={() => setLink(link.name, { shown: !chosen.shown })}>
                  <strong>{link.name}</strong>
                </Check>
                {chosen.shown && (
                  <>
                    <Check indent checked={chosen.image} onChange={() => setLink(link.name, { image: !chosen.image })}>
                      image
                    </Check>
                    {link.linkProperties.map((name) => (
                      <Check
                        key={`link:${name}`}
                        indent
                        checked={chosen.linkProperties.has(name)}
                        onChange={() => setLink(link.name, { linkProperties: toggled(chosen.linkProperties, name) })}
                      >
                        {name} <span className="display-option-kind">(link)</span>
                      </Check>
                    ))}
                    {link.itemProperties.map((name) => (
                      <Check
                        key={`item:${name}`}
                        indent
                        checked={chosen.itemProperties.has(name)}
                        onChange={() => setLink(link.name, { itemProperties: toggled(chosen.itemProperties, name) })}
                      >
                        {name}
                      </Check>
                    ))}
                  </>
                )}
              </display-menu-link>
            )
          })}
        </display-menu-panel>
      )}
    </display-menu>
  )
}

export default DisplayMenuView
