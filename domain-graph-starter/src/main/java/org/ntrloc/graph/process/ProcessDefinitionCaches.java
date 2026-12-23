/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.flowable.dmn.spring.SpringDmnEngineConfiguration;
import org.flowable.spring.SpringProcessEngineConfiguration;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// Flowable keeps the process and decision definitions it has deployed in memory; once the database is
// replaced, those may name deployments that no longer exist (or miss ones that do), so they're dropped and
// read again from the database as they're next needed.
@Component
class ProcessDefinitionCaches {

    private final SpringProcessEngineConfiguration processEngine;
    private final SpringDmnEngineConfiguration dmnEngine;

    ProcessDefinitionCaches(SpringProcessEngineConfiguration processEngine, SpringDmnEngineConfiguration dmnEngine) {
        this.processEngine = processEngine;
        this.dmnEngine = dmnEngine;
    }

    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        processEngine.getProcessDefinitionCache().clear();
        processEngine.getProcessDefinitionInfoCache().clear();
        processEngine.getKnowledgeBaseCache().clear();
        processEngine.getAppResourceCache().clear();
        dmnEngine.getDefinitionCache().clear();
    }
}
