# Concordance

Comments kept out of the code: design reasoning, history, and pointers into the planning documents, which explain
why the code is as it is but crowd it when read inline. The code keeps its Javadoc and short comments that say why.

One file per package, at the package's path: `org/ntrloc/graph/peering/exchange.md` for `org.ntrloc.graph.peering.exchange`;
a test package's under `test/`.
Within it, a section per class and an entry per comment, headed by what it's about:

- `Type`, or `Type.Nested`, for a class, record, interface or enum
- `Type#member` for a field or enum constant
- `Type#method(ParamType, ...)` for a method or constructor, by its parameters' simple type names

The UIs' comments are filed the same way by directory: `ntrloc-admin-ui/src/views/search.md` for that directory's
files, a section per file, and an entry headed `File.jsx` for the file, or `File.jsx#name` for a top-level function,
class or variable in it. CSS entries name the file.

An entry is either the comment's text, or `References:` and where in the design documents to read more.

ConcordanceTest (domain-graph-starter) checks that every entry names something that still exists: renaming or removing
it fails the build until its entry is moved or deleted. Whoever changes a package reads its concordance file first and keeps it in step.
