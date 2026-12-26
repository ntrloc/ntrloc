/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.springframework.lang.Nullable;

/**  The bytes of copies' binaries a source pushes, kept only where copies can be held and only if they match. */
public class InboundContentService {

    private final @Nullable HeldCopies copies;

    /**
     * Creates the service.
     *
     * @param copies holds copies; null where this domain can't
     */
    public InboundContentService(@Nullable HeldCopies copies) {
        this.copies = copies;
    }

    /**
     * Which of these binaries' content this domain lacks, by their ids at the source.
     *
     * @param relationship the relationship
     * @param binaries the binaries
     * @return the missing ones' ids at the source
     */
    public List<UUID> missingContent(InboundRelationshipRecord relationship, List<Delivery.SentBinary> binaries) {
        String source = accepted(relationship).id().toString();
        HeldCopies held = copies();
        return binaries.stream().filter(b -> !held.holdsContent(source, b)).map(Delivery.SentBinary::binaryId).toList();
    }

    /**
     * A copy's binary's bytes, pushed: checked against its description, which names their hash and length, as they're
     * read, and kept only if they match.
     *
     * @param relationship the relationship
     * @param binary the binary
     * @param content its bytes
     * @throws IOException when they can't be read or kept
     */
    public void receiveContent(InboundRelationshipRecord relationship, Delivery.SentBinary binary, InputStream content) throws IOException {
        accepted(relationship);
        HeldCopies held = copies();
        // Readable by this process alone, wherever the temporary directory is.
        Path file = Files.createTempFile("peering-content-", ".bin", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            // Length and SHA-256 identify the content; storing it computes its other hashes from the bytes themselves.
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            long length;
            try (var in = new DigestInputStream(content, sha256)) {
                length = Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            }
            if (length != binary.length() || !HexFormat.of().formatHex(sha256.digest()).equalsIgnoreCase(binary.sha256())) {
                throw new PeeringException(400, "The content doesn't match its description");
            }
            try (var in = Files.newInputStream(file)) {
                held.receiveContent(relationship.id().toString(), binary, in);
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static InboundRelationshipRecord accepted(InboundRelationshipRecord relationship) {
        if (relationship.status() != InboundStatus.ACCEPTED) throw new PeeringException(403, "This relationship isn't accepted");
        return relationship;
    }

    /**
     * Copies are held only where something can hold them (HeldCopies); nothing else here ever keeps a peer's values.
     */
    private HeldCopies copies() {
        if (copies == null) throw new PeeringException(422, "This domain can't hold copies of what's lent to it");
        return copies;
    }
}
