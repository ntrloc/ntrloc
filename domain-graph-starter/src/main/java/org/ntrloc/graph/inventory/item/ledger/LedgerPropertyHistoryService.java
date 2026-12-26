/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A property's past values, from the ledger, with who set each. */
@Service
public class LedgerPropertyHistoryService {

    /**
     * One past value of a property. displayName is the editor's name now, blank if they no longer exist.
     *
     * @param editedOn when it was set
     * @param editedByUserId who set it
     * @param editedByDisplayName their name now; blank if they no longer exist
     * @param value the value
     */
    public record PropertyHistoryEntry(OffsetDateTime editedOn, UUID editedByUserId, String editedByDisplayName, Object value) {
    }

    private final LedgerStoreReader ledgerStore;
    private final UserStore userStore;

    /**
     * Creates the service.
     *
     * @param ledgerStore reads the item's entries
     * @param userStore names the editors
     */
    public LedgerPropertyHistoryService(LedgerStoreReader ledgerStore, UserStore userStore) {
        this.ledgerStore = ledgerStore;
        this.userStore = userStore;
    }

    /**
     * Most-recent-first, matching how an edit-history view is normally read -- readItemStream* itself is oldest-first
     * (sequence_number ascending), the order the register's own materialization needs.
     *
     * @param itemId the item
     * @param propertyId the property
     * @return its past values
     */
    public List<PropertyHistoryEntry> history(UUID itemId, UUID propertyId) {
        Map<UUID, String> displayNameCache = new HashMap<>();
        List<PropertyHistoryEntry> entries = ledgerStore.readItemStreamWithMetadata(itemId).stream()
                .filter(ledgerRecord -> touchesProperty(ledgerRecord.entry(), propertyId))
                .map(ledgerRecord -> toHistoryEntry(ledgerRecord, propertyId, displayNameCache))
                .toList();
        List<PropertyHistoryEntry> reversed = new ArrayList<>(entries);
        Collections.reverse(reversed);
        return reversed;
    }

    private boolean touchesProperty(LedgerEntry entry, UUID propertyId) {
        return propertiesOf(entry).containsKey(propertyId);
    }

    private Map<UUID, Object> propertiesOf(LedgerEntry entry) {
        if (entry instanceof ItemCreateEntry e) return e.properties();
        if (entry instanceof ItemUpdateEntry e) return e.properties();
        return Map.of();
    }

    private PropertyHistoryEntry toHistoryEntry(LedgerEntryRecord ledgerRecord, UUID propertyId, Map<UUID, String> displayNameCache) {
        Object value = propertiesOf(ledgerRecord.entry()).get(propertyId);
        UUID createdBy = ledgerRecord.createdBy();
        String displayName = displayNameCache.computeIfAbsent(createdBy, this::resolveDisplayName);
        return new PropertyHistoryEntry(ledgerRecord.createdDate(), createdBy, displayName, value);
    }

    private String resolveDisplayName(UUID userId) {
        return userStore.findUserById(userId)
                .map(UserStore.UserRecord::displayName)
                .orElse(null);
    }
}
