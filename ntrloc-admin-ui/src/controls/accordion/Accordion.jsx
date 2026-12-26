/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import './Accordion.css'

/**
 * A vertical accordion: every section's tab always shows, and one section is open at a time. Uncontrolled, starting on
 * the first section, unless given activeKey and onActiveKeyChange.
 */
function Accordion({ sections, activeKey: controlledActiveKey, onActiveKeyChange }) {
  const [internalActiveKey, setInternalActiveKey] = useState(sections[0]?.key)
  const isControlled = controlledActiveKey !== undefined
  const activeKey = isControlled ? controlledActiveKey : internalActiveKey

  function selectKey(key) {
    if (!isControlled) setInternalActiveKey(key)
    onActiveKeyChange?.(key)
  }

  return (
    <accordion-view>
      {sections.map((section) => {
        const active = section.key === activeKey
        return (
          <accordion-section key={section.key} data-active={active || undefined}>
            <button
              type="button"
              className="accordion-tab"
              aria-expanded={active}
              onClick={() => selectKey(section.key)}
            >
              {section.label}
            </button>
            {active && <accordion-panel>{section.view}</accordion-panel>}
          </accordion-section>
        )
      })}
    </accordion-view>
  )
}

export default Accordion
