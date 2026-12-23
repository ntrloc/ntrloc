/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * What /api/mutation/validate says about a mutation request as assembled so far
 * (docs/ntrloc-conformance-discussion-notes.md §50): whether it's ready to execute, and if not, what's still
 * needed -- each requirement a subject in the request and a predicate it must meet, with the ways to meet it.
 * {@code problems} are refusals no requirement accounts for yet, in the words /api/mutation would use.
 * {@code warnings} don't stop it: an item the user won't see once it's saved (docs/ntrloc-roles-plan.md E.1,
 * E.2), as a READABLE requirement on it, with the ways that would keep it in sight.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MutationValidationResponse(boolean ready, List<Requirement> requirements, List<ValidationError> problems,
                                 List<Requirement> warnings) {

    /**
     * Where in the request: an item ({@code $refId} for one created in it, or an existing item's id), its type, and
     * one of its properties, link lists or binary links (none: the item as a whole); a property with a link list or binary
     * link is that link's.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Subject(String item, String itemType, @Nullable String property, @Nullable String link, @Nullable String binaryLink) {

        public Subject(String item, String itemType, @Nullable String property, @Nullable String link) {
            this(item, itemType, property, link, null);
        }

        public static Subject item(String item, String itemType) {
            return new Subject(item, itemType, null, null);
        }

        public static Subject property(String item, String itemType, String property) {
            return new Subject(item, itemType, property, null);
        }

        public static Subject link(String item, String itemType, String link) {
            return new Subject(item, itemType, null, link);
        }

        public static Subject binaryLink(String item, String itemType, String binaryLink, @Nullable String property) {
            return new Subject(item, itemType, property, null, binaryLink);
        }
    }

    /**
     * The subject must meet the predicate. The predicate is the pipeline's own where a category decision asks for
     * it (e.g. {@code {"type":"STRING_EQUALS","value":"Trade"}}), or one of validation's: PRESENT (a value),
     * ABSENT (no value), ONE_OF (values), LINK_COUNT (min, max), IN_CATEGORY (categories, of the item at a link's
     * far end), NOT_LINKED, READABLE, UNCHANGED (an edit must leave it as it was). {@code current} is what the subject is now; {@code because}, why it's needed;
     * {@code ways}, alternatives for meeting it (any one will do), when there's more to it than the predicate.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Requirement(Subject subject, Map<String, Object> predicate, @Nullable Object current, List<String> because,
                              List<Way> ways) {
    }

    /**
     * One way to meet a requirement. EXISTING: link an existing item of {@code itemType} meeting {@code filter};
     * NEW: create one, meeting {@code steps} (subjects on {@code $new}); STEPS: meet every one of {@code steps};
     * UNLINK: take a link away; DELETE: delete the subject's item too. {@code role} is the role the way goes
     * through, when it's one of several.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Way(String kind, @Nullable String itemType, @Nullable Map<String, Object> filter, @Nullable String role,
                      List<Requirement> steps) {

        public static Way existing(String itemType, @Nullable Map<String, Object> filter) {
            return new Way("EXISTING", itemType, filter, null, List.of());
        }

        public static Way created(String itemType, @Nullable String role, List<Requirement> steps) {
            return new Way("NEW", itemType, null, role, steps);
        }

        public static Way steps(@Nullable String role, List<Requirement> steps) {
            return new Way("STEPS", null, null, role, steps);
        }

        public static Way unlink() {
            return new Way("UNLINK", null, null, null, List.of());
        }

        public static Way delete(String itemType) {
            return new Way("DELETE", itemType, null, null, List.of());
        }
    }
}
