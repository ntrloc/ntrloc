/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.script;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class ProcessScriptEngineFactoryTest {

    @Test
    void thePackagesARuntimeImportsAreAccepted() {
        assertThat(ProcessScriptEngineFactory.build(new ProcessScriptProperties(
                List.of("org.ntrloc.graph.inventory.lang", "org.ntrloc.graph.inventory.item.projection", "org.ntrloc.graph.inventory.item.projection.lang",
                        "org.ntrloc.graph.inventory.item.mutation", "org.ntrloc.graph.inventory.item.mutation.lang")))).isNotNull();
    }

    @Test
    void aPackageThatDoesntExist_stopsStartup_ratherThanFailingWhenAScriptRuns() {
        assertThatThrownBy(() -> ProcessScriptEngineFactory.build(new ProcessScriptProperties(List.of("org.ntrloc.graph.moved"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'org.ntrloc.graph.moved' has no classes");
    }

    @Test
    void aPackageWithOnlySubpackages_stopsStartup_asAScriptCanImportNothingFromIt() {
        assertThatThrownBy(() -> ProcessScriptEngineFactory.build(new ProcessScriptProperties(List.of("org.ntrloc.graph.configuration"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'org.ntrloc.graph.configuration' has no classes");
    }
}
