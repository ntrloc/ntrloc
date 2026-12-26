/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.runtime.problem.ProblemsChanged;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.lang.Nullable;

/**
 * What this domain, as a target, has refused from its sources, definitely: a type, or a thing about an item (the item,
 * a link, a binary), with why. Its admin may be the one who can fix the cause (rename a type, upgrade, reinstall
 * copies), so it's shown here too. Cleared when that type or thing is next applied.
 */
public class InboundRefusalService {

    private final InboundRefusalStore store;
    private final PeeringOrigins origins;
    private final SchemaService schemaService;
    private final ObjectProvider<ProblemsChanged> problemsChanged;

    /**
     * Creates the service.
     *
     * @param store the refusals
     * @param origins maps foreign types to local ones
     * @param schemaService names types
     * @param problemsChanged tells admins problems changed
     */
    public InboundRefusalService(InboundRefusalStore store, PeeringOrigins origins, SchemaService schemaService, ObjectProvider<ProblemsChanged> problemsChanged) {
        this.store = store;
        this.origins = origins;
        this.schemaService = schemaService;
        this.problemsChanged = problemsChanged;
    }

    /**
     * Whether a message is about a type or link type, rather than an item.
     *
     * @param kind the message's kind
     * @return whether it is
     */
    public static boolean typeLevel(Delivery.Kind kind) {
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
        var level = typeLevel(message.kind()) ? InboundRefusalStore.Level.TYPE : InboundRefusalStore.Level.ITEM;
        if (store.save(relationshipId, about, level, message.originTypeId(), typeName(relationshipId, message), refusal.reason(), refusal.text())) {
            publish();
        }
    }

    /** What was refused about this message's type or thing is applied now. */
    void applied(UUID relationshipId, Delivery.Message message) {
        UUID about = about(message);
        if (about != null && store.remove(relationshipId, about)) publish();
    }

    /**
     * Every refusal standing.
     *
     * @return the refusals
     */
    public List<InboundRefusalStore.Refusal> all() {
        return store.all();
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
