package com.github.forax.orvet.ast;

import static java.util.Objects.requireNonNull;

public final class Script {
  private final Block body;
  private final boolean hasNamedAssignment;  // if `false` avoid walrus analysis later
  private final boolean hasLambda;           // if `false` avoid lambda analysis later
  private final boolean hasLambdaInComprehension;  // if `false` avoid the module analysis later
  private final boolean hasYield;            // if `true` the script contains `yield`
  private final int firstYieldLine;          // position of the first yield, -1 if there is none
  private final int firstYieldColumn;

  Script(Block body, boolean hasNamedAssignment, boolean hasLambda, boolean hasLambdaInComprehension,
         boolean hasYield, int firstYieldLine, int firstYieldColumn) {
    requireNonNull(body);
    this.body = body;
    this.hasNamedAssignment = hasNamedAssignment;
    this.hasLambda = hasLambda;
    this.hasLambdaInComprehension = hasLambdaInComprehension;
    this.hasYield = hasYield;
    this.firstYieldLine = firstYieldLine;
    this.firstYieldColumn = firstYieldColumn;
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

  /// `true` if a [Stmt.Yield] statement appears anywhere in the script,
  /// so at least one function is a generator function.
  public boolean hasYield() {
    return hasYield;
  }

  public int firstYieldLine() {
    return firstYieldLine;
  }

  public int firstYieldColumn() {
    return firstYieldColumn;
  }

  @Override
  public String toString() {
    return "Script[" +
        "body=" + body +
        ", hasNamedAssignment=" + hasNamedAssignment +
        ", hasLambda=" + hasLambda +
        ", hasLambdaInComprehension=" + hasLambdaInComprehension +
        ", hasYield=" + hasYield + ']';
  }

}
