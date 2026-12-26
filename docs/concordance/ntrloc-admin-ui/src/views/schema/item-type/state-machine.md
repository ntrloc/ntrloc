# ntrloc-admin-ui/src/views/schema/item-type/state-machine

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## StateMachineEditorViewModel.js

### `StateMachineEditorViewModel.js#useStateMachineEditorViewModel`

Editing a machine: its name and description; its states and transitions -- adding, deleting,
naming and describing them, and moving a transition's ends to other states; and arranging its
diagram -- dragging states, and the segments and ends of transitions. All of it is a draft (see
stateMachineDraft) until it's saved, with each change a step to undo (Cmd/Ctrl+Z) or redo
(Cmd/Ctrl+Shift+Z, or Ctrl+Y). onClose closes the editor, after a save or without one. Pressing a
state or a transition selects it, shows it in the inspector, and starts dragging it.

## StateMachineShapes.jsx

### `StateMachineShapes.jsx#StateMachineShapes`

A machine's states and transitions, laid out by layoutStateMachine, inside a DiagramCanvas (with
the sm-diagram class, for its colors). With the pointer-down handlers, states, transition segments
and transition ends can be dragged. selection: { kind: 'state' | 'transition', id }, drawn
highlighted -- a selected transition last, so it's on top. targetStateId: the state a dragged
transition end is on, highlighted too. invalidIds: states and transitions marked as having a
problem.

While editing, `editing` has the selected things' buttons: stateButtons(state) (where a state's add
and delete buttons go, null for one it hasn't), onAddPointerDown(event, stateId, point),
onDeleteState(stateId) and onDeleteTransition(transitionId).

## stateMachineDiagram.js

### `stateMachineDiagram.js#layoutStateMachine`

The whole drawing of a machine: each state's box (rects), each transition's route, and the bounds
of it all. positions: Map<state id, { x, y }> (a box's top-left corner) for states that have been
placed; edgeLayouts: Map<transition id, line layout> (see orthogonalRoutes) for shaped lines.
endpoints: Map<transition id, { from?, to? }>, transitions drawn between other states than the
machine says -- moved in the editor, or one end loose on one of extraRects (boxes drawn by no one,
e.g. a point under the pointer).

## stateMachineDraft.js

### `stateMachineDraft.js#initialDraft`

Everything the state machine editor has changed, as one value, so each change is a step to undo.
Every function here returns a new draft, leaving the one it's given alone.

- name, description: the machine's own.
- positions, edgeLayouts: the diagram (see layoutStateMachine).
- edits: states' and transitions' names and descriptions (see stateMachineEdits).
- newStates, newTransitions: added, under refIds (new-state-N, new-transition-N) until saving
  creates them. A new transition is { id, fromId, toStateId, name, ... }.
- endpoints: transitions moved to other states, Map<transition id, { from?, to? }>, only where they
  differ from what's saved (or, for a new one, from where it was drawn).
- deletedIds: saved states and transitions deleted.
- nextRef: the number for the next refId.
