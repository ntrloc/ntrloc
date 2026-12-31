/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** The binary schema as the admin UI needs it: what an item–binary link can accept (every binary type and binary trait, by name). */
@RestController
class BinarySchemaAdminController {

    /** kind: TYPE or TRAIT. */
    record AcceptableView(String name, String kind, @Nullable String description) {}

    private final BinarySchemaService schema;

    BinarySchemaAdminController(BinarySchemaService schema) {
        this.schema = schema;
    }

    @GetMapping("/api/admin/binary-schema/acceptable")
    List<AcceptableView> acceptable() {
        BinarySchema current = schema.schema();
        return Stream.concat(
                        current.types().stream().map(t -> new AcceptableView(t.name(), "TYPE", t.description())),
                        current.traits().stream().map(t -> new AcceptableView(t.name(), "TRAIT", t.description())))
                .sorted(Comparator.comparing(AcceptableView::name))
                .toList();
    }
}
