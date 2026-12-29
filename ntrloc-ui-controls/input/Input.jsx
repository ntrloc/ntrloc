/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import FieldLabel from '../field-label/FieldLabel'
import './Input.css'

/**
 * A labelled value: text when not editable, an input when editable. children replace the input while editing; value is
 * still what view mode shows.
 */
function Input({ name, editable = true, value, onChange, children, ...inputProps }) {
  return (
    <input-control>
      <FieldLabel>{name}</FieldLabel>
      {editable ? (
        children ?? <input className="input-control-field" value={value} onChange={onChange} {...inputProps} />
      ) : (
        <span className="input-control-value">{value}</span>
      )}
    </input-control>
  )
}

export default Input
