package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.predicate.AddCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.CarrierBlock;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.Filter;
import org.ntrloc.graph.configuration.access.lang.predicate.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.Quantity;
import org.ntrloc.graph.configuration.access.lang.predicate.RemoveCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Route;
import org.ntrloc.graph.configuration.access.lang.predicate.Select;
import org.ntrloc.graph.configuration.access.lang.predicate.SetCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

// Pins down the carrier side from "Category actions: carriers and virtual blocks": AddCategories/
// RemoveCategories/SetCategories need at least 1 category and an optional Gate; Filter has no categories at all
// and a mandatory signal; Start/End are pure source/sink; Route is the one place carrier fan-out/
// fan-in connectivity lives, separate from the (tree-shaped) block definitions themselves.
class CarrierBlockTest {

    @Test
    void addCategoriesRequiresAtLeastOneCategory() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new AddCategories(UUID.randomUUID(), null, List.of()));
    }

    @Test
    void addCategoriesGateIsOptional() {
        AddCategories unconditional = new AddCategories(UUID.randomUUID(), null, List.of(UUID.randomUUID()));
        assertThat(unconditional.gate().isUnconditional()).isTrue();
    }

    @Test
    void removeCategoriesSameShapeAsAddCategories() {
        RemoveCategories remove = new RemoveCategories(UUID.randomUUID(), Gate.of(UUID.randomUUID()), List.of(UUID.randomUUID()));
        assertThat(remove.categoryIds()).hasSize(1);
    }

    @Test
    void setCategoriesSameShapeToo() {
        SetCategories set = new SetCategories(UUID.randomUUID(), null, List.of(UUID.randomUUID(), UUID.randomUUID()));
        assertThat(set.categoryIds()).hasSize(2);
    }

    @Test
    void filterHasNoCategoriesAndASignalIsMandatory() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new Filter(UUID.randomUUID(), null));
    }

    @Test
    void filterConstructsWithAMandatorySignal() {
        Filter filter = new Filter(UUID.randomUUID(), Gate.of(UUID.randomUUID()));
        assertThat(filter.signal()).isNotNull();
    }

    @Test
    void gateWithNoConditionPinsIsUnconditional() {
        assertThat(Gate.UNCONDITIONAL.isUnconditional()).isTrue();
        assertThat(new Gate(null, null).isUnconditional()).isTrue();
    }

    @Test
    void gateOfASingleConditionDefaultsQuantityToAll() {
        UUID conditionId = UUID.randomUUID();
        Gate gate = Gate.of(conditionId);
        assertThat(gate.conditionOutputPinIds()).containsExactly(conditionId);
        assertThat(gate.quantity()).isEqualTo(Quantity.ALL);
        assertThat(gate.isUnconditional()).isFalse();
    }

    @Test
    void selectRequiresAtLeastOneAdd() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new Select(UUID.randomUUID(), null, List.of()));
    }

    @Test
    void selectGateIsOptional_defaultingToUnconditional() {
        AddCategories row = new AddCategories(UUID.randomUUID(), Gate.of(UUID.randomUUID()), List.of(UUID.randomUUID()));
        Select select = new Select(UUID.randomUUID(), null, List.of(row));
        assertThat(select.gate().isUnconditional()).isTrue();
    }

    @Test
    void selectsRowsAreOrdinaryAddCategoriesEachWithItsOwnId() {
        // Nothing Select-specific about a row's own shape -- it's exactly the same AddCategories any
        // standalone carrier block already is, independently gated, independently addressable.
        AddCategories nature = new AddCategories(UUID.randomUUID(), Gate.of(UUID.randomUUID()), List.of(UUID.randomUUID()));
        AddCategories weddings = new AddCategories(UUID.randomUUID(), Gate.of(UUID.randomUUID()), List.of(UUID.randomUUID()));
        Select select = new Select(UUID.randomUUID(), Gate.UNCONDITIONAL, List.of(nature, weddings));

        assertThat(select.adds()).containsExactly(nature, weddings);
        assertThat(nature.id()).isNotEqualTo(weddings.id());
    }

    @Test
    void startAndEndAreSingleFieldSourceAndSink() {
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        assertThat(start).isInstanceOf(CarrierBlock.class);
        assertThat(end).isInstanceOf(CarrierBlock.class);
    }

    @Test
    void routeSupportsFanOutFromOneSourceToManyTargets() {
        UUID source = UUID.randomUUID();
        UUID targetA = UUID.randomUUID();
        UUID targetB = UUID.randomUUID();

        Route route = new Route(source, List.of(targetA, targetB));

        assertThat(route.inputPinIds()).containsExactly(targetA, targetB);
    }

    @Test
    void fanInIsJustTwoSeparateRoutesSharingTheSameTarget() {
        // No combining node needed -- implicit carrier merge means two independent Route entries
        // naming the same inputPinId is already a complete description of fan-in.
        UUID end = UUID.randomUUID();
        Route fromA = new Route(UUID.randomUUID(), List.of(end));
        Route fromB = new Route(UUID.randomUUID(), List.of(end));

        assertThat(fromA.inputPinIds()).containsExactly(end);
        assertThat(fromB.inputPinIds()).containsExactly(end);
    }

    @Test
    void routeRequiresAtLeastOneTarget() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new Route(UUID.randomUUID(), List.of()));
    }
}
