/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.io.InputStream;

/**
 * A binary's content, as a stream to read once.
 *
 * @param info the binary
 * @param stream its bytes
 */
public record BinaryContentStream(BinaryRecord info, InputStream stream) {}
