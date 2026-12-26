# ntrloc-admin-ui/src/controls/switch

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## Switch.jsx

### `Switch.jsx#Switch`

An on/off toggle -- role="switch" + aria-checked, not a disguised checkbox input, so its state is
exposed to assistive tech as a toggle. data-on (not a className) drives the pure-CSS state, the
same boolean-attribute convention as CollapsiblePanel's data-collapsed. `name`, when given, is a
visible FieldLabel above the switch, the same as Input's; without it, `label` alone names it for
assistive tech. Not `editable`, it still shows its state but ignores clicks, drawn as an outline with a
filled thumb so it reads as a display rather than a broken control -- unlike `disabled`, it isn't greyed
out, since there's nothing wrong with the value, it just isn't open for editing. `lockedReason`, when
given, says why it can't change (shown as its tooltip) -- for a value fixed even in edit mode.
