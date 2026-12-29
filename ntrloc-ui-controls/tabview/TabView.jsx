/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import ModifiedDot from '../modified-dot/ModifiedDot'
import { useTabViewModel } from './TabViewModel'
import './TabView.css'

/**
 * A row of tabs, showing one section's view at a time. indent: space before the first tab (10px). borderStyle: 'full'
 * or 'top'. contentPadding: the panel's padding (10px). sections: [{ key, label, view, padding?, mark? }], padding
 * overriding contentPadding while active, mark showing a change in the current draft.
 */
function TabView({ sections, activeKey: controlledActiveKey, onActiveKeyChange, indent = 10, borderStyle = 'full', contentPadding = 10 }) {
  const { activeKey, activeSection, selectTab } = useTabViewModel(sections, controlledActiveKey, onActiveKeyChange)
  const panelPadding = activeSection?.padding ?? contentPadding

  return (
    <tab-view>
      <tab-view-tabs role="tablist" style={{ paddingLeft: indent }}>
        {sections.map((section) => (
          <button
            key={section.key}
            type="button"
            role="tab"
            className="tab-view-tab"
            aria-selected={section.key === activeKey}
            onClick={() => selectTab(section.key)}
          >
            {section.label}
            {section.mark && <ModifiedDot kind={section.mark} />}
          </button>
        ))}
      </tab-view-tabs>
      <tab-view-panel role="tabpanel" data-border={borderStyle} style={{ padding: panelPadding }}>
        {activeSection?.view}
      </tab-view-panel>
    </tab-view>
  )
}

export default TabView
