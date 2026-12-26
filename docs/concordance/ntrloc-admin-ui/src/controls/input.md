# ntrloc-admin-ui/src/controls/input

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## Input.jsx

### `Input.jsx#Input`

A labeled scalar control: `name` is always shown as a small heading above the value, `editable`
switches the value itself between plain text (view mode) and an actual input (edit mode) -- see
Input.css for why that's an underline, not a boxed field, the one visual difference between the
two states. `children`, used only while editable, lets a caller swap in something other than the
default text <input> (e.g. a checkbox for a BOOLEAN property) while still getting the same name
label and the same plain-text view-mode display for free -- `value` still controls what that
view-mode text reads even when a caller overrides the editing control itself.
