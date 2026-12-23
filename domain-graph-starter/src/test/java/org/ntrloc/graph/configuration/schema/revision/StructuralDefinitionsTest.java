/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Kind;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Problem;
import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Property;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Which changes need a new structural revision (docs/ntrloc-schema-evolution-plan.md step 2.1): those an item that
// met the earlier definitions might not meet. And what keeps an item's values from meeting a revision (step 2.3).
class StructuralDefinitionsTest {

    private static final UUID TITLE = UUID.randomUUID();
    private static final UUID COLOUR = UUID.randomUUID();
    private static final UUID LIST = UUID.randomUUID();

    private static Property title(PropertyUsage usage) {
        return new Property(TITLE, "title", PropertyType.STRING, PropertyCardinality.SINGLE, usage, null, null);
    }

    private static Property colour(UUID list, List<String> values) {
        return new Property(COLOUR, "colour", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, list, values);
    }

    private static StructuralDefinitions of(Property... properties) {
        return new StructuralDefinitions(List.of(properties));
    }

    @Test
    void aNewRequiredProperty_tightens() {
        assertThat(of(title(PropertyUsage.REQUIRED)).tightens(of())).isTrue();
    }

    @Test
    void aNewOptionalProperty_doesnt() {
        assertThat(of(title(PropertyUsage.OPTIONAL)).tightens(of())).isFalse();
    }

    @Test
    void optionalToRequired_tightens_andBackDoesnt() {
        assertThat(of(title(PropertyUsage.REQUIRED)).tightens(of(title(PropertyUsage.OPTIONAL)))).isTrue();
        assertThat(of(title(PropertyUsage.OPTIONAL)).tightens(of(title(PropertyUsage.REQUIRED)))).isFalse();
    }

    // Required on create counts as optional for conformance: existing items needn't have it.
    @Test
    void requiredOnCreate_tightensOnlyWhenMadeRequired() {
        assertThat(of(title(PropertyUsage.REQUIRED_ON_CREATE)).tightens(of())).isFalse();
        assertThat(of(title(PropertyUsage.REQUIRED_ON_CREATE)).tightens(of(title(PropertyUsage.OPTIONAL)))).isFalse();
        assertThat(of(title(PropertyUsage.REQUIRED)).tightens(of(title(PropertyUsage.REQUIRED_ON_CREATE)))).isTrue();
        assertThat(problems(of(title(PropertyUsage.REQUIRED_ON_CREATE)), null, null)).isEmpty();
    }

    @Test
    void requiredOnCreate_cantBeClearedOnceSet() {
        StructuralDefinitions revision = of(title(PropertyUsage.REQUIRED_ON_CREATE));

        assertThat(revision.writeProblems(Map.of(TITLE, "A"), Map.of(), NAMES_NOW)).extracting(Problem::message)
                .containsExactly("'title' can't be cleared once set");
        assertThat(revision.writeProblems(Map.of(TITLE, "A"), Map.of(TITLE, "B"), NAMES_NOW)).isEmpty();
        assertThat(revision.writeProblems(Map.of(), Map.of(), NAMES_NOW)).isEmpty();
        assertThat(of(title(PropertyUsage.OPTIONAL)).writeProblems(Map.of(TITLE, "A"), Map.of(), NAMES_NOW)).isEmpty();
    }

    // Deprecated counts as optional for conformance, and deprecating needs no revision; its value is frozen.
    @Test
    void deprecated_isFrozen_andMakesNoRevision() {
        StructuralDefinitions revision = of(title(PropertyUsage.DEPRECATED));

        assertThat(revision.tightens(of(title(PropertyUsage.REQUIRED)))).isFalse();
        assertThat(problems(revision, null, null)).isEmpty();
        assertThat(revision.writeProblems(Map.of(TITLE, "A"), Map.of(TITLE, "B"), NAMES_NOW)).extracting(Problem::message)
                .containsExactly("'title' is deprecated and can't be changed");
        assertThat(revision.writeProblems(Map.of(TITLE, "A"), Map.of(), NAMES_NOW)).hasSize(1);
        assertThat(revision.writeProblems(Map.of(), Map.of(TITLE, "B"), NAMES_NOW)).hasSize(1);
        assertThat(revision.writeProblems(Map.of(TITLE, "A"), Map.of(TITLE, "A"), NAMES_NOW)).isEmpty();
    }

    @Test
    void anyChangeOfCardinality_tightens() {
        Property list = new Property(TITLE, "title", PropertyType.STRING, PropertyCardinality.LIST, PropertyUsage.OPTIONAL, null, null);

        assertThat(of(list).tightens(of(title(PropertyUsage.OPTIONAL)))).isTrue();
        assertThat(of(title(PropertyUsage.OPTIONAL)).tightens(of(list))).isTrue();
    }

    @Test
    void aRemovedProperty_aRename_orANewDescription_dont() {
        Property renamed = new Property(TITLE, "headline", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, null, null);

        assertThat(of().tightens(of(title(PropertyUsage.REQUIRED)))).isFalse();
        assertThat(of(renamed).tightens(of(title(PropertyUsage.OPTIONAL)))).isFalse();
    }

    @Test
    void aControlledList_tightensWhenItsNew_orLosesValues_butNotWhenItGainsThem() {
        Property free = colour(null, null);

        assertThat(of(colour(LIST, List.of("red", "blue"))).tightens(of(free))).isTrue();
        assertThat(of(colour(LIST, List.of("red"))).tightens(of(colour(LIST, List.of("red", "blue"))))).isTrue();
        assertThat(of(colour(LIST, List.of("red", "blue", "green"))).tightens(of(colour(LIST, List.of("red", "blue"))))).isFalse();
        assertThat(of(free).tightens(of(colour(LIST, List.of("red"))))).isFalse();
    }

    @Test
    void aDifferentControlledList_tightens() {
        assertThat(of(colour(UUID.randomUUID(), List.of("red"))).tightens(of(colour(LIST, List.of("red"))))).isTrue();
    }

    // --- Whether values meet a revision ---

    private static final Map<UUID, String> NAMES_NOW = Map.of(TITLE, "title", COLOUR, "colour");

    private static List<Kind> problems(StructuralDefinitions revision, Object title, Object colour) {
        Map<UUID, Object> values = new HashMap<>();
        values.put(TITLE, title);
        values.put(COLOUR, colour);
        return revision.problems(values, NAMES_NOW).stream().map(Problem::kind).toList();
    }

    @Test
    void valuesThatFit_haveNoProblems() {
        assertThat(problems(of(title(PropertyUsage.REQUIRED), colour(LIST, List.of("red"))), "Dune", "red")).isEmpty();
    }

    @Test
    void anUnsetRequiredProperty_isMissing() {
        assertThat(problems(of(title(PropertyUsage.REQUIRED)), null, null)).containsExactly(Kind.MISSING);
    }

    // "colour" exists now but not in this revision; a value for a property that no longer exists at all is ignored.
    @Test
    void aValueForAPropertyTheRevisionDoesntHave_isAProblem_butOneThatNoLongerExistsIsnt() {
        assertThat(problems(of(title(PropertyUsage.OPTIONAL)), "Dune", "red")).containsExactly(Kind.NOT_IN_REVISION);

        Map<UUID, Object> withGone = Map.of(TITLE, "Dune", UUID.randomUUID(), "anything");
        assertThat(of(title(PropertyUsage.OPTIONAL)).problems(withGone, NAMES_NOW)).isEmpty();
    }

    @Test
    void theWrongShape_type_orAValueOutsideTheList_areProblems() {
        Property set = new Property(TITLE, "title", PropertyType.STRING, PropertyCardinality.SET, PropertyUsage.OPTIONAL, null, null);

        assertThat(problems(of(title(PropertyUsage.OPTIONAL)), List.of("Dune"), null)).containsExactly(Kind.WRONG_SHAPE);
        assertThat(problems(of(set), List.of("Dune", "Dune"), null)).containsExactly(Kind.DUPLICATE);
        assertThat(problems(of(title(PropertyUsage.OPTIONAL)), 42, null)).containsExactly(Kind.WRONG_TYPE);
        assertThat(problems(of(colour(LIST, List.of("red"))), null, "green")).containsExactly(Kind.NOT_IN_LIST);
    }

    @Test
    void numbersInAList_compareByValue() {
        Property size = new Property(COLOUR, "size", PropertyType.DECIMAL, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, LIST, List.of("1", "2.5"));

        assertThat(problems(of(size), null, 1.0)).isEmpty();
        assertThat(problems(of(size), null, 2.50)).isEmpty();
        assertThat(problems(of(size), null, 3)).containsExactly(Kind.NOT_IN_LIST);
    }
}
