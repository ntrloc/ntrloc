# ntrloc-admin-ui/src/controls/modal

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## ModalPopupView.jsx

### `ModalPopupView.jsx#ModalPopupView`

A generic modal confirmation dialog -- a message plus OK/Cancel, nothing domain-specific about
what's being confirmed. Cancel is focused by default (autoFocus flows through Button's own
{...rest} spread onto the native <button>, no ref needed): callers reach for this mainly to
confirm something destructive, so defaulting focus to the safe action means an accidental
Enter/Space keypress cancels rather than confirms. Backdrop click and Escape both count as
cancel too, matching PopoverButton's own click-outside-closes convention. Controlled, like every
other control here (open/message/onConfirm/onCancel all owned by the caller) -- no internal
open state of its own, unlike PopoverButton's popover, since a caller always needs to know the
outcome to act on it.
