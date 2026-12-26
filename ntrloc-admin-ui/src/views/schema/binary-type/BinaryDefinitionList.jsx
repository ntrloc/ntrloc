/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import '../trait/SchemaTraitsView.css'

/** The binary types or traits there are, to look at: declared in code, so there's nothing to add here. */
function BinaryDefinitionList({ definitions, noun, selectedId, onSelect }) {
  return (
    <schema-traits-view>
      {definitions.length === 0 && <p>{`No ${noun}s.`}</p>}
      <ul className="schema-traits-list">
        {definitions.map((d) => (
          <li key={d.id}>
            <button
              type="button"
              className="schema-traits-list-item"
              aria-current={d.id === selectedId || undefined}
              onClick={() => onSelect(d.id)}
            >
              {d.name}
            </button>
          </li>
        ))}
      </ul>
    </schema-traits-view>
  )
}

export default BinaryDefinitionList
