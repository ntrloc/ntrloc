/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.changeset.ChangesetChangeLog;
import org.ntrloc.graph.configuration.changeset.ChangesetIdMap;
import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.configuration.changeset.ChangesetService;
import org.ntrloc.graph.configuration.changeset.OverrideReason;
import org.ntrloc.graph.configuration.changeset.OverrideResolution;
import org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoleService;
import org.ntrloc.graph.configuration.access.role.ChangesetRoles;
import org.ntrloc.graph.configuration.changeset.ChangesetService.ChangesetNotFoundException;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryStoreReader.CategoryOverride;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Categories in a changeset: each one an element, made, changed (name and description; its scope is fixed) or deleted
 * as an override with its live base, against its version; what the changeset changes and what needs reconciling with
 * live; and applying it, through AccessService. Checked against the changeset's own roles and pipelines: a category
 * they name can't be deleted. The only writer of ChangesetCategoryStore.
 */
@Service
public class ChangesetCategoryService {

    private static final String CREATED = "CREATED";
    private static final String UPDATED = "UPDATED";
    private static final String DELETED = "DELETED";
    private static final String APPLIED = "APPLIED";

    private static final Set<String> SCOPE_KINDS = Set.of("ITEM_TYPE", "TRAIT", "LINK_PERSPECTIVE");
    private static final Set<String> CATEGORY_EDITS = Set.of("category.updated", "category.deleted");

    /** How a category the changeset touches stands against live. */
    public enum ReasonKind {
        /** Live changed the category since the changeset's change was made: keep the changeset's, or take live's. */
        CONFLICT,
        /** Live deleted the category the changeset changes. */
        CATEGORY_GONE,
        /** Another category has the name the changeset gives. */
        NAME_TAKEN,
        /** The changeset deletes it, but a role or pipeline (as the changeset has them) still names it. */
        IN_USE
    }

    /**
     * A category as the changeset has it, with its version (an opaque token).
     *
     * @param category the category
     * @param version its version
     */
    public record VersionedCategory(CategoryRecord category, String version) {}

    /**
     * A category the changeset touches: CREATED, UPDATED or DELETED, with anything to settle.
     *
     * @param categoryId the category
     * @param name its name
     * @param change CREATED, UPDATED or DELETED
     * @param reconcile what to settle
     * @param version its version
     */
    public record CategoryChange(UUID categoryId, String name, String change, List<OverrideReason> reconcile, String version) {}

    /**
     * One applied change: APPLIED, ALREADY_LIVE, or DROPPED (it was gone).
     *
     * @param categoryId the category
     * @param name its name
     * @param change CREATED, UPDATED or DELETED
     * @param outcome APPLIED, ALREADY_LIVE, or DROPPED when it was gone
     */
    public record Applied(UUID categoryId, String name, String change, String outcome) {}

    private final ChangesetCategoryStoreWriter store;
    private final CategoryStoreReader liveCategories;
    private final AccessService accessService;
    private final ChangesetRoleService roles;
    private final ChangesetPipelineService pipelines;
    private final ChangeLog changeLog;
    private final ChangesetChangeLog changesetLog;
    private final ChangesetService changesets;

    /**
     * Creates the service.
     *
     * @param store stores the changeset's overrides
     * @param liveCategories live's categories
     * @param accessService applies categories to live
     * @param roles the changeset's roles
     * @param pipelines the changeset's pipelines
     * @param changeLog the live changelog
     * @param changesetLog the changeset's log
     * @param changesets the changeset registry
     */
    public ChangesetCategoryService(ChangesetCategoryStoreWriter store, CategoryStoreReader liveCategories, AccessService accessService,
                                    ChangesetRoleService roles, ChangesetPipelineService pipelines, ChangeLog changeLog,
                                    ChangesetChangeLog changesetLog, ChangesetService changesets) {
        this.store = store;
        this.liveCategories = liveCategories;
        this.accessService = accessService;
        this.roles = roles;
        this.pipelines = pipelines;
        this.changeLog = changeLog;
        this.changesetLog = changesetLog;
        this.changesets = changesets;
    }

    /**
     * The changeset element key of a category.
     *
     * @param categoryId the category
     * @return the key
     */
    public static String key(UUID categoryId) {
        return "category:" + categoryId;
    }

    // --- Reading ---

    /**
     * The categories as the changeset has them.
     *
     * @param changesetId the changeset
     * @return the categories
     */
    public ChangesetCategories categories(UUID changesetId) {
        return ChangesetCategories.of(liveCategories.getAllCategories(), store.categoryOverrides(changesetId));
    }

    /**
     * A category as the changeset has it, with its version.
     *
     * @param changesetId the changeset
     * @param categoryId the category
     * @return the category, or empty
     */
    public Optional<VersionedCategory> category(UUID changesetId, UUID categoryId) {
        return categories(changesetId).find(categoryId).map(c -> new VersionedCategory(c, changesets.versionOf(changesetId, key(categoryId))));
    }

    /**
     * What role warnings and impact judge by, as the changeset has it: its roles, assignments, categories and pipelines.
     *
     * @param changesetId the changeset
     * @return the role set
     */
    public org.ntrloc.graph.configuration.access.role.RoleWarnings.RoleSet roleSet(UUID changesetId) {
        ChangesetRoles view = roles.roles(changesetId);
        Map<UUID, List<org.ntrloc.graph.configuration.access.lang.Pipeline>> byType = new HashMap<>();
        pipelines.pipelines(changesetId).byItemType().values().forEach(p -> byType.put(p.itemTypeId(), List.of(p.pipeline())));
        return new org.ntrloc.graph.configuration.access.role.RoleWarnings.RoleSet(view.roles(), view.assignments(),
                categories(changesetId).categories(), byType);
    }

    // --- Changing ---

    /**
     * A new category in the changeset, with an id it keeps when applied. Refused (IllegalArgumentException) if it doesn't fit.
     *
     * @param scope the changeset
     * @param name its name
     * @param description its description
     * @param scopeKind what it scopes: an item type or a trait
     * @param scopeId the item type or trait
     * @return the category
     */
    @Transactional
    public VersionedCategory create(ChangesetScope scope, String name, @Nullable String description, String scopeKind, UUID scopeId) {
        if (scopeKind == null || !SCOPE_KINDS.contains(scopeKind)) throw new IllegalArgumentException("scopeKind must be one of: " + SCOPE_KINDS);
        if (scopeId == null) throw new IllegalArgumentException("scopeId is required");
        CategoryRecord created = new CategoryRecord(UUID.randomUUID(), requireName(name), description, scopeKind, scopeId);
        requireNameFree(scope.changesetId(), created);
        String version = changesets.holdForChange(scope, key(created.id()));
        store.putCategory(scope.changesetId(), new CategoryOverride(created.id(), true, false, created, changeLog.latestPosition()));
        changesetLog.append(scope.changesetId(), "category.created", key(created.id()), List.of(created.id(), scopeId), null, Map.of("name", created.name()));
        return new VersionedCategory(created, version);
    }

    /**
     * Renames or redescribes a category against the version it was read at. Empty when the changeset has no such category.
     *
     * @param scope the changeset
     * @param categoryId the category
     * @param name its name
     * @param description its description
     * @param version the version it was read at
     * @return the category, or empty
     */
    @Transactional
    public Optional<VersionedCategory> save(ChangesetScope scope, UUID categoryId, String name, @Nullable String description, String version) {
        Optional<CategoryRecord> before = categories(scope.changesetId()).find(categoryId);
        if (before.isEmpty()) return Optional.empty();
        CategoryRecord category = new CategoryRecord(categoryId, requireName(name), description, before.get().scopeKind(), before.get().scopeId());
        requireNameFree(scope.changesetId(), category);
        String newVersion = changesets.holdForChange(scope, key(categoryId), version);
        if (!category.equals(before.get())) {
            Optional<CategoryOverride> existing = override(scope.changesetId(), categoryId);
            boolean created = existing.map(CategoryOverride::created).orElse(false);
            long base = existing.map(CategoryOverride::basePosition).orElseGet(changeLog::latestPosition);
            store.putCategory(scope.changesetId(), new CategoryOverride(categoryId, created, false, category, base));
            changesetLog.append(scope.changesetId(), "category.updated", key(categoryId), List.of(categoryId),
                    Map.of("name", before.get().name()), Map.of("name", category.name()));
        }
        return Optional.of(new VersionedCategory(category, newVersion));
    }

    /**
     * Deletes a category in the changeset against the version it was read at; one it made is simply gone. Refused
     * (IllegalArgumentException) while a role or pipeline, as the changeset has them, names it. Empty when it has none.
     *
     * @param scope the changeset
     * @param categoryId the category
     * @param version the version it was read at
     * @return the new version, or empty
     */
    @Transactional
    public Optional<String> delete(ChangesetScope scope, UUID categoryId, String version) {
        Optional<CategoryRecord> category = categories(scope.changesetId()).find(categoryId);
        if (category.isEmpty()) return Optional.empty();
        AccessService.requireUnused(category.get().name(), categoryId, roles.roles(scope.changesetId()).roles(),
                pipelines.pipelines(scope.changesetId()).pipelines());
        String newVersion = changesets.holdForChange(scope, key(categoryId), version);
        Optional<CategoryOverride> existing = override(scope.changesetId(), categoryId);
        if (existing.map(CategoryOverride::created).orElse(false)) {
            store.removeCategory(scope.changesetId(), categoryId);
        } else {
            long base = existing.map(CategoryOverride::basePosition).orElseGet(changeLog::latestPosition);
            store.putCategory(scope.changesetId(), new CategoryOverride(categoryId, false, true, null, base));
        }
        changesetLog.append(scope.changesetId(), "category.deleted", key(categoryId), List.of(categoryId), Map.of("name", category.get().name()), null);
        return Optional.of(newVersion);
    }

    // --- Against live ---

    /**
     * The categories the changeset touches, with anything to settle.
     *
     * @param changesetId the changeset
     * @return the changes
     */
    public List<CategoryChange> changes(UUID changesetId) {
        ChangesetCategories view = categories(changesetId);
        List<CategoryChange> changes = new ArrayList<>();
        for (CategoryOverride o : store.categoryOverrides(changesetId)) {
            Optional<CategoryRecord> live = liveCategories.getAllCategories().stream().filter(c -> c.id().equals(o.categoryId())).findFirst();
            String name = o.category() != null ? o.category().name() : live.map(CategoryRecord::name).orElse("?");
            changes.add(new CategoryChange(o.categoryId(), name, changeOf(o), reasons(changesetId, o, live, view),
                    changesets.versionOf(changesetId, key(o.categoryId()))));
        }
        return changes;
    }

    /**
     * How many of its category changes have something to settle.
     *
     * @param changesetId the changeset
     * @return how many
     */
    public int unreconciled(UUID changesetId) {
        return changes(changesetId).stream().mapToInt(c -> c.reconcile().size()).sum();
    }

    /**
     * KEEP: the changeset's change stands, based on live as it is now. USE_LIVE or ABANDON: the change goes.
     *
     * @param scope the changeset
     * @param categoryId the category
     * @param resolution how to settle it
     * @param version the version it was read at
     * @return the new version
     */
    @Transactional
    public String reconcile(ChangesetScope scope, UUID categoryId, OverrideResolution resolution, String version) {
        String newVersion = changesets.holdForChange(scope, key(categoryId), version);
        CategoryOverride o = override(scope.changesetId(), categoryId).orElseThrow(ChangesetNotFoundException::new);
        if (resolution == OverrideResolution.KEEP) {
            boolean liveHasIt = liveCategories.getCategoryNames(Set.of(categoryId)).containsKey(categoryId);
            if (!liveHasIt && !o.created()) throw new IllegalArgumentException("live deleted the category: abandon the change, or make it again");
            store.putCategory(scope.changesetId(), new CategoryOverride(categoryId, o.created(), o.deleted(), o.category(), changeLog.latestPosition()));
        } else {
            store.removeCategory(scope.changesetId(), categoryId);
        }
        changesetLog.append(scope.changesetId(), "category.reconciled", key(categoryId), List.of(categoryId), null, Map.of("resolution", resolution.name()));
        return newVersion;
    }

    // --- Applying (parts of ChangesetApplyService.apply's transaction) ---

    /**
     * Changed categories, then new ones (so a new one may take a name a changed one gave up); before roles and pipelines.
     *
     * @param changesetId the changeset
     * @return what was applied
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Applied> apply(UUID changesetId) {
        List<Applied> applied = new ArrayList<>();
        List<CategoryOverride> overrides = store.categoryOverrides(changesetId);
        for (CategoryOverride o : overrides) {
            if (!o.created() && !o.deleted()) {
                boolean did = accessService.updateCategory(o.categoryId(), o.category().name(), o.category().description()).isPresent();
                applied.add(new Applied(o.categoryId(), o.category().name(), UPDATED, did ? APPLIED : "DROPPED"));
            }
        }
        for (CategoryOverride o : overrides) {
            if (o.created()) {
                CategoryRecord c = o.category();
                accessService.createCategory(c.id(), c.name(), c.description(), c.scopeKind(), c.scopeId());
                applied.add(new Applied(o.categoryId(), c.name(), CREATED, APPLIED));
            }
        }
        return applied;
    }

    /**
     * Deleted categories, last: after roles and pipelines have let go of them.
     *
     * @param changesetId the changeset
     * @return what was applied
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Applied> applyDeletes(UUID changesetId) {
        List<Applied> applied = new ArrayList<>();
        for (CategoryOverride o : store.categoryOverrides(changesetId).stream().filter(CategoryOverride::deleted).toList()) {
            String name = liveCategories.getCategoryNames(Set.of(o.categoryId())).get(o.categoryId());
            if (name == null) {
                applied.add(new Applied(o.categoryId(), "?", DELETED, "ALREADY_LIVE"));
            } else {
                accessService.deleteCategory(o.categoryId());
                applied.add(new Applied(o.categoryId(), name, DELETED, APPLIED));
            }
        }
        return applied;
    }

    // --- Helpers ---

    private static String changeOf(CategoryOverride o) {
        if (o.created()) return CREATED;
        return o.deleted() ? DELETED : UPDATED;
    }

    private List<OverrideReason> reasons(UUID changesetId, CategoryOverride o, Optional<CategoryRecord> live, ChangesetCategories view) {
        List<OverrideReason> reasons = new ArrayList<>();
        if (!o.created()) {
            if (live.isEmpty()) {
                if (!o.deleted()) reasons.add(OverrideReason.of(ReasonKind.CATEGORY_GONE, "Live has deleted this category.", OverrideResolution.ABANDON));
                return reasons;
            }
            boolean changedInLive = changeLog.entriesFor(key(o.categoryId()), o.basePosition()).stream().anyMatch(e -> CATEGORY_EDITS.contains(e.kind()));
            if (changedInLive) {
                reasons.add(OverrideReason.of(ReasonKind.CONFLICT, "Live has changed this category since the changeset's change was made.",
                        OverrideResolution.KEEP, OverrideResolution.USE_LIVE));
            }
        }
        if (o.category() != null && nameTaken(view, o.category())) {
            reasons.add(OverrideReason.of(ReasonKind.NAME_TAKEN, "Another category is called \"" + o.category().name() + "\".", OverrideResolution.ABANDON));
        }
        if (o.deleted()) {
            try {
                AccessService.requireUnused(live.map(CategoryRecord::name).orElse("?"), o.categoryId(), roles.roles(changesetId).roles(),
                        pipelines.pipelines(changesetId).pipelines());
            } catch (IllegalArgumentException e) {
                reasons.add(OverrideReason.of(ReasonKind.IN_USE, e.getMessage(), OverrideResolution.ABANDON));
            }
        }
        return reasons;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name is required");
        return name.trim();
    }

    private void requireNameFree(UUID changesetId, CategoryRecord category) {
        if (nameTaken(categories(changesetId), category)) throw new IllegalArgumentException("Another category is called \"" + category.name() + "\"");
    }

    private static boolean nameTaken(ChangesetCategories view, CategoryRecord category) {
        Map<String, UUID> byName = new HashMap<>();
        view.categories().forEach(c -> byName.put(c.name(), c.id()));
        UUID holder = byName.get(category.name());
        return holder != null && !holder.equals(category.id());
    }

    private Optional<CategoryOverride> override(UUID changesetId, UUID categoryId) {
        return store.categoryOverrides(changesetId).stream().filter(o -> o.categoryId().equals(categoryId)).findFirst();
    }

    // --- Cloning ---

    /**
     * The categories the changeset creates.
     *
     * @param changesetId the changeset
     * @return the categories' ids
     */
    public java.util.Set<UUID> createdCategoryIds(UUID changesetId) {
        java.util.Set<UUID> ids = new java.util.HashSet<>();
        store.categoryOverrides(changesetId).stream().filter(CategoryOverride::created).forEach(o -> ids.add(o.categoryId()));
        return ids;
    }

    /**
     * Copies the changeset's category overrides into its clone, created categories under their new ids.
     *
     * @param original the original
     * @param clone the clone
     * @param ids the clone's new ids
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void copyInto(UUID original, UUID clone, ChangesetIdMap ids) {
        for (CategoryOverride o : store.categoryOverrides(original)) {
            store.putCategory(clone, new CategoryOverride(ids.id(o.categoryId()), o.created(), o.deleted(), ids.value(o.category(), CategoryRecord.class),
                    o.basePosition()));
        }
    }
}
