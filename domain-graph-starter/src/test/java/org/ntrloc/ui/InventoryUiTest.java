/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.ui.UiTestData.property;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.springframework.beans.factory.annotation.Autowired;

/** The Inventory view's canvas, end to end: a real admin makes an item on it and saves it, and clears the canvas. */
class InventoryUiTest extends AbstractUiIntegrationTest {

    @Autowired
    private RegisterStoreReader register;

    private final String type = "UiInventory-" + UUID.randomUUID().toString().substring(0, 8);

    private InventoryPage inventory;

    @BeforeEach
    void openInventory() {
        testData.createItemType(type, null, List.of(property("name", PropertyType.STRING)), List.of());
        openAdminUiAs(admin(), "/inventory");
        inventory = InventoryPage.of(driver);
    }

    @Test
    void aNewItem_isSavedFromTheCanvas_andStaysOnIt() {
        inventory.newItem(type);
        assertThat(inventory.saveLabel()).isEqualTo("Save (1)");

        inventory.save();

        // Saved, it's labelled as the server labels it: with no name to show, by its id.
        List<UUID> saved = register.itemIdsOfType(testData.itemType(type).id(), 2);
        assertThat(saved).hasSize(1);
        assertThat(inventory.nodeLabels()).containsExactly(saved.getFirst().toString());
    }

    @Test
    void clear_emptiesTheCanvas_askingFirstWhenThereAreChangesNotSaved() {
        assertThat(inventory.isClearEnabled()).isFalse();
        inventory.newItem(type);

        inventory.pressClear().dismissConfirmation();
        assertThat(inventory.nodeLabels()).containsExactly("New " + type);

        String asked = inventory.pressClear().acceptConfirmation();
        assertThat(asked).contains("changes not saved yet are discarded");
        assertThat(inventory.isEmpty()).isTrue();
        assertThat(inventory.isClearEnabled()).isFalse();
        assertThat(register.countItemsOfType(testData.itemType(type).id())).isZero();
    }
}
