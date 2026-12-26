# org.ntrloc.graph.security.identity.principal

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## NtrlocPrincipal

### `NtrlocPrincipal`

The authenticated user, as every authorization check sees them. The constructor is package-private:
an NtrlocPrincipal can only come from PrincipalResolverImpl, which resolves it against security_user
rather than fabricating identity, so a caller holding a non-null NtrlocPrincipal can trust it came from
a real resolution path (tests use TestPrincipals) -- see docs/ntrloc-principal-enforcement-plan.md,
Part A. A class rather than a record because a record's constructor can't be less visible than the
record itself.

Implements java.security.Principal (getName() is the email) so an Authentication whose principal
is an NtrlocPrincipal behaves sensibly under Spring Security's own getName() convention too, and
Serializable because a login session holds it.

## PrincipalResolverImpl

### `PrincipalResolverImpl`

Principal Resolver (docs/ntrloc-architecture-rationalization.md §4, §7): the identity component, and the
only code that builds an NtrlocPrincipal (its constructor is package-private for exactly this reason).
Callers depend on whichever of the two interfaces fits them: ExternalPrincipalResolver for requests,
InternalPrincipalResolver for stored user references.

Every principal it hands out is current (docs/ntrloc-drafts-plan.md step 2.3): name, email, groups and
admin flag come from UserAccessCache, so a change applies on the user's next request, not their next
sign-in, and a deleted user's session stops resolving at all. The cache makes that a map lookup.
