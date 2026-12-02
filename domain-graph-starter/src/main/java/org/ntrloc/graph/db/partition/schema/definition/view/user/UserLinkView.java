package org.ntrloc.graph.db.partition.schema.definition.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * One end of a link, as the item type the user sees it from calls it. {@code targets} are the item
 * types at the far end that they can see; {@code reverse} is what the far end calls the link;
 * {@code max} is null for any number. {@code addOnCreate} says whether they may add this link when
 * creating the item; its properties' {@code create} say what they may set on it then.
 */
public record UserLinkView(@Nullable String description, List<String> targets, int min, @Nullable Integer max, String reverse,
                           List<UserPropertyView> properties, List<UserPropertyGroupView> groups, boolean addOnCreate) {
}
