package com.github.forax.orvet.ast;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// Builds the lowered form of a comprehension: a synthetic [Stmt.FunctionDef] whose body
/// computes and returns the result of the comprehension.
///
/// For `[elt for t1 in it1 if f1 for t2 in it2 if f2]` the lowering produces
///
/// ```
/// def <listcomp>(.0):          # .0 = iterator over it1, built by the caller
///     .r = []
///     for t1 in .0:
///         if f1:
///             for t2 in it2:
///                 if f2:
///                     collect .r elt   # a [Stmt.Collect]
///     return .r
/// ```
///
/// The outermost iterable is not part of the lowered body: it is replaced by the parameter
/// `.0` and is visited in the enclosing scope by every pass and by the code generator.
/// `.0` and `.r` are not valid Python identifiers, so they never clash with user names.
/// Multiple filters of one clause become nested `If` statements. The source positions of
/// the lowered nodes reuse the positions of the original pieces, so analysis errors point
/// at user code.
public final class ComprehensionLowering {
  private ComprehensionLowering() {
    throw new AssertionError();
  }

  /// The parameter of a lowered comprehension: the iterator over the outermost iterable.
  public static final String ITERATOR = ".0";

  /// The hidden local of a lowered comprehension that receives the results.
  private static final String RESULT = ".r";

  /// The name of the lowered function of a comprehension; it is never used as a JVM method
  /// or class name and can never collide with a user name (`<` is not a valid identifier).
  private static final String LIST_COMP = "<listcomp>";
  private static final String SET_COMP = "<setcomp>";
  private static final String DICT_COMP = "<dictcomp>";

  /// `true` if the function is the lowered form of a comprehension.
  public static boolean isLowered(Stmt.FunctionDef def) {
    return def.name().startsWith("<");
  }

  static Stmt.FunctionDef list(Expr element, List<Expr.Comprehension.Clause> clauses, int line, int column) {
    return lower(Stmt.Collect.Kind.LIST, null, element, clauses, LIST_COMP, line, column);
  }

  static Stmt.FunctionDef set(Expr element, List<Expr.Comprehension.Clause> clauses, int line, int column) {
    return lower(Stmt.Collect.Kind.SET, null, element, clauses, SET_COMP, line, column);
  }

  static Stmt.FunctionDef dict(Expr key, Expr value, List<Expr.Comprehension.Clause> clauses,
                               int line, int column) {
    return lower(Stmt.Collect.Kind.DICT, key, value, clauses, DICT_COMP, line, column);
  }

  private static Stmt.FunctionDef lower(Stmt.Collect.Kind kind, Expr key, Expr value,
                                        List<Expr.Comprehension.Clause> clauses, String name,
                                        int line, int column) {
    // the collect, position of the produced value (or of the key of a dictionary comprehension)
    var collectLine = key != null ? key.line() : value.line();
    var collectColumn = key != null ? key.column() : value.column();
    var collect = new Stmt.Collect(kind, RESULT,
        Optional.ofNullable(key), value, collectLine, collectColumn);
    var block = new Block(List.of(collect), collectLine, collectColumn);

    // wrap the collect in the filters, then in the loop, from the last clause to the first
    for (var i = clauses.size() - 1; i >= 0; i--) {
      var clause = clauses.get(i);
      var filters = clause.filters();
      for (var j = filters.size() - 1; j >= 0; j--) {
        var filter = filters.get(j);
        var ifStmt = new Stmt.If(filter, block, emptyBlock(filter), filter.line(), filter.column());
        block = new Block(List.of(ifStmt), filter.line(), filter.column());
      }
      // the first iterable is not part of the lowered body: it is replaced by the parameter .0
      var iterable = i == 0
          ? new Expr.Name(ITERATOR, clause.iterable().line(), clause.iterable().column())
          : clause.iterable();
      var forStmt = new Stmt.For(clause.target(), iterable, block, emptyBlock(clause),
          clause.line(), clause.column());
      block = new Block(List.of(forStmt), clause.line(), clause.column());
    }

    // .r = [] / set() / {}
    var display = switch (kind) {
      case LIST -> new Expr.ListDisplay(List.of(), line, column);
      case SET -> new Expr.SetDisplay(List.of(), line, column);
      case DICT -> new Expr.DictDisplay(List.of(), line, column);
    };
    var init = new Stmt.Assign(
        List.of(new Target.NameTarget(RESULT, line, column)), display, line, column);
    var returnStmt = new Stmt.Return(new Expr.Name(RESULT, line, column), line, column);

    var stmts = new ArrayList<Stmt>();
    stmts.add(init);
    stmts.addAll(block.stmts());
    stmts.add(returnStmt);

    // hasNamedAssignment and hasComprehension are set conservatively to `true`: they only
    // gate the traversal of the expressions by pass 1 of the scope analyzer
    return new Stmt.FunctionDef(name,
        List.of(new Stmt.FunctionDef.Param(ITERATOR, Optional.empty(), line, column)),
        0, 0, Optional.empty(), Optional.empty(),
        true/*FIXME for me you can not have a walrus?*/, true, false,
        new Block(stmts, line, column), line, column);
  }

  private static Block emptyBlock(Expr owner) {
    return new Block(List.of(), owner.line(), owner.column());
  }

  private static Block emptyBlock(Expr.Comprehension.Clause owner) {
    return new Block(List.of(), owner.line(), owner.column());
  }
}
