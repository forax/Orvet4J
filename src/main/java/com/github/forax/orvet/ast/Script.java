package com.github.forax.orvet.ast;

import static java.util.Objects.requireNonNull;

public final class Script {
  private final Block body;
  private final boolean hasNamedAssignment;  // if `false` avoid walrus analysis in module
  private final boolean hasLambda;           // if `false` avoid lambda analysis in module
  private final boolean hasComprehension;    // if `true` the analysis of the module scope must run before `__main__` is generated
  private final boolean hasLambdaInComprehension;  // if `false` avoid full module analysis
  private final boolean hasGeneratorExpr;          // if `false` avoid genexp analysis in module
  private final boolean hasGeneratorExprInComprehension;  // if `false` avoid full module analysis
  private final boolean hasYield;            // if `true` the script (not only the module) contains `yield`
  private final int firstYieldLine;          // position of the first yield, -1 if there is none
  private final int firstYieldColumn;

  Script(Block body, boolean hasNamedAssignment, boolean hasLambda, boolean hasComprehension,
         boolean hasLambdaInComprehension, boolean hasGeneratorExpr, boolean hasGeneratorExprInComprehension,
         boolean hasYield, int firstYieldLine, int firstYieldColumn) {
    requireNonNull(body);
    this.body = body;
    this.hasNamedAssignment = hasNamedAssignment;
    this.hasLambda = hasLambda;
    this.hasComprehension = hasComprehension;
    this.hasLambdaInComprehension = hasLambdaInComprehension;
    this.hasGeneratorExpr = hasGeneratorExpr;
    this.hasGeneratorExprInComprehension = hasGeneratorExprInComprehension;
    this.hasYield = hasYield;
    this.firstYieldLine = firstYieldLine;
    this.firstYieldColumn = firstYieldColumn;
  }

  /// The body of the module
  public Block body() {
    return body;
  }

  /// `true` if there is a named assignment in the module
  public boolean hasNamedAssignment() {
    return hasNamedAssignment;
  }

  /// `true` if there is a lambda in the module
  public boolean hasLambda() {
    return hasLambda;
  }

  /// `true` if a comprehension appears in the module body, outside any function body.
  public boolean hasComprehension() {
    return hasComprehension;
  }

  /// `true` is there is a lambda in the comprehension in the module
  public boolean hasLambdaInComprehension() {
    return hasLambdaInComprehension;
  }

  /// `true` if there is a generator expression in the module`
  public boolean hasGeneratorExpr() {
    return hasGeneratorExpr;
  }

  /// `true` if a generator expression is created by a top-level comprehension, so the analysis
  /// of the module scope must run before the bytecode of `__main__` is generated
  public boolean hasGeneratorExprInComprehension() {
    return hasGeneratorExprInComprehension;
  }

  /// `true` if a [Stmt.Yield] statement (or a generator expression) appears anywhere in the script,
  /// so at least one function is a generator function.
  public boolean hasYield() {
    return hasYield;
  }

  /// Position of the first `yield` (or generator expression) in the whole script for error reporting.
  public int firstYieldLine() {
    return firstYieldLine;
  }
  /// Position of the first `yield` (or generator expression) in the whole script for error reporting.
  public int firstYieldColumn() {
    return firstYieldColumn;
  }

  @Override
  public String toString() {
    return "Script[" +
        "body=" + body +
        ", hasNamedAssignment=" + hasNamedAssignment +
        ", hasLambda=" + hasLambda +
        ", hasComprehension=" + hasComprehension +
        ", hasLambdaInComprehension=" + hasLambdaInComprehension +
        ", hasGeneratorExpr=" + hasGeneratorExpr +
        ", hasGenexpInComprehension=" + hasGeneratorExprInComprehension +
        ", hasYield=" + hasYield + ']';
  }

}
