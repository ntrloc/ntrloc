/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.common.engine.impl.ServiceConfigurator;
import org.flowable.variable.service.VariableServiceConfiguration;

/**
 * Installs the variable data manager before VariableServiceConfiguration creates its default: set any earlier, it's
 * overwritten.
 */
public class VariableServiceConfigurator implements ServiceConfigurator<VariableServiceConfiguration> {

    /** Creates the configurator. */
    public VariableServiceConfigurator() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public void beforeInit(VariableServiceConfiguration variableServiceConfiguration) {
        variableServiceConfiguration.setVariableInstanceDataManager(new VariableInstanceDataManagerImpl());
    }

    @Override
    public void afterInit(VariableServiceConfiguration variableServiceConfiguration) {
        // nothing needed after init.
    }
}
