/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import CheckboxTree from '@ntrloc/ui-controls/checkbox-tree/CheckboxTree'
import { displaySelection } from '../../search-canvas/displayTree'
import { typeStyleIn } from '../../search-canvas/typeColor'
import { useDisplaySettingsViewModel } from './DisplaySettingsViewModel'

/** How each item type shows: pick one from the list, then its colour and what its items show, in searches and nodes. */
function DisplaySettingsView({ schema, settings, onChange }) {
  const vm = useDisplaySettingsViewModel(schema, settings, onChange)
  return (
    <>
      <h4 className="settings-section-title">Display</h4>
      <p className="settings-section-note">How each item type shows: its colour, and what its items show to start with.</p>
      <display-settings>
        <ul className="display-settings-types" aria-label="Item types">
          {vm.types.map((t) => (
            <li key={t.name}>
              <button type="button" className="display-settings-type" aria-current={t.name === vm.picked?.name ? 'true' : undefined} onClick={() => vm.pick(t.name)}>
                <span className="display-settings-swatch" style={{ background: vm.colorOf(t.name) }} />
                {t.name}
              </button>
            </li>
          ))}
        </ul>
        {vm.picked && (
          <display-settings-detail data-type={vm.picked.name}>
            <span className="settings-type" style={typeStyleIn(settings, vm.picked.name)}>
              {vm.picked.name}
            </span>
            <display-settings-row>
              <span className="display-settings-label">Colour</span>
              <input type="color" className="type-color-custom" value={vm.color} onChange={(e) => vm.setColor(e.target.value)} aria-label="Colour" />
              <Button variant="ghost-secondary" onClick={() => vm.setColor(null)} disabled={!vm.colorChosen}>
                Automatic
              </Button>
            </display-settings-row>
            <display-settings-row>
              <span className="display-settings-label">Shows</span>
              <Button variant="ghost-secondary" onClick={() => vm.setShown(null)} disabled={!vm.shownChosen}>
                Default
              </Button>
            </display-settings-row>
            <display-settings-tree>
              <CheckboxTree
                key={vm.picked.name}
                nodes={vm.tree}
                selectedKeys={vm.shownKeys}
                onChange={vm.setShown}
                selection={displaySelection}
                defaultExpanded={(node) => node.cascade || vm.shownKeys.has(node.key)}
              />
            </display-settings-tree>
          </display-settings-detail>
        )}
      </display-settings>
    </>
  )
}

export default DisplaySettingsView
