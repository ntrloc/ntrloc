/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.lang.Nullable;

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * The wire format between peers (§11.4, §11.7). Which relationship a request is about travels in its signed headers,
 * not here.
 */
public final class Delivery {

    private Delivery() {
    }

    /**
     * TYPE_LENT: a type whose items are sent as proxies (a placeholder type at the target, §11.12). TYPE_MATERIALIZED: a
     * type whose items are sent as copies, with their values (a materialized type there, held only by a domain able to
     * hold copies). TYPE_REACHABLE: a type lent for its definition alone, whose items are never sent, only read and
     * searched here (a referenced type there; the wire keeps its §11.10 name). TYPE_WITHDRAWN: a type whose items are no
     * longer sent (§11.13), kept as referenced (keptAs) or not lent at all. LINK_TYPE_LENT: a link type between lent types.
     * ITEM_CREATED: an item sent as an empty proxy. ITEM_COPIED: an item sent as a copy, with its values; ITEM_UPDATED:
     * a copy's values, again, after they changed. Values are each lent property's, by name, as they are when sent.
     * ITEM_RECLAIMED: an item taken back. TYPE_REDEFINED: a lent type's definition again, whole, after it changed here
     * (materialized-proxies-design §9.8), in the form it's lent in; what's sent of its items doesn't change. UNKNOWN: read
     * here for a kind this domain doesn't know (a newer peer's), refused as UNKNOWN_MESSAGE, never sent.
     */
    public enum Kind { TYPE_LENT, TYPE_MATERIALIZED, TYPE_REACHABLE, TYPE_REDEFINED, TYPE_WITHDRAWN, LINK_TYPE_LENT, ITEM_CREATED, ITEM_COPIED,
        ITEM_UPDATED, ITEM_RECLAIMED, LINK_MADE, LINK_REMOVED,
        BINARY_LINKED, BINARY_UNLINKED, BINARY_DESCRIBED, DERIVED_LINKED, DERIVED_UNLINKED,
        // A copy's arrival is complete: all that went with it has arrived, so it can be shown (operational problems §3.7).
        ITEM_SETTLED, @JsonEnumDefaultValue UNKNOWN }

    /**
     * One batch of messages, in delivery-sequence order. The target answers for each (Outcome), applying each in turn,
     * in its own transaction, so one it refuses doesn't take the others with it (docs/ntrloc-operational-problems-design.md
     * §3.6, core repo).
     */
    public record Batch(List<Message> messages) {
    }

    /**
     * sequence: the delivery sequence number, increasing over the relationship in the order messages are sent; the
     * target skips anything at or below the highest it has applied. type: for TYPE_LENT and TYPE_REACHABLE. linkType: for
     * LINK_TYPE_LENT, whose originTypeId is the link type's id. withdrawal: for TYPE_WITHDRAWN. values: for ITEM_COPIED
     * and ITEM_UPDATED. link: for LINK_MADE, whose originTypeId is the link's type and originItemId the link's own id (as
     * for LINK_REMOVED). binary: for BINARY_LINKED (originTypeId the copy's type, originItemId the binary link's id, as for
     * BINARY_UNLINKED) and BINARY_DESCRIBED (originItemId the binary's id). derivation: for DERIVED_LINKED (originItemId the
     * link's id, as for DERIVED_UNLINKED; originTypeId a copy's type holding one of its binaries). after: the earlier
     * messages of the same batch this one depends on (its type's, its item's, a link's ends'), by sequence: if the target
     * refuses any of them, it doesn't apply this one either, answering WAITING.
     */
    public record Message(long sequence, @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE) Kind kind,
                          UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                          @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                          @Nullable SentLink link, @Nullable SentBinary binary, @Nullable SentDerivation derivation, @Nullable List<Long> after,
                          @Nullable Boolean arriving) {
        // arriving: an ITEM_COPIED whose ITEM_SETTLED follows: the target withholds the copy until it does (§3.7). A
        // source that doesn't say so gets its copies shown at once, so none waits for what will never come.
        public Message(long sequence, Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                       @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                       @Nullable SentLink link, @Nullable SentBinary binary, @Nullable SentDerivation derivation, @Nullable List<Long> after) {
            this(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, derivation, after, null);
        }

        public Message(long sequence, Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                       @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                       @Nullable SentLink link, @Nullable SentBinary binary, @Nullable SentDerivation derivation) {
            this(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, derivation, null);
        }

        public Message(long sequence, Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                       @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                       @Nullable SentLink link, @Nullable SentBinary binary) {
            this(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, null);
        }

        /** The same message, depending on these earlier ones of its batch. */
        public Message after(List<Long> sequences) {
            return new Message(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, derivation,
                    sequences.isEmpty() ? null : List.copyOf(sequences), arriving);
        }
    }

    /**
     * The target's answer to a batch: the messages it has applied (now, or before: a resend is answered as applied), and
     * those it hasn't, with why. A message in neither wasn't reached (the relationship ended while applying the batch).
     */
    public record Outcome(List<Long> applied, List<Refused> refused) {
    }

    /** A message the target didn't apply: why, as a code, and in words for an admin, naming domains, not ids. */
    public record Refused(long sequence, @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE) Reason reason,
                          String text) {
    }

    /**
     * Why a message wasn't applied. UNKNOWN_MESSAGE: a kind the target doesn't know (it runs an older version).
     * CANT_HOLD_COPIES: copies sent to a domain that can't hold them. NAME_TAKEN: the target already has its own type by
     * that name. CONTENT_MISMATCH: content that doesn't match its description. NOT_VALID: the target can't take it, its
     * text says why. FAILED: applying it failed unexpectedly (a bug, or something momentary): the only one worth trying
     * again unchanged. WAITING: not tried, because an earlier message of the batch it depends on wasn't applied.
     */
    public enum Reason {
        UNKNOWN_MESSAGE, CANT_HOLD_COPIES, NAME_TAKEN, CONTENT_MISMATCH, NOT_VALID, @JsonEnumDefaultValue FAILED, WAITING;

        /** Whether asking again gets the same answer until something changes: all but FAILED (unexpected) and WAITING. */
        public boolean definite() {
            return this != FAILED && this != WAITING;
        }
    }

    /**
     * A copy's binary (materialized-proxies-design §9.10): its id at the source, its content by hash and length, and its
     * description, the source's. For BINARY_LINKED, also the copy holding it and the binary link's name; its content is
     * pushed (/peering/v1/contents) before the message that needs it. Never the bytes themselves.
     */
    public record SentBinary(@Nullable UUID itemId, @Nullable String perspective, UUID binaryId, String sha256, String md5, long length,
                             @Nullable String mimeType, org.ntrloc.graph.inventory.binary.BinaryWriteService.Description description,
                             @Nullable SentProvenance provenance) {

        /** Made from another binary (§9.11): never shared by content, so known by its id at the source. */
        public boolean derived() {
            return provenance != null && provenance.madeFrom() != null;
        }
    }

    /**
     * How the source made a binary from another (§9.11): its tool, version, profile and parameters, and what it was made
     * from, by its id there (and, if that's an original, its content, to find it by).
     */
    public record SentProvenance(String tool, @Nullable String version, @Nullable String profile, Map<String, Object> parameters,
                                 @Nullable UUID madeFrom, @Nullable String madeFromSha256, @Nullable String madeFromMd5, @Nullable Long madeFromLength) {
    }

    /** A link between two binaries (§9.11), one of them held at the target already or sent before: each end, its perspective, and the link's properties. */
    public record SentDerivation(SentBinary a, String perspectiveA, SentBinary b, String perspectiveB, Map<String, Object> properties) {
    }

    /**
     * A link between two items sent over the relationship, at least one as a copy (materialized-proxies-design §9.9):
     * each end by its item's id at the source and its perspective's name. Lent link types carry no properties yet.
     */
    public record SentLink(UUID itemA, String perspectiveA, UUID itemB, String perspectiveB) {
    }

    /** A type withdrawn (§11.13): keptAs REFERENCED if it may still be seen, null if it isn't lent at all any more. */
    public record Withdrawal(@Nullable String keptAs) {
    }

    /**
     * A change to what an accepted relationship lends (§11.13), proposed by its source, signed with the relationship's
     * key: the grants it would have, whole. changeId: minted by the source; the target's status answer names it.
     */
    public record ChangeRequest(UUID changeId, List<Lend> lends) {
    }

    /** A link type as lent: its perspectives, each on a lent type (by its id at the source). */
    public record LentLinkType(List<LentPerspective> perspectives) {
    }

    public record LentPerspective(UUID originTypeId, String name, String description, @Nullable Integer minCardinality,
                                  @Nullable Integer maxCardinality) {
    }

    /**
     * What a source sends of a type's items (§11.12): nothing, placeholders (empty proxies), or copies, with their values
     * (MATERIALIZED), which only a target able to hold copies accepts.
     */
    public enum Send { NONE, PLACEHOLDER, MATERIALIZED }

    /**
     * What a source lends of one of its types over a relationship (§11.12): what it sends of its items, and whether the
     * target may read and search them here (access). A relationship asked for before that lent types whose items it sent,
     * and links from them the target could follow (§11.10): such a Lend has no send, only links, and is read as lending
     * the type as placeholders and the types at those links' other ends as referenced, all with access.
     */
    public record Lend(String type, @Nullable Send send, @Nullable Boolean access, List<String> links) {
        public Lend {
            links = links == null ? List.of() : List.copyOf(links);
        }

        public Lend(String type, Send send, boolean access) {
            this(type, send, access, List.of());
        }

        /** Asked for before §11.12: a type sent as placeholders, with links to follow. */
        public boolean legacy() {
            return send == null;
        }

        public boolean accessible() {
            return Boolean.TRUE.equals(access);
        }
    }

    /**
     * A type as lent. Placeholders and referenced types go flat: properties are every lent property the type has,
     * inherited ones included, and nothing else is set. A type sent as copies carries its structure
     * (materialized-proxies-design §9.7): properties are only its own, and it names its supertype (whole, the same way,
     * up the chain) and its traits, with its display-label pattern as it is here. A supertype sent that way is held
     * there as structure only, unless it's lent in its own right too.
     */
    public record LentType(String name, String description, List<LentProperty> properties, @Nullable String displayLabelPattern,
                           @Nullable LentSupertype supertype, @Nullable List<LentTrait> traits,
                           @Nullable List<org.ntrloc.graph.peering.exchange.inbound.LentBinaryLink> binaryLinks, @Nullable String displayBinary) {
        public LentType {
            traits = traits == null ? List.of() : List.copyOf(traits);
            binaryLinks = binaryLinks == null ? List.of() : List.copyOf(binaryLinks);
        }

        public LentType(String name, String description, List<LentProperty> properties) {
            this(name, description, properties, null, null, null, null, null);
        }
    }

    /** A copy's type's supertype (§9.7): its id here, and itself, as lent. */
    public record LentSupertype(UUID originTypeId, LentType type) {
    }

    /** A trait a copy's type (or one of its supertypes) is built on (§9.7): its id here, and its lent properties. */
    public record LentTrait(UUID originTraitId, String name, String description, List<LentProperty> properties) {
    }

    /** originId: the property's id here, so a rename is a rename there (§9.8); null from a peer too old to send it. */
    public record LentProperty(String name, String description, String type, String cardinality, String usage, @Nullable UUID originId) {
    }

    /**
     * A request to establish a relationship: who the requester says it is, the public key it'll sign with, and -- if it
     * offers lookups (§11.9) -- where it answers them.
     */
    public record RelationshipRequest(String name, String publicKey, @Nullable String url, @Nullable Boolean lookups,
                                      @Nullable List<Lend> lends) {
        boolean offersLookups() {
            return Boolean.TRUE.equals(lookups);
        }
    }

    /**
     * The target's answer: the id it minted for the relationship, its own name (for display), the status, and the
     * public key it signs with over the relationship -- this answer, every answer after it, and its lookups. holdsCopies:
     * whether it can hold copies of what's lent to it (materialized-proxies-design §9.3); null from a peer too old to say.
     */
    public record RelationshipResponse(UUID relationshipId, String name, String status, @Nullable String targetPublicKey,
                                       @Nullable Boolean holdsCopies) {
    }

    /**
     * What a domain says of itself to anyone who asks, before any relationship (GET /peering/v1/about): its name, and
     * whether it can hold copies. Unsigned, since there's no key to sign it with yet: a hint for the asker's screen, never
     * relied on. The signed answers to a request and to each status check say the same, and a target that can't hold
     * copies refuses them whatever this said.
     */
    public record About(String name, boolean holdsCopies) {
    }

    /**
     * What a domain calls itself now, and where it's reached, told to a peer in every status check: the source in the
     * check (its url only if it answers lookups), the target in its answer. Signed either way, so a peer that hears a
     * new one takes it, a new url included. Empty from a peer too old to say.
     */
    public record Identity(@Nullable String name, @Nullable String url) {
    }

    /** A lookup (§11.9): the target asks for items by their ids at the source, and links to follow from them (§11.10). */
    public record Lookup(List<UUID> itemIds, @Nullable List<String> links) {
    }

    /** The source's answer: the items it answers for, with the lent properties' values by name and its display label. */
    public record LookupResult(List<LookedUp> items) {
    }

    /**
     * originTypeId: its type's id at the source. displayBinary: the binary it holds through its type's display binary link,
     * if it has one: its id and mime type, and a url at the source that the target replaces with its own
     * (PeeringBinaryController), through which the content is fetched.
     */
    public record LookedUp(UUID id, Map<String, Object> properties, String displayLabel, Map<String, List<LookedUpLink>> links,
                           @Nullable UUID originTypeId, @Nullable DisplayBinary displayBinary) {
    }

    /** A link followed at the source, and the item it reaches: its id and type's id there, lent values, label, display binary. */
    public record LookedUpLink(UUID linkId, UUID id, UUID originTypeId, Map<String, Object> properties, String displayLabel,
                               @Nullable DisplayBinary displayBinary) {
    }

    /**
     * A search (§11.12): a collection projection over a lent type (by its id at the source), run at the source. filter,
     * sortField and properties may only name properties the type lends. properties null: every lent property.
     * displayBinary: whether to answer each item's display binary with it.
     */
    public record Search(UUID originTypeId, @Nullable org.ntrloc.graph.inventory.lang.Predicate filter, @Nullable String sortField,
                         @Nullable String sortDirection, @Nullable Integer offset, @Nullable Integer limit, @Nullable List<String> properties,
                         boolean displayBinary) {
    }

    /** What a search found: one page of items (each with its type's id here), and how many there are in all. */
    public record SearchResult(List<LookedUp> items, long totalCount) {
    }

    /** A request for the content of an item's display binary, for an item the target may see. */
    public record BinaryRequest(UUID itemId, UUID binaryId) {
    }
}
