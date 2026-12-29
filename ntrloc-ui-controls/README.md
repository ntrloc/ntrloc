# @ntrloc/ui-controls

React controls shared by ntrloc's UIs, so that every UI looks and behaves the same: buttons, inputs, selects,
switches, pagers, popovers, checkbox trees and the rest. Each control is a folder; import it by subpath:

```js
import Select from '@ntrloc/ui-controls/select/Select'
```

The UIs in this repository depend on it as a local package (`"@ntrloc/ui-controls": "file:../ntrloc-ui-controls"`)
and compile it from source with their own build. A UI elsewhere can use the same imports once the package is
published or taken from git. The controls import nothing but React and each other.

## Design tokens

The controls are styled through CSS custom properties that the UI using them defines on `:root`. Each UI picks its
own values, but every one of these must be defined:

| Token | Used for |
|---|---|
| `--bg` | Control and panel backgrounds |
| `--bg-sidebar` | Collapsible panel background |
| `--border`, `--border-light` | Borders and dividers |
| `--code-bg` | Tab borders' base colour |
| `--text`, `--text-h` | Body text; headings, labels and hovered text |
| `--primary`, `--primary-bg` | Primary actions and the selected state |
| `--secondary`, `--secondary-bg` | Secondary actions |
| `--danger`, `--danger-bg` | Destructive actions |
| `--shadow` | Popover and modal shadows |

Tokens the controls define for themselves (`--btn-padding`, `--tab-border`, `--diagram-*` and so on) can be
overridden the same way.
