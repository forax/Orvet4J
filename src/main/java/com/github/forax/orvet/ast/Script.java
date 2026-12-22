package com.github.forax.orvet.ast;

import static java.util.Objects.requireNonNull;

public final class Script {
  private final Block body;
  private final boolean hasNamedAssignment;  // if `false` avoid walrus analysis later
  private final boolean hasLambda;           // if `false` avoid lambda analysis later
  private final boolean hasLambdaInComprehension;  // if `false` avoid the module analysis later

  Script(Block body, boolean hasNamedAssignment, boolean hasLambda, boolean hasLambdaInComprehension) {
    requireNonNull(body);
    this.body = body;
    this.hasNamedAssignment = hasNamedAssignment;
    this.hasLambda = hasLambda;
    this.hasLambdaInComprehension = hasLambdaInComprehension;
  }

  public Block body() {
    return body;
  }

  public boolean hasNamedAssignment() {
    return hasNamedAssignment;
  }

  public boolean hasLambda() {
    return hasLambda;
  }

  public boolean hasLambdaInComprehension() {
    return hasLambdaInComprehension;
  }

  @Override
  public String toString() {
    return "Script[" +
        "body=" + body +
        ", hasNamedAssignment=" + hasNamedAssignment +
        ", hasLambda=" + hasLambda +
        ", hasLambdaInComprehension=" + hasLambdaInComprehension + ']';
  }

}
