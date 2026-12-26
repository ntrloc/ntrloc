# org.ntrloc.graph.process.script

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ImportingFlowableScriptEngine

### `ImportingFlowableScriptEngine`

Delegates every call straight to a real JSR223FlowableScriptEngine, except for one thing:
for a JavaScript-family script, the source text is wrapped in
"with (new JavaImporter(Packages.pkg1, Packages.pkg2)) { <script> }" before it reaches
ScriptEngine.eval(). Nashorn's JavaImporter resolves an unqualified name against each argument
package lazily (NativeJavaImporter.createProperty: pkgName + "." + name, then
Context.findClass(...)), the same on-demand resolution Groovy's ImportCustomizer gives compiled
scripts -- see ProcessScriptEngineFactory for the Groovy side, which is fixed at the
ScriptEngineFactory/classloader level instead, since Groovy's `new X()` is a compile-time
construct `with` has no equivalent lever over.
`with` only affects lookups that don't already resolve to something in scope, so execution/
itemReadService/etc. (real script bindings) and Packages/Java (Nashorn's own globals, never
matched by JavaImporter's own property list) fall through completely unaffected.

## ImportingGroovyScriptEngineFactory

### `ImportingGroovyScriptEngineFactory`

addStarImports(pkg) is the programmatic equivalent of "import pkg.*" on every script this
factory's engine compiles -- resolved lazily by the classloader against each configured
package, same on-demand shape as Nashorn's JavaImporter (ImportingFlowableScriptEngine) but
fixed here at the classloader/compiler level instead of by rewriting script text, since
Groovy's `new X(...)` is a compile-time construct the JSR-223 Bindings map has no lever over.

## ProcessScriptEngineFactory

### `ProcessScriptEngineFactory#build(ProcessScriptProperties)`
At `flowableScriptEngine.getScriptEngineManager()`

registerEngineName("groovy", ...), not addScriptEngineFactory(...) -- the latter keys
registration off ScriptEngineFactory.getEngineName() ("Groovy Scripting Engine" for
Groovy's own factory class), not the "groovy" scriptFormat value Flowable actually
looks up by. Registering directly under that exact key is what makes
getEngineByName("groovy") resolve to this factory instead of falling through to the
ServiceLoader-discovered stock one.

### `ProcessScriptEngineFactory#failFastOnCollisions(List)`

Groovy's addStarImports and Nashorn's JavaImporter each resolve a bare name against
whichever configured package happens to contain it -- neither engine agrees with the other
on a tie-break if two packages both declare the same simple name (confirmed via
NativeJavaImporter.createProperty: Nashorn favors the *last*-listed package; Groovy's
import-resolution order wasn't even checked, deliberately, because relying on either engine
picking "the same one" the other would is exactly the kind of silent guess we prefer
to refuse outright -- see ProcessAccessible's own class comment for the same positive-
assertion preference applied elsewhere in this package). Failing at startup, once, forces
the collision to be resolved in config instead.

## ProcessScriptProperties

### `ProcessScriptProperties`

Packages a process script (Groovy or JavaScript, scriptFormat="groovy"/"javascript") can
reference a class from by simple name alone -- new ItemProjectionSpec(...) instead of
new org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec(...). See
ProcessScriptEngineFactory for how each language actually resolves against this list.
Registered via @EnableConfigurationProperties on ProcessEngineConfig (its only consumer),
not a bare @Component -- matching UiHostingProperties, this codebase's other record-shaped
(as opposed to plain-class, like IdentityProperties) properties type. A record has no default
constructor for ordinary component-scan instantiation to call before the binding
post-processor gets a turn, so it needs the explicit constructor-binding registration path.
