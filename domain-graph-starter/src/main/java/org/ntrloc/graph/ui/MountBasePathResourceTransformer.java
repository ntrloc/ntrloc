/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.resource.ResourceTransformer;
import org.springframework.web.servlet.resource.ResourceTransformerChain;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Puts a mount's path into its index.html's {@code <base href>}, in place of the build's placeholder, so one build serves at
 * any path. A no-op for anything without the placeholder.
 */
public class MountBasePathResourceTransformer implements ResourceTransformer {

    static final String PLACEHOLDER = "__NTRLOC_UI_BASE_PATH__";

    private final String basePath;

    /**
     * Creates a transformer for one mount.
     *
     * @param basePath the mount's path, put into its index.html
     */
    public MountBasePathResourceTransformer(String basePath) {
        this.basePath = basePath;
    }

    @Override
    public Resource transform(HttpServletRequest request, Resource resource, ResourceTransformerChain transformerChain) throws IOException {
        Resource transformed = transformerChain.transform(request, resource);
        if (!"index.html".equals(transformed.getFilename())) {
            return transformed;
        }

        String content = new String(transformed.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!content.contains(PLACEHOLDER)) {
            return transformed;
        }

        byte[] replaced = content.replace(PLACEHOLDER, basePath).getBytes(StandardCharsets.UTF_8);
        return new ByteArrayResource(replaced) {
            @Override
            public String getFilename() {
                return transformed.getFilename();
            }

            // There's no file behind the transformed resource, so it's modified now.
            @Override
            public long lastModified() {
                return System.currentTimeMillis();
            }
        };
    }
}
