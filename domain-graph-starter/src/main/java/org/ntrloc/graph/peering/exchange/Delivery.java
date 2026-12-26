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
 * The wire format between peers. Which relationship a request is about travels in its signed headers,
 * not here.
 */
public final class Delivery {

    private Delivery() {
    }

    /** What a message is about. */
    public enum Kind {
        /** A type whose items are sent as proxies: a placeholder type at the target. */
        TYPE_LENT,

        /**
         * A type whose items are sent as copies, with their values: a materialized type at the target, held only by a
         * domain able to hold copies.
         */
        TYPE_MATERIALIZED,

        /**
         * A type lent for its definition alone, whose items are never sent, only read and searched at the source: a
         * referenced type at the target.
         */
        TYPE_REACHABLE,

        /**
         * A lent type's definition again, whole, after it changed at the source, in the form it's lent in; what's sent
         * of its items doesn't change.
         */
        TYPE_REDEFINED,

        /** A type whose items are no longer sent: kept as referenced (keptAs), or not lent at all. */
        TYPE_WITHDRAWN,

        /** A link type between lent types. */
        LINK_TYPE_LENT,

        /** An item sent as an empty proxy. */
        ITEM_CREATED,

        /** An item sent as a copy, with each lent property's value, by name, as it is when sent. */
        ITEM_COPIED,

        /** A copy's values, again, after they changed. */
        ITEM_UPDATED,

        /** An item taken back. */
        ITEM_RECLAIMED,

        /** A link between two items sent, at least one as a copy. */
        LINK_MADE,

        /** A link sent before, removed at the source. */
        LINK_REMOVED,

        /** A copy holding a binary; the binary's content is pushed before this. */
        BINARY_LINKED,

        /** A copy no longer holding a binary. */
        BINARY_UNLINKED,

        /** A copy's binary, described again. */
        BINARY_DESCRIBED,

        /** A link between two binaries, one of them held at the target already or sent before. */
        DERIVED_LINKED,

        /** A link between binaries sent before, removed at the source. */
        DERIVED_UNLINKED,

        /** A copy's arrival is complete: all that went with it has arrived, so it can be shown. */
        ITEM_SETTLED,

        /** Read for a kind this domain doesn't know (a newer peer's); refused as UNKNOWN_MESSAGE, never sent. */
        @JsonEnumDefaultValue UNKNOWN
    }

    /**
     * One batch of messages, in delivery-sequence order. The target answers for each (Outcome), applying each in turn,
     * in its own transaction, so one it refuses doesn't take the others with it.
     *
     * @param messages the messages
     */
    public record Batch(List<Message> messages) {
    }

    /**
     * One message over a relationship.
     *
     * @param sequence the delivery sequence number, increasing over the relationship in the order messages are sent;
     *     the target skips anything at or below the highest it has applied
     * @param kind what it's about
     * @param originTypeId the type's id at the source: for LINK_TYPE_LENT the link type's, for LINK_MADE the link's
     *     type, for BINARY_LINKED the copy's type, for DERIVED_LINKED a copy's type holding one of its binaries
     * @param originItemId the item's id at the source: for LINK_MADE and LINK_REMOVED the link's own, for BINARY_LINKED
     *     and BINARY_UNLINKED the binary link's, for BINARY_DESCRIBED the binary's, for DERIVED_LINKED and
     *     DERIVED_UNLINKED the link's
     * @param type for TYPE_LENT and TYPE_REACHABLE
     * @param linkType for LINK_TYPE_LENT
     * @param withdrawal for TYPE_WITHDRAWN
     * @param values for ITEM_COPIED and ITEM_UPDATED
     * @param link for LINK_MADE
     * @param binary for BINARY_LINKED and BINARY_DESCRIBED
     * @param derivation for DERIVED_LINKED
     * @param after the earlier messages of the same batch this one depends on (its type's, its item's, a link's ends'),
     *     by sequence: if the target refuses any of them, it doesn't apply this one either, answering WAITING
     * @param arriving for ITEM_COPIED: whether an ITEM_SETTLED follows, until which the target withholds the copy
     */
    public record Message(long sequence, @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE) Kind kind,
                          UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                          @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                          @Nullable SentLink link, @Nullable SentBinary binary, @Nullable SentDerivation derivation, @Nullable List<Long> after,
                          @Nullable Boolean arriving) {
        /**
         * arriving: an ITEM_COPIED whose ITEM_SETTLED follows: the target withholds the copy until it does. A source
         * that doesn't say so gets its copies shown at once, so none waits for what will never come.
         *
         * @param sequence the delivery sequence number
         * @param kind what it's about
         * @param originTypeId the type's id at the source
         * @param originItemId the item's id at the source
         * @param type for TYPE_LENT and TYPE_REACHABLE
         * @param linkType for LINK_TYPE_LENT
         * @param withdrawal for TYPE_WITHDRAWN
         * @param values for ITEM_COPIED and ITEM_UPDATED
         * @param link for LINK_MADE
         * @param binary for BINARY_LINKED and BINARY_DESCRIBED
         * @param derivation for DERIVED_LINKED
         * @param after the earlier messages of the batch this one depends on
         */
        public Message(long sequence, Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                       @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                       @Nullable SentLink link, @Nullable SentBinary binary, @Nullable SentDerivation derivation, @Nullable List<Long> after) {
            this(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, derivation, after, null);
        }

        /**
         * A message that depends on no other and isn't arriving.
         *
         * @param sequence the delivery sequence number
         * @param kind what it's about
         * @param originTypeId the type's id at the source
         * @param originItemId the item's id at the source
         * @param type for TYPE_LENT and TYPE_REACHABLE
         * @param linkType for LINK_TYPE_LENT
         * @param withdrawal for TYPE_WITHDRAWN
         * @param values for ITEM_COPIED and ITEM_UPDATED
         * @param link for LINK_MADE
         * @param binary for BINARY_LINKED and BINARY_DESCRIBED
         * @param derivation for DERIVED_LINKED
         */
        public Message(long sequence, Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                       @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                       @Nullable SentLink link, @Nullable SentBinary binary, @Nullable SentDerivation derivation) {
            this(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, derivation, null);
        }

        /**
         * A message with no derivation, that depends on no other and isn't arriving.
         *
         * @param sequence the delivery sequence number
         * @param kind what it's about
         * @param originTypeId the type's id at the source
         * @param originItemId the item's id at the source
         * @param type for TYPE_LENT and TYPE_REACHABLE
         * @param linkType for LINK_TYPE_LENT
         * @param withdrawal for TYPE_WITHDRAWN
         * @param values for ITEM_COPIED and ITEM_UPDATED
         * @param link for LINK_MADE
         * @param binary for BINARY_LINKED and BINARY_DESCRIBED
         */
        public Message(long sequence, Kind kind, UUID originTypeId, @Nullable UUID originItemId, @Nullable LentType type,
                       @Nullable LentLinkType linkType, @Nullable Withdrawal withdrawal, @Nullable Map<String, Object> values,
                       @Nullable SentLink link, @Nullable SentBinary binary) {
            this(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, null);
        }

        /**
         * The same message, depending on these earlier ones of its batch.
         *
         * @param sequences the earlier messages, by sequence
         * @return the message
         */
        public Message after(List<Long> sequences) {
            return new Message(sequence, kind, originTypeId, originItemId, type, linkType, withdrawal, values, link, binary, derivation,
                    sequences.isEmpty() ? null : List.copyOf(sequences), arriving);
        }
    }

    /**
     * The target's answer to a batch: the messages it has applied (now, or before: a resend is answered as applied), and
     * those it hasn't, with why. A message in neither wasn't reached (the relationship ended while applying the batch).
     *
     * @param applied the messages applied, by sequence
     * @param refused the messages refused
     */
    public record Outcome(List<Long> applied, List<Refused> refused) {
    }

    /**
     * A message the target didn't apply: why, as a code, and in words for an admin, naming domains, not ids.
     *
     * @param sequence the message
     * @param reason why, as a code
     * @param text why, in words for an admin
     */
    public record Refused(long sequence, @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE) Reason reason,
                          String text) {
    }

    /** Why a message wasn't applied. */
    public enum Reason {
        /** A kind the target doesn't know: it runs an older version. */
        UNKNOWN_MESSAGE,

        /** Copies sent to a domain that can't hold them. */
        CANT_HOLD_COPIES,

        /** The target already has its own type by that name. */
        NAME_TAKEN,

        /** Content that doesn't match its description. */
        CONTENT_MISMATCH,

        /** The target can't take it; its text says why. */
        NOT_VALID,

        /**
         * Applying it failed unexpectedly (a bug, or something momentary): the only one worth trying again unchanged.
         */
        @JsonEnumDefaultValue FAILED,

        /** Not tried, because an earlier message of the batch it depends on wasn't applied. */
        WAITING;

        /**
         * Whether asking again gets the same answer until something changes: all but FAILED (unexpected) and WAITING.
         *
         * @return whether it's definite
         */
        public boolean definite() {
            return this != FAILED && this != WAITING;
        }
    }

    /**
     * A copy's binary: its id at the source, its content by hash and length, and its
     * description, the source's. For BINARY_LINKED, also the copy holding it and the binary link's name; its content is
     * pushed (/peering/v1/contents) before the message that needs it. Never the bytes themselves.
     *
     * @param itemId for BINARY_LINKED: the copy holding it, by its id at the source
     * @param perspective for BINARY_LINKED: the binary link's name
     * @param binaryId the binary's id at the source
     * @param sha256 its content's SHA-256
     * @param md5 its content's MD5
     * @param length its content's length
     * @param mimeType its mime type
     * @param description its description, the source's
     * @param provenance how it was made, if it was made from another
     */
    public record SentBinary(@Nullable UUID itemId, @Nullable String perspective, UUID binaryId, String sha256, String md5, long length,
                             @Nullable String mimeType, org.ntrloc.graph.inventory.binary.BinaryWriteService.Description description,
                             @Nullable SentProvenance provenance) {

        /**
         * Made from another binary: never shared by content, so known by its id at the source.
         *
         * @return whether it was made from another binary
         */
        public boolean derived() {
            return provenance != null && provenance.madeFrom() != null;
        }
    }

    /**
     * How the source made a binary from another: its tool, version, profile and parameters, and what it was made
     * from, by its id there (and, if that's an original, its content, to find it by).
     *
     * @param tool the tool that made it
     * @param version the tool's version
     * @param profile the tool's profile
     * @param parameters what the tool was given
     * @param madeFrom what it was made from, by its id at the source
     * @param madeFromSha256 that binary's SHA-256, if it's an original
     * @param madeFromMd5 that binary's MD5, if it's an original
     * @param madeFromLength that binary's length, if it's an original
     */
    public record SentProvenance(String tool, @Nullable String version, @Nullable String profile, Map<String, Object> parameters,
                                 @Nullable UUID madeFrom, @Nullable String madeFromSha256, @Nullable String madeFromMd5, @Nullable Long madeFromLength) {
    }

    /**
     * A link between two binaries, one of them held at the target already or sent before: each end, its perspective, and the link's properties.
     *
     * @param a one end
     * @param perspectiveA its perspective
     * @param b the other end
     * @param perspectiveB its perspective
     * @param properties the link's properties
     */
    public record SentDerivation(SentBinary a, String perspectiveA, SentBinary b, String perspectiveB, Map<String, Object> properties) {
    }

    /**
     * A link between two items sent over the relationship, at least one as a copy:
     * each end by its item's id at the source and its perspective's name. Lent link types carry no properties yet.
     *
     * @param itemA one end, by its item's id at the source
     * @param perspectiveA its perspective's name
     * @param itemB the other end, by its item's id at the source
     * @param perspectiveB its perspective's name
     */
    public record SentLink(UUID itemA, String perspectiveA, UUID itemB, String perspectiveB) {
    }

    /**
     * A type withdrawn: keptAs REFERENCED if it may still be seen, null if it isn't lent at all any more.
     *
     * @param keptAs REFERENCED if the type may still be seen; null if it isn't lent at all any more
     */
    public record Withdrawal(@Nullable String keptAs) {
    }

    /**
     * A change to what an accepted relationship lends, proposed by its source, signed with the relationship's
     * key: the grants it would have, whole. changeId: minted by the source; the target's status answer names it.
     *
     * @param changeId the change's id, minted by the source
     * @param lends the grants the relationship would have, whole
     */
    public record ChangeRequest(UUID changeId, List<Lend> lends) {
    }

    /**
     * A link type as lent: its perspectives, each on a lent type (by its id at the source).
     *
     * @param perspectives the perspectives
     */
    public record LentLinkType(List<LentPerspective> perspectives) {
    }

    /**
     * A perspective of a lent link type.
     *
     * @param originTypeId the lent type it's on, by its id at the source
     * @param name its name
     * @param description its description
     * @param minCardinality how many links an item must have through it
     * @param maxCardinality how many links an item may have through it
     */
    public record LentPerspective(UUID originTypeId, String name, String description, @Nullable Integer minCardinality,
                                  @Nullable Integer maxCardinality) {
    }

    /** What a source sends of a type's items. */
    public enum Send {
        /** Nothing. */
        NONE,

        /** Placeholders: empty proxies. */
        PLACEHOLDER,

        /** Copies, with their values, which only a target able to hold copies accepts. */
        MATERIALIZED
    }

    /**
     * What a source lends of one of its types over a relationship: what it sends of its items, and whether the
     * target may read and search them here (access). A relationship asked for before that lent types whose items it sent,
     * and links from them the target could follow: such a Lend has no send, only links, and is read as lending
     * the type as placeholders and the types at those links' other ends as referenced, all with access.
     *
     * @param type the type's name
     * @param send what's sent of its items; null for a legacy lend
     * @param access whether the target may read and search its items
     * @param links for a legacy lend: perspectives the target may follow
     */
    public record Lend(String type, @Nullable Send send, @Nullable Boolean access, List<String> links) {
        /** Treats unset links as none. */
        public Lend {
            links = links == null ? List.of() : List.copyOf(links);
        }

        /**
         * A lend with no links.
         *
         * @param type the type's name
         * @param send what's sent of its items
         * @param access whether the target may read and search its items
         */
        public Lend(String type, Send send, boolean access) {
            this(type, send, access, List.of());
        }

        /**
         * Asked for before lends were chosen per type: a type sent as placeholders, with links to follow.
         *
         * @return whether it's legacy
         */
        public boolean legacy() {
            return send == null;
        }

        /**
         * Whether the target may read and search the type's items.
         *
         * @return whether it may
         */
        public boolean accessible() {
            return Boolean.TRUE.equals(access);
        }
    }

    /**
     * A type as lent. Placeholders and referenced types go flat: properties are every lent property the type has,
     * inherited ones included, and nothing else is set. A type sent as copies carries its structure:
     * properties are only its own, and it names its supertype (whole, the same way,
     * up the chain) and its traits, with its display-label pattern as it is here. A supertype sent that way is held
     * there as structure only, unless it's lent in its own right too.
     *
     * @param name the type's name
     * @param description its description
     * @param properties its lent properties
     * @param displayLabelPattern its display-label pattern, for a type sent as copies
     * @param supertype its supertype, for a type sent as copies
     * @param traits its traits, for a type sent as copies
     * @param binaryLinks its own binary links, for a type sent as copies
     * @param displayBinary its display binary link's name, for a type sent as copies
     */
    public record LentType(String name, String description, List<LentProperty> properties, @Nullable String displayLabelPattern,
                           @Nullable LentSupertype supertype, @Nullable List<LentTrait> traits,
                           @Nullable List<org.ntrloc.graph.peering.exchange.inbound.LentBinaryLink> binaryLinks, @Nullable String displayBinary) {
        /** Treats unset traits and binary links as none. */
        public LentType {
            traits = traits == null ? List.of() : List.copyOf(traits);
            binaryLinks = binaryLinks == null ? List.of() : List.copyOf(binaryLinks);
        }

        /**
         * A type as lent flat.
         *
         * @param name the type's name
         * @param description its description
         * @param properties its lent properties
         */
        public LentType(String name, String description, List<LentProperty> properties) {
            this(name, description, properties, null, null, null, null, null);
        }
    }

    /**
     * A copy's type's supertype: its id here, and itself, as lent.
     *
     * @param originTypeId the supertype's id at the source
     * @param type the supertype, as lent
     */
    public record LentSupertype(UUID originTypeId, LentType type) {
    }

    /**
     * A trait a copy's type (or one of its supertypes) is built on: its id here, and its lent properties.
     *
     * @param originTraitId the trait's id at the source
     * @param name its name
     * @param description its description
     * @param properties its lent properties
     */
    public record LentTrait(UUID originTraitId, String name, String description, List<LentProperty> properties) {
    }

    /**
     * originId: the property's id here, so a rename is a rename there; null from a peer too old to send it.
     *
     * @param name the property's name
     * @param description its description
     * @param type its type
     * @param cardinality its cardinality
     * @param usage its usage
     * @param originId its id at the source
     */
    public record LentProperty(String name, String description, String type, String cardinality, String usage, @Nullable UUID originId) {
    }

    /**
     * A request to establish a relationship: who the requester says it is, the public key it'll sign with, and -- if it
     * offers lookups -- where it answers them.
     *
     * @param name the requester's name
     * @param publicKey the public key it signs with
     * @param url where it answers lookups, if it offers them
     * @param lookups whether it offers lookups
     * @param lends what it lends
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
     * whether it can hold copies of what's lent to it; null from a peer too old to say.
     *
     * @param relationshipId the relationship's id, minted by the target
     * @param name the target's name
     * @param status the relationship's status
     * @param targetPublicKey the key the target signs with over the relationship
     * @param holdsCopies whether the target can hold copies
     */
    public record RelationshipResponse(UUID relationshipId, String name, String status, @Nullable String targetPublicKey,
                                       @Nullable Boolean holdsCopies) {
    }

    /**
     * What a domain says of itself to anyone who asks, before any relationship (GET /peering/v1/about): its name, and
     * whether it can hold copies. Unsigned, since there's no key to sign it with yet: a hint for the asker's screen, never
     * relied on. The signed answers to a request and to each status check say the same, and a target that can't hold
     * copies refuses them whatever this said.
     *
     * @param name the domain's name
     * @param holdsCopies whether it can hold copies
     */
    public record About(String name, boolean holdsCopies) {
    }

    /**
     * What a domain calls itself now, and where it's reached, told to a peer in every status check: the source in the
     * check (its url only if it answers lookups), the target in its answer. Signed either way, so a peer that hears a
     * new one takes it, a new url included. Empty from a peer too old to say.
     *
     * @param name the domain's name
     * @param url where it's reached
     */
    public record Identity(@Nullable String name, @Nullable String url) {
    }

    /**
     * A lookup: the target asks for items by their ids at the source, and links to follow from them.
     *
     * @param itemIds the items, by their ids at the source
     * @param links perspectives to follow from each
     */
    public record Lookup(List<UUID> itemIds, @Nullable List<String> links) {
    }

    /**
     * The source's answer: the items it answers for, with the lent properties' values by name and its display label.
     *
     * @param items the items
     */
    public record LookupResult(List<LookedUp> items) {
    }

    /**
     * An item a lookup or search found.
     *
     * @param id its id at the source
     * @param properties the lent properties' values, by name
     * @param displayLabel its display label
     * @param links the links followed, by perspective
     * @param originTypeId its type's id at the source
     * @param displayBinary the binary it holds through its type's display binary link, if any: its id, mime type, and a
     *     url at the source that the target replaces with its own (PeeringBinaryController)
     */
    public record LookedUp(UUID id, Map<String, Object> properties, String displayLabel, Map<String, List<LookedUpLink>> links,
                           @Nullable UUID originTypeId, @Nullable DisplayBinary displayBinary) {
    }

    /**
     * A link followed at the source, and the item it reaches: its id and type's id there, lent values, label, display binary.
     *
     * @param linkId the link's id at the source
     * @param id the item's id at the source
     * @param originTypeId the item's type's id at the source
     * @param properties the item's lent values
     * @param displayLabel the item's label
     * @param displayBinary the item's display binary, if any
     */
    public record LookedUpLink(UUID linkId, UUID id, UUID originTypeId, Map<String, Object> properties, String displayLabel,
                               @Nullable DisplayBinary displayBinary) {
    }

    /**
     * A search: a collection projection over a lent type, run at the source.
     *
     * @param originTypeId the type, by its id at the source
     * @param filter which items; may only name lent properties
     * @param sortField the property to sort on; may only be a lent one
     * @param sortDirection ASC or DESC
     * @param offset how many items to skip
     * @param limit how many items to return
     * @param properties the properties to return; null for every lent one
     * @param displayBinary whether to answer each item's display binary with it
     */
    public record Search(UUID originTypeId, @Nullable org.ntrloc.graph.inventory.lang.Predicate filter, @Nullable String sortField,
                         @Nullable String sortDirection, @Nullable Integer offset, @Nullable Integer limit, @Nullable List<String> properties,
                         boolean displayBinary) {
    }

    /**
     * What a search found: one page of items (each with its type's id here), and how many there are in all.
     *
     * @param items the page of items
     * @param totalCount how many there are in all
     */
    public record SearchResult(List<LookedUp> items, long totalCount) {
    }

    /**
     * A request for the content of an item's display binary, for an item the target may see.
     *
     * @param itemId the item
     * @param binaryId the binary
     */
    public record BinaryRequest(UUID itemId, UUID binaryId) {
    }
}
