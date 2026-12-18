package com.github.forax.orvet.ast;

import static java.util.Objects.requireNonNull;

public final class Script {
  private final Block body;
  private final boolean hasNamedAssignment;  // if `false` avoid walrus analysis later
  private final boolean hasComprehension;    // if `false` avoid comprehension analysis later

  Script(Block body, boolean hasNamedAssignment, boolean hasComprehension) {
    requireNonNull(body);
    this.body = body;
    this.hasNamedAssignment = hasNamedAssignment;
    this.hasComprehension = hasComprehension;
  }

  public Block body() {
    return body;
  }

  public boolean hasNamedAssignment() {
    return hasNamedAssignment;
  }

  public boolean hasComprehension() {
    return hasComprehension;
  }

  @Override
  public String toString() {
    return "Script[" +
        "body=" + body +
        ", hasNamedAssignment=" + hasNamedAssignment +
        ", hasComprehension=" + hasComprehension + ']';
  }

}
