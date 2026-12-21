package org.ntrloc.peering;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.problems.ProblemsChanged;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * What this domain, as a target, has refused from its sources, definitely (docs/ntrloc-operational-problems-design.md
 * §3.9, core repo): a type, or a thing about an item (the item, a link, a binary), with why. Its admin may be the one
 * who can fix the cause (rename a type, upgrade, reinstall copies), so it's shown here too. Cleared when that type or
 * thing is next applied.
 */
class InboundRefusals {

    enum Level { TYPE, ITEM }

    record Refusal(UUID relationshipId, UUID about, Level level, UUID originTypeId, @Nullable String typeName, Delivery.Reason reason, String text,
                   Instant since) {
    }

    private static final String ABOUT = "about";

    private final JdbcClient jdbc;
    private final PeeringOrigins origins;
    private final SchemaService schemaService;
    private final ObjectProvider<ProblemsChanged> problemsChanged;

    InboundRefusals(JdbcClient jdbc, PeeringOrigins origins, SchemaService schemaService, ObjectProvider<ProblemsChanged> problemsChanged) {
        this.jdbc = jdbc;
        this.origins = origins;
        this.schemaService = schemaService;
        this.problemsChanged = problemsChanged;
    }

    static boolean typeLevel(Delivery.Kind kind) {
        return switch (kind) {
            case TYPE_LENT, TYPE_MATERIALIZED, TYPE_REACHABLE, TYPE_REDEFINED, TYPE_WITHDRAWN, LINK_TYPE_LENT -> true;
            default -> false;
        };
    }

    private static @Nullable UUID about(Delivery.Message message) {
        return typeLevel(message.kind()) ? message.originTypeId() : message.originItemId();
    }

    /** Records a definite refusal; anything else isn't the target's to report. */
    void refused(UUID relationshipId, Delivery.Message message, Delivery.Refused refusal) {
        UUID about = about(message);
        if (!refusal.reason().definite() || about == null || message.originTypeId() == null) return;
        int changed = jdbc.sql("""
                INSERT INTO peering_inbound_refusal (inbound_id, about, level, origin_type_id, type_name, reason, text)
                VALUES (:id, :about, :level, :type, :name, :reason, :text)
                ON CONFLICT (inbound_id, about) DO UPDATE SET reason = EXCLUDED.reason, text = EXCLUDED.text, type_name = EXCLUDED.type_name
                WHERE peering_inbound_refusal.reason IS DISTINCT FROM EXCLUDED.reason OR peering_inbound_refusal.text IS DISTINCT FROM EXCLUDED.text
                """).param("id", relationshipId).param(ABOUT, about).param("level", (typeLevel(message.kind()) ? Level.TYPE : Level.ITEM).name())
                .param("type", message.originTypeId()).param("name", typeName(relationshipId, message)).param("reason", refusal.reason().name())
                .param("text", refusal.text()).update();
        if (changed > 0) publish();
    }

    /** What was refused about this message's type or thing is applied now. */
    void applied(UUID relationshipId, Delivery.Message message) {
        UUID about = about(message);
        if (about == null) return;
        if (jdbc.sql("DELETE FROM peering_inbound_refusal WHERE inbound_id = :id AND about = :about").param("id", relationshipId).param(ABOUT, about)
                .update() > 0) {
            publish();
        }
    }

    List<Refusal> all() {
        return jdbc.sql("SELECT * FROM peering_inbound_refusal ORDER BY since").query((rs, _) -> new Refusal(rs.getObject("inbound_id", UUID.class),
                rs.getObject(ABOUT, UUID.class), Level.valueOf(rs.getString("level")), rs.getObject("origin_type_id", UUID.class),
                rs.getString("type_name"), Delivery.Reason.valueOf(rs.getString("reason")), rs.getString("text"),
                rs.getObject("since", OffsetDateTime.class).toInstant())).list();
    }

    // The type's name: as sent, for a type; as held here, for an item of one.
    private @Nullable String typeName(UUID relationshipId, Delivery.Message message) {
        if (message.type() != null) return message.type().name();
        if (message.kind() == Delivery.Kind.LINK_TYPE_LENT) return null;
        return origins.localTypeId(new ForeignOrigin(relationshipId.toString(), message.originTypeId()))
                .flatMap(id -> schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(id)).findFirst())
                .map(t -> t.name()).orElse(null);
    }

    private void publish() {
        var changed = problemsChanged.getIfAvailable();
        if (changed != null) changed.publish();
    }
}
