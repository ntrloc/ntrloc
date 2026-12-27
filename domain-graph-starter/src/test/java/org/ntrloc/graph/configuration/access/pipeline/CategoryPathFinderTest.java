/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Select;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

/** The ways to a category a Select's row adds: the row's own test, and -- for a conditional Select -- its "if" too. */
class CategoryPathFinderTest {

    private final UUID status = UUID.randomUUID();
    private final UUID region = UUID.randomUUID();
    private final UUID northern = UUID.randomUUID();

    /** These pipelines read only the item's own properties, so the finder never reads the register: it has none. */
    private final CategoryPathFinder finder = new CategoryPathFinder(null, null);

    private Condition equals(UUID property, String value) {
        return new Condition(UUID.randomUUID(), new StepToProperty(property, false, new Self()), new StringEqualsPredicate(null, value));
    }

    /** Start -> Select (one output; its "if": ifGate) with one row, region = North -> Northern -> End. */
    private Pipeline selectByRegion(List<Condition> signals, Gate ifGate, Condition north) {
        Select select = new Select(UUID.randomUUID(), ifGate, List.of(new AddCategories(UUID.randomUUID(), Gate.of(north.id()), List.of(northern))), false);
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(List.copyOf(signals), List.of(select), start, end,
                List.of(new Route(start.id(), List.of(select.id())), new Route(select.id(), List.of(end.id()))));
    }

    private List<CategoryPathFinder.Path> pathsToNorthern(Pipeline pipeline) {
        Map<UUID, List<Object>> values = Map.of(status, List.of("DRAFT", "ACTIVE"), region, List.of("South", "North"));
        return finder.pathsTo(Optional.of(pipeline), Set.of(northern), Map.of(), values::get, (property, value) -> true);
    }

    @Test
    void aConditionalSelectsRow_needsItsIf_andItsOwnTest() {
        Condition active = equals(status, "ACTIVE");
        Condition north = equals(region, "North");

        List<CategoryPathFinder.Path> paths = pathsToNorthern(selectByRegion(List.of(active, north), Gate.of(active.id()), north));

        assertThat(paths).singleElement().satisfies(path -> assertThat(path.steps())
                .extracting(CategoryPathFinder.Step::propertyId, CategoryPathFinder.Step::value)
                .containsExactlyInAnyOrder(tuple(status, "ACTIVE"), tuple(region, "North")));
    }

    @Test
    void anUnconditionalSelectsRow_needsOnlyItsOwnTest() {
        Condition north = equals(region, "North");

        List<CategoryPathFinder.Path> paths = pathsToNorthern(selectByRegion(List.of(north), Gate.UNCONDITIONAL, north));

        assertThat(paths).singleElement().satisfies(path -> assertThat(path.steps())
                .extracting(CategoryPathFinder.Step::propertyId, CategoryPathFinder.Step::value)
                .containsExactly(tuple(region, "North")));
    }
}
