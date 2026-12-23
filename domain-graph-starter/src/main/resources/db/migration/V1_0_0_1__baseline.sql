--
-- SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
-- SPDX-License-Identifier: Apache-2.0
--

-- Baseline: a faithful transcription of every table/index previously created ad hoc by the
-- *Initializer @PostConstruct classes (SchemaInitializer, RegisterInitializer, SecurityInitializer,
-- AuthorizationInitializer, BinaryInitializer, LedgerInitializer, ProcessGroupInitializer,
-- ProcessPersistenceInitializer, DecisionPersistenceInitializer -- all now deleted, Flyway owns
-- this DDL from here on). Statement order follows the FK dependency graph, not source-file order.
--
-- security_user.email is folded directly into its CREATE TABLE (SecurityInitializer used to patch
-- it on via a separate ALTER TABLE ... ADD COLUMN IF NOT EXISTS, evidence of the exact problem
-- Flyway now replaces -- this baseline represents current target shape, not that history).
--
-- 2026-09-19: this file is now the *single* consolidated baseline. The eighteen incremental
-- migrations that used to follow it (V1_0_1_1 .. V1_0_2_7) were folded in -- nothing needed an
-- upgrade path, the database is recreated from scratch -- and the schema itself was reworked at
-- the same time: object properties are gone (PropertyType.OBJECT no longer exists), replaced by
-- schema_property_group, and every property/group now has exactly one parent, expressed as parent
-- columns with a CHECK, instead of the four ownership/nesting join tables (schema_item_property,
-- schema_trait_property, schema_link_property, schema_property_property). See
-- docs/ntrloc-dynamic-properties-design-notes.md sections 4 and 5. Flyway stays wired in for
-- future migrations; the history lives in git.

-- === schema_* (SchemaInitializer) ===

-- supertype_id: a nullable, self-referencing supertype forms a single-parent tree; abstract blocks
-- direct instantiation of a type meant only to be extended. No cascade on supertype_id --
-- re-parenting/deleting a supertype is a live, read-tolerant schema edit handled at the
-- application layer (SchemaMutationValidation), not something the DB should enforce via cascade.
--
-- display_label_pattern: an optional SpEL pattern (evaluated against the item's own properties at
-- projection time) computing a human-readable displayLabel for every projected instance. Null means
-- "no pattern of this type's own" -- inherited from the nearest supertype that defines one,
-- resolved at projection time (RegisterPartitionManager), not baked in here.
CREATE TABLE schema_item (
    id                         UUID PRIMARY KEY DEFAULT uuidv7(),
    name                       TEXT NOT NULL,
    description                TEXT,
    supertype_id               UUID REFERENCES schema_item(id),
    abstract                   BOOLEAN NOT NULL DEFAULT FALSE,
    display_label_pattern      TEXT,
    -- The binary link (the type's own, or inherited; holding at most one binary) whose binary represents an item of this
    -- type visually -- a cover's image -- as display_label_pattern does in words. Null: none, or the nearest supertype's.
    -- Set with SET_DISPLAY_BINARY; projections return its binary as displayBinary.
    display_binary_perspective_id UUID,
    removal_id                 UUID
);
CREATE UNIQUE INDEX schema_item_name ON schema_item (name) WHERE removal_id IS NULL;

CREATE TABLE schema_trait (
    id          UUID PRIMARY KEY DEFAULT uuidv7(),
    name        TEXT NOT NULL,
    description TEXT,
    removal_id  UUID
);
CREATE UNIQUE INDEX schema_trait_name ON schema_trait (name) WHERE removal_id IS NULL;

CREATE TABLE schema_item_item_link (
    id         UUID PRIMARY KEY DEFAULT uuidv7(),
    removal_id UUID
);

-- Item–binary links (docs/ntrloc-binary-space-plan.md §5.3): a peer of properties and item links, sharing nothing with
-- item links. A link type is only an id. Its one perspective is the item end, on an item type or trait (entity_id):
-- the item's name for the binary, how many binaries the item may hold through it, and the binary type or trait it
-- accepts (accepts_id, in schema_binary_type or schema_binary_trait; null for any binary). The binary end is generic.
CREATE TABLE schema_item_binary_link (
    id         UUID PRIMARY KEY DEFAULT uuidv7(),
    removal_id UUID
);

CREATE TABLE schema_item_binary_link_perspective (
    id                  UUID PRIMARY KEY DEFAULT uuidv7(),
    entity_id           UUID NOT NULL,
    link_definition_id  UUID NOT NULL REFERENCES schema_item_binary_link(id) ON DELETE CASCADE,
    name                TEXT NOT NULL,
    description         TEXT,
    minimum_cardinality INT NOT NULL CHECK (minimum_cardinality >= 0),
    maximum_cardinality INT CHECK (maximum_cardinality IS NULL OR maximum_cardinality >= minimum_cardinality),
    accepts_id          UUID,
    removal_id          UUID
);
CREATE INDEX schema_item_binary_link_perspective_entity_idx ON schema_item_binary_link_perspective (entity_id);

CREATE TABLE schema_controlled_list (
    id         UUID PRIMARY KEY DEFAULT uuidv7(),
    name       TEXT NOT NULL,
    value_type TEXT NOT NULL,
    removal_id UUID
);

-- A property group is purely structural: it carries a name and a place in the tree (paths, name
-- scoping), never a value, never a grant -- nothing can reference it from category_grant_property.
-- It replaces what used to be an OBJECT-typed schema_property row. Exactly one parent: an item
-- type, a trait, a link type, or another group. Sibling-name uniqueness (across properties and
-- groups, which live in separate tables) is enforced in the application (SchemaMutationValidation),
-- not here -- a DB constraint can't span two tables.
CREATE TABLE schema_property_group (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    name            TEXT NOT NULL,
    description     TEXT,
    parent_item_id  UUID REFERENCES schema_item(id)  ON DELETE CASCADE,
    parent_trait_id UUID REFERENCES schema_trait(id) ON DELETE CASCADE,
    parent_link_id  UUID REFERENCES schema_item_item_link(id)  ON DELETE CASCADE,
    parent_binary_link_id UUID REFERENCES schema_item_binary_link(id) ON DELETE CASCADE,
    parent_group_id UUID REFERENCES schema_property_group(id) ON DELETE CASCADE,
    removal_id      UUID,
    CHECK (num_nonnulls(parent_item_id, parent_trait_id, parent_link_id, parent_binary_link_id, parent_group_id) = 1)
);
CREATE INDEX schema_property_group_binary_link_idx ON schema_property_group (parent_binary_link_id) WHERE parent_binary_link_id IS NOT NULL;
CREATE INDEX schema_property_group_item_idx  ON schema_property_group (parent_item_id)  WHERE parent_item_id  IS NOT NULL;
CREATE INDEX schema_property_group_trait_idx ON schema_property_group (parent_trait_id) WHERE parent_trait_id IS NOT NULL;
CREATE INDEX schema_property_group_link_idx  ON schema_property_group (parent_link_id)  WHERE parent_link_id  IS NOT NULL;
CREATE INDEX schema_property_group_group_idx ON schema_property_group (parent_group_id) WHERE parent_group_id IS NOT NULL;

-- A property is a leaf that carries a value -- the only thing a grant can target. Names are not
-- globally unique, only among siblings under the same parent (application-enforced, see above): two
-- different types legitimately have their own distinct property row (different id) that happens to
-- share a name, e.g. Product.name and Contributor.name. Exactly one parent, same shape as groups.
--
-- facetable is an explicit admin declaration, not inferred purely from type/cardinality/
-- controlled-list: a data model carrying 50+ controlled-list-backed fields would otherwise have
-- every one of them auto-treated as facetable (and computed by default whenever a caller passes an
-- empty facets list). The structural rule (SINGLE cardinality, and either STRING with a controlled
-- list or BOOLEAN) still gates *eligibility*; this column is the separate, admin-controlled opt-in.
CREATE TABLE schema_property (
    id                 UUID PRIMARY KEY DEFAULT uuidv7(),
    name               TEXT NOT NULL,
    description        TEXT,
    type               TEXT NOT NULL,
    cardinality        TEXT NOT NULL,
    usage              TEXT NOT NULL,
    controlled_list_id UUID REFERENCES schema_controlled_list(id) ON DELETE SET NULL,
    facetable          BOOLEAN NOT NULL DEFAULT FALSE,
    parent_item_id     UUID REFERENCES schema_item(id)  ON DELETE CASCADE,
    parent_trait_id    UUID REFERENCES schema_trait(id) ON DELETE CASCADE,
    parent_link_id     UUID REFERENCES schema_item_item_link(id)  ON DELETE CASCADE,
    parent_binary_link_id UUID REFERENCES schema_item_binary_link(id) ON DELETE CASCADE,
    parent_group_id    UUID REFERENCES schema_property_group(id) ON DELETE CASCADE,
    removal_id         UUID,
    CHECK (num_nonnulls(parent_item_id, parent_trait_id, parent_link_id, parent_binary_link_id, parent_group_id) = 1)
);
CREATE INDEX schema_property_binary_link_idx ON schema_property (parent_binary_link_id) WHERE parent_binary_link_id IS NOT NULL;
-- "Which properties use this controlled list" runs on every admin-schema rebuild, and the FK's
-- ON DELETE SET NULL scans this column when a list is deleted.
CREATE INDEX schema_property_controlled_list_id_idx ON schema_property (controlled_list_id);
CREATE INDEX schema_property_item_idx  ON schema_property (parent_item_id)  WHERE parent_item_id  IS NOT NULL;
CREATE INDEX schema_property_trait_idx ON schema_property (parent_trait_id) WHERE parent_trait_id IS NOT NULL;
CREATE INDEX schema_property_link_idx  ON schema_property (parent_link_id)  WHERE parent_link_id  IS NOT NULL;
CREATE INDEX schema_property_group_idx ON schema_property (parent_group_id) WHERE parent_group_id IS NOT NULL;

CREATE TABLE schema_item_trait (
    item_id  UUID NOT NULL REFERENCES schema_item(id) ON DELETE CASCADE,
    trait_id UUID NOT NULL REFERENCES schema_trait(id) ON DELETE CASCADE,
    PRIMARY KEY (item_id, trait_id)
);

-- A state machine is a named, independently-identified entity so multiple can exist per item type
-- (e.g. a Product might have both an "ISBN Approval" and a "Fulfillment" machine) -- states/
-- transitions hang off the machine, not directly off the item.
CREATE TABLE schema_state_machine (
    id                 UUID PRIMARY KEY DEFAULT uuidv7(),
    item_definition_id UUID NOT NULL REFERENCES schema_item(id) ON DELETE CASCADE,
    name               TEXT NOT NULL,
    description        TEXT,
    -- How its diagram is drawn: where its states sit and how its transitions run, as the editor saved
    -- them. Never read by anything that runs the machine.
    layout             JSONB,
    removal_id         UUID
);
CREATE UNIQUE INDEX schema_state_machine_name ON schema_state_machine (item_definition_id, name) WHERE removal_id IS NULL;

-- Every machine owns exactly one START and one END state (kind = 'START' / 'END'), created with the
-- machine and undeletable. NORMAL states are the user-defined ones. START has at most one outgoing
-- transition (to a NORMAL state, no guard); END has no outgoing transitions. Pseudostate rows carry
-- a sentinel name ('__start__' / '__end__'); the editor renders them by kind, not name.
CREATE TABLE schema_state (
    id                        UUID PRIMARY KEY DEFAULT uuidv7(),
    state_machine_id          UUID NOT NULL REFERENCES schema_state_machine(id) ON DELETE CASCADE,
    name                      TEXT NOT NULL,
    description               TEXT,
    kind                      TEXT NOT NULL DEFAULT 'NORMAL' CHECK (kind IN ('NORMAL', 'START', 'END')),
    entry_process_id          TEXT,
    exit_process_id           TEXT,
    removal_id                UUID
);
CREATE UNIQUE INDEX schema_state_name ON schema_state (state_machine_id, name) WHERE removal_id IS NULL;

CREATE TABLE schema_state_transition (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    from_state_id   UUID NOT NULL REFERENCES schema_state(id) ON DELETE CASCADE,
    to_state_id     UUID NOT NULL REFERENCES schema_state(id) ON DELETE CASCADE,
    name            TEXT NOT NULL,
    description     TEXT,
    process_id      TEXT,
    guard_condition JSONB,
    removal_id      UUID
);
CREATE UNIQUE INDEX schema_state_transition_ends ON schema_state_transition (from_state_id, to_state_id) WHERE removal_id IS NULL;

-- entity_id has no FK constraint here -- it's deliberately polymorphic, holding either a
-- schema_item.id or a schema_trait.id (the two tables share no common parent to reference now that
-- schema_entity is gone; see SchemaManager.applyMutations' validation of this value against both
-- tables at write time, the only place that constraint can be enforced).
--
-- No UNIQUE(entity_id, link_definition_id): it made same-type/same-trait self-links (e.g. Person
-- "mother of" Person) impossible -- see SchemaMutationValidation.requireConsistentPerspectiveTarget
-- for the guardrail that replaced it. A link has two perspectives (what each side calls it), or one when
-- both sides call it the same: a symmetric link (Product's relatedProducts), whose single perspective the
-- items at both ends share (LinkMutationApplier).
CREATE TABLE schema_item_item_link_perspective (
    id                  UUID PRIMARY KEY DEFAULT uuidv7(),
    entity_id           UUID NOT NULL,
    link_definition_id  UUID NOT NULL REFERENCES schema_item_item_link(id) ON DELETE CASCADE,
    name                TEXT NOT NULL,
    description         TEXT,
    minimum_cardinality INT NOT NULL CHECK (minimum_cardinality >= 0),
    maximum_cardinality INT CHECK (maximum_cardinality IS NULL OR maximum_cardinality >= minimum_cardinality),
    -- Going-forward limits (docs/ntrloc-schema-evolution-plan.md decision 20): the minimum binds new items only, the
    -- maximum only stops links being added. Each opens a transition.
    minimum_on_create     BOOLEAN NOT NULL DEFAULT false,
    maximum_going_forward BOOLEAN NOT NULL DEFAULT false,
    removal_id            UUID
);

-- The schema revision (docs/ntrloc-schema-evolution-plan.md step 1.2): one per applied batch of schema changes, UTC
-- milliseconds, strictly increasing (the later of now and the last one plus a millisecond, under a lock). Every
-- request is interpreted in one. The schema starts at one.
CREATE TABLE schema_revision (
    revision BIGINT PRIMARY KEY,
    made_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO schema_revision (revision) VALUES ((extract(epoch FROM clock_timestamp()) * 1000)::bigint);

-- Structural revisions (docs/ntrloc-schema-evolution-plan.md step 2.1): for each item type, trait and link type (step
-- 4.1), revisions 1, 2, 3, ..., each a complete copy of its property definitions (inherited ones included) as items
-- and links are judged by them. A
-- new revision is made only by a change that could leave existing items not conforming; any other change updates the
-- latest revision's copy in place. schema_revision: the schema revision that made it (or last updated its copy).
CREATE TABLE schema_structural_revision (
    item_type_id    UUID REFERENCES schema_item (id) ON DELETE CASCADE,
    trait_id        UUID REFERENCES schema_trait (id) ON DELETE CASCADE,
    link_type_id    UUID REFERENCES schema_item_item_link (id) ON DELETE CASCADE,
    revision        INT NOT NULL,
    schema_revision BIGINT NOT NULL REFERENCES schema_revision (revision),
    properties      JSONB NOT NULL,
    CHECK (num_nonnulls(item_type_id, trait_id, link_type_id) = 1),
    UNIQUE (item_type_id, revision),
    UNIQUE (trait_id, revision),
    UNIQUE (link_type_id, revision)
);

-- Cardinality revisions (docs/ntrloc-schema-evolution-plan.md step 4.3, decision 23): for each perspective, revisions
-- 1, 2, 3, ..., each its minimum and maximum (NULL: no limit) as an item's link count there is judged by them. A
-- raised minimum or a lowered maximum makes the next; any other change updates the latest in place. A perspective a
-- trait or supertype declares has one set, shared by every type that has it.
CREATE TABLE schema_cardinality_revision (
    perspective_id  UUID   NOT NULL REFERENCES schema_item_item_link_perspective (id) ON DELETE CASCADE,
    revision        INT    NOT NULL,
    schema_revision BIGINT NOT NULL REFERENCES schema_revision (revision),
    min_cardinality INT    NOT NULL,
    max_cardinality INT,
    min_on_create     BOOLEAN NOT NULL DEFAULT false,
    max_going_forward BOOLEAN NOT NULL DEFAULT false,
    PRIMARY KEY (perspective_id, revision)
);

-- Open transitions (docs/ntrloc-schema-evolution-plan.md steps 3.4, 4.5): a property set required on create (heading
-- for required) or deprecated (heading for removal), or a perspective's minimum on create or maximum going forward
-- (heading for all items), and since when. Kept with the schema; ends when the setting does.
CREATE TABLE schema_transition (
    id             UUID PRIMARY KEY DEFAULT uuidv7(),
    property_id    UUID REFERENCES schema_property (id) ON DELETE CASCADE,
    perspective_id UUID REFERENCES schema_item_item_link_perspective (id) ON DELETE CASCADE,
    kind           TEXT        NOT NULL,
    opened_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (num_nonnulls(property_id, perspective_id) = 1),
    UNIQUE NULLS NOT DISTINCT (property_id, perspective_id, kind)
);

-- Removal and restore (docs/ntrloc-schema-evolution-plan.md decisions 44, 47, 48): nothing is deleted from the schema.
-- A removal sets removal_id on the element and on everything that goes with it (one removal), and appends one entry
-- per element here; a restore appends again. An element's current status is its latest entry (removal_id on its row
-- mirrors it). Never pruned. Ids are never reused, since the rows stay.
CREATE TABLE schema_element_status (
    seq             BIGSERIAL PRIMARY KEY,
    kind            TEXT        NOT NULL,
    element_id      UUID        NOT NULL,
    status          TEXT        NOT NULL CHECK (status IN ('REMOVED', 'RESTORED')),
    removal_id      UUID        NOT NULL,
    at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_id        UUID,
    actor_name      TEXT,
    schema_revision BIGINT      NOT NULL REFERENCES schema_revision (revision)
);
CREATE INDEX schema_element_status_element_idx ON schema_element_status (element_id, seq);
CREATE INDEX schema_element_status_removal_idx ON schema_element_status (removal_id);

-- === security_* (SecurityInitializer) ===

-- is_admin lives here (not on security_local_credentials) because it's an identity attribute
-- independent of how the principal authenticated -- an admin should bypass category authorization
-- the same way whether they logged in locally, via LDAP, or OAuth, per the
-- design doc's "admins bypass all policy" principle.
--
-- email is the user's unique identifier (case-insensitive, via the index below; the stored value
-- keeps whatever case it was entered with). Anything that references a user stores
-- security_user.id, never the email.
-- Every secret ntrloc keeps in its own database (SecretStore), encrypted with the server's graph.security.secret.key,
-- which lives outside the database. Each has exactly one owner, which holds its id and removes it in the same
-- transaction as itself.
CREATE TABLE secret (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    value_encrypted TEXT NOT NULL,
    set_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE security_user (
    id           UUID PRIMARY KEY DEFAULT uuidv7(),
    display_name TEXT NOT NULL,
    email        TEXT NOT NULL,
    is_admin BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX security_user_email_lower_idx ON security_user (lower(email));

-- Groups form a tree: every group has exactly one parent except the root, "everyone", which the system
-- creates (DefaultUserGroupInitializer). The partial unique index allows only one group without a
-- parent; cycles are refused by UserStore.setParent. A group's members get its grants and those of
-- every group above it. Changes to groups and memberships are recorded in config_change_log, which is
-- also how a changeset tells that a group it depends on has changed (docs/ntrloc-system-model-notes.md §13.3).
-- The name check can be deferred to commit, so applying a changeset can swap names or reuse a deleted
-- group's name (ChangesetUserService.applyGroupChanges).
CREATE TABLE security_user_group (
    id        UUID PRIMARY KEY DEFAULT uuidv7(),
    name      TEXT NOT NULL,
    parent_id UUID REFERENCES security_user_group(id),
    CONSTRAINT security_user_group_name_key UNIQUE (name) DEFERRABLE INITIALLY IMMEDIATE,
    CHECK (parent_id <> id)
);
CREATE UNIQUE INDEX security_user_group_one_root_idx ON security_user_group ((parent_id IS NULL)) WHERE parent_id IS NULL;
CREATE INDEX security_user_group_parent_idx ON security_user_group (parent_id);

CREATE TABLE security_user_group_member (
    user_id  UUID NOT NULL REFERENCES security_user(id)  ON DELETE CASCADE,
    group_id UUID NOT NULL REFERENCES security_user_group(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, group_id)
);

-- Local logins look the user up by security_user.email; this table holds only the credentials.
CREATE TABLE security_local_credentials (
    user_id       UUID PRIMARY KEY REFERENCES security_user(id) ON DELETE CASCADE,
    password_hash TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    active        BOOLEAN NOT NULL DEFAULT TRUE
);

-- Only the SHA-256 hash of the token is ever stored -- the raw token is shown exactly once, at
-- creation. Revocation is a hard delete, not a flag.
CREATE TABLE security_personal_access_token (
    id         UUID PRIMARY KEY DEFAULT uuidv7(),
    user_id    UUID NOT NULL REFERENCES security_user(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    name       TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ
);

-- The one LDAP directory ntrloc signs people in against, edited in the admin UI. A single row (id
-- is always TRUE); no row means LDAP has never been configured, which reads as disabled. version
-- goes up on every save, so each node can tell its cached directory connection is stale with one
-- cheap read per login -- no cluster message needed. The bind password is a secret (SecretStore).
CREATE TABLE security_ldap_config (
    id                      BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (id),
    enabled                 BOOLEAN NOT NULL,
    url                     TEXT NOT NULL,
    base_dn                 TEXT NOT NULL,
    bind_dn                 TEXT NOT NULL,
    bind_password_secret_id UUID REFERENCES secret(id),
    user_search_base        TEXT NOT NULL,
    user_search_filter      TEXT NOT NULL,
    email_attribute         TEXT NOT NULL,
    display_name_attribute  TEXT NOT NULL,
    version                 BIGINT NOT NULL DEFAULT 1,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by              UUID REFERENCES security_user(id) ON DELETE SET NULL
);

-- The OpenID Connect providers people can sign in with, edited in the admin UI. registration_id is
-- part of the redirect URI registered at the provider (/login/oauth2/code/{registration_id}), so
-- it never changes once created. Confidential clients only: the client secret is required, and
-- a secret (SecretStore). version goes up on every save, so each node knows to
-- rebuild its cached client registration (see security_ldap_config).
CREATE TABLE security_oidc_provider (
    id                      UUID PRIMARY KEY DEFAULT uuidv7(),
    registration_id         TEXT NOT NULL UNIQUE,
    display_name            TEXT NOT NULL,
    issuer_uri              TEXT NOT NULL,
    client_id               TEXT NOT NULL,
    client_secret_id        UUID NOT NULL REFERENCES secret(id),
    scopes                  TEXT NOT NULL,
    enabled                 BOOLEAN NOT NULL,
    version                 BIGINT NOT NULL DEFAULT 1,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by              UUID REFERENCES security_user(id) ON DELETE SET NULL
);

-- The SAML identity providers people can sign in with, edited in the admin UI. registration_id is
-- part of ntrloc's own URLs registered at the IdP (entity ID / metadata, assertion consumer
-- service), so it never changes once created. email_attribute blank means the NameID is the email.
-- version as for security_oidc_provider; key changes (below) bump it too.
CREATE TABLE security_saml_provider (
    id                     UUID PRIMARY KEY DEFAULT uuidv7(),
    registration_id        TEXT NOT NULL UNIQUE,
    display_name           TEXT NOT NULL,
    metadata_uri           TEXT NOT NULL,
    email_attribute        TEXT NOT NULL,
    display_name_attribute TEXT NOT NULL,
    enabled                BOOLEAN NOT NULL,
    version                BIGINT NOT NULL DEFAULT 1,
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_by             UUID REFERENCES security_user(id) ON DELETE SET NULL
);

-- ntrloc's own key pairs for a SAML provider, generated or uploaded: the private key a secret
-- (SecretStore), the certificate (PEM) published in ntrloc's metadata. At most one per role:
-- ACTIVE signs and decrypts; NEXT is published ahead of a rotation and already decrypts; RETIRING
-- is the previous ACTIVE, kept only to decrypt what the IdP still encrypts to it.
CREATE TABLE security_saml_provider_key (
    provider_id           UUID NOT NULL REFERENCES security_saml_provider(id) ON DELETE CASCADE,
    role                  TEXT NOT NULL CHECK (role IN ('ACTIVE', 'NEXT', 'RETIRING')),
    private_key_secret_id UUID NOT NULL REFERENCES secret(id),
    certificate           TEXT NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (provider_id, role)
);

-- === authorization_* (AuthorizationInitializer) ===

-- A category's scope answers two questions only: which item instances is it eligible to be assigned
-- to, and which properties/transitions may a grant under it reference. It conveys no permission on
-- its own -- this is a pure eligibility constraint on the category's definition.
--
-- scope_id is deliberately unconstrained (no FK) -- it references schema_item.id, schema_trait.id,
-- or schema_item_item_link_perspective.id depending on scope_kind, and Postgres can't express a
-- polymorphic FK across three possible target tables on one column. Same precedent as
-- schema_item_item_link_perspective.entity_id: validated only at the application layer.
CREATE TABLE authorization_category (
    id          UUID PRIMARY KEY DEFAULT uuidv7(),
    name        TEXT NOT NULL UNIQUE,
    description TEXT,
    scope_kind  TEXT NOT NULL CHECK (scope_kind IN ('ITEM_TYPE', 'TRAIT', 'LINK_PERSPECTIVE')),
    scope_id    UUID NOT NULL
);

-- A category decision pipeline, bound one-to-one with the item type it evaluates against -- enforced
-- by the unique index below, not just a convention. No name column: a pipeline is identified by its
-- item type, the same way a state machine or a trait is, never by an admin-chosen label. The
-- pipeline graph itself (signals, predicates, carrier blocks, routes) is stored opaquely as JSONB --
-- it's org.ntrloc.graph.access's own object model, serialized via its sealed-interface Jackson
-- annotations, not something this schema needs to understand structurally. Replaces
-- authorization_category_rule's role for the pipeline model (see PipelineCategoryDecisionService, the
-- successor to the retired CategoryRuleEvaluationService/StateCategoryDecisionService).
CREATE TABLE category_decision_pipeline (
    id            UUID PRIMARY KEY DEFAULT uuidv7(),
    item_type_id  UUID NOT NULL REFERENCES schema_item(id) ON DELETE CASCADE,
    pipeline      JSONB NOT NULL,
    -- The pipeline's own diagram (org.ntrloc.graph.access.PipelineLayout) -- see that class's own
    -- comment for why this is a separate column, not folded into `pipeline` itself. Never read by
    -- anything that evaluates a pipeline (PipelineSource/PipelineEvaluator), only by the admin
    -- editor.
    layout        JSONB NOT NULL DEFAULT '{"positions":{}}'::jsonb
);
CREATE UNIQUE INDEX idx_category_decision_pipeline_item_type ON category_decision_pipeline(item_type_id);

-- A pipeline's watch set (org.ntrloc.graph.access.WatchDerivation), computed once when the
-- pipeline is created/updated and persisted here -- never recomputed at mutation time. fact_id is
-- a property, link perspective, or state machine id (whichever this pipeline's own signal graph
-- actually references); it's deliberately not FK-constrained to any one of those three tables,
-- same reasoning as authorization_category.scope_id's polymorphic reference. Lets
-- PipelineCategoryDecisionService ask "which pipelines for this item type care about what just
-- changed" as a single indexed EXISTS lookup instead of walking every bound pipeline's graph on
-- every mutation.
CREATE TABLE category_decision_pipeline_watch (
    pipeline_id UUID NOT NULL REFERENCES category_decision_pipeline(id) ON DELETE CASCADE,
    fact_id     UUID NOT NULL,
    PRIMARY KEY (pipeline_id, fact_id)
);
CREATE INDEX idx_category_decision_pipeline_watch_fact ON category_decision_pipeline_watch(fact_id);

-- Category Assignment Rules: a rule binds one item type to one deployed DMN decision. The decision's
-- output declares which category name(s) should apply -- no category_id column here, since a rule isn't
-- statically restricted to one category; safety for removal comes from ledger provenance at
-- evaluation time (see CategoryRuleEvaluationService). decision_key is a Flowable DMN decision key,
-- not a foreign key -- decisions are deployed/versioned independently via /api/admin/dmn.
-- One category_grant per (category, principal) pair, plus one child table per object kind a grant can
-- reference. Whether an object kind needs its own join table depends on whether it has real
-- multiplicity for a given grant: item-level verbs (view/delete the item that carries the category)
-- are strictly 1:1, so they're flat columns here; properties, link perspectives, link properties,
-- and transitions are all genuinely one-to-many per grant, so each gets a child table.
-- Compiled from roles (docs/ntrloc-roles-plan.md A.3): role_id is the role this grant came from; nothing is
-- granted directly (A.4). Its foreign key is added below, after the role tables.
CREATE TABLE category_grant (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    role_id         UUID NOT NULL,
    category_id     UUID NOT NULL REFERENCES authorization_category(id) ON DELETE CASCADE,
    principal_type  TEXT NOT NULL CHECK (principal_type IN ('USER', 'USER_GROUP')),
    principal_id    UUID NOT NULL,
    item_can_read   BOOLEAN NOT NULL DEFAULT FALSE,
    item_can_delete BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (role_id, category_id, principal_type, principal_id)
);

-- Only leaf properties are ever grantable (property groups have no table a grant could reference).
CREATE TABLE category_grant_property (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    property_id     UUID NOT NULL REFERENCES schema_property(id) ON DELETE CASCADE,
    can_read        BOOLEAN NOT NULL DEFAULT FALSE,
    can_write       BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (category_grant_id, property_id)
);

-- perspective_id resolves unambiguously to one link definition, so link:create/read/delete
-- permission -- and, symmetrically, which link instances are even visible -- is anchored to the
-- *source* item's own category via a named perspective (categories only ever apply to items).
CREATE TABLE category_grant_item_item_link_perspective (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    perspective_id  UUID NOT NULL REFERENCES schema_item_item_link_perspective(id) ON DELETE CASCADE,
    can_create      BOOLEAN NOT NULL DEFAULT FALSE,
    can_read        BOOLEAN NOT NULL DEFAULT FALSE,
    can_delete      BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (category_grant_id, perspective_id)
);

-- A link's own properties, same shape as category_grant_property.
CREATE TABLE category_grant_item_item_link_property (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    property_id     UUID NOT NULL REFERENCES schema_property(id) ON DELETE CASCADE,
    can_read        BOOLEAN NOT NULL DEFAULT FALSE,
    can_write       BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (category_grant_id, property_id)
);

-- Item–binary links' grants, as item links' are: create (attach), read and delete (detach) through a binary link's
-- perspective, anchored to the item's own categories; and its properties' read and write.
CREATE TABLE category_grant_item_binary_link_perspective (
    id                UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    perspective_id    UUID NOT NULL REFERENCES schema_item_binary_link_perspective(id) ON DELETE CASCADE,
    can_create        BOOLEAN NOT NULL DEFAULT FALSE,
    can_read          BOOLEAN NOT NULL DEFAULT FALSE,
    can_delete        BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (category_grant_id, perspective_id)
);

CREATE TABLE category_grant_item_binary_link_property (
    id                UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    property_id       UUID NOT NULL REFERENCES schema_property(id) ON DELETE CASCADE,
    can_read          BOOLEAN NOT NULL DEFAULT FALSE,
    can_write         BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (category_grant_id, property_id)
);

-- Plain existence join -- execute is a single boolean-shaped verb, so presence of the row is the
-- grant.
CREATE TABLE category_grant_transition (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    transition_id   UUID NOT NULL REFERENCES schema_state_transition(id) ON DELETE CASCADE,
    UNIQUE (category_grant_id, transition_id)
);

-- state-machine:start -- who may begin an item's participation in a state machine, mirroring
-- category_grant_transition (execute). Plain existence join.
CREATE TABLE category_grant_state_machine_start (
    id               UUID PRIMARY KEY DEFAULT uuidv7(),
    category_grant_id  UUID NOT NULL REFERENCES category_grant(id) ON DELETE CASCADE,
    state_machine_id UUID NOT NULL REFERENCES schema_state_machine(id) ON DELETE CASCADE,
    UNIQUE (category_grant_id, state_machine_id)
);

-- === authorization_role* (docs/ntrloc-roles-plan.md A.1) ===
-- Roles are what admins author; grants are compiled from them. One item type per role. The kind decides
-- what a row means (viewer: read; editor: write; creator: may set), so one shape serves all three; the
-- per-kind rules are RoleService's, not the database's. Deleting the item type takes its roles with it; anything
-- else a role names (category, property, group, link list, transition, state machine) can't be removed while it
-- does -- RoleService refuses the change with reasons, and these deferred keys catch whatever it misses at commit.
CREATE TABLE authorization_role (
    id           UUID PRIMARY KEY DEFAULT uuidv7(),
    item_type_id UUID NOT NULL REFERENCES schema_item(id) ON DELETE CASCADE,
    name         TEXT NOT NULL,
    description  TEXT,
    kind         TEXT NOT NULL CHECK (kind IN ('VIEWER', 'EDITOR', 'CREATOR')),
    can_delete   BOOLEAN NOT NULL DEFAULT FALSE CHECK (NOT can_delete OR kind = 'EDITOR'),
    UNIQUE (item_type_id, name)
);

-- The role's categories (viewer and editor roles): items carrying any of these categories.
CREATE TABLE authorization_role_category (
    role_id   UUID NOT NULL REFERENCES authorization_role(id) ON DELETE CASCADE,
    category_id UUID NOT NULL REFERENCES authorization_category(id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY (role_id, category_id)
);

-- A link list (this type's perspective) the role includes. can_add/can_edit/can_remove are the editor's, each
-- separate; a creator role has a row for each link it permits, required links included, so their far
-- categories have a place.
CREATE TABLE authorization_role_item_item_link (
    id             UUID PRIMARY KEY DEFAULT uuidv7(),
    role_id        UUID NOT NULL REFERENCES authorization_role(id) ON DELETE CASCADE,
    perspective_id UUID NOT NULL REFERENCES schema_item_item_link_perspective(id) DEFERRABLE INITIALLY DEFERRED,
    can_add        BOOLEAN NOT NULL DEFAULT FALSE,
    can_edit       BOOLEAN NOT NULL DEFAULT FALSE,
    can_remove     BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (role_id, perspective_id)
);

-- The categories the item at the other end of an included link list must carry (any of them).
CREATE TABLE authorization_role_item_item_link_category (
    role_link_id UUID NOT NULL REFERENCES authorization_role_item_item_link(id) ON DELETE CASCADE,
    category_id    UUID NOT NULL REFERENCES authorization_category(id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY (role_link_id, category_id)
);

-- A binary link (its item end's perspective) the role includes, apart from its item links (docs/ntrloc-binary-space-plan.md
-- §5.3). can_add/can_edit/can_remove are the editor's, as for item links; binaries have no categories, so there are none
-- to name for the far end.
CREATE TABLE authorization_role_item_binary_link (
    id             UUID PRIMARY KEY DEFAULT uuidv7(),
    role_id        UUID NOT NULL REFERENCES authorization_role(id) ON DELETE CASCADE,
    perspective_id UUID NOT NULL REFERENCES schema_item_binary_link_perspective(id) DEFERRABLE INITIALLY DEFERRED,
    can_add        BOOLEAN NOT NULL DEFAULT FALSE,
    can_edit       BOOLEAN NOT NULL DEFAULT FALSE,
    can_remove     BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (role_id, perspective_id)
);

-- A property or property group the role includes: on the item (role_id), on an included item link (role_link_id) or
-- on an included binary link (role_binary_link_id).
-- An editor's link property with on_add is one it sets when adding a link; the others it changes on existing
-- links (can_edit). A viewer's and a creator's are all on_add = FALSE. prefill is the creator's suggested value,
-- as JSON.
CREATE TABLE authorization_role_property (
    id                UUID PRIMARY KEY DEFAULT uuidv7(),
    role_id           UUID REFERENCES authorization_role(id) ON DELETE CASCADE,
    role_link_id      UUID REFERENCES authorization_role_item_item_link(id) ON DELETE CASCADE,
    role_binary_link_id UUID REFERENCES authorization_role_item_binary_link(id) ON DELETE CASCADE,
    on_add            BOOLEAN NOT NULL DEFAULT FALSE,
    property_id       UUID REFERENCES schema_property(id) DEFERRABLE INITIALLY DEFERRED,
    property_group_id UUID REFERENCES schema_property_group(id) DEFERRABLE INITIALLY DEFERRED,
    prefill           JSONB,
    CHECK (num_nonnulls(role_id, role_link_id, role_binary_link_id) = 1),
    CHECK (num_nonnulls(property_id, property_group_id) = 1),
    CHECK (NOT on_add OR role_id IS NULL)
);
CREATE INDEX authorization_role_property_role_idx ON authorization_role_property (role_id) WHERE role_id IS NOT NULL;
CREATE INDEX authorization_role_property_link_idx ON authorization_role_property (role_link_id) WHERE role_link_id IS NOT NULL;
CREATE INDEX authorization_role_property_binary_link_idx ON authorization_role_property (role_binary_link_id)
    WHERE role_binary_link_id IS NOT NULL;

-- Allowed values of a controlled-list property. No foreign key: each list has its own value table, and a
-- value's identity is the value itself; RoleService validates them.
CREATE TABLE authorization_role_allowed_value (
    role_property_id UUID NOT NULL REFERENCES authorization_role_property(id) ON DELETE CASCADE,
    value            TEXT NOT NULL,
    PRIMARY KEY (role_property_id, value)
);

CREATE TABLE authorization_role_transition (
    role_id       UUID NOT NULL REFERENCES authorization_role(id) ON DELETE CASCADE,
    transition_id UUID NOT NULL REFERENCES schema_state_transition(id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY (role_id, transition_id)
);

CREATE TABLE authorization_role_state_machine_start (
    role_id          UUID NOT NULL REFERENCES authorization_role(id) ON DELETE CASCADE,
    state_machine_id UUID NOT NULL REFERENCES schema_state_machine(id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY (role_id, state_machine_id)
);

-- Who holds the role: a user or a group (whose members hold it).
CREATE TABLE authorization_role_assignment (
    role_id        UUID NOT NULL REFERENCES authorization_role(id) ON DELETE CASCADE,
    principal_type TEXT NOT NULL CHECK (principal_type IN ('USER', 'USER_GROUP')),
    principal_id   UUID NOT NULL,
    PRIMARY KEY (role_id, principal_type, principal_id)
);
CREATE INDEX authorization_role_assignment_principal_idx ON authorization_role_assignment (principal_type, principal_id);

ALTER TABLE category_grant ADD CONSTRAINT category_grant_role_fk
    FOREIGN KEY (role_id) REFERENCES authorization_role(id) ON DELETE CASCADE;

-- === process_group* (ProcessGroupInitializer) ===
-- Deliberately separate from security_user_group: a process-assignment group (who can pick up a User
-- Task) is a different concept from a permission group (what a set of users can do to schema/graph
-- data) even though both are "a group of users" -- coincidentally similar shape, unrelated
-- lifecycle and ownership.

CREATE TABLE process_group (
    id   UUID PRIMARY KEY DEFAULT uuidv7(),
    name TEXT NOT NULL UNIQUE
);

-- user_id references security_user directly -- individual identity is shared app-wide, it's
-- specifically the grouping mechanism that's kept separate from security_user_group.
CREATE TABLE process_group_member (
    group_id UUID NOT NULL REFERENCES process_group(id) ON DELETE CASCADE,
    user_id  UUID NOT NULL REFERENCES security_user(id) ON DELETE CASCADE,
    PRIMARY KEY (group_id, user_id)
);

-- === register_* (RegisterInitializer) ===
-- The shared, non-per-type register tables. Per-item-type/per-link-type tables
-- (register_item_<uuid>/register_link_<uuid>) remain created reactively by
-- RegisterPartitionManager in response to SchemaChangeEvent -- not part of this baseline, since
-- their names/count depend on runtime admin actions, not compile-time knowledge.

-- created_date/created_by/updated_date/updated_by describe the ITEM this row represents, not the
-- row itself: created_date/created_by are set once (from the ledger entry that first created this
-- item) and carried forward unchanged across every later update's wholesale row replacement (see
-- RegisterPartitionManager.stageItemChange). updated_date/updated_by are NULL until the item is
-- actually updated for the first time -- an item that has only ever been created has no
-- "updated", not an updated equal to its own creation. Once set, they take the exact values of
-- whichever ledger entry's own created_date/created_by most recently caused a committed change.
-- No DEFAULT NOW() on created_date: the app always supplies an explicit value (see
-- LedgerRegisterCoordinatorImpl.prepare), so provenance never silently depends on the DB's own
-- clock.
CREATE TABLE register_item (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    item_id         UUID NOT NULL,
    item_type_id    UUID NOT NULL REFERENCES schema_item(id),
    state           TEXT NOT NULL,
    transaction_id  UUID,
    commit_id       UUID,
    created_date    TIMESTAMPTZ NOT NULL,
    created_by      UUID NOT NULL REFERENCES security_user(id),
    updated_date    TIMESTAMPTZ,
    updated_by      UUID REFERENCES security_user(id)
);

-- Same created_date/created_by/updated_date/updated_by semantics as register_item above, describing
-- the LINK this row represents.
CREATE TABLE register_item_item_link (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    link_id             UUID NOT NULL,
    link_definition_id  UUID NOT NULL REFERENCES schema_item_item_link(id),
    state               TEXT NOT NULL,
    transaction_id      UUID,
    commit_id           UUID,
    created_date        TIMESTAMPTZ NOT NULL,
    created_by          UUID NOT NULL REFERENCES security_user(id),
    updated_date        TIMESTAMPTZ,
    updated_by          UUID REFERENCES security_user(id)
);
CREATE INDEX register_link_link_id_idx ON register_item_item_link (link_id);

-- Instance-level category assignment (item -> category). Categories only ever apply to items, never to
-- links. A join table, not a column on register_item: those rows aren't updated in place
-- (commitItem() stages a whole new row per mutation), so a join table gets the same one-line FK
-- repoint register_item_item_link_perspective already uses on commit.
CREATE TABLE register_item_category (
    id               UUID PRIMARY KEY DEFAULT uuidv7(),
    register_item_id UUID NOT NULL REFERENCES register_item(id) ON DELETE CASCADE,
    category_id        UUID NOT NULL REFERENCES authorization_category(id) ON DELETE CASCADE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (register_item_id, category_id)
);
CREATE INDEX idx_register_item_category_category ON register_item_category(category_id);

CREATE TABLE register_item_item_link_perspective (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    register_link_id    UUID NOT NULL REFERENCES register_item_item_link(id) ON DELETE CASCADE,
    perspective_id      UUID NOT NULL REFERENCES schema_item_item_link_perspective(id),
    register_item_id    UUID NOT NULL REFERENCES register_item(id)
);

-- Items are looked up by their id (a page's binaries and categories, staging, commits), whatever their type.
CREATE INDEX register_item_item_idx ON register_item (item_id);

-- A pass walks its type's items in item id order.
CREATE INDEX register_item_type_item_idx ON register_item (item_type_id, item_id) WHERE state = 'COMMITTED';

-- The conformance register (docs/ntrloc-schema-evolution-plan.md decisions 13, 23): each item's current structural
-- revision, its cardinality revision per perspective (perspective id to revision; a perspective missing hasn't been
-- judged yet), and the schema revision they were judged against. Written as writes post, and by promotion.
CREATE TABLE register_item_conformance (
    item_id             UUID PRIMARY KEY,
    item_type_id        UUID   NOT NULL,
    structural_revision INT    NOT NULL,
    cardinality         JSONB  NOT NULL DEFAULT '{}',
    judged_at           BIGINT NOT NULL REFERENCES schema_revision (revision)
);

CREATE INDEX register_item_conformance_type_revision ON register_item_conformance (item_type_id, structural_revision);

-- The link conformance register (docs/ntrloc-schema-evolution-plan.md decision 24): each link's revision -- the newest
-- revision of its link type its property values meet -- and the schema revision that was judged against. Kept as
-- items' is: written when a link create or property write posts, and by promotion.
CREATE TABLE register_item_item_link_conformance (
    link_id      UUID PRIMARY KEY,
    link_type_id UUID   NOT NULL,
    revision     INT    NOT NULL,
    judged_at    BIGINT NOT NULL REFERENCES schema_revision (revision)
);

CREATE INDEX register_link_conformance_type_revision ON register_item_item_link_conformance (link_type_id, revision);

-- What's in use across the whole inventory (docs/ntrloc-schema-evolution-plan.md step 5.3, decisions 29, 32), per item
-- type or link type: the structural revisions some item or link is at, and the latest; each property's cardinalities
-- in those revisions (property id to its cardinalities, e.g. ["SINGLE", "SET"]); the deprecated properties some item or link still holds.
-- Kept by InUse after the writes, promotions and schema changes that can change it.
CREATE TABLE register_in_use (
    owner_id        UUID   PRIMARY KEY,
    revisions       INT[]  NOT NULL,
    cardinalities   JSONB  NOT NULL,
    deprecated_held UUID[] NOT NULL
);

-- Items withheld from users: there, but not yet to be seen (docs/ntrloc-operational-problems-design.md §3.7). An item
-- arriving from a peer is withheld until all of it has arrived, so nobody sees a video without its renditions; searches
-- and others' links leave it out, as if it hadn't arrived. Writes are unaffected: what's still arriving is applied to
-- it. why: what it's waiting for ('arriving'). One row per item (its business id), deleted when it's shown.
CREATE TABLE register_item_withheld (
    item_id UUID PRIMARY KEY,
    why     TEXT NOT NULL,
    since   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- === binary schema (BinaryTypeRegistrar) ===
-- Binary types, traits and known properties: what a binary's bytes are, as item types say what an item is. Declared
-- in code by the core and modules and written here at startup, matched by name (docs/ntrloc-binary-space-plan.md
-- §3.1). Separate from the item schema tables by design.

CREATE TABLE schema_binary_trait (
    id          UUID PRIMARY KEY DEFAULT uuidv7(),
    name        TEXT NOT NULL UNIQUE,
    description TEXT
);

CREATE TABLE schema_binary_type (
    id           UUID PRIMARY KEY DEFAULT uuidv7(),
    name         TEXT NOT NULL UNIQUE,
    description  TEXT,
    supertype_id UUID REFERENCES schema_binary_type(id),
    abstract     BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE schema_binary_type_trait (
    binary_type_id UUID NOT NULL REFERENCES schema_binary_type(id) ON DELETE CASCADE,
    trait_id       UUID NOT NULL REFERENCES schema_binary_trait(id) ON DELETE CASCADE,
    PRIMARY KEY (binary_type_id, trait_id)
);

-- The mime types a binary type is recognized by: exact ("application/pdf") or a wildcard subtype ("image/*").
-- An exact match beats a wildcard; one mime type belongs to at most one binary type.
CREATE TABLE schema_binary_type_mime (
    mime_type      TEXT PRIMARY KEY,
    binary_type_id UUID NOT NULL REFERENCES schema_binary_type(id) ON DELETE CASCADE
);

-- Binary links, as item links: a link type is only an id; each of its perspectives (one if symmetric, else two) belongs
-- to the binary type or trait on its side (entity_id), and carries that side's name and cardinality.
CREATE TABLE schema_binary_binary_link (
    id UUID PRIMARY KEY DEFAULT uuidv7()
);

CREATE TABLE schema_binary_binary_link_perspective (
    id                  UUID PRIMARY KEY DEFAULT uuidv7(),
    entity_id           UUID NOT NULL,
    link_definition_id  UUID NOT NULL REFERENCES schema_binary_binary_link(id) ON DELETE CASCADE,
    name                TEXT NOT NULL,
    description         TEXT,
    minimum_cardinality INT NOT NULL CHECK (minimum_cardinality >= 0),
    maximum_cardinality INT CHECK (maximum_cardinality IS NULL OR maximum_cardinality >= minimum_cardinality),
    UNIQUE (entity_id, name)
);
CREATE INDEX schema_binary_link_perspective_link_idx ON schema_binary_binary_link_perspective (link_definition_id);

-- Properties known in advance for a binary type or trait, and a binary link's properties. Most of what extraction
-- finds stays dynamic (binary_dynamic_property below). usage is OPTIONAL or REQUIRED; only link properties are required.
CREATE TABLE schema_binary_property (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    name            TEXT NOT NULL,
    description     TEXT,
    type            TEXT NOT NULL,
    usage           TEXT NOT NULL DEFAULT 'OPTIONAL',
    parent_type_id  UUID REFERENCES schema_binary_type(id)  ON DELETE CASCADE,
    parent_trait_id UUID REFERENCES schema_binary_trait(id) ON DELETE CASCADE,
    parent_link_id  UUID REFERENCES schema_binary_binary_link(id)  ON DELETE CASCADE,
    CHECK (num_nonnulls(parent_type_id, parent_trait_id, parent_link_id) = 1)
);
CREATE UNIQUE INDEX schema_binary_property_type_name_idx  ON schema_binary_property (parent_type_id, name)  WHERE parent_type_id IS NOT NULL;
CREATE UNIQUE INDEX schema_binary_property_trait_name_idx ON schema_binary_property (parent_trait_id, name) WHERE parent_trait_id IS NOT NULL;
CREATE UNIQUE INDEX schema_binary_property_link_name_idx  ON schema_binary_property (parent_link_id, name)  WHERE parent_link_id IS NOT NULL;

-- === register_binary (BinaryStore) ===
-- The binary register: one record per binary, shared by every item that holds it (docs/ntrloc-binary-space-plan.md
-- §3.2). Records may share stored content (the storage layer keeps one file per content).

-- A root's uniqueness is a compound (sha256, md5, length) key, not sha256 alone: the storage layer
-- (BlockDeviceBinaryStorageAdapter.permanentRelativePath) already places a file on disk by sha256
-- *and* md5 together, so the DB has to agree or the two layers can disagree about what "the same
-- content" means -- a sha256 match with a differing md5/length (only plausible from an internal
-- hashing bug, never a practical attack on either hash) would otherwise let the DB silently conflate
-- two uploads under one id while storage kept them as two separate files, permanently orphaning one.
-- length earns its place in the key for the same reason md5 does: it's computed via an entirely
-- independent code path (a filesystem stat after the write closes, not the running digest during the
-- write), so it catches our own hashing bugs, which are far likelier than an actual hash break.
--
-- metadata mirrors sha256/md5/length/mime_type (see BinaryPartitionManagerImpl.insert) so every
-- intrinsic fact about a binary is reachable through one uniform path-resolution mechanism, the same
-- one embedded EXIF/IPTC data will use later -- while the real columns stay authoritative for the
-- typed, functional reads that want them directly (openReader, the ETag header, Content-Length).
-- This duplication is safe because these four values are write-once, computed synchronously during
-- upload and written in the same INSERT as the record itself, and never changed after that. See
-- docs/ntrloc-dynamic-properties-design-notes.md section 8.
--
-- binary_type_id is recognized from the mime type when the content is first stored; storing the same bytes again
-- keeps it. Each binary also has one record in its type's own table, register_binary_<type id>, holding its known
-- properties (created with the type, by BinaryTypeRegistrar).
--
-- Provenance is set once, when the binary is stored: a person (created_by) or the system (production: the tool,
-- version, profile and parameters; made_from, what it was made from). Only roots (binaries made from nothing: uploads,
-- seeded or imported content) are shared by content: storing a root's bytes again reuses it and leaves its provenance
-- as it is. Each binary the system makes from another is its own, even when its bytes match one already stored.
CREATE TABLE register_binary (
    id             UUID PRIMARY KEY DEFAULT uuidv7(),
    sha256         TEXT NOT NULL,
    md5            TEXT NOT NULL,
    mime_type      TEXT,
    binary_type_id UUID NOT NULL REFERENCES schema_binary_type(id),
    length         BIGINT NOT NULL,
    metadata       JSONB NOT NULL,
    origin         TEXT NOT NULL CHECK (origin IN ('PERSON', 'SYSTEM')),
    created_by     UUID REFERENCES security_user(id) ON DELETE SET NULL,
    production     JSONB,
    made_from      UUID REFERENCES register_binary(id),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (origin = 'PERSON' OR created_by IS NULL),
    CHECK ((origin = 'SYSTEM') = (production IS NOT NULL)),
    CHECK (origin = 'SYSTEM' OR made_from IS NULL)
);
-- A person's uploads, newest first (BinaryLinkRegister.attachable).
CREATE INDEX register_binary_uploads_idx ON register_binary (created_by, created_at DESC, id DESC) WHERE origin = 'PERSON';
CREATE UNIQUE INDEX register_binary_root_content_idx ON register_binary (sha256, md5, length) WHERE made_from IS NULL;
CREATE INDEX register_binary_binary_type_idx ON register_binary (binary_type_id);
CREATE INDEX register_binary_made_from_idx ON register_binary (made_from) WHERE made_from IS NOT NULL;

-- Item–binary links (docs/ntrloc-binary-space-plan.md §5.3), staged and committed as item links are: one record per link
-- and version (link_id is the link), on the item's register record (moved forward when the item's record is replaced,
-- as item link ends are), through the item end's perspective, to a binary. Its properties are in its link type's own
-- table, register_item_binary_link_<link type id without hyphens>. A binary's item links are found by binary_id.
CREATE TABLE register_item_binary_link (
    id                 UUID PRIMARY KEY DEFAULT uuidv7(),
    link_id            UUID NOT NULL,
    link_definition_id UUID NOT NULL REFERENCES schema_item_binary_link(id),
    perspective_id     UUID NOT NULL REFERENCES schema_item_binary_link_perspective(id),
    register_item_id   UUID NOT NULL REFERENCES register_item(id),
    binary_id          UUID NOT NULL REFERENCES register_binary(id),
    state              TEXT NOT NULL,
    transaction_id     UUID,
    commit_id          UUID,
    created_date       TIMESTAMPTZ NOT NULL,
    created_by         UUID NOT NULL REFERENCES security_user(id),
    updated_date       TIMESTAMPTZ,
    updated_by         UUID REFERENCES security_user(id)
);
CREATE INDEX register_item_binary_link_link_idx ON register_item_binary_link (link_id);
CREATE INDEX register_item_binary_link_item_idx ON register_item_binary_link (register_item_id, perspective_id);
CREATE INDEX register_item_binary_link_binary_idx ON register_item_binary_link (binary_id) WHERE state = 'COMMITTED';
-- Newest first, for the binaries a caller could attach (BinaryLinkRegister.attachable).
CREATE INDEX register_item_binary_link_recent_idx ON register_item_binary_link (created_date DESC, id DESC) WHERE state = 'COMMITTED';

-- Binary links (docs/ntrloc-binary-space-plan.md §3.3), as item links are: one record per link, one end record per
-- binary saying which perspective it sees the link through, and the link's properties in its link type's own table,
-- register_binary_binary_link_<link type id without hyphens> (created by BinaryTypeRegistrar). Only the system makes them, so there's no
-- created_by; links aren't edited, only made and removed.
CREATE TABLE register_binary_binary_link (
    id                 UUID PRIMARY KEY DEFAULT uuidv7(),
    link_definition_id UUID NOT NULL REFERENCES schema_binary_binary_link(id),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE register_binary_binary_link_perspective (
    id                      UUID PRIMARY KEY DEFAULT uuidv7(),
    register_binary_link_id UUID NOT NULL REFERENCES register_binary_binary_link(id) ON DELETE CASCADE,
    perspective_id          UUID NOT NULL REFERENCES schema_binary_binary_link_perspective(id),
    register_binary_id      UUID NOT NULL REFERENCES register_binary(id) ON DELETE CASCADE
);
CREATE INDEX register_binary_link_perspective_binary_idx ON register_binary_binary_link_perspective (register_binary_id, perspective_id);
CREATE INDEX register_binary_link_perspective_link_idx ON register_binary_binary_link_perspective (register_binary_link_id);

-- === binary_dynamic_property / binary_property_dynamic_property (registry) ===
-- See docs/ntrloc-dynamic-properties-design-notes.md section 10. binary_dynamic_property is a
-- global catalog of dot-paths observed inside register_binary.metadata (e.g.
-- "extracted.exif.colorspace") -- not scoped per binary type, since the same path string means the
-- same thing whichever binary carries it; type is
-- first-observed-wins, mirroring dynamic-property type handling elsewhere, since a discovered path
-- has no schema row of its own to declare one.
CREATE TABLE binary_dynamic_property (
    id   UUID PRIMARY KEY DEFAULT uuidv7(),
    path TEXT NOT NULL UNIQUE,
    type TEXT NOT NULL
);

-- Discovered binary properties, counted on the binaries (BinaryDynamicPropertyRegistrar): per binary type, how many of its
-- binaries hold each path. A record goes once its count is back to zero. No CHECK (reference_count > 0): the decrement
-- and the delete are two statements, and an immediate CHECK would refuse the first.
CREATE TABLE binary_type_dynamic_property (
    binary_type_id      UUID NOT NULL REFERENCES schema_binary_type(id) ON DELETE CASCADE,
    dynamic_property_id UUID NOT NULL REFERENCES binary_dynamic_property(id) ON DELETE CASCADE,
    reference_count     INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (binary_type_id, dynamic_property_id)
);
CREATE INDEX binary_type_dynamic_property_dynamic_idx ON binary_type_dynamic_property (dynamic_property_id);

-- === ledger_entry (LedgerInitializer) ===
-- created_date/created_by describe the ledger entry itself: who created it, and when -- a ledger
-- entry is append-only, so it only ever has a "created" pair, never an "updated" one. No DEFAULT
-- NOW(): the app always supplies an explicit value (LedgerRegisterCoordinatorImpl.prepare), the
-- same one threaded into the register row(s) this entry causes, so the two are byte-for-byte
-- identical rather than two independently-generated timestamps that happen to be close.

CREATE TABLE ledger_entry (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sequence_number   BIGINT GENERATED ALWAYS AS IDENTITY,
    target_type       TEXT NOT NULL,
    target_id         UUID NOT NULL,
    entry_type        TEXT NOT NULL,
    payload           JSONB NOT NULL,
    transaction_id    UUID NOT NULL,
    state             TEXT NOT NULL,
    commit_id         UUID,
    created_date      TIMESTAMPTZ NOT NULL,
    created_by        UUID NOT NULL REFERENCES security_user(id),
    -- Set only when an admin acted on someone's behalf (the On-Behalf-Of header): created_by is the user
    -- acted for, impersonated_by the admin who really did it. NULL for every ordinary action.
    impersonated_by   UUID REFERENCES security_user(id)
);
CREATE INDEX ledger_entry_target_idx ON ledger_entry (target_type, target_id, sequence_number);
CREATE INDEX ledger_entry_transaction_idx ON ledger_entry (transaction_id);
-- Sandboxes read live's ledger from where they got to. Without this, each read scans the whole ledger.
CREATE INDEX ledger_entry_sequence_idx ON ledger_entry (sequence_number);

-- === process_* (ProcessPersistenceInitializer) ===
-- ntrloc's own custom Flowable persistence layer (shadow tables for the BPMN engine), not
-- Flowable's own ACT_* tables -- those are managed by Flowable's own internal schema versioning,
-- untouched by this migration. No FK constraints by design: these ids are loosely correlated with
-- Flowable's in-memory/native identifiers, not enforced referentially at the DB level.

CREATE TABLE process_deployment (
    id              VARCHAR(64) PRIMARY KEY,
    name            VARCHAR(255),
    deployment_time TIMESTAMPTZ
);

CREATE TABLE process_resource (
    id            VARCHAR(64) PRIMARY KEY,
    deployment_id VARCHAR(64) NOT NULL,
    name          VARCHAR(255) NOT NULL,
    bytes         BYTEA NOT NULL
);

CREATE TABLE process_definition (
    id            VARCHAR(64) PRIMARY KEY,
    deployment_id VARCHAR(64),
    process_key   VARCHAR(255) NOT NULL,
    name          VARCHAR(255),
    version       INT NOT NULL,
    resource_name VARCHAR(255),
    revision      INT NOT NULL DEFAULT 1
);

CREATE TABLE process_execution (
    id                       VARCHAR(64) PRIMARY KEY,
    revision                 INT NOT NULL DEFAULT 1,
    process_instance_id      VARCHAR(64),
    parent_id                VARCHAR(64),
    root_process_instance_id VARCHAR(64),
    super_execution_id       VARCHAR(64),
    process_definition_id    VARCHAR(64),
    business_key             VARCHAR(255),
    activity_id              VARCHAR(255),
    is_active                BOOLEAN NOT NULL DEFAULT TRUE,
    is_scope                 BOOLEAN NOT NULL DEFAULT FALSE,
    is_concurrent            BOOLEAN NOT NULL DEFAULT FALSE,
    is_ended                 BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX process_execution_proc_inst_idx ON process_execution (process_instance_id);
CREATE INDEX process_execution_parent_idx ON process_execution (parent_id);

CREATE TABLE process_variable (
    id                  VARCHAR(64) PRIMARY KEY,
    execution_id        VARCHAR(64),
    process_instance_id VARCHAR(64),
    name                VARCHAR(255) NOT NULL,
    type_name           VARCHAR(64),
    text_value          TEXT,
    long_value          BIGINT,
    double_value        DOUBLE PRECISION
);
CREATE INDEX process_variable_execution_idx ON process_variable (execution_id);

CREATE TABLE process_task (
    id                     VARCHAR(64) PRIMARY KEY,
    name                   VARCHAR(255),
    assignee               VARCHAR(255),
    create_time            TIMESTAMPTZ,
    execution_id           VARCHAR(64),
    process_instance_id    VARCHAR(64),
    process_definition_id  VARCHAR(64),
    task_definition_key    VARCHAR(255)
);
CREATE INDEX process_task_execution_idx ON process_task (execution_id);
CREATE INDEX process_task_proc_inst_idx ON process_task (process_instance_id);

CREATE TABLE process_task_identitylink (
    id                  VARCHAR(64) PRIMARY KEY,
    task_id             VARCHAR(64),
    process_instance_id VARCHAR(64),
    type                VARCHAR(64) NOT NULL,
    user_id             VARCHAR(255),
    group_id            VARCHAR(255)
);
CREATE INDEX process_task_identitylink_task_idx ON process_task_identitylink (task_id);
CREATE INDEX process_task_identitylink_proc_inst_idx ON process_task_identitylink (process_instance_id);

CREATE TABLE process_job (
    id                        VARCHAR(64) PRIMARY KEY,
    revision                  INT NOT NULL DEFAULT 1,
    job_kind                  VARCHAR(32) NOT NULL,
    category                  VARCHAR(255),
    job_type                  VARCHAR(255),
    job_handler_type          VARCHAR(255),
    job_handler_configuration TEXT,
    lock_owner                VARCHAR(255),
    lock_expiration_time      TIMESTAMPTZ,
    is_exclusive              BOOLEAN NOT NULL DEFAULT TRUE,
    execution_id              VARCHAR(64),
    process_instance_id       VARCHAR(64),
    process_definition_id     VARCHAR(64),
    element_id                VARCHAR(255),
    element_name              VARCHAR(255),
    scope_id                  VARCHAR(255),
    sub_scope_id               VARCHAR(255),
    scope_type                 VARCHAR(255),
    scope_definition_id        VARCHAR(255),
    correlation_id              VARCHAR(255),
    retries                    INT NOT NULL DEFAULT 0,
    exception_message           TEXT,
    exception_stack_id          VARCHAR(64),
    custom_values_id            VARCHAR(64),
    due_date                    TIMESTAMPTZ,
    repeat_cycle                VARCHAR(255),
    end_date                    TIMESTAMPTZ,
    max_iterations               INT,
    create_time                  TIMESTAMPTZ
);
CREATE INDEX process_job_kind_lock_idx ON process_job (job_kind, lock_expiration_time);
CREATE INDEX process_job_execution_idx ON process_job (execution_id);
CREATE INDEX process_job_proc_inst_idx ON process_job (process_instance_id);
CREATE INDEX process_job_correlation_idx ON process_job (correlation_id);

CREATE TABLE process_event_subscription (
    id                     VARCHAR(64) PRIMARY KEY,
    revision               INT NOT NULL DEFAULT 1,
    event_type             VARCHAR(64) NOT NULL,
    event_name             VARCHAR(255),
    execution_id           VARCHAR(64),
    process_instance_id    VARCHAR(64),
    activity_id            VARCHAR(255),
    configuration          VARCHAR(255),
    created                TIMESTAMPTZ NOT NULL,
    process_definition_id  VARCHAR(64)
);
CREATE INDEX process_event_sub_type_name_idx ON process_event_subscription (event_type, event_name);
CREATE INDEX process_event_sub_execution_idx ON process_event_subscription (execution_id);
CREATE INDEX process_event_sub_proc_inst_idx ON process_event_subscription (process_instance_id);

CREATE TABLE process_activity_instance (
    id                         VARCHAR(64) PRIMARY KEY,
    revision                   INT NOT NULL DEFAULT 1,
    process_instance_id        VARCHAR(64) NOT NULL,
    process_definition_id      VARCHAR(64) NOT NULL,
    execution_id               VARCHAR(64) NOT NULL,
    activity_id                VARCHAR(255) NOT NULL,
    activity_name               VARCHAR(255),
    activity_type               VARCHAR(255) NOT NULL,
    task_id                     VARCHAR(64),
    assignee                    VARCHAR(255),
    completed_by                VARCHAR(255),
    start_time                  TIMESTAMPTZ NOT NULL,
    end_time                    TIMESTAMPTZ,
    duration_millis              BIGINT,
    transaction_order            INT,
    delete_reason                VARCHAR(4000),
    called_process_instance_id   VARCHAR(64)
);
CREATE INDEX process_activity_inst_proc_inst_idx ON process_activity_instance (process_instance_id);
CREATE INDEX process_activity_inst_exec_act_idx ON process_activity_instance (execution_id, activity_id);

-- Flowable's byte arrays (ACT_GE_BYTEARRAY): e.g. a failed job's stack trace (process_job.exception_stack_id).
CREATE TABLE process_bytearray (
    id            VARCHAR(64) PRIMARY KEY,
    revision      INT NOT NULL DEFAULT 1,
    name          VARCHAR(255),
    deployment_id VARCHAR(64),
    bytes         BYTEA
);

CREATE TABLE process_property (
    name     VARCHAR(255) PRIMARY KEY,
    revision INT NOT NULL DEFAULT 1,
    value    TEXT
);

CREATE TABLE process_definition_info (
    id                    VARCHAR(64) PRIMARY KEY,
    revision              INT NOT NULL DEFAULT 1,
    process_definition_id VARCHAR(64) NOT NULL,
    info_json_id          VARCHAR(64)
);
CREATE INDEX process_def_info_proc_def_idx ON process_definition_info (process_definition_id);

-- === decision_* (DecisionPersistenceInitializer) ===
-- ntrloc's own custom Flowable DMN persistence layer, same rationale as process_* above.

CREATE TABLE decision_deployment (
    id              VARCHAR(64) PRIMARY KEY,
    name            VARCHAR(255),
    deployment_time TIMESTAMPTZ
);

CREATE TABLE decision_resource (
    id            VARCHAR(64) PRIMARY KEY,
    deployment_id VARCHAR(64) NOT NULL,
    name          VARCHAR(255) NOT NULL,
    bytes         BYTEA NOT NULL
);

CREATE TABLE decision_definition (
    id            VARCHAR(64) PRIMARY KEY,
    deployment_id VARCHAR(64),
    decision_key  VARCHAR(255) NOT NULL,
    name          VARCHAR(255),
    version       INT NOT NULL,
    resource_name VARCHAR(255)
);

CREATE TABLE decision_historic_execution (
    id                     VARCHAR(64) PRIMARY KEY,
    decision_definition_id VARCHAR(64),
    deployment_id          VARCHAR(64),
    start_time             TIMESTAMPTZ,
    end_time               TIMESTAMPTZ,
    instance_id            VARCHAR(64),
    execution_id           VARCHAR(64),
    activity_id            VARCHAR(255),
    scope_type             VARCHAR(255),
    failed                 BOOLEAN NOT NULL DEFAULT FALSE,
    tenant_id              VARCHAR(255),
    execution_json         TEXT
);
CREATE INDEX decision_hist_exec_def_idx ON decision_historic_execution (decision_definition_id);
CREATE INDEX decision_hist_exec_inst_idx ON decision_historic_execution (instance_id);

-- === changeset_* and sandbox* (docs/ntrloc-changesets-plan.md) ===

-- The changeset registry (docs/ntrloc-system-model-notes.md §11). A changeset holds changes to configuration --
-- groups, memberships, roles -- out of live until it's applied; it's for admins, and shared. Changesets are live data
-- and never held in a changeset themselves. How many may be open at once is the service's rule, not the schema's. A
-- user who is deleted leaves their changesets behind, unattributed.
CREATE TABLE changeset (
    id         UUID PRIMARY KEY DEFAULT uuidv7(),
    name       TEXT NOT NULL,
    status     TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'APPLIED', 'DISCARDED')),
    created_by UUID REFERENCES security_user(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_by  UUID REFERENCES security_user(id) ON DELETE SET NULL,
    closed_at  TIMESTAMPTZ,
    -- The live changelog's latest entry when the changeset started: live changes after it are the changeset's to
    -- hear about (docs/ntrloc-system-model-notes.md §13.6).
    changelog_position BIGINT NOT NULL DEFAULT 0,
    -- Moved on by every change to what it holds; its row lock serializes those changes across nodes.
    revision   BIGINT NOT NULL DEFAULT 0,
    CHECK ((status = 'OPEN') = (closed_at IS NULL))
);

CREATE INDEX changeset_status_idx ON changeset (status);

-- Versions per element within a changeset (docs/ntrloc-conformance-discussion-notes.md §51): one row per element the
-- changeset has changed (element_key, e.g. role:<id>), its version moved on by every change to it. A change names the
-- version it was made against, and is refused if the element has moved on since; changes to different elements never
-- clash. Read and compared under the changeset's row lock, so "compare, then write" is one step on any node.
CREATE TABLE changeset_element (
    changeset_id UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    element_key  TEXT NOT NULL,
    version      BIGINT NOT NULL,
    PRIMARY KEY (changeset_id, element_key)
);

-- A changeset's group changes: one row per group it touches. created: the changeset makes the group (its id is kept
-- on apply), with its name and parent; deleted: it removes a live group. Otherwise name and parent_id are what it
-- sets (NULL = unchanged), base_name and base_parent_id live's values when they were set, which conflicts compare
-- against. A rename or move of a group it deletes is kept, hidden, so restoring it brings them back.
-- deleted_touches: for a deleted live group, how many of live's changes to it (renamed, moved, members) there were
-- since the changeset started, when it was deleted or the delete last kept; more now is a conflict.
CREATE TABLE changeset_group_change (
    changeset_id    UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    group_id        UUID NOT NULL,
    created         BOOLEAN NOT NULL DEFAULT FALSE,
    deleted         BOOLEAN NOT NULL DEFAULT FALSE,
    name            TEXT,
    base_name       TEXT,
    parent_id       UUID,
    base_parent_id  UUID,
    deleted_touches INTEGER,
    PRIMARY KEY (changeset_id, group_id),
    CHECK (NOT (created AND deleted)),
    CHECK (deleted = (deleted_touches IS NOT NULL)),
    CHECK (NOT created OR (name IS NOT NULL AND parent_id IS NOT NULL))
);

-- A changeset's membership changes: the value it sets and live's when it was set.
CREATE TABLE changeset_membership_change (
    changeset_id UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    user_id      UUID NOT NULL,
    group_id     UUID NOT NULL,
    member       BOOLEAN NOT NULL,
    base_member  BOOLEAN NOT NULL,
    PRIMARY KEY (changeset_id, user_id, group_id),
    CHECK (member <> base_member)
);

-- A changeset's group bases, for reconciling a group whole against live: for each live group a changeset
-- touches -- renames, moves, deletes, or changes the members of -- the live changelog's position when it first did (or
-- last reconciled it). Any live change to the group after it (renamed, moved, a member added or removed) is a conflict.
CREATE TABLE changeset_group_base (
    changeset_id  UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    group_id      UUID NOT NULL,
    base_position BIGINT NOT NULL,
    PRIMARY KEY (changeset_id, group_id)
);

-- A changeset's role overrides: one row per role it touches, holding the whole role as the changeset has it
-- (role, as JSON) or deleted. created: the changeset makes the role (its id is kept on apply). base_position:
-- the live changelog's position when the override was made or last reconciled; live changes to the role after
-- it are a conflict. item_type_id is the role's, kept here so the changeset's roles of a type are found
-- without reading every override.
CREATE TABLE changeset_role (
    changeset_id  UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    role_id       UUID NOT NULL,
    item_type_id  UUID NOT NULL,
    created       BOOLEAN NOT NULL DEFAULT FALSE,
    deleted       BOOLEAN NOT NULL DEFAULT FALSE,
    role          JSONB,
    base_position BIGINT NOT NULL,
    PRIMARY KEY (changeset_id, role_id),
    CHECK (NOT (created AND deleted)),
    CHECK (deleted = (role IS NULL))
);

-- A changeset's assignment changes: the value it sets and live's when it was set, as for memberships.
CREATE TABLE changeset_role_assignment (
    changeset_id   UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    role_id        UUID NOT NULL,
    principal_type TEXT NOT NULL CHECK (principal_type IN ('USER', 'USER_GROUP')),
    principal_id   UUID NOT NULL,
    assigned       BOOLEAN NOT NULL,
    base_assigned  BOOLEAN NOT NULL,
    PRIMARY KEY (changeset_id, role_id, principal_type, principal_id),
    CHECK (assigned <> base_assigned)
);

-- A changeset's category overrides: one row per category it touches, holding the category whole as the changeset has
-- it (name, description, scope) or deleted. created: the changeset makes it (its id is kept on apply). base_position:
-- the live changelog's position when the override was made or last reconciled; live changes to the category after it
-- are a conflict.
CREATE TABLE changeset_category (
    changeset_id  UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    category_id   UUID NOT NULL,
    created       BOOLEAN NOT NULL DEFAULT FALSE,
    deleted       BOOLEAN NOT NULL DEFAULT FALSE,
    name          TEXT,
    description   TEXT,
    scope_kind    TEXT CHECK (scope_kind IN ('ITEM_TYPE', 'TRAIT', 'LINK_PERSPECTIVE')),
    scope_id      UUID,
    base_position BIGINT NOT NULL,
    PRIMARY KEY (changeset_id, category_id),
    CHECK (NOT (created AND deleted)),
    CHECK (deleted = (name IS NULL)),
    CHECK (deleted OR (scope_kind IS NOT NULL AND scope_id IS NOT NULL))
);

-- A changeset's pipeline overrides: one row per item type whose pipeline it changes, holding the pipeline whole (its
-- graph and layout). Every item type has a pipeline, so a changeset changes one, never makes or
-- deletes one. base_position as for categories.
CREATE TABLE changeset_pipeline (
    changeset_id  UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    item_type_id  UUID NOT NULL,
    pipeline      JSONB NOT NULL,
    layout        JSONB NOT NULL,
    base_position BIGINT NOT NULL,
    PRIMARY KEY (changeset_id, item_type_id)
);

-- The sandbox registry: environments overlaying live, where invited users work. A sandbox is live data, never held
-- in a changeset. changeset_id: the changeset shown in it (NULL: none, live as it is); a sandbox whose changeset is
-- applied or discarded is over (the service's rule). A user who is deleted leaves their sandboxes behind,
-- unattributed.
CREATE TABLE sandbox (
    id           UUID PRIMARY KEY DEFAULT uuidv7(),
    name         TEXT NOT NULL,
    changeset_id UUID REFERENCES changeset(id) ON DELETE SET NULL,
    status       TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    created_by   UUID REFERENCES security_user(id) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_by    UUID REFERENCES security_user(id) ON DELETE SET NULL,
    closed_at    TIMESTAMPTZ,
    CHECK ((status = 'OPEN') = (closed_at IS NULL))
);

CREATE INDEX sandbox_status_idx ON sandbox (status);
CREATE INDEX sandbox_changeset_idx ON sandbox (changeset_id);

-- Non-admins invited to work in a sandbox. Admins reach every sandbox and are never listed here.
CREATE TABLE sandbox_participant (
    sandbox_id UUID NOT NULL REFERENCES sandbox(id) ON DELETE CASCADE,
    user_id    UUID NOT NULL REFERENCES security_user(id) ON DELETE CASCADE,
    added_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (sandbox_id, user_id)
);

CREATE INDEX sandbox_participant_user_idx ON sandbox_participant (user_id);

-- A changeset is attached to at most one open sandbox, which owns it (docs/ntrloc-changesets-plan.md Phase 5).
CREATE UNIQUE INDEX sandbox_attached_changeset_idx ON sandbox (changeset_id) WHERE status = 'OPEN';

-- Item categories in a sandbox (docs/ntrloc-changesets-plan.md step 5.7). Live's register is never written: for each
-- item type whose pipeline the sandbox's changeset changes, the sandbox holds every item's categories itself, and reads
-- of that type use them in place of register_item_category. Other types read live's.

-- Per open sandbox with a changeset: how far it has read live's ledger (ledger_entry.sequence_number), and when a
-- worker last looked at it (workers take the one looked at longest ago).
CREATE TABLE sandbox_category_sync (
    sandbox_id      UUID PRIMARY KEY REFERENCES sandbox(id) ON DELETE CASCADE,
    ledger_position BIGINT NOT NULL,
    started_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    progressed_at   TIMESTAMPTZ,
    checked_at      TIMESTAMPTZ
);

-- A type the sandbox holds categories for, and the pipeline it holds them under. The row and the copy of live's
-- categories it starts from are written together, so a type is read from the sandbox only once it's complete. A pass
-- corrects the copy under the pipeline: after_item_id is its cursor (NULL: from the first item), pass_done when it's
-- through. A new pipeline restarts the pass.
CREATE TABLE sandbox_category_type (
    sandbox_id    UUID NOT NULL REFERENCES sandbox(id) ON DELETE CASCADE,
    item_type_id  UUID NOT NULL REFERENCES schema_item(id) ON DELETE CASCADE,
    pipeline      JSONB NOT NULL,
    after_item_id UUID,
    pass_done     BOOLEAN NOT NULL DEFAULT FALSE,
    items_total   BIGINT NOT NULL,
    items_done    BIGINT NOT NULL DEFAULT 0,
    items_changed BIGINT NOT NULL DEFAULT 0,
    started_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    progressed_at TIMESTAMPTZ,
    PRIMARY KEY (sandbox_id, item_type_id)
);

-- The items' categories of the types a sandbox holds. By item_id, which stays put when live rewrites an item's
-- register row. No foreign key to categories: the changeset may create them.
CREATE TABLE sandbox_item_category (
    sandbox_id   UUID NOT NULL REFERENCES sandbox(id) ON DELETE CASCADE,
    item_type_id UUID NOT NULL,
    item_id      UUID NOT NULL,
    category_id  UUID NOT NULL,
    PRIMARY KEY (sandbox_id, item_id, category_id)
);
CREATE INDEX sandbox_item_category_category_idx ON sandbox_item_category (sandbox_id, category_id, item_id);
CREATE INDEX sandbox_item_category_type_idx ON sandbox_item_category (sandbox_id, item_type_id);

-- Items live changed since, to work out again: one entry per sandbox and item, however often it changed.
CREATE TABLE sandbox_category_queue (
    sandbox_id   UUID NOT NULL REFERENCES sandbox(id) ON DELETE CASCADE,
    item_id      UUID NOT NULL,
    item_type_id UUID NOT NULL,
    queued_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (sandbox_id, item_id)
);

-- Items a sandbox couldn't work out, skipped so the rest go on; cleared when its type's pipeline changes again.
CREATE TABLE sandbox_category_failure (
    sandbox_id   UUID NOT NULL REFERENCES sandbox(id) ON DELETE CASCADE,
    item_type_id UUID NOT NULL,
    item_id      UUID NOT NULL,
    reason       TEXT NOT NULL,
    failed_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (sandbox_id, item_id)
);

-- === config_change_log: the live changelog (docs/ntrloc-system-model-notes.md §13.6) ===
-- One entry per configuration change, appended in the same transaction as the change: users, groups,
-- memberships and grants so far. element_key names what changed (group:<id>, membership:<group>:<user>,
-- user:<id>, grant:<principal type>:<principal id>:<permission>, category:<id>), so the latest entry per
-- element can be found; refs holds every id the change touches. actor_* is who made it, or NULL for the
-- system, with source saying what (startup, sign-in provisioning, ...). before/after: enough to describe
-- the change in words, names included, so an entry still reads well after what it names is gone.
CREATE TABLE config_change_log (
    seq         BIGSERIAL PRIMARY KEY,
    at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_id    UUID,
    actor_name  TEXT,
    source      TEXT,
    kind        TEXT NOT NULL,
    element_key TEXT NOT NULL,
    refs        UUID[] NOT NULL,
    before      JSONB,
    after       JSONB,
    -- The schema revision a schema change belongs to; NULL for every other kind of change.
    schema_revision BIGINT REFERENCES schema_revision (revision)
);
CREATE INDEX config_change_log_element_idx ON config_change_log (element_key, seq);
CREATE INDEX config_change_log_refs_idx ON config_change_log USING GIN (refs);
CREATE INDEX config_change_log_at_idx ON config_change_log (at);

-- Operational settings, set from the Operations screen (e.g. changelog.retention-days; absent = default).
CREATE TABLE operations_setting (
    name  TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

-- The changeset changelog: who changed what in a changeset, and when (docs/ntrloc-system-model-notes.md §13.6).
-- The same shape as config_change_log, scoped to its changeset, in a table of its own so changeset activity never
-- adds rows or contention to live's log.
CREATE TABLE changeset_change_log (
    seq          BIGSERIAL PRIMARY KEY,
    changeset_id UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_id     UUID,
    actor_name   TEXT,
    source       TEXT,
    kind         TEXT NOT NULL,
    element_key  TEXT NOT NULL,
    refs         UUID[] NOT NULL,
    before       JSONB,
    after        JSONB
);
CREATE INDEX changeset_change_log_changeset_idx ON changeset_change_log (changeset_id, seq);

-- Live changes a changeset has acknowledged (docs/ntrloc-system-model-notes.md §13.6): per element, the latest
-- entry acknowledged. A later entry for the same element opens it again.
CREATE TABLE changeset_notice_ack (
    changeset_id UUID NOT NULL REFERENCES changeset(id) ON DELETE CASCADE,
    element_key  TEXT NOT NULL,
    seq          BIGINT NOT NULL,
    acked_by     UUID REFERENCES security_user(id) ON DELETE SET NULL,
    acked_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (changeset_id, element_key)
);

-- === category_recalculation* (background work) ===

-- Recalculating a type's existing items in live after its pipeline changes (docs/ntrloc-changesets-plan.md step 5.6):
-- one durable cursor per type, worked in short batches by any node. after_item_id: the last item done (NULL: none
-- yet). requested_by: the admin whose change started it, whom its ledger entries are attributed to. stopped_reason:
-- set when the pass can't go on (the pass stays listed, untouched, until the pipeline changes again). A finished
-- pass is deleted.
CREATE TABLE category_recalculation (
    item_type_id   UUID PRIMARY KEY REFERENCES schema_item(id) ON DELETE CASCADE,
    after_item_id  UUID,
    items_total    BIGINT NOT NULL,
    items_done     BIGINT NOT NULL DEFAULT 0,
    items_changed  BIGINT NOT NULL DEFAULT 0,
    requested_by   UUID REFERENCES security_user(id) ON DELETE SET NULL,
    started_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    progressed_at  TIMESTAMPTZ,
    stopped_reason TEXT
);

-- Items a pass couldn't recalculate, skipped so the pass goes on; cleared when the type's pipeline changes again.
CREATE TABLE category_recalculation_failure (
    item_type_id UUID NOT NULL REFERENCES schema_item(id) ON DELETE CASCADE,
    item_id      UUID NOT NULL,
    reason       TEXT NOT NULL,
    failed_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (item_type_id, item_id)
);

-- Promotion passes (step 2.4): after an item type's new structural revision, its items behind it are judged again, a
-- batch at a time from a saved cursor, and moved up in the conformance register when their values now meet a later
-- revision. Operational state only; a pass is deleted when it finishes.
CREATE TABLE conformance_promotion (
    item_type_id   UUID PRIMARY KEY REFERENCES schema_item (id) ON DELETE CASCADE,
    to_revision    INT         NOT NULL,
    after_item_id  UUID,
    items_behind   BIGINT      NOT NULL,
    items_checked  BIGINT      NOT NULL DEFAULT 0,
    items_promoted BIGINT      NOT NULL DEFAULT 0,
    started_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    progressed_at  TIMESTAMPTZ
);

-- Link promotion passes (step 4.2): conformance_promotion's counterpart for links. After a link type's new revision,
-- its links behind it are judged again a batch at a time from a saved cursor, and moved up when their values now meet
-- a later revision. Deleted when it finishes.
CREATE TABLE item_item_link_conformance_promotion (
    link_type_id  UUID PRIMARY KEY REFERENCES schema_item_item_link (id) ON DELETE CASCADE,
    to_revision   INT         NOT NULL,
    after_link_id UUID,
    links_behind  BIGINT      NOT NULL,
    links_checked BIGINT      NOT NULL DEFAULT 0,
    links_promoted BIGINT     NOT NULL DEFAULT 0,
    started_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    progressed_at TIMESTAMPTZ
);

-- Cardinality promotion passes (step 4.4): after a perspective's new cardinality revision, the items behind it are
-- judged again by their link counts a batch at a time from a saved cursor. Deleted when it finishes.
CREATE TABLE cardinality_promotion (
    perspective_id UUID PRIMARY KEY REFERENCES schema_item_item_link_perspective (id) ON DELETE CASCADE,
    to_revision    INT         NOT NULL,
    after_item_id  UUID,
    items_behind   BIGINT      NOT NULL,
    items_checked  BIGINT      NOT NULL DEFAULT 0,
    items_promoted BIGINT      NOT NULL DEFAULT 0,
    started_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    progressed_at  TIMESTAMPTZ
);

-- A daily count per open transition and the item type or link type it reaches (steps 3.4, 4.5): items or links still
-- standing in its way on that UTC day. The trend, and the stalled flag, read these.
CREATE TABLE transition_sample (
    transition_id UUID   NOT NULL REFERENCES schema_transition (id) ON DELETE CASCADE,
    scope_id      UUID   NOT NULL,
    sampled_on    DATE   NOT NULL,
    remaining     BIGINT NOT NULL,
    PRIMARY KEY (transition_id, scope_id, sampled_on)
);

-- ==== Peering (org.ntrloc.peering; docs/domain-peering-design-summary.md, materialized-proxies-design.md)
--
-- A relationship is one direction of one channel (§2, §11.7); its id is minted by the receiving domain when the request
-- arrives, never a name either chose.

-- What this domain calls itself to peers, and where they reach it: set on the Peering screen. Peers can be set up only
-- once both are; while any relationship is open they can be changed (peers are told) but not removed.
CREATE TABLE peering_self (
    only_one   BOOLEAN PRIMARY KEY DEFAULT true CHECK (only_one),
    name       TEXT NOT NULL,
    url        TEXT NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    changed_by UUID REFERENCES security_user(id)
);

-- Relationships this domain sends over: it asked for them and holds their private keys. A finished relationship
-- (rejected or revoked) is final: its private key is deleted and what was queued is dropped; the row stays, as history.
CREATE TABLE peering_outbound (
    relationship_id        UUID PRIMARY KEY,
    target_url             TEXT NOT NULL,          -- as the target last said, in a signed answer, or as first asked at
    target_name            TEXT NOT NULL,          -- only what the target calls itself, for display, as it last said
    -- This domain's name and URL (if lookups are offered) as the target last heard them, in a status check it answered.
    told_name              TEXT,
    told_url               TEXT,
    private_key_secret_id  UUID REFERENCES secret(id), -- PKCS#8 DER, base64, as a secret; null once finished.
    public_key             TEXT NOT NULL,          -- X.509 DER, base64
    fingerprint            TEXT NOT NULL,
    status                 TEXT NOT NULL CHECK (status IN ('REQUESTED', 'ACCEPTED', 'REJECTED', 'REVOKED')),
    requested_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    requested_by           UUID NOT NULL REFERENCES security_user(id),
    status_changed_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    lookups_offered        BOOLEAN NOT NULL DEFAULT false,
    -- The target's key (§2), made by the target for every relationship: it signs everything the target says over it.
    target_public_key      TEXT,
    target_fingerprint     TEXT,
    -- Whether the target can hold copies (§9.3), as it last said in a signed answer; null until it's said.
    target_holds_copies    BOOLEAN,
    -- What it lends (§11.12), as a JSON list of {type, send, access}. Null: what ntrloc.peering.lend-types says.
    lends                  JSONB,
    -- A change to what it lends (§11.13), proposed here, whole; the target's admin decides. Proposing again replaces it.
    proposal_id            UUID,
    proposed_lends         JSONB,
    proposal_status        TEXT CHECK (proposal_status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    proposed_at            TIMESTAMPTZ,
    proposed_by            UUID REFERENCES security_user(id),
    proposal_decided_at    TIMESTAMPTZ
);

-- Relationships this domain receives over: another domain asked, and an admin here decides, after checking the
-- fingerprint with the requester's admin by other means -- the request itself proves nothing about who sent it.
CREATE TABLE peering_inbound (
    id                    UUID PRIMARY KEY DEFAULT uuidv7(),
    requester_name        TEXT NOT NULL,          -- what the source calls itself, as it last said
    public_key            TEXT NOT NULL,          -- X.509 DER, base64
    fingerprint           TEXT NOT NULL,
    status                TEXT NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'REVOKED')),
    requested_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at            TIMESTAMPTZ,
    decided_by            UUID REFERENCES security_user(id),
    -- The highest delivery sequence applied: anything at or below it is a replay or a resend, and is skipped.
    source_url            TEXT,                   -- where the source answers lookups (§11.9), as it last said
    -- This domain's name and URL as the source last heard them, in an answer to its status check.
    told_name             TEXT,
    told_url              TEXT,
    lookups_offered       BOOLEAN NOT NULL DEFAULT false,
    -- This domain's key as target, made when the request arrives. The private half never leaves, and stays as long as
    -- the relationship does: a finished relationship still answers (signed) status checks.
    target_private_key_secret_id UUID REFERENCES secret(id),
    target_public_key     TEXT,
    target_fingerprint    TEXT,
    lends                 JSONB,                  -- as the source asked (§11.12), or as changed (§11.13)
    proposal_id           UUID,
    proposed_lends        JSONB,
    proposal_status       TEXT CHECK (proposal_status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    proposed_at           TIMESTAMPTZ,
    proposal_decided_at   TIMESTAMPTZ,
    proposal_decided_by   UUID REFERENCES security_user(id)
);

-- What's changed here because of what arrived over a relationship, in plain words, for its admin (§9.8).
CREATE TABLE peering_inbound_change (
    id               UUID PRIMARY KEY DEFAULT uuidv7(),
    relationship_id  UUID NOT NULL REFERENCES peering_inbound(id) ON DELETE CASCADE,
    changed_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    description      TEXT NOT NULL
);
CREATE INDEX peering_inbound_change_idx ON peering_inbound_change (relationship_id, changed_at DESC);

-- How receiving over an inbound relationship is going, made on first use: the mark below which every message has been
-- applied (peering_inbound_applied holds those above it), and when anything last arrived.
CREATE TABLE peering_inbound_state (
    inbound_id            UUID PRIMARY KEY REFERENCES peering_inbound(id) ON DELETE CASCADE,
    last_applied_sequence BIGINT NOT NULL DEFAULT 0,
    last_received_at      TIMESTAMPTZ
);

-- What a target has applied over a relationship, above peering_inbound_state.last_applied_sequence (below which everything
-- is): messages arrive out of sequence, those held at the source coming later. Folded into the mark as gaps fill
-- (docs/ntrloc-operational-problems-design.md §3.6).
CREATE TABLE peering_inbound_applied (
    inbound_id UUID   NOT NULL REFERENCES peering_inbound(id) ON DELETE CASCADE,
    sequence   BIGINT NOT NULL,
    PRIMARY KEY (inbound_id, sequence)
);

-- On the target, what it has refused from a source, definitely: a type (about = the origin type) or an item (about =
-- the origin item), with the type's name here and why. Cleared when that type or item is next applied (§3.4, §3.5).
CREATE TABLE peering_inbound_refusal (
    inbound_id     UUID NOT NULL REFERENCES peering_inbound(id) ON DELETE CASCADE,
    about          UUID NOT NULL,
    level          TEXT NOT NULL CHECK (level IN ('TYPE', 'ITEM')),
    origin_type_id UUID NOT NULL,
    type_name      TEXT,
    reason         TEXT NOT NULL,
    text           TEXT NOT NULL,
    since          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (inbound_id, about)
);

-- On the target, peering taken down on purpose: while a row is here, every peering request is answered 503 with
-- until and note, so peers show a notice rather than an alarm and come back at until (§3.3).
CREATE TABLE peering_maintenance (
    only_one BOOLEAN PRIMARY KEY DEFAULT true CHECK (only_one),
    until    TIMESTAMPTZ,
    note     TEXT,
    since    TIMESTAMPTZ NOT NULL DEFAULT now(),
    set_by   UUID REFERENCES security_user(id)
);

-- What's waiting to go over a relationship, written in the same transaction as the change it reports
-- (PeeringOutboxObserver). delivered_at: once the target has applied it. A type's last type message is what's been
-- sent of it. delivery_sequence is numbered when first sent, under the relationship's delivery lock, so it increases in
-- the order the target sees messages; sequence_number can't serve, since transactions commit out of insert order.
-- A message the target didn't apply (docs/ntrloc-operational-problems-design.md §3.4–3.6): refusal says why
-- (Delivery.Reason; last_error has the target's words), failing_since since when, refusals how many times, and
-- next_attempt_at when to send it again. Until then it, and what depends on it, waits; everything else goes on. A
-- definite refusal is held (no next attempt) until an admin's Try again; FAILED is tried again after growing waits.
CREATE TABLE peering_outbox (
    id                UUID PRIMARY KEY DEFAULT uuidv7(),
    sequence_number   BIGINT GENERATED ALWAYS AS IDENTITY,
    relationship_id   UUID NOT NULL REFERENCES peering_outbound(relationship_id),
    kind              TEXT NOT NULL CHECK (kind IN ('TYPE_LENT', 'TYPE_MATERIALIZED', 'TYPE_REACHABLE', 'TYPE_REDEFINED',
                                                    'TYPE_WITHDRAWN', 'LINK_TYPE_LENT', 'ITEM_CREATED', 'ITEM_COPIED',
                                                    'ITEM_UPDATED', 'ITEM_RECLAIMED', 'LINK_MADE', 'LINK_REMOVED',
                                                    'BINARY_LINKED', 'BINARY_UNLINKED', 'BINARY_DESCRIBED',
                                                    'DERIVED_LINKED', 'DERIVED_UNLINKED', 'ITEM_SETTLED')),
    origin_type_id    UUID NOT NULL,
    origin_item_id    UUID,
    payload           JSONB,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    delivery_sequence BIGINT,
    attempts          INT NOT NULL DEFAULT 0,
    last_error        TEXT,
    delivered_at      TIMESTAMPTZ,
    refusal           TEXT,
    next_attempt_at   TIMESTAMPTZ,
    failing_since     TIMESTAMPTZ,
    refusals          INT NOT NULL DEFAULT 0
);
CREATE INDEX peering_outbox_pending_idx ON peering_outbox (relationship_id, sequence_number) WHERE delivered_at IS NULL;
CREATE INDEX peering_outbox_item_idx ON peering_outbox (relationship_id, origin_item_id) WHERE origin_item_id IS NOT NULL;
CREATE INDEX peering_outbox_type_idx ON peering_outbox (relationship_id, origin_type_id, sequence_number)
    WHERE kind IN ('TYPE_LENT', 'TYPE_MATERIALIZED', 'TYPE_REACHABLE', 'TYPE_WITHDRAWN');
CREATE INDEX peering_outbox_refused_idx ON peering_outbox (relationship_id) WHERE delivered_at IS NULL AND refusal IS NOT NULL;

-- On the source, files' bytes to send, as units of their own (§3.7): one per binary per relationship, sent as soon as
-- it's queued, apart from the changes that need it (which wait for it). length: to choose its lane (small files have a
-- slot kept for them). made_from: a rendition's original, whose bytes go first, as the target records one against the
-- other. claimed_until: a node is sending it, until then (if the node goes, another takes it after). The rest as in
-- peering_outbox: a definite refusal is held until tried again; FAILED is tried again after growing waits.
CREATE TABLE peering_content_outbox (
    id              UUID PRIMARY KEY DEFAULT uuidv7(),
    relationship_id UUID NOT NULL REFERENCES peering_outbound(relationship_id) ON DELETE CASCADE,
    binary_id       UUID NOT NULL,
    origin_type_id  UUID NOT NULL,
    origin_item_id  UUID,
    length          BIGINT NOT NULL DEFAULT 0,
    made_from       UUID,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    attempts        INT NOT NULL DEFAULT 0,
    refusals        INT NOT NULL DEFAULT 0,
    refusal         TEXT,
    last_error      TEXT,
    failing_since   TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ,
    claimed_until   TIMESTAMPTZ,
    sent_at         TIMESTAMPTZ,
    UNIQUE (relationship_id, binary_id)
);
CREATE INDEX peering_content_outbox_unsent_idx ON peering_content_outbox (relationship_id, created_at) WHERE sent_at IS NULL;

-- How sending over an outbound relationship is going, made on first use: the last delivery sequence handed out (see
-- peering_outbox.delivery_sequence), the last status check and what went wrong with it, and whether the peer can't be
-- sent to now (§3.3): state set when it can't be reached, is down for maintenance, or doesn't recognise this domain.
-- Such a peer gets nothing but a probe, at next_probe_at; answered, state is cleared and delivery resumes. since: when
-- it entered its state; observed and detail: what was seen, for the admin.
CREATE TABLE peering_outbound_state (
    relationship_id        UUID PRIMARY KEY REFERENCES peering_outbound(relationship_id) ON DELETE CASCADE,
    last_delivery_sequence BIGINT NOT NULL DEFAULT 0,
    last_checked_at        TIMESTAMPTZ,
    last_check_error       TEXT,
    state                  TEXT CHECK (state IN ('UNREACHABLE', 'MAINTENANCE', 'NOT_RECOGNISED')),
    since                  TIMESTAMPTZ,
    observed               TEXT,
    detail                 TEXT,
    maintenance_until      TIMESTAMPTZ,
    maintenance_note       TEXT,
    failures               INT NOT NULL DEFAULT 0,
    next_probe_at          TIMESTAMPTZ,
    CHECK ((state IS NULL) = (since IS NULL) AND (state IS NULL) = (next_probe_at IS NULL))
);

-- What's foreign here (§11.3), behind PeeringOrigins / PeeringOriginWriter. A proxy is an ordinary local item of an
-- ordinary local item type; these tables are all that marks either as foreign. source: the id of the relationship it
-- arrived over. Ids are mapped, never reused, so a peer never chooses ids in the local id space.

-- A lent item type. kind (§11.12, §9): PLACEHOLDER (items held as empty proxies), REFERENCED (never held; read at
-- their source) or MATERIALIZED (held as copies). A removed lent type or trait keeps its row, so it's still known as
-- lent; lent again, its origin maps to the one made anew.
CREATE TABLE peering_type_origin (
    item_type_id     UUID PRIMARY KEY REFERENCES schema_item(id) ON DELETE CASCADE,
    source           TEXT NOT NULL,
    origin_type_id   UUID NOT NULL,
    kind             TEXT NOT NULL DEFAULT 'PLACEHOLDER' CHECK (kind IN ('PLACEHOLDER', 'REFERENCED', 'MATERIALIZED')),
    UNIQUE (source, origin_type_id)
);

CREATE TABLE peering_trait_origin (
    trait_id         UUID PRIMARY KEY REFERENCES schema_trait(id) ON DELETE CASCADE,
    source           TEXT NOT NULL,
    origin_trait_id  UUID NOT NULL,
    UNIQUE (source, origin_trait_id)
);

-- Which local property of a lent type or trait stands for which at the source, so a rename there is a rename here. No
-- FK: a removed property keeps its schema_property row, and its mapping is replaced if its origin comes back.
CREATE TABLE peering_property_origin (
    property_id         UUID PRIMARY KEY,
    source              TEXT NOT NULL,
    origin_property_id  UUID NOT NULL,
    UNIQUE (source, origin_property_id)
);

-- A proxy item. No FK: register_item.item_id isn't unique (a staged row beside the committed one during a write).
CREATE TABLE peering_item_origin (
    item_id          UUID PRIMARY KEY,
    source           TEXT NOT NULL,
    origin_item_id   UUID NOT NULL,
    UNIQUE (source, origin_item_id)
);

-- A received link: item-item, item-binary or binary-binary (§9.9-9.11). No FK: the link is deleted through the
-- journal, which forgets its row in the same transaction.
CREATE TABLE peering_link_origin (
    link_id        UUID PRIMARY KEY,
    source         TEXT NOT NULL,
    origin_link_id UUID NOT NULL,
    UNIQUE (source, origin_link_id)
);

-- The journal (§6), behind JournalStoreReader / JournalStoreWriter: what's been received from peers, apart from the
-- ledger. Lending, not giving: when the origin reclaims an item its entries are purged, leaving only a data-free record
-- that it was reclaimed (or released). item_id: the local proxy; payload: by local property id, as ledger payloads are.
CREATE TABLE journal_entry (
    id               UUID PRIMARY KEY DEFAULT uuidv7(),
    sequence_number  BIGINT GENERATED ALWAYS AS IDENTITY,
    source           TEXT NOT NULL,
    origin_item_id   UUID NOT NULL,
    item_id          UUID NOT NULL,
    entry_type       TEXT NOT NULL,
    payload          JSONB NOT NULL,
    received_date    TIMESTAMPTZ NOT NULL,
    received_by      UUID NOT NULL REFERENCES security_user(id)
);
CREATE INDEX journal_entry_origin_idx ON journal_entry (source, origin_item_id, sequence_number);
