/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.ItemEdit;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** The binary-link part of a single-item read's edit: each binary link the reader may see, with what they may do with it. */
final class ItemBinaryLinkEdit {

    private ItemBinaryLinkEdit() {
    }

    static Map<String, ItemEdit.BinaryLink> read(AdminSchemaView schema, AdminItemDefinitionView type, UserGrantsView grants,
                                                 Supplier<Set<UUID>> categoryIds) {
        Map<UUID, AdminBinaryLinkView> linkTypes = schema.binaryLinks().stream().collect(Collectors.toMap(AdminBinaryLinkView::id, l -> l));
        Map<String, ItemEdit.BinaryLink> result = new LinkedHashMap<>();
        type.binaryLinks().forEach((name, perspective) -> {
            if (!grants.mayReadBinaryLink(categoryIds, perspective.id())) return;
            Map<UUID, String> pathOf = new LinkedHashMap<>();
            AdminBinaryLinkView linkType = linkTypes.get(perspective.linkId());
            if (linkType != null) ItemEditReader.paths(linkType.properties(), linkType.groups(), "", pathOf);
            List<String> writable = pathOf.entrySet().stream()
                    .filter(e -> grants.mayWriteBinaryLinkProperty(categoryIds, e.getKey())).map(Map.Entry::getValue).sorted().toList();
            result.put(name, new ItemEdit.BinaryLink(grants.mayCreateBinaryLink(categoryIds, perspective.id()),
                    grants.mayDeleteBinaryLink(categoryIds, perspective.id()), writable));
        });
        return result;
    }
}
