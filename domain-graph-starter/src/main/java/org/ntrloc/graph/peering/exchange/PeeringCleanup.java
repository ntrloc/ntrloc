/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeerPrincipals;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.transaction.support.TransactionTemplate;

// Finishing what a finished relationship left behind (§11.8), at startup. Both cleanups are safe to repeat, so whatever
// an interruption -- a crash, a restart, a delivery racing a revocation -- left undone is done here:
//   revoked relationships this domain received over: what was received is given back (ProxyReceiver.release), as the
//     admin who revoked it where that user still exists, else as the relationship's own service user;
//   finished relationships this domain sent over: the private key and anything still queued are deleted.
class PeeringCleanup implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringCleanup.class);

    private final PeeringRelationshipService store;
    private final PeerPrincipals peerPrincipals;
    private final InternalPrincipalResolver principals;
    private final TransactionTemplate transactions;

    PeeringCleanup(PeeringRelationshipService store, PeerPrincipals peerPrincipals,
                   InternalPrincipalResolver principals, TransactionTemplate transactions) {
        this.store = store;
        this.peerPrincipals = peerPrincipals;
        this.principals = principals;
        this.transactions = transactions;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        for (InboundRelationshipRecord revoked : store.inbound(InboundStatus.REVOKED)) {
            try {
                store.release(revoked, releaser(revoked));
            } catch (RuntimeException e) {
                LOG.warn("Couldn't finish giving back what was received over revoked relationship {}; will try again at the next start",
                        revoked.id(), e);
            }
        }
        for (var relationshipId : store.unfinishedCleanups()) {
            transactions.executeWithoutResult(_ -> store.finishOutbound(relationshipId));
            LOG.info("Deleted the key and queue of finished relationship {}", relationshipId);
        }
    }

    private NtrlocPrincipal releaser(InboundRelationshipRecord relationship) {
        return relationship.decidedBy() == null ? peerPrincipals.forRelationship(relationship)
                : principals.byId(relationship.decidedBy()).orElseGet(() -> peerPrincipals.forRelationship(relationship));
    }
}
