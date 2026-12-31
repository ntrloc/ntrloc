/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyGroupDefinitionMutation;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Property criteria compare a property's stored value with the criterion's as the property's own type: numbers as
 * numbers (9 before 10; 30 equal to 30.0, however each was stored), dates and date-times in time order (one instant at
 * any offset), booleans as booleans, and text as text. A pattern ("contains") is always text. A property holding a list
 * matches when any of its values does (not equals: when none does), each compared as its type; a property in a group is
 * named by its dot-path. A criterion whose value isn't of the property's type is refused. Each test tags its own items.
 */
class PropertyCriteriaIntegrationTest extends AbstractIntegrationTest {

    private static final String TYPE = "CriteriaThing";

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private ItemProjectionEngine projectionEngine;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private UserStore userStore;

    private UUID actor;
    private String tag;

    @BeforeEach
    void aTypeWithEveryKindOfProperty() {
        if (schemaService.getAdminSchema().items().stream().noneMatch(t -> t.name().equals(TYPE))) {
            schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(TYPE, "d", List.of(
                    property("tag", PropertyType.STRING),
                    property("name", PropertyType.STRING),
                    property("pages", PropertyType.INTEGER),
                    property("height", PropertyType.DECIMAL),
                    property("published", PropertyType.DATE),
                    property("arrived", PropertyType.DATETIME),
                    property("inPrint", PropertyType.BOOLEAN),
                    new CreatePropertyDefinitionMutation("printings", "d", PropertyType.INTEGER, PropertyCardinality.LIST, PropertyUsage.OPTIONAL, false),
                    new CreatePropertyDefinitionMutation("audiences", "d", PropertyType.STRING, PropertyCardinality.SET, PropertyUsage.OPTIONAL, false)),
                    null, false, "name", List.of(), List.of(new CreatePropertyGroupDefinitionMutation("dimensions", "d",
                    List.of(property("depth", PropertyType.DECIMAL)), List.of())))));
        }
        tag = UUID.randomUUID().toString();
        actor = userStore.createUser("Criteria Test Actor", "criteria-" + UUID.randomUUID() + "@example.com", true).id();
    }

    @Test
    void integers_compareAsNumbers() {
        thing("nine", Map.of("pages", 9));
        thing("ten", Map.of("pages", 10));
        thing("hundred", Map.of("pages", 100));

        assertThat(names("pages", Operator.GREATER_THAN, "9")).containsExactlyInAnyOrder("ten", "hundred");
        assertThat(names("pages", Operator.GREATER_THAN_OR_EQUAL, "10")).containsExactlyInAnyOrder("ten", "hundred");
        assertThat(names("pages", Operator.LESS_THAN, "10")).containsExactly("nine");
        assertThat(names("pages", Operator.LESS_THAN_OR_EQUAL, "10")).containsExactlyInAnyOrder("nine", "ten");
        assertThat(names("pages", Operator.EQUALS, "10")).containsExactly("ten");
        assertThat(names("pages", Operator.NOT_EQUALS, "10")).containsExactlyInAnyOrder("nine", "hundred");
    }

    @Test
    void decimals_compareAsNumbers_howeverEachWasStored() {
        thing("whole", Map.of("height", 30));
        thing("point zero", Map.of("height", 30.0));
        thing("short", Map.of("height", 9.5));
        thing("taller", Map.of("height", 10.25));

        assertThat(names("height", Operator.EQUALS, "30")).containsExactlyInAnyOrder("whole", "point zero");
        assertThat(names("height", Operator.EQUALS, "30.0")).containsExactlyInAnyOrder("whole", "point zero");
        assertThat(names("height", Operator.GREATER_THAN, "9.5")).containsExactlyInAnyOrder("taller", "whole", "point zero");
        assertThat(names("height", Operator.LESS_THAN, "10")).containsExactly("short");
    }

    @Test
    void dates_compareInCalendarOrder() {
        thing("winter", Map.of("published", "2024-02-01"));
        thing("autumn", Map.of("published", "2024-10-01"));
        thing("next year", Map.of("published", "2025-01-15"));

        assertThat(names("published", Operator.EQUALS, "2024-10-01")).containsExactly("autumn");
        assertThat(names("published", Operator.GREATER_THAN, "2024-02-01")).containsExactlyInAnyOrder("autumn", "next year");
        assertThat(names("published", Operator.LESS_THAN_OR_EQUAL, "2024-10-01")).containsExactlyInAnyOrder("winter", "autumn");
    }

    @Test
    void dateTimes_compareAsInstants_atWhateverOffset() {
        thing("morning", Map.of("arrived", "2024-05-01T10:00:00Z"));
        thing("evening", Map.of("arrived", "2024-05-01T18:00:00Z"));

        assertThat(names("arrived", Operator.EQUALS, "2024-05-01T12:00:00+02:00")).containsExactly("morning");
        assertThat(names("arrived", Operator.GREATER_THAN, "2024-05-01T12:00:00Z")).containsExactly("evening");
    }

    @Test
    void booleans_compareAsBooleans() {
        thing("in print", Map.of("inPrint", true));
        thing("out of print", Map.of("inPrint", false));

        assertThat(names("inPrint", Operator.EQUALS, "true")).containsExactly("in print");
        assertThat(names("inPrint", Operator.EQUALS, "FALSE")).containsExactly("out of print");
        assertThat(names("inPrint", Operator.NOT_EQUALS, "true")).containsExactly("out of print");
    }

    @Test
    void text_comparesAsText_andAPatternIsTextWhateverTheType() {
        thing("apple", Map.of("pages", 120));
        thing("banana", Map.of("pages", 300));

        assertThat(names("name", Operator.EQUALS, "apple")).containsExactly("apple");
        assertThat(names("name", Operator.LESS_THAN, "b")).containsExactly("apple");
        assertThat(names("name", Operator.LIKE, "%NAN%")).as("case aside").containsExactly("banana");
        assertThat(names("pages", Operator.LIKE, "%2%")).containsExactly("apple");
    }

    @Test
    void aList_matchesWhenAnyOfItsValuesDoes_eachComparedAsItsType() {
        thing("reprinted", Map.of("printings", List.of(3, 12)));
        thing("once", Map.of("printings", List.of(9)));

        assertThat(names("printings", Operator.EQUALS, "12")).containsExactly("reprinted");
        assertThat(names("printings", Operator.GREATER_THAN, "10")).as("12 is; 9 isn't, though '9' > '10' as text").containsExactly("reprinted");
        assertThat(names("printings", Operator.NOT_EQUALS, "12")).as("none of its values is 12").containsExactly("once");
    }

    @Test
    void aSet_matchesWhenAnyOfItsValuesDoes() {
        thing("for teens", Map.of("audiences", List.of("Teens", "Adults")));
        thing("for children", Map.of("audiences", List.of("Children")));

        assertThat(names("audiences", Operator.EQUALS, "Teens")).containsExactly("for teens");
        assertThat(names("audiences", Operator.NOT_EQUALS, "Teens")).containsExactly("for children");
    }

    @Test
    void aPropertyInAGroup_isNamedByItsPath_andComparedAsItsType() {
        thing("shallow", Map.of("dimensions.depth", 9));
        thing("deep", Map.of("dimensions.depth", 10));

        assertThat(names("dimensions.depth", Operator.GREATER_THAN, "9")).containsExactly("deep");
    }

    @Test
    void aValueThatIsntOfThePropertysType_isRefused() {
        assertThatThrownBy(() -> names("pages", Operator.EQUALS, "many")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("'many' isn't a value of type INTEGER, as 'pages' needs");
        assertThatThrownBy(() -> names("height", Operator.LESS_THAN, "tall")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DECIMAL");
        assertThatThrownBy(() -> names("published", Operator.GREATER_THAN, "yesterday")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DATE");
        assertThatThrownBy(() -> names("inPrint", Operator.EQUALS, "maybe")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("BOOLEAN");
    }

    /** The names of this test's things matching one criterion. */
    private List<String> names(String property, Operator operator, String value) {
        var spec = new CollectionProjectionSpec(TYPE, "name", "ASC", new AndPredicate(List.of(
                new PropertyValuePredicate("tag", Operator.EQUALS, tag), new PropertyValuePredicate(property, operator, value))));
        return projectionEngine.project(type().id(), spec).items().stream().map(i -> (String) i.properties().get("name")).toList();
    }

    /** One of this test's things, with these values by property path, stored as they are given. */
    private void thing(String name, Map<String, Object> values) {
        Map<UUID, Object> properties = new HashMap<>();
        properties.put(propertyId("tag"), tag);
        properties.put(propertyId("name"), name);
        values.forEach((path, value) -> properties.put(propertyId(path), value));
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(UUID.randomUUID(), type().id(), properties, Map.of(), Set.of())), txn, actor,
                OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    private UUID propertyId(String path) {
        String[] names = path.split("\\.");
        List<AdminPropertyDefinitionView> properties = names.length == 1 ? type().properties()
                : type().groups().stream().filter(g -> g.name().equals(names[0])).findFirst().orElseThrow().properties();
        return properties.stream().filter(p -> p.name().equals(names[names.length - 1])).findFirst().orElseThrow().id();
    }

    private AdminItemDefinitionView type() {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(TYPE)).findFirst().orElseThrow();
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyType type) {
        return new CreatePropertyDefinitionMutation(name, "d", type, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }
}
