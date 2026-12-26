/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds admin UI extensions on the classpath: any jar's {@code /static/admin-ui-extensions/<key>/manifest.json}, beside its
 * bundle.js. A bundle takes React, ReactDOM and React Router from the admin UI's globals.
 */
@Component
public class AdminUiExtensionScanner {

    private static final Logger LOG = LoggerFactory.getLogger(AdminUiExtensionScanner.class);
    private static final String MANIFEST_PATTERN = "classpath*:/static/admin-ui-extensions/*/manifest.json";
    private static final Pattern KEY_PATTERN = Pattern.compile("admin-ui-extensions/([^/]+)/manifest\\.json");

    private final List<AdminUiExtensionDescriptor> extensions;

    /**
     * Scans the classpath for extension manifests, once.
     *
     * @param objectMapper reads the manifests
     * @throws IOException when the classpath can't be scanned
     */
    public AdminUiExtensionScanner(ObjectMapper objectMapper) throws IOException {
        var resolver = new PathMatchingResourcePatternResolver();
        List<AdminUiExtensionDescriptor> found = new ArrayList<>();
        for (Resource resource : resolver.getResources(MANIFEST_PATTERN)) {
            String key = extractKey(resource);
            if (key == null) {
                LOG.warn("Could not determine extension key for manifest at {}", resource);
                continue;
            }
            try (var in = resource.getInputStream()) {
                ManifestContent manifest = objectMapper.readValue(in, ManifestContent.class);
                found.add(new AdminUiExtensionDescriptor(manifest.navLabel(), manifest.navPath(),
                        "/admin-ui-extensions/" + key + "/bundle.js"));
            } catch (Exception e) {
                LOG.warn("Failed to load admin UI extension manifest for '{}'", key, e);
            }
        }
        this.extensions = List.copyOf(found);
        if (!this.extensions.isEmpty()) {
            LOG.info("Discovered {} admin UI extension(s): {}", extensions.size(),
                    extensions.stream().map(AdminUiExtensionDescriptor::navLabel).toList());
        }
    }

    /**
     * The extensions found at startup.
     *
     * @return the extensions, in the order found
     */
    public List<AdminUiExtensionDescriptor> extensions() {
        return extensions;
    }

    private String extractKey(Resource resource) {
        Matcher matcher = KEY_PATTERN.matcher(String.valueOf(resource.getDescription()));
        return matcher.find() ? matcher.group(1) : null;
    }

    private record ManifestContent(String navLabel, String navPath) {}
}
