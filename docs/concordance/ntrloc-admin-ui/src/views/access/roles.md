# ntrloc-admin-ui/src/views/access/roles

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## RolesDelegate.js

### `RolesDelegate.js`

References: docs/ntrloc-changesets-plan.md Phase 1, docs/ntrloc-conformance-discussion-notes.md §51

### `RolesDelegate.js#fetchRoleWarnings`

References: docs/ntrloc-roles-plan.md D.2

### `RolesDelegate.js#fetchUnseen`

References: docs/ntrloc-roles-plan.md D.1

## RolesView.jsx

### `RolesView.jsx#RolesContext`

References: docs/ntrloc-roles-plan.md C.3

### `RolesView.jsx#AvailableCell`

A role's properties: every property of the type, on where the role grants it -- `granted`, the ids of the
properties and property groups it includes (the draft's while editing). For a creator, required properties are
always on and can't be turned off (the schema implies them), and Selected shows a pre-fill; an editor must
include required properties like any other (nothing is implied for an edit) and has no pre-fills; a viewer
has neither available values nor pre-fills. A granted group grants everything inside it. While editing,
every other switch toggles (onToggle(id, on)), and a granted controlled-list property's Available values --
`available`, by property id -- can narrow (onAvailable(id, values)), and a creator's Selected values --
`selected`, by property id -- be chosen from them (onSelected(id, values)).
A controlled-list property's Available values: which of its list's values the role may choose from (`allowed`,
raw values -- the server's allowed values; none means any). While editing, a picker of the list's values,
shown by label.

### `RolesView.jsx#LinkBlock`

One link list of a role, as a block: its name, what it links to, its Categories (those the item at the other
end must carry, if any; a viewer has none) and the link's own switches, then its properties with a switch for
each of the link's that has properties -- and, for a controlled-list property a creator or editor grants, its
Available values beside it.

What the switches are depends on the kind. A viewer's View sees the link and the properties turned on. A
creator's Add creates the item with this link -- always on for a required link -- setting the properties
turned on, and a link's required properties always. An editor's Add adds links, setting the properties
turned on in its Add column (required ones always); Edit changes those in its Edit column on existing links
(only offered where the link has properties); Remove removes links. A property's switch can only be turned on
while its link's is on; a granted group grants everything inside it.

`grant` is what the role grants on this link list: { add, edit, remove, farCategories, properties, addProperties,
available, addAvailable } (farCategories a Set of category ids; properties and addProperties Sets of property
and group ids: `properties` a viewer's, a creator's, or an editor's Edit column, `addProperties` an editor's Add
column; available and addAvailable each column's available values by property id), or undefined for none.
While editing, onChange(grant) changes it, null taking it away.

### `RolesView.jsx#RoleWarnings`

References: docs/ntrloc-roles-plan.md D.2

### `RolesView.jsx#UnseenNotice`

References: docs/ntrloc-roles-plan.md D.1

## RolesViewModel.js

### `RolesViewModel.js#propertyTree`

The Roles tab's data: the roles -- live's, or in a sandbox, its changeset's (whose changes are its own) -- resolved
against the schema, the categories, and the users and groups, into what the screens read: item types with their
properties, property groups, link lists and binary link lists; assignees by id; and each role with what it includes, keyed by those
ids, and how the changeset changes it (`changed`). Roles change only in a changeset (docs/ntrloc-changesets-plan.md
Phase 1): with none, the screen reads live and asks for one before any change.

### `RolesViewModel.js#useRolesViewModel`
At `async function saveRole(`

Saves an edit to a role (RoleDetail's changeset), or creates a new one (a role with no id yet): its definition
first, sent whole as the server has it with the draft's name, description, categories and properties, then
who it's assigned to -- assigning those added, unassigning those removed. A refused definition stops there,
changing nothing; once it's saved, reloads either way, so a partial save still shows what landed. Returns
the role's id.
