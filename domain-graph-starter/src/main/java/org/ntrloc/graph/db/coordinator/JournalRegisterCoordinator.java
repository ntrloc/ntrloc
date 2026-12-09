package org.ntrloc.graph.db.coordinator;

import java.util.UUID;

import org.ntrloc.graph.db.partition.journal.ProxyReceived;
import org.ntrloc.graph.db.partition.journal.ProxyReclaimed;
import org.ntrloc.graph.db.partition.journal.ProxyReleased;
import org.ntrloc.graph.db.partition.journal.ProxyUpdated;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;

// The journal's counterpart to LedgerRegisterCoordinator: the only component that writes proxies into the register,
// keeping the journal, the register and the origin mappings consistent. Where the ledger side is two-phase (a local
// write is prepared, then committed, resumably), this is single-phase: each call is one transaction -- the journal
// entry, the register row, and the origin mapping together, or none of them.
//
// Proxies only. Links, including links to proxies, are this domain's own facts and always go through the ledger.
public interface JournalRegisterCoordinator {

    // Makes a lent item type: the local schema item a peer's items are proxied as, and its origin mapping, together.
    // Returns the local type id. The schema change itself is an ordinary one (SchemaService), recorded in its history.
    UUID receiveType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind);

    // A lent type removed here (withdrawn, §11.13) and now lent again: made anew, and its origin mapped to the new type.
    UUID receiveTypeAgain(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind);

    // A lent type's kind changes (§11.13). Going to REFERENCED, it must have no proxies left.
    void changeKind(UUID itemTypeId, LentKind kind);

    // Makes the proxy: a fresh local item id, the register row, the origin mapping, the journal entry. Returns the id.
    UUID receive(ProxyReceived entry, UUID receivedBy);

    void update(ProxyUpdated entry, UUID receivedBy);

    // Removes the proxy and purges what was received about it, leaving a data-free ProxyReclaimed. The proxy must
    // have no links left: those are the ledger's to remove first (see ProxyReceiver.reclaim).
    void reclaim(ProxyReclaimed entry, UUID receivedBy);

    // The same, when this domain gives the proxy back (the relationship it came over ended), leaving ProxyReleased.
    void release(ProxyReleased entry, UUID releasedBy);

    // Removes a lent item type from the schema (an ordinary removal, recorded in its history). It must have no items
    // left. Its origin mapping stays, so it's still known as lent: a removed lent type can't be restored as a local one.
    void releaseType(UUID itemTypeId);
}
