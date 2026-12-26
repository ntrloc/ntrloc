/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.ntrloc.graph.inventory.item.projection.lang.UserInfo;
import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Where a projected binary came from. For a person's upload: who uploaded it (uploadedBy, resolved from uploaderId by
 * whoever composes the projection, as an item's createdBy is). For something the system made: the tool and what asked
 * for it, and the binary it was made from.
 *
 * @param origin how it came to be: uploaded or made by the system
 * @param uploaderId who uploaded it, for resolving
 * @param uploadedBy who uploaded it, resolved
 * @param tool the tool that made it
 * @param version the tool's version
 * @param profile the profile that asked for it
 * @param parameters the parameters that asked for it
 * @param madeFrom the binary it was made from
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectedBinaryProvenance(String origin, @JsonIgnore @Nullable UUID uploaderId, @Nullable UserInfo uploadedBy,
                                        @Nullable String tool, @Nullable String version, @Nullable String profile,
                                        @Nullable Map<String, Object> parameters, @Nullable UUID madeFrom) {

    static ProjectedBinaryProvenance of(BinaryProvenance provenance) {
        return switch (provenance) {
            case BinaryProvenance.UploadedBy(UUID uploader) -> new ProjectedBinaryProvenance("PERSON", uploader, null, null, null, null, null, null);
            case BinaryProvenance.MadeBySystem made -> new ProjectedBinaryProvenance("SYSTEM", null, null, made.tool(), made.version(),
                    made.profile(), made.parameters().isEmpty() ? null : made.parameters(), made.madeFrom());
        };
    }

    ProjectedBinaryProvenance withUploader(@Nullable UserInfo user) {
        return new ProjectedBinaryProvenance(origin, uploaderId, user, tool, version, profile, parameters, madeFrom);
    }
}
