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
 * Holding copies of what peers lend: what lets a domain accept a type lent as copies, and keep its items' values. The
 * starter doesn't provide it: a domain without it refuses any request or change that lends copies, and any delivery
 * carrying them, saying it can't hold them. Sending copies needs nothing more than the starter. Provided by
 * ntrloc-peering-copies, which registers a bean of this type.
 *
 * <p>Every call is applied once a delivery has been checked, in order, and must be safe to repeat (a delivery may be
 * resent). values: each lent property's value, by its name at the source; one this domain's copy of the type doesn't
 * have is ignored.
 */
public interface HeldCopies {

    /**
     * A type lent as copies, with what it's built on: its supertype chain, each held as structure unless lent in its
     * own right, and its traits, all made here if they aren't already and held as MATERIALIZED. Already here, each is
     * brought up to date with what was sent. Returns what changed here, in plain words, for this domain's admin.
     * LentDefinitions puts each part in the starter's terms.
     *
     * @param typeOrigin the type's origin
     * @param type the type, as lent
     * @param peer the peer it came from, as a principal
     * @return what changed here
     */
    List<String> receiveType(ForeignOrigin typeOrigin, Delivery.LentType type, NtrlocPrincipal peer);

    /**
     * An item sent as a copy, of the local type localTypeId: held with these values, or, held already, given them.
     *
     * @param origin the item's origin
     * @param localTypeId its local type
     * @param values its values
     * @param peer the peer it came from, as a principal
     */
    void receive(ForeignOrigin origin, UUID localTypeId, Map<String, Object> values, NtrlocPrincipal peer);

    /**
     * A copy's values, sent again after they changed at the source.
     *
     * @param origin the item's origin
     * @param values its new values
     * @param peer the peer it came from, as a principal
     */
    void update(ForeignOrigin origin, Map<String, Object> values, NtrlocPrincipal peer);

    /**
     * A link at the source between two items held here, at least one a copy: held here too, between their proxies. Each
     * end by its item's origin and its perspective's name.
     *
     * @param linkOrigin the link's origin
     * @param itemA one end's item
     * @param perspectiveA its perspective's name
     * @param itemB the other end's item
     * @param perspectiveB its perspective's name
     * @param peer the peer it came from, as a principal
     */
    void receiveLink(ForeignOrigin linkOrigin, ForeignOrigin itemA, String perspectiveA, ForeignOrigin itemB, String perspectiveB, NtrlocPrincipal peer);

    /**
     * Whether this domain holds a binary's content already, so it needn't be pushed.
     *
     * @param source the source
     * @param binary the binary
     * @return whether it's held
     */
    boolean holdsContent(String source, Delivery.SentBinary binary);

    /**
     * A copy's binary's content, pushed by its source (checked against its hash already), kept with its description.
     *
     * @param source the source
     * @param binary the binary
     * @param content its bytes
     * @throws java.io.IOException when they can't be kept
     */
    void receiveContent(String source, Delivery.SentBinary binary, java.io.InputStream content) throws java.io.IOException;

    /**
     * A copy holding a binary at its source: held here too, the binary's content having been pushed before.
     *
     * @param linkOrigin the binary link's origin
     * @param item the copy
     * @param binary the binary
     * @param peer the peer it came from, as a principal
     */
    void receiveBinaryLink(ForeignOrigin linkOrigin, ForeignOrigin item, Delivery.SentBinary binary, NtrlocPrincipal peer);

    /**
     * A copy's binary, described again at its source.
     *
     * @param source the source
     * @param binary the binary, with its new description
     */
    void describe(String source, Delivery.SentBinary binary);

    /**
     *  A link between two binaries at the source, one of them held here: held here too, both ends' content pushed
     *  before.
     *
     * @param linkOrigin the link's origin
     * @param derivation the link
     * @param peer the peer it came from, as a principal
     */
    void receiveDerivation(ForeignOrigin linkOrigin, Delivery.SentDerivation derivation, NtrlocPrincipal peer);

    /**
     * A received link between binaries goes, its source having removed it; its binaries stay.
     *
     * @param linkOrigin the link's origin
     */
    void removeDerivation(ForeignOrigin linkOrigin);
}
