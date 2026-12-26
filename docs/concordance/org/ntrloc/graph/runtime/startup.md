# org.ntrloc.graph.runtime.startup

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## DomainInitializer

### `DomainInitializer`

The one and only thing that seeds a domain -- schema, data, processes, everything. Nothing else
in the system (SchemaService, RegisterStore, ProcessEngineConfig, DmnEngineConfig) has any
knowledge that a DomainInitializer exists or that the system is being "initialized": it starts
up empty, and a DomainInitializer implementation seeds it afterward through the same public APIs
any other caller would use (SchemaService.applyMutations() publishes SchemaChangeEvent, which
RegisterStore already reacts to by creating per-item-type/per-link-type register
tables -- no eager scan needed).

Each of the three init* methods is a default no-op -- implement only what a given domain
actually needs. Nothing calls these for you: a concrete implementation is a normal @Component
that also implements Spring's ApplicationRunner (not @PostConstruct -- see the class-level note
on any implementation for why: @EventListener methods elsewhere aren't wired up until *all*
singletons finish construction, so a @PostConstruct that publishes SchemaChangeEvent during its
own construction can fire before RegisterStore is even listening), constructor-
injecting whatever it needs (SchemaService, JdbcClient,
BinaryWriteService, RepositoryService, DmnRepositoryService) and calling its own overridden
method(s) from run(), in the order initSchema -> initData -> initProcesses.
