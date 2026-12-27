/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.common.engine.impl.ServiceConfigurator;
import org.flowable.eventsubscription.service.EventSubscriptionServiceConfiguration;

/**
 * Same beforeInit()-hook reasoning as VariableServiceConfigurator/TaskServiceConfigurator/ JobServiceConfigurator:
 * EventSubscriptionServiceConfiguration is shared cross-engine infrastructure rebuilt from scratch during
 * buildEngine().
 */
public class EventSubscriptionServiceConfigurator implements ServiceConfigurator<EventSubscriptionServiceConfiguration> {

    /** Creates the configurator. */
    public EventSubscriptionServiceConfigurator() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public void beforeInit(EventSubscriptionServiceConfiguration eventSubscriptionServiceConfiguration) {
        eventSubscriptionServiceConfiguration.setEventSubscriptionDataManager(new EventSubscriptionDataManagerImpl());
    }

    @Override
    public void afterInit(EventSubscriptionServiceConfiguration eventSubscriptionServiceConfiguration) {
        // nothing needed after init.
    }
}
