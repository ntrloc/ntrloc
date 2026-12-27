/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.common.engine.impl.ServiceConfigurator;
import org.flowable.identitylink.service.IdentityLinkServiceConfiguration;

/**
 * Same beforeInit()-hook reasoning as VariableServiceConfigurator: IdentityLinkServiceConfiguration is rebuilt from
 * scratch during buildEngine(), so pre-setting a custom IdentityLinkDataManager on the engine config beforehand would
 * get silently overwritten.
 */
public class IdentityLinkServiceConfigurator implements ServiceConfigurator<IdentityLinkServiceConfiguration> {

    /** Creates the configurator. */
    public IdentityLinkServiceConfigurator() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public void beforeInit(IdentityLinkServiceConfiguration identityLinkServiceConfiguration) {
        identityLinkServiceConfiguration.setIdentityLinkDataManager(new IdentityLinkDataManagerImpl());
    }

    @Override
    public void afterInit(IdentityLinkServiceConfiguration identityLinkServiceConfiguration) {
        // nothing needed after init.
    }
}
