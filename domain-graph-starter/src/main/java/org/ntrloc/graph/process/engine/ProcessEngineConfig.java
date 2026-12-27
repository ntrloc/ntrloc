/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.ntrloc.graph.process.ProcessAccessibleBeansMap;
import org.ntrloc.graph.process.ProcessRunAsUserListener;
import org.ntrloc.graph.process.task.TaskEventListener;
import org.flowable.dmn.spring.configurator.SpringDmnEngineConfigurator;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.ntrloc.graph.process.script.ProcessScriptEngineFactory;
import org.ntrloc.graph.process.script.ProcessScriptProperties;
import org.flowable.spring.SpringProcessEngineConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.List;

/**
 * The process engine, persisting everything it touches through this package's data managers and the process_* tables,
 * never MyBatis's. IDM and the event registry are off, and so is history.
 */
@Configuration
@DependsOnDatabaseInitialization
@EnableConfigurationProperties(ProcessScriptProperties.class)
public class ProcessEngineConfig {

    /** Creates the configuration. */
    public ProcessEngineConfig() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * Exposed as its own bean (rather than constructed inline) so DmnEngineConfig can register the exact same instance
     * on the DMN engine -- see that class's comment for why one shared ProcessSessionFactory correctly serves both
     * engines.
     *
     * @param jdbcClient runs the data managers' SQL
     * @return the session factory
     */
    @Bean
    public ProcessSessionFactory processSessionFactory(JdbcClient jdbcClient) {
        return new ProcessSessionFactory(jdbcClient);
    }

    /**
     * The process engine's configuration: its data managers, listeners, script engine and DMN engine.
     *
     * @param dataSource the database
     * @param transactionManager the engine's transactions
     * @param applicationContext where process-accessible beans are found
     * @param jdbcClient runs the data managers' SQL
     * @param taskEventListener signals task changes to the cluster
     * @param processRunAsUserListener runs processes as their user
     * @param processSessionFactory the session factory shared with the DMN engine
     * @param dmnEngineConfigurator configures the DMN engine on this one
     * @param processScriptProperties the packages scripts may name classes from
     * @return the configuration
     */
    @Bean
    public SpringProcessEngineConfiguration processEngineConfiguration(
            DataSource dataSource, PlatformTransactionManager transactionManager,
            ApplicationContext applicationContext, JdbcClient jdbcClient, TaskEventListener taskEventListener,
            ProcessRunAsUserListener processRunAsUserListener,
            ProcessSessionFactory processSessionFactory, SpringDmnEngineConfigurator dmnEngineConfigurator,
            ProcessScriptProperties processScriptProperties) {
        SpringProcessEngineConfiguration config = new SpringProcessEngineConfiguration();
        config.setDataSource(dataSource);
        config.setTransactionManager(transactionManager);
        // TaskEventListener: signals taskChanged (ClusterEventBroadcaster) when a task is created,
        // assigned or completed.
        // ProcessRunAsUserListener: injects a declared principal for a process started with no
        // HTTP caller (a timer, e.g.) -- see that class's own comment.
        config.setEventListeners(List.of(taskEventListener, processRunAsUserListener));
        // No schema management at all: even DB_SCHEMA_UPDATE_FALSE queries a table that doesn't exist. The baseline
        // migration owns the process_* tables.
        config.setSchemaManagementCmd(commandContext -> null);
        // Flowable's default DbIdGenerator reads ACT_GE_PROPERTY at runtime, not just boot -- bypass
        // it entirely rather than rely on the per-DataManager workaround alone.
        config.setIdGenerator(new org.flowable.common.engine.impl.persistence.StrongUuidGenerator());
        // Discovered live: ValidateExecutionRelatedEntityCountCfgCmd looks up a config property
        // unconditionally during every buildEngine() call -- a third, independent path to
        // ACT_GE_PROPERTY beyond schema management and the id generator above.
        config.setPropertyDataManager(new PropertyDataManagerImpl());
        // Flowable's byte arrays (a failed job's stack trace, among others): without this they went to
        // ACT_GE_BYTEARRAY, which doesn't exist, so a failing async job couldn't record its failure.
        config.setByteArrayDataManager(new ByteArrayDataManagerImpl());
        config.setApplicationContext(applicationContext);
        // Pre-set before buildEngine() runs so Spring's default "if beans == null" guard never
        // fires -- otherwise every bean in the ApplicationContext is exposed, unrestricted, to
        // ${...} in a script task. ProcessAccessibleBeansMap closes that off to @ProcessAccessible
        // beans only, and also covers the DMN engine's own expression resolution.
        config.setBeans(new ProcessAccessibleBeansMap(applicationContext));
        // Pre-set before buildEngine() runs, same reasoning as setBeans() above -- Spring's default
        // script engine build is guarded the same way, and the real bean-resolver/variable bindings
        // still get composed around whatever engine is set here. See ProcessScriptEngineFactory for
        // what this buys: configured classes usable by simple name in Groovy/JS process scripts.
        config.setScriptEngine(ProcessScriptEngineFactory.build(processScriptProperties));
        config.setHistory("none");
        // Each node polls, claims and runs its own due jobs: right for one node, not yet trusted across several.
        config.setAsyncExecutorActivate(true);
        // Neither sub-engine is used -- this app has its own identity/authorization partition,
        // and no process triggers on external Kafka/HTTP/JMS channels. Disabling means the
        // sub-engine (and its own schema management) never gets built at all.
        config.setDisableIdmEngine(true);
        config.setDisableEventRegistry(true);
        // Deliberately no deploymentResources here: what gets deployed is a DomainInitializer's
        // concern (the tests' hello-world process included).

        // Custom Session/SessionFactory: our own low-level persistence unit-of-work, replacing
        // MyBatis's DbSqlSession for the five entity types below.
        config.addCustomSessionFactory(processSessionFactory);

        // DMN engine, for decision-table evaluation from a <serviceTask flowable:type="dmn">
        // (see DmnEngineConfig). Configured here, not built independently -- configure() runs as
        // part of this engine's own buildEngine() below.
        config.addConfigurator(dmnEngineConfigurator);

        // Pre-setting these sticks: ProcessEngineConfigurationImpl.initDataManagers() only
        // creates its default Mybatis*DataManager if the field is still null.
        config.setDeploymentDataManager(new DeploymentDataManagerImpl());
        config.setResourceDataManager(new ResourceDataManagerImpl());
        config.setProcessDefinitionDataManager(new ProcessDefinitionDataManagerImpl());
        // Discovered live: BpmnDeployer.createLocalizationValues() looks this up unconditionally on
        // every deploy, not gated behind isEnableProcessDefinitionInfoCache() as earlier analysis
        // assumed.
        config.setProcessDefinitionInfoDataManager(new ProcessDefinitionInfoDataManagerImpl());
        // Discovered live: DeploymentEntityManagerImpl.deleteDeployment() unconditionally queries
        // models via updateRelatedModels(), regardless of whether modeling is enabled -- see
        // ModelDataManagerImpl's class comment.
        config.setModelDataManager(new ModelDataManagerImpl());
        config.setExecutionDataManager(new ExecutionDataManagerImpl());
        // Mandatory, not optional: ContinueProcessOperation writes an activity-instance row on
        // every activity transition unconditionally, no history-level gate.
        config.setActivityInstanceDataManager(new ActivityInstanceDataManagerImpl());

        // Shared service configurations are rebuilt during buildEngine(), so their data managers are installed through
        // beforeInit() hooks.
        config.addVariableServiceConfigurator(new VariableServiceConfigurator());
        config.addTaskServiceConfigurator(new TaskServiceConfigurator());
        config.addIdentityLinkServiceConfigurator(new IdentityLinkServiceConfigurator());
        // JobServiceConfiguration is the same kind of shared, rebuilt-from-scratch config object --
        // see JobServiceConfigurator. The async executor is activated above (setAsyncExecutorActivate),
        // so this is now in active use, not just built for zero-MyBatis completeness.
        config.addJobServiceConfigurator(new JobServiceConfigurator());
        // Load-bearing, not cleanup -- message/signal start-event dispatch depends on this
        // -- message/signal start-event dispatch depends on this.
        config.addEventSubscriptionServiceConfigurator(new EventSubscriptionServiceConfigurator());

        return config;
    }

    /**
     * The process engine.
     *
     * @param processEngineConfiguration its configuration
     * @return the engine
     */
    @Bean
    public ProcessEngine processEngine(SpringProcessEngineConfiguration processEngineConfiguration) {
        return processEngineConfiguration.buildEngine();
    }

    /**
     * The engine's runtime service.
     *
     * @param processEngine the engine
     * @return the service
     */
    @Bean
    public RuntimeService runtimeService(ProcessEngine processEngine) {
        return processEngine.getRuntimeService();
    }

    /**
     * The engine's task service.
     *
     * @param processEngine the engine
     * @return the service
     */
    @Bean
    public TaskService taskService(ProcessEngine processEngine) {
        return processEngine.getTaskService();
    }

    /**
     * The engine's repository service.
     *
     * @param processEngine the engine
     * @return the service
     */
    @Bean
    public RepositoryService repositoryService(ProcessEngine processEngine) {
        return processEngine.getRepositoryService();
    }

    /**
     * The engine's history service.
     *
     * @param processEngine the engine
     * @return the service
     */
    @Bean
    public HistoryService historyService(ProcessEngine processEngine) {
        return processEngine.getHistoryService();
    }

    /**
     * The engine's management service.
     *
     * @param processEngine the engine
     * @return the service
     */
    @Bean
    public ManagementService managementService(ProcessEngine processEngine) {
        return processEngine.getManagementService();
    }
}
