/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.ForeignOrigin;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

/**
 * Holding copies of what peers lend (materialized proxies, docs/materialized-proxies-design.md §9): what lets a domain
 * accept a type lent as copies, and keep its items' values. The starter doesn't provide it: a domain without it
 * refuses any request or change that lends copies, and any delivery carrying them, saying it can't hold them. Sending
 * copies needs nothing more than the starter. Provided by ntrloc-peering-copies, which registers a bean of this type.
 *
 * <p>Every call is applied once a delivery has been checked, in order, and must be safe to repeat (a delivery may be
 * resent). values: each lent property's value, by its name at the source; one this domain's copy of the type doesn't
 * have is ignored.
 */
public interface HeldCopies {

    /**
     * A type lent as copies, with what it's built on (materialized-proxies-design §9.7): its supertype chain, each held as
     * structure unless lent in its own right, and its traits, all made here if they aren't already and held as
     * MATERIALIZED. Already here, each is brought up to date with what was sent (§9.8). Returns what changed here, in
     * plain words, for this domain's admin. LentDefinitions puts each part in the starter's terms.
     */
    List<String> receiveType(ForeignOrigin typeOrigin, Delivery.LentType type, NtrlocPrincipal peer);

    /** An item sent as a copy, of the local type localTypeId: held with these values, or, held already, given them. */
    void receive(ForeignOrigin origin, UUID localTypeId, Map<String, Object> values, NtrlocPrincipal peer);

    /** A copy's values, sent again after they changed at the source. */
    void update(ForeignOrigin origin, Map<String, Object> values, NtrlocPrincipal peer);

    /**
     * A link at the source between two items held here, at least one a copy (materialized-proxies-design §9.9): held here
     * too, between their proxies. Each end by its item's origin and its perspective's name.
     */
    void receiveLink(ForeignOrigin linkOrigin, ForeignOrigin itemA, String perspectiveA, ForeignOrigin itemB, String perspectiveB, NtrlocPrincipal peer);

    /** Whether this domain holds a binary's content already (§9.10), so it needn't be pushed. */
    boolean holdsContent(String source, Delivery.SentBinary binary);

    /** A copy's binary's content, pushed by its source (checked against its hash already), kept with its description. */
    void receiveContent(String source, Delivery.SentBinary binary, java.io.InputStream content) throws java.io.IOException;

    /** A copy holding a binary at its source: held here too, the binary's content having been pushed before. */
    void receiveBinaryLink(ForeignOrigin linkOrigin, ForeignOrigin item, Delivery.SentBinary binary, NtrlocPrincipal peer);

    /** A copy's binary, described again at its source. */
    void describe(String source, Delivery.SentBinary binary);

    /** A link between two binaries at the source (§9.11), one of them held here: held here too, both ends' content pushed before. */
    void receiveDerivation(ForeignOrigin linkOrigin, Delivery.SentDerivation derivation, NtrlocPrincipal peer);

    /** A received link between binaries goes, its source having removed it; its binaries stay. */
    void removeDerivation(ForeignOrigin linkOrigin);
}
