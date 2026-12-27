/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.dmn;

import org.flowable.common.engine.impl.interceptor.EngineConfigurationConstants;
import org.flowable.dmn.api.DmnDecisionService;
import org.flowable.dmn.api.DmnEngineConfigurationApi;
import org.flowable.dmn.api.DmnRepositoryService;
import org.flowable.dmn.spring.SpringDmnEngineConfiguration;
import org.flowable.dmn.spring.configurator.SpringDmnEngineConfigurator;
import org.flowable.engine.ProcessEngine;
import org.ntrloc.graph.process.engine.ProcessSessionFactory;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The DMN engine, persisting through this package's data managers rather than MyBatis. Configured on the process
 * engine, from which it takes its datasource, transactions and beans map.
 */
@Configuration
@DependsOnDatabaseInitialization
public class DmnEngineConfig {

    /** Creates the configuration. */
    public DmnEngineConfig() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * The DMN engine's configuration, persisting through this package's data managers.
     *
     * @param processSessionFactory the session factory shared with the process engine
     * @return the configuration
     */
    @Bean
    public SpringDmnEngineConfiguration dmnEngineConfiguration(ProcessSessionFactory processSessionFactory) {
        SpringDmnEngineConfiguration config = new SpringDmnEngineConfiguration();
        // Same suppression as ProcessEngineConfig -- DB_SCHEMA_UPDATE_FALSE would still query
        // ACT_GE_PROPERTY (shared with the process engine, already suppressed there) for a version
        // check; this pre-set no-op is the actual extension point.
        config.setSchemaManagementCmd(commandContext -> null);
        config.setIdGenerator(new org.flowable.common.engine.impl.persistence.StrongUuidGenerator());

        config.addCustomSessionFactory(processSessionFactory);

        config.setDeploymentDataManager(new DecisionDeploymentDataManagerImpl());
        config.setResourceDataManager(new DecisionResourceDataManagerImpl());
        config.setDecisionDataManager(new DecisionDataManagerImpl());
        config.setHistoricDecisionExecutionDataManager(new HistoricDecisionExecutionDataManagerImpl());

        // Deliberately no deploymentResources here -- see ProcessEngineConfig's matching comment.

        return config;
    }

    /**
     * Configures the DMN engine on the process engine.
     *
     * @param dmnEngineConfiguration the DMN engine's configuration
     * @return the configurator
     */
    @Bean
    public SpringDmnEngineConfigurator dmnEngineConfigurator(SpringDmnEngineConfiguration dmnEngineConfiguration) {
        SpringDmnEngineConfigurator configurator = new SpringDmnEngineConfigurator();
        configurator.setDmnEngineConfiguration(dmnEngineConfiguration);
        return configurator;
    }

    /**
     * Pulled off the *running* process engine's registered engine configurations rather than built independently --
     * guarantees this is the exact same DmnEngine instance DmnActivityBehavior actually calls at runtime (via
     * CommandContextUtil.getDmnRuleService()), not a second, separately-built one.
     *
     * @param processEngine the running process engine
     * @return the DMN repository service
     */
    @Bean
    public DmnRepositoryService dmnRepositoryService(ProcessEngine processEngine) {
        return dmnEngineConfigurationApi(processEngine).getDmnRepositoryService();
    }

    /**
     * The DMN engine's decision service, from the running process engine.
     *
     * @param processEngine the running process engine
     * @return the decision service
     */
    @Bean
    public DmnDecisionService dmnDecisionService(ProcessEngine processEngine) {
        return dmnEngineConfigurationApi(processEngine).getDmnDecisionService();
    }

    private DmnEngineConfigurationApi dmnEngineConfigurationApi(ProcessEngine processEngine) {
        return (DmnEngineConfigurationApi) processEngine.getProcessEngineConfiguration()
                .getEngineConfigurations()
                .get(EngineConfigurationConstants.KEY_DMN_ENGINE_CONFIG);
    }
}
