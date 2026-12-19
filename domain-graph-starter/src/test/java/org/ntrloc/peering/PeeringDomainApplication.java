package org.ntrloc.peering;

import org.ntrloc.graph.TestApplication;
import org.ntrloc.graph.db.partition.binary.storage.BinaryStorageAdapterConfiguration;
import org.ntrloc.graph.security.AuthProperties;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * A domain with peering on, for tests that run two of them side by side (PeeringDomain). As TestApplication, without
 * the shared test context's stand-ins for a peering implementation: here the real one answers.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@EnableConfigurationProperties({AuthProperties.class, BinaryStorageAdapterConfiguration.class})
@ComponentScan(basePackages = {"org.ntrloc.graph", "org.ntrloc.ui.hosting"}, excludeFilters = {
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = {TypeExcludeFilter.class, AutoConfigurationExcludeFilter.class}),
        @ComponentScan.Filter(type = FilterType.REGEX,
                pattern = "org\\.ntrloc\\.graph\\.peering\\.(InMemoryPeeringOrigins|InMemoryJournal|StubProxyResolver|RecordingPeeringObserver)"),
        // TestApplication would scan org.ntrloc.graph again, without these exclusions.
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = TestApplication.class)})
class PeeringDomainApplication {
}
