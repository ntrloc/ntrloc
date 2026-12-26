# ntrloc-admin-ui/src/controls/accordion

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## Accordion.css

### `Accordion.css`

 Each section is its own flex column (tab then, if active, its panel) so the active section's
flex-grow below can expand it to fill whatever vertical space this accordion itself has been
given -- inactive sections stay at flex-grow: 0, only as tall as their own tab (the default
min-height: auto stops them shrinking below that -- deliberately NOT given overflow: hidden here,
since that would void auto's content-based minimum per the flexbox spec and collapse an inactive
section to zero instead), so they collect at whichever end the active one isn't pushing them
toward. flex-basis/flex-shrink stay fixed across both states (only flex-grow itself changes)
specifically so the transition below has a single animatable number to interpolate -- toggling
the whole `flex` shorthand between "none" and "1" would jump between incompatible flex-basis
keywords (auto vs. 0%) with nothing to smoothly animate between them. The panel's own
overflow: auto (below) is what clips its reveal as the section grows -- no separate
height/opacity animation needed on the panel itself.

## Accordion.jsx

### `Accordion.jsx#Accordion`

A vertical accordion -- each section's label is always visible as a clickable tab; clicking one
makes it the active section, showing its own view directly beneath it and collapsing whichever
section was active before. Only ever one section open at a time -- distinct from
ItemPaneView's own CollapsibleSection, where every section expands/collapses independently.
Uncontrolled by default (own internal state, same convention as PopoverButton's open/closed state),
but accepts an optional activeKey/onActiveKeyChange pair for a consumer that needs to switch
sections itself -- e.g. SchemaView jumping to "Traits" when a trait link elsewhere is clicked.
Starts on the first section when uncontrolled, same "start expanded" precedent
CheckboxTree/CollapsibleSection already established, rather than starting fully closed.
