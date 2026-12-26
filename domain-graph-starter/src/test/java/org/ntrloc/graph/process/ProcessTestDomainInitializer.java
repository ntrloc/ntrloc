/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.flowable.dmn.api.DmnRepositoryService;
import org.flowable.engine.RepositoryService;
import org.ntrloc.graph.runtime.startup.DomainInitializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Deploys the test-only examples, hello-world.bpmn20.xml and approval-decision.dmn, for the process tests. */
@Component
@ConditionalOnProperty(prefix = "graph.test", name = "seed-data", havingValue = "true")
public class ProcessTestDomainInitializer implements DomainInitializer, ApplicationRunner {

    private final RepositoryService repositoryService;
    private final DmnRepositoryService dmnRepositoryService;

    public ProcessTestDomainInitializer(RepositoryService repositoryService, DmnRepositoryService dmnRepositoryService) {
        this.repositoryService = repositoryService;
        this.dmnRepositoryService = dmnRepositoryService;
    }

    @Override
    public void run(ApplicationArguments args) {
        initProcesses(repositoryService, dmnRepositoryService);
    }

    @Override
    public void initProcesses(RepositoryService repositoryService, DmnRepositoryService dmnRepositoryService) {
        deployProcesses(repositoryService, "hello-world", "processes/hello-world.bpmn20.xml");
        deployDecisions(dmnRepositoryService, "approval-decision", "decisions/approval-decision.dmn");
    }
}
