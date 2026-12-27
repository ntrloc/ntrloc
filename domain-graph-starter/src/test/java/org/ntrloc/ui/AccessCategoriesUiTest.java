/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.ComparisonOperator;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.ConditionGroup;
import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Filter;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsFalsePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.NumberPredicate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.Point;
import org.ntrloc.graph.configuration.access.lang.Quantity;
import org.ntrloc.graph.configuration.access.lang.RemoveCategories;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Select;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.SetCategories;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.predicate.StateEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.StepToItem;
import org.ntrloc.graph.configuration.access.lang.StepToLink;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.StepToStateMachine;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStore;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.ui.UiTestData.Transition;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * An item type's Access Categories tab, end to end: a real user signs in, opens the Schema view, and
 * creates, renames, and deletes categories, then reads and rearranges the item type's category decision
 * pipeline diagram.
 *
 * REPORT_TYPE carries one pipeline that uses every kind of block and condition the diagram draws;
 * no test changes it. Every test that changes categories or a layout gets its own fresh item type.
 */
class AccessCategoriesUiTest extends AbstractUiIntegrationTest {

    private static final String REPORT_TYPE = "UiAccessReport";
    private static final String REVIEWER_TYPE = "UiAccessReviewer";

    private static boolean fixtureCreated;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private CategoryDecisionPipelineStore pipelineStore;

    /** Category names are unique system-wide, so every name a test creates carries this. */
    private final String tag = UUID.randomUUID().toString().substring(0, 8);

    private SchemaPage schema;

    @Autowired
    private org.ntrloc.graph.configuration.changeset.ChangesetService changesetService;

    @Autowired
    private org.ntrloc.graph.configuration.changeset.ChangesetApplyService changesetApplyService;

    @Autowired
    private org.ntrloc.graph.configuration.access.category.ChangesetCategoryService changesetCategories;

    @Autowired
    private org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelineService changesetPipelines;

    @Autowired
    private org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver principals;

    // Categories and pipelines change only in a changeset: each test works in one, and reads what it saved from there.
    @BeforeEach
    void signInAndOpenSchemaView() {
        createFixtureOnce();
        openAdminUiAs(admin(), "/schema");
        WorkspaceSwitchPage.of(driver).startChangeset("Categories " + tag);
        schema = SchemaPage.of(driver);
    }

    @org.junit.jupiter.api.AfterEach
    void discardOpenChangesets() {
        var admin = principals.byId(admin().id()).orElseThrow();
        discardOpenChangesets(changesetService, changesetApplyService, admin);
    }

    // Live is read-only: changing a category or the pipeline there asks for a changeset first.
    @Test
    void inLive_changingACategoryOrThePipeline_asksForAChangeset() {
        String type = createScratchType();
        WorkspaceSwitchPage.of(driver).chooseChangeset("Live");
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();

        var workspace = WorkspaceSwitchPage.of(driver);
        page.pressNewCategory();
        assertThat(workspace.dialogTitle()).isEqualTo("Choose a changeset");
        workspace.cancel();

        page.pressEditPipeline();
        assertThat(workspace.dialogTitle()).isEqualTo("Choose a changeset");
        assertThat(page.isEditingLayout()).isFalse();
    }

    @Test
    void aNewItemTypeStartsWithItsDefaultCategory_whichItsPipelineAdds() {
        String type = "UiAccessNew-" + tag;
        testData.createItemType(type, null, List.of(property("name", PropertyType.STRING)), List.of());

        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();

        page.awaitCategoryNames(List.of("Default " + type));
        assertThat(page.diagramTexts()).contains("start", "Default " + type, "end");
        assertThat(page.carrierEdgeCount()).isEqualTo(2);
    }

    @Test
    void anItemTypeWithNoCategoriesAndAPassThroughPipeline_saysSo() {
        String type = createScratchType();

        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();

        assertThat(page.categoryStatus()).isEqualTo("No categories defined.");
        assertThat(page.diagramTexts()).containsExactly("start", "end");
        assertThat(page.carrierEdgeCount()).isEqualTo(1);
    }

    @Test
    void createsCategories() {
        String type = createScratchType();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);

        page.openNewCategoryDialog();
        assertThat(page.dialogTitle()).isEqualTo("New Category");
        assertThat(page.dialogScope()).isEqualTo("Item type: " + type);
        page.typeName("  Restricted " + tag + "  ").typeDescription("Only reviewers").submitDialog();
        page.createCategory("Confidential " + tag, "");

        // Listed alphabetically, names trimmed.
        page.awaitCategoryNames(List.of("Confidential " + tag, "Restricted " + tag));
        assertThat(categoriesOf(type)).extracting(CategoryStoreReader.CategoryRecord::name, CategoryStoreReader.CategoryRecord::description)
                .containsExactlyInAnyOrder(
                        tuple("Restricted " + tag, "Only reviewers"),
                        tuple("Confidential " + tag, null));
    }

    @Test
    void aCategoryNeedsAName() {
        String type = createScratchType();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);

        String error = page.openNewCategoryDialog().typeName("   ").submitDialogExpectingError();

        assertThat(error).isEqualTo("Name is required.");
        assertThat(page.isDialogOpen()).isTrue();
        assertThat(categoriesOf(type)).isEmpty();
    }

    @Test
    void cancellingOrEscapingTheDialogCreatesNothing() {
        String type = createScratchType();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);

        page.openNewCategoryDialog().typeName("Abandoned").cancelDialog();
        page.openNewCategoryDialog().typeName("Also abandoned").pressEscape();

        assertThat(page.categoryStatus()).isEqualTo("No categories defined.");
        assertThat(categoriesOf(type)).isEmpty();
    }

    @Test
    void renamesACategory() {
        String type = createScratchType();
        UUID categoryId = categoryStore.createCategory("Draft " + tag, null, "ITEM_TYPE", testData.itemType(type).id()).id();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);

        page.openEditCategoryDialog("Draft " + tag);
        assertThat(page.dialogTitle()).isEqualTo("Edit Category");
        assertThat(page.dialogName()).isEqualTo("Draft " + tag);
        page.typeName("Final " + tag).typeDescription("Signed off").submitDialog();

        page.awaitCategoryNames(List.of("Final " + tag));
        assertThat(categoriesOf(type)).singleElement().satisfies(category -> {
            assertThat(category.id()).isEqualTo(categoryId);
            assertThat(category.name()).isEqualTo("Final " + tag);
            assertThat(category.description()).isEqualTo("Signed off");
        });
    }

    @Test
    void renamingACategorySomeoneElseDeletedShowsTheError() {
        String type = createScratchType();
        UUID categoryId = categoryStore.createCategory("Doomed " + tag, null, "ITEM_TYPE", testData.itemType(type).id()).id();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);
        page.openEditCategoryDialog("Doomed " + tag);

        categoryStore.deleteCategory(categoryId);
        String error = page.typeName("Renamed " + tag).submitDialogExpectingError();

        assertThat(error).isNotBlank();
        assertThat(page.isDialogOpen()).isTrue();
        assertThat(categoriesOf(type)).isEmpty();
    }

    @Test
    void deletesACategoryOnlyOnceConfirmed() {
        String type = createScratchType();
        UUID itemTypeId = testData.itemType(type).id();
        categoryStore.createCategory("Keep " + tag, null, "ITEM_TYPE", itemTypeId);
        categoryStore.createCategory("Remove " + tag, null, "ITEM_TYPE", itemTypeId);
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);

        page.deleteCategory("Remove " + tag, false);
        assertThat(page.categoryNames()).containsExactly("Keep " + tag, "Remove " + tag);

        page.deleteCategory("Remove " + tag, true);
        page.awaitCategoryNames(List.of("Keep " + tag));
        assertThat(categoriesOf(type)).extracting(CategoryStoreReader.CategoryRecord::name).containsExactly("Keep " + tag);
    }

    @Test
    void anItemTypeWithoutAPipelineSaysSo() {
        String type = createScratchType();
        pipelineStore.findByItemTypeId(testData.itemType(type).id()).ifPresent(p -> pipelineStore.deletePipeline(p.id()));

        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type);

        assertThat(page.pipelineAreaText()).isEqualTo("No category decision pipeline defined.");
    }

    @Test
    void drawsEveryBlockOfThePipelineWithItsCategories() {
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, REPORT_TYPE).awaitDiagram();

        assertThat(page.blockTitles()).containsExactlyInAnyOrder("Select", "Filter", "Remove", "Set", "Add");
        assertThat(page.categoryChips()).containsExactlyInAnyOrder("Internal", "Public", "Public", "Restricted", "Archived", "Archived");
        // The <select> shows its own condition group inline: the shared property, each row's branch,
        // and the (Otherwise) row; <filter> labels its two inputs.
        assertThat(page.diagramTexts()).contains("property: status", "= DRAFT", "= FINAL", "(Otherwise)", "input", "if", "start", "end");
        // start, select, its two rows, filter, remove, set, add -> 8 carrier edges into the next block.
        assertThat(page.carrierEdgeCount()).isEqualTo(8);
    }

    @Test
    void describesEachConditionTheGatesRead() {
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, REPORT_TYPE).awaitDiagram();

        // The status group is drawn inside the <select>; the flags group, read by two blocks, gets
        // its own node.
        assertThat(page.signalTitles()).containsExactlyInAnyOrder("Condition", "Condition", "Condition", "Condition Group");
        assertThat(page.diagramTexts()).contains(
                // score > 5: the condition's context, then its test
                "property: score", "> 5",
                // at least one linked reviewer is in the Approved state
                "count", "linked item: reviewers", "any match", "Review = Approved",
                // every one of two score bounds holds: the score, then a group of its tests
                "property: score", "all", "≥ 1", "≤ 10",
                // the flags group: one shared property, a pin per member
                "property: confidential", "is true", "is false");
        // remove and add each read one flag; set reads two conditions; filter reads one.
        assertThat(page.signalEdgeCount()).isEqualTo(5);
    }

    @Test
    void rightClickingABlockOpensItsMenu() {
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, REPORT_TYPE).awaitDiagram();

        page.openContextMenu("Filter");
        assertThat(page.contextMenuItems()).containsExactly("Edit…", "Duplicate", "Delete");
        page.chooseContextMenuItem("Duplicate");

        page.openContextMenu("Set").dismissContextMenu();
        assertThat(page.isContextMenuOpen()).isFalse();
    }

    @Test
    void panningMovesTheViewAndIsRememberedPerItemType() {
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, REPORT_TYPE).awaitDiagram();
        String fitted = page.viewBox();

        page.pan(80, 40);
        String panned = page.viewBox();
        assertThat(panned).isNotEqualTo(fitted);

        page.scroll(0, 120);
        String scrolled = page.viewBox();
        assertThat(scrolled).isNotEqualTo(panned);

        schema.selectItemType(REVIEWER_TYPE);
        page = AccessCategoriesPage.open(schema, driver, REPORT_TYPE).awaitDiagram();
        assertThat(page.viewBox()).isEqualTo(scrolled);
    }

    @Test
    void savesADraggedBlockPosition() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();
        double[] before = page.blockPosition("Add");

        page.editLayout();
        page.dragBlock("Add", 120, 0);
        double[] dragged = page.blockPosition("Add");
        assertThat(dragged[0]).isGreaterThan(before[0]);
        page.saveLayout();

        Point saved = savedLayout(type).positions().get(addBlockId(type).toString());
        assertThat(saved.x()).isCloseTo(dragged[0], within(0.5));
        assertThat(saved.y()).isCloseTo(before[1], within(0.5));
        assertThat(page.blockPosition("Add")).containsExactly(dragged);
    }

    @Test
    void cancellingALayoutEditPutsEverythingBack() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();
        double[] before = page.blockPosition("Add");

        page.editLayout().dragBlock("Add", 120, 60);
        assertThat(page.blockPosition("Add")).isNotEqualTo(before);
        page.cancelLayout();

        assertThat(page.blockPosition("Add")).containsExactly(before);
        assertThat(savedLayout(type).positions()).isNullOrEmpty();
    }

    @Test
    void savesADraggedEdgeBend() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();

        // A connection's bend handle shows once it's selected.
        page.editLayout();
        assertThat(page.edgeHandleCount()).isZero();
        page.selectFirstConnection();
        double before = page.firstEdgeHandleX();
        page.dragFirstEdgeHandle(30, 0);
        assertThat(page.firstEdgeHandleX()).as("handle x after dragging it").isGreaterThan(before);
        page.saveLayout();

        assertThat(savedLayout(type).edgeBends()).hasSize(1);
        assertThat(page.edgeHandleCount()).isZero();
    }

    @Test
    void theEditorOnlyClosesUntilSomethingChanges() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();
        page.awaitEditorButtons("Close");

        page.dragBlock("Add", 60, 0).awaitEditorButtons("Cancel", "Save");
        page.pressEscapeInEditor();
        assertThat(page.isEditingLayout()).as("Escape with changes").isTrue();

        page.undo().awaitEditorButtons("Close");
        page.pressEscapeInEditor();
        assertThat(page.isEditingLayout()).as("Escape with none").isFalse();
    }

    @Test
    void savesAConditionalAddAndTheConditionItReads() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Conditions", "Condition", 0.3, 0.8)
                .chooseInDetails("Reads", "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill");
        page.selectBlock("Add").toggleConditional().connectConditionTo("Add");
        assertThat(page.diagramTexts()).contains("name = bill");
        page.saveLayout();

        Pipeline saved = pipelineOf(type).pipeline();
        Condition condition = (Condition) saved.topLevelSignals().getFirst();
        UUID name = UiTestData.propertyId(testData.itemType(type), "name");
        assertThat(condition.predicate()).isEqualTo(new StringEqualsPredicate(new StepToProperty(name, false, new Self()), "bill"));
        AddCategories add = (AddCategories) saved.carrierBlocks().getFirst();
        assertThat(add.gate().conditionOutputPinIds()).containsExactly(condition.id());
    }

    @Test
    void aSelectGainsAndLosesTests_eachWithTheCategoriesItAdds() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Actions", "Select", 0.5, 0.8);
        assertThat(page.detailsKind()).isEqualTo("Select");
        assertThat(page.detailsHeadings()).containsExactly("Test 1");

        page.clickInDetails("Add test");
        assertThat(page.detailsHeadings()).containsExactly("Test 1", "Test 2");
        page.chooseCategories("Adds", "Flagged " + tag);
        assertThat(page.chosenCategories("Adds")).isEqualTo("Flagged " + tag);

        page.clickInDetails("Remove test 2");
        assertThat(page.detailsHeadings()).containsExactly("Test 1");
        assertThat(page.detailsProblems()).contains("Connect something into it.");
        page.cancelLayout();
    }

    @Test
    void aConditionGroupGainsAndLosesConditions() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Conditions", "Condition group", 0.3, 0.8);
        assertThat(page.detailsKind()).isEqualTo("Condition group");
        assertThat(page.detailsHeadings()).containsExactly("Condition 1");

        page.clickInDetails("Add condition");
        assertThat(page.detailsHeadings()).containsExactly("Condition 1", "Condition 2");
        page.clickInDetails("Remove condition 1");
        assertThat(page.detailsHeadings()).containsExactly("Condition 1");
        page.cancelLayout();
    }

    @Test
    void aConditionsTest_canBecomeAGroupOfTests_andBackAgain() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();
        page.addFromPalette("Conditions", "Condition", 0.3, 0.8)
                .chooseInDetails("Reads", "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill");

        page.clickInDetails("Move to group");
        assertThat(page.groupQuantity()).isEqualTo("all");
        assertThat(page.detailsButtons()).contains("Add test", "Ungroup");

        page.clickInDetails("Add test");
        assertThat(page.detailsButtons()).containsSubsequence("Remove test", "Remove test").doesNotContain("Ungroup");
        page.chooseGroupQuantity("any");
        assertThat(page.groupQuantity()).isEqualTo("any");

        page.clickInDetails("Remove test");
        assertThat(page.detailsButtons()).contains("Ungroup").doesNotContain("Remove test");
        page.clickInDetails("Ungroup");
        assertThat(page.detailsButtons()).contains("Move to group").doesNotContain("Ungroup");
        page.cancelLayout();
    }

    // --- Counting conditions, link properties, otherwise ---

    @Test
    void aCountingCondition_countsTheLinkedItemsThatPassItsTest() {
        String type = createScratchTypeWithContributors();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Conditions", "Counting condition", 0.3, 0.8)
                .chooseInDetails("Subject", "Linked items, for each: contributors (" + REVIEWER_TYPE + ")")
                .chooseInDetails("Reads", "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill")
                .chooseHowMany("at least")
                .typeHowMany(2);
        assertThat(page.howMany()).isEqualTo("at least");
        assertThat(page.diagramTexts()).contains("count", "linked item: contributors", "property: name", "= bill", "at least 2 match");
        page.saveLayout();

        Condition saved = (Condition) pipelineOf(type).pipeline().topLevelSignals().getFirst();
        assertThat(saved.predicate()).isEqualTo(new CountedPredicate(new StepToItem(contributorsOf(type), true, new Self()),
                new StringEqualsPredicate(propertyStep(reviewerName()), "bill"),
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN_OR_EQUAL, 2, null)));
    }

    // "All of them" counts the links that fail, wanting none.
    @Test
    void countingLinks_testsEachLinksOwnProperty() {
        String type = createScratchTypeWithContributors();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Conditions", "Counting condition", 0.3, 0.8)
                .chooseInDetails("Subject", "Links, for each: contributors (their properties)")
                .chooseInDetails("Reads", "Link property: role")
                .chooseInDetails("Test", "equals")
                .typeTestValue("Author")
                .chooseHowMany("all of them");
        assertThat(page.diagramTexts()).contains("link: contributors", "link property: role", "= Author", "all match");
        page.saveLayout();

        Condition saved = (Condition) pipelineOf(type).pipeline().topLevelSignals().getFirst();
        assertThat(saved.predicate()).isEqualTo(new CountedPredicate(new StepToLink(contributorsOf(type), true, new Self()),
                new StringEqualsPredicate(propertyStep(roleOf(type)), "Author"),
                new NumberPredicate(null, ComparisonOperator.EQUALS, 0, null), CountedPredicate.Counts.FAILING));
    }

    @Test
    void countingLinks_canReadEachLinksTarget() {
        String type = createScratchTypeWithContributors();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Conditions", "Counting condition", 0.3, 0.8)
                .chooseInDetails("Subject", "Links, for each: contributors (their properties)")
                .chooseInDetails("Reads", "Its " + REVIEWER_TYPE)
                .chooseInDetails("Reads", 1, "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill");
        assertThat(page.diagramTexts()).contains("link: contributors", "target property: name", "= bill");
        page.saveLayout();

        CountedPredicate saved = (CountedPredicate) ((Condition) pipelineOf(type).pipeline().topLevelSignals().getFirst()).predicate();
        assertThat(saved.subPredicate()).isEqualTo(new StringEqualsPredicate(
                new StepToItem(contributorsOf(type), false, propertyStep(reviewerName())), "bill"));
    }

    @Test
    void aConditionsOtherwiseSwitch_givesItAnOtherwisePin() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();

        page.addFromPalette("Conditions", "Condition", 0.3, 0.8)
                .chooseInDetails("Reads", "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill")
                .toggleSwitch("Otherwise");
        assertThat(page.diagramTexts()).contains("name = bill", "(Otherwise)");
        page.saveLayout();

        assertThat(((Condition) pipelineOf(type).pipeline().topLevelSignals().getFirst()).otherwiseId()).isNotNull();
    }

    @Test
    void deletingAConditionDisconnectsIt_andDeletingABlockTakesItsConnections() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();
        page.addFromPalette("Conditions", "Condition", 0.3, 0.8)
                .chooseInDetails("Reads", "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill");
        page.selectBlock("Add").toggleConditional().connectConditionTo("Add");
        assertThat(page.signalEdgeCount()).isEqualTo(1);

        page.deleteNode("Condition");
        assertThat(page.signalTitles()).isEmpty();
        assertThat(page.signalEdgeCount()).isZero();

        page.deleteNode("Add");
        assertThat(page.blockTitles()).isEmpty();
        assertThat(page.carrierEdgeCount()).isZero();

        page.cancelLayout();
        assertThat(page.blockTitles()).containsExactly("Add");
    }

    @Test
    void turningConditionalOff_dropsTheConditionsItRead_andItsCategoriesAreSaved() {
        String type = createScratchTypeWithAddBlock();
        UUID hidden = categoryStore.createCategory("Hidden " + tag, null, "ITEM_TYPE", testData.itemType(type).id()).id();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();
        page.addFromPalette("Conditions", "Condition", 0.3, 0.8)
                .chooseInDetails("Reads", "Property: name")
                .chooseInDetails("Test", "equals")
                .typeTestValue("bill");
        page.selectBlock("Add").toggleConditional().connectConditionTo("Add");
        assertThat(page.signalEdgeCount()).isEqualTo(1);

        page.selectBlock("Add").toggleConditional();
        assertThat(page.signalEdgeCount()).isZero();
        page.deleteNode("Condition");
        page.selectBlock("Add").chooseCategories("Adds", "Hidden " + tag);
        assertThat(page.chosenCategories("Adds")).contains("Flagged " + tag, "Hidden " + tag);
        page.saveLayout();

        AddCategories add = (AddCategories) pipelineOf(type)
                .pipeline().carrierBlocks().getFirst();
        assertThat(add.gate().conditionOutputPinIds()).isEmpty();
        assertThat(add.categoryIds()).contains(hidden).hasSize(2);
    }

    @Test
    void draggingAConnectionsEndAway_deletesIt_andDrawingOneConnectsTheBlockAgain() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram().editLayout();
        assertThat(page.carrierEdgeCount()).isEqualTo(2);

        page.selectFirstConnection().dragConnectionEnd("to", 0, 150);
        assertThat(page.carrierEdgeCount()).isEqualTo(1);
        page.selectBlock("Add");
        assertThat(page.detailsProblems()).contains("Connect something into it.");

        page.connectStartTo("Add");
        assertThat(page.carrierEdgeCount()).isEqualTo(2);
        page.saveLayout();

        Pipeline saved = pipelineOf(type).pipeline();
        UUID add = saved.carrierBlocks().getFirst().id();
        assertThat(saved.routes()).contains(new Route(saved.start().id(), List.of(add)), new Route(add, List.of(saved.end().id())));
    }

    @Test
    void savingALayoutForAPipelineSomeoneElseDeletedShowsTheError() {
        String type = createScratchTypeWithAddBlock();
        AccessCategoriesPage page = AccessCategoriesPage.open(schema, driver, type).awaitDiagram();
        page.editLayout().dragBlock("Add", 60, 0);

        pipelineStore.deletePipeline(pipelineStore.findByItemTypeId(testData.itemType(type).id()).orElseThrow().id());
        String error = page.saveLayoutExpectingError();

        assertThat(error).isNotBlank();
        assertThat(page.isEditingLayout()).isTrue();
    }

    /** What the tab changed is in its changeset, not live. */
    private UUID changesetId() {
        return changesetService.openChangesets(principals.byId(admin().id()).orElseThrow()).getFirst().id();
    }

    private List<CategoryStoreReader.CategoryRecord> categoriesOf(String itemTypeName) {
        UUID itemTypeId = testData.itemType(itemTypeName).id();
        return changesetCategories.categories(changesetId()).categories().stream().filter(m -> itemTypeId.equals(m.scopeId())).toList();
    }

    private org.ntrloc.graph.configuration.access.pipeline.ChangesetPipelines.Entry pipelineOf(String itemTypeName) {
        return changesetPipelines.pipelines(changesetId()).find(testData.itemType(itemTypeName).id()).orElseThrow();
    }

    private PipelineLayout savedLayout(String itemTypeName) {
        return pipelineOf(itemTypeName).layout();
    }

    private UUID addBlockId(String itemTypeName) {
        return pipelineOf(itemTypeName).pipeline().carrierBlocks().get(0).id();
    }

    /** A new item type, with the pass-through pipeline every new item type gets. */
    /** A new item type without its default category: no categories, and a pipeline from start straight to end. */
    private String createScratchType() {
        String name = "UiAccessScratch-" + tag;
        UUID itemTypeId = testData.createItemType(name, null, List.of(property("name", PropertyType.STRING)), List.of()).id();
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        replacePipeline(itemTypeId, new Pipeline(List.of(), List.of(), start, end, List.of(new Route(start.id(), List.of(end.id())))));
        categoryStore.getAllCategories().stream().filter(c -> itemTypeId.equals(c.scopeId())).forEach(c -> categoryStore.deleteCategory(c.id()));
        return name;
    }

    /** A new item type whose pipeline adds one category: start -> Add -> end. */
    private String createScratchTypeWithAddBlock() {
        String name = createScratchType();
        UUID itemTypeId = testData.itemType(name).id();
        UUID categoryId = categoryStore.createCategory("Flagged " + tag, null, "ITEM_TYPE", itemTypeId).id();
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.UNCONDITIONAL, List.of(categoryId));
        replacePipeline(itemTypeId, new Pipeline(List.of(), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id())))));
        return name;
    }

    /** As createScratchTypeWithAddBlock, linked to any number of reviewers ("contributors"), each link with a role. */
    private String createScratchTypeWithContributors() {
        String name = createScratchTypeWithAddBlock();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(property("role", PropertyType.STRING)), List.of(
                new CreatePerspectiveDefinitionMutation(testData.itemType(name).id(), "contributors", "UI test", 0, null),
                new CreatePerspectiveDefinitionMutation(testData.itemType(REVIEWER_TYPE).id(), "credits-" + tag, "UI test", 0, null)), List.of())));
        return name;
    }

    private UUID contributorsOf(String itemTypeName) {
        return testData.itemType(itemTypeName).links().get("contributors").get(0).id();
    }

    private UUID roleOf(String itemTypeName) {
        UUID linkId = testData.itemType(itemTypeName).links().get("contributors").get(0).linkId();
        return schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(linkId)).findFirst().orElseThrow()
                .properties().getFirst().id();
    }

    private UUID reviewerName() {
        return UiTestData.propertyId(testData.itemType(REVIEWER_TYPE), "name");
    }

    /** Every item type is created with a pass-through pipeline, and may only have one. */
    private void replacePipeline(UUID itemTypeId, Pipeline pipeline) {
        UUID id = pipelineStore.findByItemTypeId(itemTypeId).orElseThrow().id();
        pipelineStore.updatePipeline(id, pipeline, new PipelineLayout(Map.of(), Map.of()));
    }

    /**
     * The shared context lives for the whole test run, so the fixture is created once, by whichever test runs first.
     */
    private void createFixtureOnce() {
        if (fixtureCreated) {
            return;
        }
        AdminItemDefinitionView report = testData.createItemType(REPORT_TYPE, "status", List.of(
                property("status", PropertyType.STRING),
                property("score", PropertyType.INTEGER),
                property("confidential", PropertyType.BOOLEAN)), List.of());
        UUID reviewerTypeId = testData.createItemType(REVIEWER_TYPE, "name", List.of(property("name", PropertyType.STRING)), List.of()).id();
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(report.id(), "reviewers", "UI test fixture", 0, null),
                new CreatePerspectiveDefinitionMutation(reviewerTypeId, "reports", "UI test fixture", 0, null)), List.of())));
        UUID reviewersPerspectiveId = testData.itemType(REPORT_TYPE).links().get("reviewers").get(0).id();
        AdminStateMachineView review = testData.createStateMachine(REVIEWER_TYPE, "Review", List.of("Pending", "Approved"), List.of(
                new Transition("__start__", "Pending", "Assign"),
                new Transition("Pending", "Approved", "Approve")));

        UUID internal = category(report, "Internal");
        UUID publicCategory = category(report, "Public");
        UUID restricted = category(report, "Restricted");
        UUID archived = category(report, "Archived");

        UUID status = UiTestData.propertyId(report, "status");
        UUID score = UiTestData.propertyId(report, "score");
        UUID confidential = UiTestData.propertyId(report, "confidential");

        Condition draft = new Condition(UUID.randomUUID(), null, new StringEqualsPredicate(null, "DRAFT"));
        Condition fin = new Condition(UUID.randomUUID(), null, new StringEqualsPredicate(null, "FINAL"));
        ConditionGroup statusGroup = new ConditionGroup(propertyStep(status), List.of(draft, fin));
        Condition yes = new Condition(UUID.randomUUID(), null, new IsTruePredicate(null));
        Condition no = new Condition(UUID.randomUUID(), null, new IsFalsePredicate(null));
        ConditionGroup flagsGroup = new ConditionGroup(propertyStep(confidential), List.of(yes, no));
        Condition highScore = new Condition(UUID.randomUUID(), propertyStep(score),
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 5, null));
        Condition approved = new Condition(UUID.randomUUID(), null, new CountedPredicate(
                new StepToItem(reviewersPerspectiveId, true, new StepToStateMachine(review.id())),
                new StateEqualsPredicate(null, UiTestData.stateIds(review).get("Approved")),
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 0, null)));
        Condition inRange = new Condition(UUID.randomUUID(), propertyStep(score), new TotalityPredicate(null, Quantity.ALL, List.of(
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN_OR_EQUAL, 1, null),
                new NumberPredicate(null, ComparisonOperator.LESS_THAN_OR_EQUAL, 10, null))));

        AddCategories draftRow = new AddCategories(UUID.randomUUID(), Gate.of(draft.id()), List.of(internal));
        AddCategories finalRow = new AddCategories(UUID.randomUUID(), Gate.of(fin.id()), List.of(publicCategory));
        Select select = new Select(UUID.randomUUID(), null, List.of(draftRow, finalRow));
        Filter filter = new Filter(UUID.randomUUID(), Gate.of(highScore.id()));
        RemoveCategories remove = new RemoveCategories(UUID.randomUUID(), Gate.of(yes.id()), List.of(publicCategory));
        SetCategories set = new SetCategories(UUID.randomUUID(), new Gate(List.of(approved.id(), inRange.id()), Quantity.ANY), List.of(restricted, archived));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(no.id()), List.of(archived));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());

        replacePipeline(report.id(), new Pipeline(List.of(statusGroup, flagsGroup, highScore, approved, inRange),
                List.of(select, filter, remove, set, add), start, end, List.of(
                        new Route(start.id(), List.of(select.id())),
                        new Route(select.id(), List.of(filter.id())),
                        new Route(draftRow.id(), List.of(filter.id())),
                        new Route(finalRow.id(), List.of(filter.id())),
                        new Route(filter.id(), List.of(remove.id())),
                        new Route(remove.id(), List.of(set.id())),
                        new Route(set.id(), List.of(add.id())),
                        new Route(add.id(), List.of(end.id())))));

        fixtureCreated = true;
    }

    private UUID category(AdminItemDefinitionView itemType, String name) {
        return categoryStore.createCategory(name, null, "ITEM_TYPE", itemType.id()).id();
    }

    private static StepToProperty propertyStep(UUID propertyId) {
        return new StepToProperty(propertyId, false, new Self());
    }
}
