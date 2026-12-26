/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Items withheld from users: there, and changed as anything is, but left out of searches and of other items' links
 * until they're shown, as if they weren't there yet. Peering withholds an item that's arriving until all of it has.
 * Reading an item by its id, which only those already told of it can, isn't withheld.
 */
@Component
public class WithheldItems {

    /** Why an item's withheld: it's arriving from a peer, and not all of it is here yet. */
    public static final String ARRIVING = "arriving";

    /** The condition leaving withheld items out, over an alias of register_item. */
    static String notWithheld(String alias) {
        return "AND NOT EXISTS (SELECT 1 FROM register_item_withheld withheld WHERE withheld.item_id = " + alias + ".item_id)";
    }

    /**
     * An item withheld.
     *
     * @param itemId the item
     * @param why why
     * @param since since when
     */
    public record Withheld(UUID itemId, String why, Instant since) {
    }

    private final JdbcClient jdbc;

    /**
     * Creates the register.
     *
     * @param jdbc runs the SQL
     */
    public WithheldItems(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Withholds an item from searches and links.
     *
     * @param itemId the item
     * @param why why
     */
    public void withhold(UUID itemId, String why) {
        jdbc.sql("INSERT INTO register_item_withheld (item_id, why) VALUES (:item, :why) ON CONFLICT (item_id) DO NOTHING")
                .param("item", itemId).param("why", why).update();
    }

    /**
     * Shown: in searches and links from now on. True if it was withheld.
     *
     * @param itemId the item
     * @return whether it was withheld
     */
    public boolean show(UUID itemId) {
        return jdbc.sql("DELETE FROM register_item_withheld WHERE item_id = :item").param("item", itemId).update() > 0;
    }

    /**
     * Whether an item is withheld.
     *
     * @param itemId the item
     * @return whether it is
     */
    public boolean isWithheld(UUID itemId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM register_item_withheld WHERE item_id = :item)").param("item", itemId)
                .query(Boolean.class).single();
    }

    /**
     * Those of these items withheld, and why.
     *
     * @param itemIds the items
     * @return those withheld
     */
    public List<Withheld> of(Collection<UUID> itemIds) {
        if (itemIds.isEmpty()) return List.of();
        return jdbc.sql("SELECT item_id, why, since FROM register_item_withheld WHERE item_id IN (:ids) ORDER BY since")
                .param("ids", List.copyOf(itemIds))
                .query((rs, _) -> new Withheld(rs.getObject("item_id", UUID.class), rs.getString("why"),
                        rs.getObject("since", OffsetDateTime.class).toInstant())).list();
    }

    /**
     * Every item withheld for this reason, oldest first.
     *
     * @param why the reason
     * @return the items
     */
    public List<Withheld> all(String why) {
        return jdbc.sql("SELECT item_id, why, since FROM register_item_withheld WHERE why = :why ORDER BY since").param("why", why)
                .query((rs, _) -> new Withheld(rs.getObject("item_id", UUID.class), rs.getString("why"),
                        rs.getObject("since", OffsetDateTime.class).toInstant())).list();
    }
}
