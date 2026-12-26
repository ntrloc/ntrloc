# ntrloc-admin-ui/src/controls/dialog

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## Dialog.jsx

### `Dialog.jsx#Dialog`

A modal dialog with a title, a body and a row of action buttons, for anything more than
ModalPopupView's yes/no confirmation. Escape counts as cancel; a click on the backdrop doesn't, so
a stray click can't throw away what's been typed into a form. The caller decides when it's shown
by rendering it or not, so each opening starts with fresh state. `size="medium"` is wider, for a
row of choices per item; `size="large"` fills most of the
window, for an editor rather than a form.
