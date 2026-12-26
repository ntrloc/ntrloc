# ntrloc-admin-ui/src/global

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../README.md).

## log.js

### `log.js#LINE_BREAKS`

Positive logs of the steps behind a live schema update -- what was sent to the server, what came
back, what arrived over the event stream and what the schema model did about it -- so a browser
console (a failed UI test's captured one included) shows where that chain stopped. Plain strings
only, so they read the same wherever the console is captured. Line breaks are flattened so text
from the server (an error message, an event type) can't forge extra log lines.

## useUndoable.js

### `useUndoable.js#useUndoable`

A value with an undo history, for an editor's draft. Each change is a step to undo, except:
- change(fn, key): consecutive changes with the same key make one step (e.g. typing into a field);
- startGesture(): a drag's changes, made with its update(fn) as it goes, make one step when it
  end()s -- none, if it ended where it started.
Undoing then making a change drops what could have been redone.
