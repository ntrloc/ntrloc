package org.ntrloc.graph.db.partition.binary;

import org.ntrloc.graph.db.partition.binary.schema.BinarySchema;
import org.ntrloc.graph.db.partition.binary.schema.BinarySchemaService;
import org.ntrloc.graph.db.partition.binary.schema.BinaryLinkPerspective;
import org.ntrloc.graph.db.partition.binary.schema.BinaryType;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The binary schema as the admin UI needs it: what an item–binary link can accept (every binary type and binary trait,
 * by name), and the binary links a binary type has.
 */
@RestController
class BinarySchemaAdminController {

    /** kind: TYPE or TRAIT. */
    record AcceptableView(String name, String kind, @Nullable String description) {}

    /** A binary link a binary type has, by the name its own side gives it; target: the binary type or trait at the other end. */
    record PerspectiveView(String name, @Nullable String description, String target, @Nullable Integer max) {}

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

    /** The binary links binaries of this type have, their own, their supertypes' and their traits', by name. */
    @GetMapping("/api/admin/binary-schema/types/{name}/perspectives")
    List<PerspectiveView> perspectives(@PathVariable String name) {
        BinarySchema current = schema.schema();
        BinaryType type = current.type(name).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such binary type"));
        return current.perspectivesOf(type).stream()
                .map(p -> view(current, p))
                .sorted(Comparator.comparing(PerspectiveView::name))
                .toList();
    }

    private static PerspectiveView view(BinarySchema schema, BinaryLinkPerspective perspective) {
        BinaryLinkPerspective other = schema.linkTypeOf(perspective).other(perspective);
        return new PerspectiveView(perspective.name(), perspective.description(), schema.entityName(other.entityId()).orElse("?"),
                perspective.maxCardinality());
    }
}
