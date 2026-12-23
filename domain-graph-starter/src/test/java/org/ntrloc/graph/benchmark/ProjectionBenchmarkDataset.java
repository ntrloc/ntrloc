/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.benchmark;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.CarrierBlock;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.SignalBlock;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;

import tools.jackson.databind.JsonNode;

// Seeds the benchmark's dataset entirely through ntrloc's HTTP APIs, as an admin:
//
// - BenchAsset, with subtypes BenchProduct and BenchPart (for cross-type projection), and
//   BenchSupplier, linked to products (products see "suppliers", suppliers see "products");
// - four region categories, applied by each concrete type's category decision pipeline from the item's
//   region, so every item carries exactly one;
// - a non-admin in a "bench-readers" group that may read items marked North (and their properties
//   and links), so a quarter of the data is visible to them -- the permission-filtered path.
//
// Values come from a fixed seed, so every run builds the same data.
final class ProjectionBenchmarkDataset {

    static final String ASSET = "BenchAsset";
    static final String PRODUCT = "BenchProduct";
    static final String PART = "BenchPart";
    static final String SUPPLIER = "BenchSupplier";
    static final String SUPPLIERS = "suppliers";
    static final String PRODUCTS = "products";
    static final List<String> REGIONS = List.of("North", "South", "East", "West");
    static final String VISIBLE_REGION = "North";
    static final String VIDEO = "BenchVideo";
    static final String MEDIA = "media";

    private static final int BATCH_SIZE = 250;

    record Size(int products, int parts, int suppliers) {}

    // What the scenarios need to know about what was seeded.
    record Seeded(Size size, String userToken, String readerGroupId, UUID visibleProductId, long seedMillis) {

        long visibleProducts() {
            return regionCount(size.products());
        }

        long visibleAssets() {
            return regionCount(size.products()) + regionCount(size.parts());
        }

        // Items are assigned regions round-robin, so the visible region holds every fourth one.
        private static long regionCount(int total) {
            return (total + REGIONS.size() - 1) / REGIONS.size();
        }
    }

    private final BenchmarkHttp http;
    private final String adminToken;
    private final Random random = new Random(42);

    ProjectionBenchmarkDataset(BenchmarkHttp http, String adminToken) {
        this.http = http;
        this.adminToken = adminToken;
    }

    Seeded seed(Size size) {
        long started = System.nanoTime();
        createSchema();
        JsonNode schema = http.get(adminToken, "/api/admin/schema");
        // Categories belong to a type (roles check it): assets' region categories for products and parts,
        // suppliers' own for suppliers.
        Map<String, UUID> assetCategories = createRegionCategories(itemTypeId(schema, ASSET), "Bench");
        Map<String, UUID> supplierCategories = createRegionCategories(itemTypeId(schema, SUPPLIER), "Bench supplier");
        UUID regionPropertyId = propertyId(schema, ASSET, "region");
        for (String type : List.of(PRODUCT, PART, SUPPLIER)) {
            setRegionPipeline(itemTypeId(schema, type), regionPropertyId(schema, type, regionPropertyId),
                    type.equals(SUPPLIER) ? supplierCategories : assetCategories);
        }
        Reader reader = createReader(schema, assetCategories.get(VISIBLE_REGION), supplierCategories.get(VISIBLE_REGION));

        List<UUID> suppliers = createItems(SUPPLIER, size.suppliers(), null);
        List<UUID> products = createItems(PRODUCT, size.products(), suppliers);
        createItems(PART, size.parts(), null);
        long seedMillis = (System.nanoTime() - started) / 1_000_000;
        return new Seeded(size, reader.token(), reader.groupId(), products.getFirst(), seedMillis);
    }

    private void createSchema() {
        List<CreatePropertyDefinitionMutation> assetProperties = List.of(
                property("name", PropertyType.STRING, false),
                property("sku", PropertyType.STRING, false),
                property("region", PropertyType.STRING, true),
                property("price", PropertyType.DECIMAL, true),
                property("quantity", PropertyType.INTEGER, true));
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(
                new CreateItemDefinitionMutation(ASSET, "Benchmark supertype", assetProperties, null, false, null),
                new CreateItemDefinitionMutation(SUPPLIER, "Benchmark supplier", List.of(
                        property("name", PropertyType.STRING, false),
                        property("region", PropertyType.STRING, true)), null, false, null)), DefinitionMutation.class);

        UUID assetId = itemTypeId(http.get(adminToken, "/api/admin/schema"), ASSET);
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(
                new CreateItemDefinitionMutation(PRODUCT, "Benchmark product", List.of(), assetId, false, null),
                new CreateItemDefinitionMutation(PART, "Benchmark part", List.of(), assetId, false, null)), DefinitionMutation.class);

        JsonNode schema = http.get(adminToken, "/api/admin/schema");
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(itemTypeId(schema, PRODUCT), SUPPLIERS, "Benchmark", 0, null),
                new CreatePerspectiveDefinitionMutation(itemTypeId(schema, SUPPLIER), PRODUCTS, "Benchmark", 0, null)))),
                DefinitionMutation.class);
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyType type, boolean facetable) {
        return new CreatePropertyDefinitionMutation(name, "Benchmark", type, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, facetable);
    }

    private Map<String, UUID> createRegionCategories(UUID scopeItemTypeId, String prefix) {
        // Categories change through a changeset (docs/ntrloc-changesets-plan.md Phase 3): made in one, applied at once.
        Map<String, UUID> categories = new LinkedHashMap<>();
        String changesetId = http.post(adminToken, "/api/changesets", Map.of("name", "Bench " + prefix)).get("id").asString();
        for (String region : REGIONS) {
            JsonNode category = http.post(adminToken, "/api/changesets/" + changesetId + "/categories", Map.of(
                    "name", prefix + " " + region, "description", "Benchmark region category",
                    "scopeKind", "ITEM_TYPE", "scopeId", scopeItemTypeId));
            categories.put(region, UUID.fromString(category.get("id").asString()));
        }
        http.post(adminToken, "/api/changesets/" + changesetId + "/apply", Map.of());
        return categories;
    }

    // A subtype's region property is its supertype's; a supplier has its own.
    private static UUID regionPropertyId(JsonNode schema, String type, UUID assetRegionPropertyId) {
        return type.equals(SUPPLIER) ? propertyId(schema, SUPPLIER, "region") : assetRegionPropertyId;
    }

    // Replaces the type's auto-created pipeline with one that adds the category for the item's region.
    private void setRegionPipeline(UUID itemTypeId, UUID regionPropertyId, Map<String, UUID> categories) {
        List<SignalBlock> conditions = new ArrayList<>();
        List<CarrierBlock> adds = new ArrayList<>();
        for (var category : categories.entrySet()) {
            var condition = new Condition(UUID.randomUUID(), new StepToProperty(regionPropertyId, false, new Self()),
                    new StringEqualsPredicate(null, category.getKey()));
            conditions.add(condition);
            adds.add(new AddCategories(UUID.randomUUID(), Gate.of(condition.id()), List.of(category.getValue())));
        }
        var start = new Start(UUID.randomUUID());
        var end = new End(UUID.randomUUID());
        List<Route> routes = new ArrayList<>();
        UUID previous = start.id();
        for (CarrierBlock add : adds) {
            routes.add(new Route(previous, List.of(add.id())));
            previous = add.id();
        }
        routes.add(new Route(previous, List.of(end.id())));
        var pipeline = new Pipeline(UUID.randomUUID(), conditions, adds, start, end, routes);

        // Saved whole in a changeset, with the version it was read at, and applied.
        String changesetId = http.post(adminToken, "/api/changesets", Map.of("name", "Bench pipeline")).get("id").asString();
        String uri = "/api/changesets/" + changesetId + "/pipelines/by-item-type/" + itemTypeId;
        Map<String, Object> update = new HashMap<>();
        update.put("pipeline", pipeline);
        update.put("layout", null);
        update.put("version", http.get(adminToken, uri).get("version").asString());
        http.put(adminToken, uri, update);
        http.post(adminToken, "/api/changesets/" + changesetId + "/apply", Map.of());
    }

    private record Reader(String token, String groupId) {}

    // A non-admin who can read North items, their properties and their links -- and nothing else: one viewer
    // role per type (docs/ntrloc-roles-plan.md A.4), held through a group.
    private Reader createReader(JsonNode schema, UUID visibleAssetCategoryId, UUID visibleSupplierCategoryId) {
        JsonNode everyone = null;
        for (JsonNode group : http.get(adminToken, "/api/admin/user-groups")) {
            if (group.get("name").asString().equals("everyone")) {
                everyone = group;
            }
        }
        if (everyone == null) {
            throw new IllegalStateException("No 'everyone' group");
        }
        String userId = http.post(adminToken, "/api/admin/users", Map.of(
                "displayName", "Bench Reader", "email", "bench-reader@example.com",
                "password", "bench-" + UUID.randomUUID(), "role", "USER")).get("id").asString();
        // Groups change through a changeset (docs/ntrloc-changesets-plan.md Phase 4): made with its member, applied.
        String changeset = "/api/changesets/" + http.post(adminToken, "/api/changesets", Map.of("name", "Bench readers")).get("id").asString();
        JsonNode group = http.post(adminToken, changeset + "/admin/user-groups",
                Map.of("name", "bench-readers", "parentUserGroupId", everyone.get("id").asString()));
        String groupId = group.get("id").asString();
        http.post(adminToken, changeset + "/admin/user-groups/" + groupId + "/members",
                Map.of("userId", userId, "version", group.get("version").asString()));
        http.post(adminToken, changeset + "/apply", Map.of());

        List<Map<String, Object>> assetProperties = properties(schema, ASSET);
        viewerRole(schema, ASSET, visibleAssetCategoryId, assetProperties, null, groupId);
        viewerRole(schema, PART, visibleAssetCategoryId, assetProperties, null, groupId);
        viewerRole(schema, PRODUCT, visibleAssetCategoryId, assetProperties, perspectiveId(schema, PRODUCT, SUPPLIERS), groupId);
        viewerRole(schema, SUPPLIER, visibleSupplierCategoryId, properties(schema, SUPPLIER), perspectiveId(schema, SUPPLIER, PRODUCTS), groupId);
        return new Reader(http.post(adminToken, "/api/admin/users/" + userId + "/tokens",
                Map.of("name", "projection-benchmark")).get("token").asString(), groupId);
    }

    private static List<Map<String, Object>> properties(JsonNode schema, String type) {
        List<Map<String, Object>> properties = new ArrayList<>();
        for (JsonNode property : itemType(schema, type).get("properties")) {
            properties.add(Map.of("propertyId", property.get("id").asString()));
        }
        return properties;
    }

    private void viewerRole(JsonNode schema, String type, UUID categoryId, List<Map<String, Object>> properties, UUID perspectiveId,
                            String groupId) {
        viewerRole(schema, type, categoryId, properties, perspectiveId, List.of(), groupId);
    }

    private void viewerRole(JsonNode schema, String type, UUID categoryId, List<Map<String, Object>> properties, UUID perspectiveId,
                            List<Map<String, Object>> binaryLinks, String groupId) {
        Map<String, Object> role = new HashMap<>();
        role.put("itemTypeId", itemTypeId(schema, type));
        role.put("name", "Bench " + type + " reader");
        role.put("kind", "VIEWER");
        role.put("categoryIds", List.of(categoryId));
        role.put("properties", properties);
        role.put("links", perspectiveId == null ? List.of() : List.of(Map.of("perspectiveId", perspectiveId)));
        role.put("binaryLinks", binaryLinks);
        // Roles change through a changeset (docs/ntrloc-changesets-plan.md step 1.3): one per role, applied at once.
        String changesetId = http.post(adminToken, "/api/changesets", Map.of("name", "Bench " + type)).get("id").asString();
        // Made whole, with who holds it.
        role.put("assignments", List.of(Map.of("principalType", "USER_GROUP", "principalId", groupId)));
        http.post(adminToken, "/api/changesets/" + changesetId + "/roles", role);
        http.post(adminToken, "/api/changesets/" + changesetId + "/apply", Map.of());
    }

    // Videos (docs/ntrloc-binary-space-plan.md §7, phase 7): BenchVideo, holding one video through its `media` binary
    // link, with region categories as the assets have, and the reader's group seeing North videos and their media.
    void createVideoSchema(String readerGroupId) {
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(
                new CreateItemDefinitionMutation(VIDEO, "Benchmark video", List.of(
                        property("name", PropertyType.STRING, false),
                        property("region", PropertyType.STRING, true)), null, false, null)), DefinitionMutation.class);
        JsonNode schema = http.get(adminToken, "/api/admin/schema");
        UUID videoType = itemTypeId(schema, VIDEO);
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(new CreateBinaryLinkDefinitionMutation(
                new CreateBinaryLinkPerspectiveDefinitionMutation(videoType, null, MEDIA, "Benchmark", 0, 1, "video"), List.of(), List.of())),
                DefinitionMutation.class);
        Map<String, UUID> categories = createRegionCategories(videoType, "Bench video");
        setRegionPipeline(videoType, propertyId(schema, VIDEO, "region"), categories);
        schema = http.get(adminToken, "/api/admin/schema");
        String media = itemType(schema, VIDEO).get("binaryLinks").get(MEDIA).get("id").asString();
        viewerRole(schema, VIDEO, categories.get(VISIBLE_REGION), properties(schema, VIDEO), null,
                List.of(Map.of("perspectiveId", media, "canAdd", false, "canEdit", false, "canRemove", false,
                        "properties", List.of(), "addProperties", List.of())), readerGroupId);
    }

    // Videos numbered from `from`, one per binary in `binaries`, each holding it through `media`. Returns their ids,
    // in order, so video i has region REGIONS[i % 4].
    List<UUID> createVideos(int from, List<UUID> binaries) {
        List<UUID> ids = new ArrayList<>(binaries.size());
        for (int start = 0; start < binaries.size(); start += BATCH_SIZE) {
            List<ItemMutation> items = new ArrayList<>();
            List<BinaryLinkMutation> held = new ArrayList<>();
            for (int i = start; i < Math.min(start + BATCH_SIZE, binaries.size()); i++) {
                int n = from + i;
                String refId = "v" + n;
                items.add(new ItemCreateMutation(refId, VIDEO, Map.of("name", "%s %06d".formatted(VIDEO, n), "region", REGIONS.get(n % REGIONS.size()))));
                held.add(new BinaryLinkCreateMutation(new NewItemReference(refId), MEDIA, binaries.get(i), Map.of()));
            }
            JsonNode response = http.post(adminToken, "/api/mutation", new MutationRequest(items, List.of(), held, null));
            for (JsonNode item : response.get("items")) {
                ids.add(UUID.fromString(item.get("itemId").asString()));
            }
        }
        return ids;
    }

    // Creates `count` items in batches; products each link to a supplier. Returns ids in creation
    // order, so item i has region REGIONS[i % 4].
    private List<UUID> createItems(String type, int count, List<UUID> suppliers) {
        List<UUID> ids = new ArrayList<>(count);
        for (int start = 0; start < count; start += BATCH_SIZE) {
            List<ItemMutation> items = new ArrayList<>();
            List<ItemLinkMutation> links = new ArrayList<>();
            for (int i = start; i < Math.min(start + BATCH_SIZE, count); i++) {
                String refId = "i" + i;
                items.add(new ItemCreateMutation(refId, type, properties(type, i)));
                if (suppliers != null) {
                    links.add(new ItemLinkCreateMutation(
                            new NewItemReference(refId), SUPPLIERS, new ExistingItemReference(suppliers.get(i % suppliers.size())),
                            Map.of()));
                }
            }
            JsonNode response = http.post(adminToken, "/api/mutation", new MutationRequest(items, links));
            for (JsonNode item : response.get("items")) {
                ids.add(UUID.fromString(item.get("itemId").asString()));
            }
        }
        return ids;
    }

    private Map<String, Object> properties(String type, int i) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("name", "%s %06d".formatted(type, i));
        properties.put("region", REGIONS.get(i % REGIONS.size()));
        if (!type.equals(SUPPLIER)) {
            properties.put("sku", "SKU-" + Integer.toHexString(random.nextInt()));
            properties.put("price", BigDecimal.valueOf(1 + random.nextDouble() * 999).setScale(2, RoundingMode.HALF_UP));
            properties.put("quantity", random.nextInt(1000));
        }
        return properties;
    }

    static JsonNode itemType(JsonNode schema, String name) {
        for (JsonNode item : schema.get("items")) {
            if (item.get("name").asString().equals(name)) {
                return item;
            }
        }
        throw new IllegalStateException("No item type " + name);
    }

    static UUID itemTypeId(JsonNode schema, String name) {
        return UUID.fromString(itemType(schema, name).get("id").asString());
    }

    static UUID propertyId(JsonNode schema, String itemType, String property) {
        for (JsonNode p : itemType(schema, itemType).get("properties")) {
            if (p.get("name").asString().equals(property)) {
                return UUID.fromString(p.get("id").asString());
            }
        }
        throw new IllegalStateException("No property " + itemType + "." + property);
    }

    static UUID perspectiveId(JsonNode schema, String itemType, String perspective) {
        return UUID.fromString(itemType(schema, itemType).get("links").get(perspective).get(0).get("id").asString());
    }
}
