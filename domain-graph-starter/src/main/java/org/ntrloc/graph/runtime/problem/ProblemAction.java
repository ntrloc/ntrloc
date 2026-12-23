package org.ntrloc.graph.runtime.problem;

/** Something an admin can do about a problem: id, as the area knows it; label, the button; explanation, what it does. */
public record ProblemAction(String id, String label, String explanation) {
}
