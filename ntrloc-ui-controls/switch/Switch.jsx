/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import FieldLabel from '../field-label/FieldLabel'
import './Switch.css'

/**
 * An on/off switch (role="switch"). name: a label above it; otherwise label names it for assistive tech. Not editable,
 * it shows its state without taking clicks, not greyed out. lockedReason: why it can't change, as its tooltip.
 */
function Switch({ name, on, onChange, label = name, editable = true, disabled = false, lockedReason }) {
  const toggle = (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      aria-label={label}
      className="switch"
      data-on={on || undefined}
      data-readonly={editable ? undefined : true}
      aria-readonly={!editable}
      title={lockedReason}
      disabled={disabled}
      onClick={() => editable && onChange(!on)}
    >
      <span className="switch-thumb" />
    </button>
  )
  if (!name) return toggle
  return (
    <switch-control>
      <FieldLabel>{name}</FieldLabel>
      {toggle}
    </switch-control>
  )
}

export default Switch
