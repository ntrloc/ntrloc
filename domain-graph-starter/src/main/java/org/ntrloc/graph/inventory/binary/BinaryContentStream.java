package org.ntrloc.graph.inventory.binary;

import java.io.InputStream;

public record BinaryContentStream(BinaryRecord info, InputStream stream) {}
