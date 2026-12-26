/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * A trivial service-task delegate, resolved by delegateExpression; @ProcessAccessible, as every bean a process
 * expression reaches must be.
 */
@Component("helloWorldDelegate")
@ProcessAccessible
public class HelloWorldDelegate implements JavaDelegate {

    private static final Logger LOG = LoggerFactory.getLogger(HelloWorldDelegate.class);

    // History is off (ProcessEngineConfig) and this task has no wait states, so the runtime
    // execution/variable rows are already gone by the time startProcessInstanceById() returns to
    // the caller -- this log line is the only trace left that the task actually ran, since there's
    // no historic API left to query it after the fact.
    @Override
    public void execute(DelegateExecution execution) {
        execution.setVariable("greeting", "Hello from Flowable");
        LOG.info("HelloWorldDelegate ran for process instance {}", execution.getProcessInstanceId());
    }
}
