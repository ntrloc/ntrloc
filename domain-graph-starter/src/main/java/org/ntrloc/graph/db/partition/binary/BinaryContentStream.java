package org.ntrloc.graph.db.partition.binary;

import java.io.InputStream;

public record BinaryContentStream(BinaryRecord info, InputStream stream) {}
