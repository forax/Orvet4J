package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.ast.Target;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@SuppressWarnings("OptionalIsPresent")
public final class ScopeAnalyzer {

  /// The analysis result of one function, copied into immutable, insertion-ordered sets:
  /// - `locals` are the names local to the function,
  /// - `freeVariables` the names resolved in enclosing function scopes,
  /// - `cells` the locals whose slot may observe a later reassignment, and
  /// - `cellFrees` the free variables whose owning function stores the binding.
  ///
  /// The iteration order is stable because it determines the generated method descriptor and
  /// the order in which `FunctionSupport` binds captured arguments.
  public record FunctionAnalysis(Set<String> locals, Set<String> freeVariables,
                                 Set<String> cells, Set<String> cellFrees) {
    public FunctionAnalysis {
      locals = Collections.unmodifiableSet(new LinkedHashSet<>(locals));
      freeVariables = Collections.unmodifiableSet(new LinkedHashSet<>(freeVariables));
      cells = Collections.unmodifiableSet(new LinkedHashSet<>(cells));
      cellFrees = Collections.unmodifiableSet(new LinkedHashSet<>(cellFrees));
    }
  }

  // ---------------------------------------------------------------------
  // FunctionScope: result of passes 1-3 for one function
  // ---------------------------------------------------------------------

  /// The result of passes 1, 2 and 3 for one function. It can only be obtained from
  /// [[#resolveTopLevel(Stmt.FunctionDef, FunctionScopeContext)] or from [#inner(Stmt.FunctionDef)],
  /// so holding one guarantees that the resolution has been done.
  ///
  /// The module scope (only used by [#analyzeAll(Script)]) is a FunctionScope
  /// with a null function.
  public static final class FunctionScope {
    private final FunctionScope parent;       // null for a top-level function (and for the module scope)
    private final Stmt.FunctionDef function;  // null only for the module scope
    private final boolean hasNamedAssignment;
    private final boolean hasLambda;
    private final boolean hasGeneratorExpr;
    private final LinkedHashSet<String> locals ;
    private final LinkedHashSet<String> params;
    private final LinkedHashSet<String> frees;
    private final LinkedHashSet<String> cells;
    private final LinkedHashSet<String> cellFrees;
    /// Names captured from a comprehension of an enclosing scope, directly read by a function
    /// of this scope or forwarded by it to a nested one; unlike the other frees, the binding
    /// does not belong to an enclosing function, so the definite assignment of a same-named
    /// local of the enclosing scope is irrelevant.
    private final LinkedHashSet<String> comprehensionCaptures;
    /// The names of the targets of the comprehensions run by this scope that are captured by
    /// nested functions, keyed on the identity of the comprehension node; an intermediate
    /// buffer mutated while the comprehension is resolved, consumed at its end to build the
    /// [ComprehensionScope] registered into the [FunctionScopeContext].
    private final IdentityHashMap<Expr.Comprehension, LinkedHashSet<String>> comprehensionCellNames;
    /// The analysis scopes of the comprehensions run by this scope, keyed on the identity of
    /// the comprehension node; built at the end of each comprehension resolution and registered
    /// into the [FunctionScopeContext] at the end of the analysis.
    private final IdentityHashMap<Expr.Comprehension, ComprehensionScope> comprehensionScopes;
    private final LinkedHashSet<String> aliases;
    private final LinkedHashSet<String> globals;
    private final LinkedHashMap<String, GlobalPosition> globalPositions;
    private final LinkedHashMap<String, Integer> assignmentCounts;
    private final LinkedHashSet<String> loopAssigned;
    private final ArrayList<FunctionScope> children;
    // identity based, FunctionDef is a record so two identical defs are equals()
    private final IdentityHashMap<Stmt.FunctionDef, FunctionScope> childByDef;

    private FunctionScope(FunctionScope parent, Stmt.FunctionDef function,
                          boolean hasNamedAssignment, boolean hasLambda, boolean hasGeneratorExpr) {
      this.parent = parent;
      this.function = function;
      this.hasNamedAssignment = hasNamedAssignment;
      this.hasLambda = hasLambda;
      this.hasGeneratorExpr = hasGeneratorExpr;
      this.locals = new LinkedHashSet<>();
      this.params = new LinkedHashSet<>();
      this.frees = new LinkedHashSet<>();
      this.cells = new LinkedHashSet<>();
      this.cellFrees = new LinkedHashSet<>();
      this.comprehensionCaptures = new LinkedHashSet<>();
      this.comprehensionCellNames = new IdentityHashMap<>();
      this.comprehensionScopes = new IdentityHashMap<>();
      this.aliases = new LinkedHashSet<>();
      this.globals = new LinkedHashSet<>();
      this.globalPositions = new LinkedHashMap<>();
      this.assignmentCounts = new LinkedHashMap<>();
      this.loopAssigned = new LinkedHashSet<>();
      this.children = new ArrayList<>();
      this.childByDef = new IdentityHashMap<>();
      super();
    }

    public FunctionScope parent() {
      return parent;
    }

    private void addParam(Stmt.FunctionDef.Param param) {
      locals.add(param.name());
      params.add(param.name());
    }

    /// An exception alias is a local binding created by `except ... as name`; it is deleted
    /// after its handler, so it can not be captured by a nested function.
    private void addAlias(String name) {
      locals.add(name);
      aliases.add(name);
    }

    private boolean isAlias(String name) {
      return aliases.contains(name);
    }

    /// `true` if `name` was captured from one of the comprehensions enclosing a function
    /// created in this scope, so the binding is the comprehension slot, not a local of this
    /// scope and the definite assignment of a same-named local is irrelevant.
    private boolean isComprehensionCapture(String name) {
      return comprehensionCaptures.contains(name);
    }

    /// The names declared `global` in this function, empty if it declares none.
    public Set<String> globals() {
      return Collections.unmodifiableSet(globals);
    }

    private void recordAssignment(String name, boolean inLoop) {
      assignmentCounts.merge(name, 1, Integer::sum);
      if (inLoop) {
        loopAssigned.add(name);
      }
    }

    /// The locals (parameters first), the free variables, the locals stored in cells and
    /// the free variables whose owning function stores the binding.
    public FunctionAnalysis analysis() {
      return new FunctionAnalysis(locals, frees, cells, cellFrees);
    }

    /// The scope of a function directly nested in this one; no analysis is run.
    private FunctionScope inner(Stmt.FunctionDef def) {
      var child = childByDef.get(def);
      if (child == null) {
        throw new IllegalArgumentException(
            "'" + def.name() + "' is not directly nested in '" + functionName(this) + "'");
      }
      return child;
    }

    /// The function represented by this scope; the module scope has no function.
    public Stmt.FunctionDef definition() {
      if (function == null) {
        throw new IllegalStateException("the module scope has no function definition");
      }
      return function;
    }

    /// The scopes of functions directly nested in this function.
    public List<FunctionScope> children() {
      return List.copyOf(children);
    }

    Map<Stmt.FunctionDef, FunctionScope> childByDef() {
      return childByDef;
    }
  }

  /// The analysis result of one [com.github.forax.orvet.ast.Expr.Comprehension] node.
  public static final class ComprehensionScope {
    private final ArrayList<Set<String>> newlyVisibleNamesByClause;
    private final LinkedHashSet<String> cellNames;

    /// @param newlyVisibleNamesByClause lists, clause by clause, the target names first introduced by
    /// that clause:.
    ///
    /// @param cellNames is the subset of the target names captured by nested functions.
    ComprehensionScope(ArrayList<Set<String>> newlyVisibleNamesByClause, LinkedHashSet<String> cellNames) {
      this.newlyVisibleNamesByClause = newlyVisibleNamesByClause;
      this.cellNames = cellNames;
    }

    public Set<String> cellNames() {
      return cellNames;
    }

    public List<Set<String>> newlyVisibleNamesByClause() {
      return newlyVisibleNamesByClause;
    }

    /// Every distinct target name of the comprehension, in clause order; the emitter allocates
    /// one JVM local per name of this set at the entry of the comprehension.
    public Set<String> targetNames() {
      var names = new LinkedHashSet<String>();
      for (var visibleNames : newlyVisibleNamesByClause) {
        names.addAll(visibleNames);
      }
      return Collections.unmodifiableSet(names);
    }
  }

  private static final class FlowContext {
    private final ArrayList<Set<String>> breakStates;

    FlowContext() {
      this.breakStates = new ArrayList<>();
      super();
    }
  }

  /// The source position of the first `global` declaration of one name, used to reject
  /// uses that textually precede the declaration.
  private record GlobalPosition(int line, int column) {}

  private ScopeAnalyzer() {}

  // ---------------------------------------------------------------------
  // Entry points
  // ---------------------------------------------------------------------

  /// Passes 1, 2 and 3 on a top-level function (a function whose enclosing scope is the module)
  /// and on all the functions nested in it.
  ///
  /// The scopes are mutated by the passes, so this method should be called only once per
  /// `FunctionDef` node; calling it again builds a new, unrelated tree of scopes.
  /// The comprehension scopes of the whole tree are registered into {@code context}.
  public static FunctionScope resolveTopLevel(Stmt.FunctionDef function, FunctionScopeContext context) {
    Objects.requireNonNull(function);
    Objects.requireNonNull(context);
    var scope = collectFunction(function, /*parent=*/null);  // pass 1
    resolveStatements(function.body().stmts(),               // pass 2
        new FunctionFrame(scope, null));
    computeCells(scope);                                     // pass 3
    registerComprehensionScopes(scope, context);
    return scope;
  }

  /// Pass 4 (definite assignment and capture-at-def) on this function only,
  /// the nested functions are checked when they are themselves checked.
  /// Works for top-level and inner functions, only reads the scope.
  public static void checkDefiniteAssignment(FunctionScope scope) {
    Objects.requireNonNull(scope);
    checkDefiniteAssignment(scope.function.body().stmts(), scope);
  }

  /// Eager analysis of a whole script, all four passes on everything, module level included.
  /// Meant for tests; the interpreter should use the lazy entry points.
  public static Map<Stmt.FunctionDef, FunctionAnalysis> analyzeAll(Script script) {
    Objects.requireNonNull(script);
    var stmts = script.body().stmts();
    var module = new FunctionScope(/*parent=*/null, /*function=*/null,
        script.hasNamedAssignment(), script.hasLambda(), script.hasGeneratorExpr());  // never escapes
    discoverGlobals(stmts, module);
    collectStatements(stmts, module, /*inLoop=*/false, /*finallyDepth=*/0);
    resolveStatements(stmts, new FunctionFrame(module, null));
    computeCells(module);
    checkDefiniteAssignment(stmts, module);

    var result = new IdentityHashMap<Stmt.FunctionDef, FunctionAnalysis>();
    checkSubtree(module, result);
    return result;
  }

  private static void checkSubtree(FunctionScope scope, Map<Stmt.FunctionDef, FunctionAnalysis> result) {
    for (var child : scope.children) {
      checkDefiniteAssignment(child.function.body().stmts(), child);
      result.put(child.function, child.analysis());
      checkSubtree(child, result);
    }
  }

  /// Passes 1, 2 and 3 at module scope: builds the scope tree of every function whose enclosing
  /// scope is the module (the functions nested in them included), resolves the statements of the
  /// module — a lambda created inside a module-level comprehension is resolved with the target
  /// names of that comprehension visible at its point of creation — and selects the captured
  /// bindings that are stored in cells.
  /// The comprehension scopes of the whole tree are registered into {@code context}.
  public static void analyzeModule(Script script, FunctionScopeContext context) {
    Objects.requireNonNull(script);
    Objects.requireNonNull(context);
    var stmts = script.body().stmts();
    var module = new FunctionScope(/*parent=*/null, /*function=*/null,
        script.hasNamedAssignment(), script.hasLambda(), script.hasGeneratorExpr());
    discoverGlobals(stmts, module);
    collectStatements(stmts, module, /*inLoop=*/false, /*finallyDepth=*/0);
    resolveStatements(stmts, new FunctionFrame(module, null));
    computeCells(module);
    registerComprehensionScopes(module, context);
    module.childByDef().forEach(context::registerScope);
  }

  /// Registers the analysis scopes of every comprehension of the scope tree into the
  /// compilation context, the bytecode emitter reads them back by comprehension identity.
  private static void registerComprehensionScopes(FunctionScope scope, FunctionScopeContext context) {
    scope.comprehensionScopes.forEach(context::registerComprehensionScope);
    for (var child : scope.children) {
      registerComprehensionScopes(child, context);
    }
  }

  // ---------------------------------------------------------------------
  // Pass 1: locals / params / assignment counts / scope tree
  // ---------------------------------------------------------------------

  private static FunctionScope collectFunction(Stmt.FunctionDef function, FunctionScope parent) {
    var scope = new FunctionScope(parent, function, function.hasNamedAssignment(), function.hasLambda(),
        function.hasGeneratorExpr());
    for (var parameter : function.parameters()) {
      scope.addParam(parameter);
    }
    if (function.rest().isPresent()) {
      scope.addParam(function.rest().get());
    }
    if (function.keywordRest().isPresent()) {
      scope.addParam(function.keywordRest().get());
    }
    if (parent != null) {
      parent.children.add(scope);
      parent.childByDef.put(function, scope);
    }
    // the declared globals must be known before the bindings are collected
    if (function.hasGlobalDeclaration()) {
      discoverGlobals(function.body().stmts(), scope);
    }
    // a nested function body is not part of a surrounding finalizer of the enclosing function
    collectStatements(function.body().stmts(), scope, /*inLoop=*/false, /*finallyDepth=*/0);
    return scope;
  }

  /// Collects every name declared `global` in the statements of one scope, walking the
  /// control-flow blocks (`if`/`elif`/`else`, `while`, `for`, `try`/`except`/`else`/`finally`).
  ///
  /// Also rejects a declaration that conflicts with a parameter of the same scope and records
  /// the source position of the first declaration of each name, later used to reject uses that
  /// textually precede the declaration.
  private static void discoverGlobals(List<Stmt> stmts, FunctionScope scope) {
    for (var stmt : stmts) {
      switch (stmt) {
        case Stmt.Global(var names, var line, var column) -> {
          for (var name : names) {
            if (scope.params.contains(name)) {
              throw new SemanticErrorException("name '" + name + "' is parameter and global", line, column);
            }
            scope.globalPositions.putIfAbsent(name, new GlobalPosition(line, column));
            scope.globals.add(name);
          }
        }
        case Stmt.If(_, var body, var orElse, _, _) -> {
          discoverGlobals(body.stmts(), scope);
          discoverGlobals(orElse.stmts(), scope);
        }
        case Stmt.While(_, var body, var orElse, _, _) -> {
          discoverGlobals(body.stmts(), scope);
          discoverGlobals(orElse.stmts(), scope);
        }
        case Stmt.For(_, _, var body, var orElse, _, _) -> {
          discoverGlobals(body.stmts(), scope);
          discoverGlobals(orElse.stmts(), scope);
        }
        case Stmt.Try(var body, var handlers, var orElse, var finallyBody, _, _) -> {
          discoverGlobals(body.stmts(), scope);
          for (var handler : handlers) {
            discoverGlobals(handler.body().stmts(), scope);
          }
          if (orElse.isPresent()) {
            discoverGlobals(orElse.get().stmts(), scope);
          }
          if (finallyBody.isPresent()) {
            discoverGlobals(finallyBody.get().stmts(), scope);
          }
        }
        case Stmt.With(_, var body, _, _) -> discoverGlobals(body.stmts(), scope);
        case Stmt.Assign _, Stmt.AugAssign _, Stmt.Assert _, Stmt.Break _, Stmt.Collect _,
             Stmt.Continue _, Stmt.Del _, Stmt.ExprStmt _, Stmt.FunctionDef _, Stmt.Import _,
             Stmt.ImportFrom _, Stmt.Raise _, Stmt.Return _, Stmt.Yield _ -> { }
      }
    }
  }

  /// `true` if the position (line, column) textually precedes the first `global` declaration
  /// of {@code name} in {@code scope}.
  private static boolean precedeGlobalDeclaration(String name, int line, int column, FunctionScope scope) {
    if (scope.globals.isEmpty()) {
      return false;  // no declaration in this scope
    }
    var position = scope.globalPositions.get(name);
    if (position == null) {
      return false;
    }
    return line < position.line() || (line == position.line() && column < position.column());
  }

  /// Rejects a binding of a name declared `global` that textually precedes its declaration.
  private static void checkGlobalBindingOrder(String name, int line, int column, FunctionScope scope) {
    if (precedeGlobalDeclaration(name, line, column, scope)) {
      throw new SemanticErrorException(
          "name '" + name + "' is assigned to before global declaration", line, column);
    }
  }

  /// Rejects a read of a name declared `global` that textually precedes its declaration.
  private static void checkGlobalReadOrder(String name, int line, int column, FunctionScope scope) {
    if (precedeGlobalDeclaration(name, line, column, scope)) {
      throw new SemanticErrorException(
          "name '" + name + "' is used prior to global declaration", line, column);
    }
  }


  private static void collectStatements(List<Stmt> stmts, FunctionScope scope,
                                        boolean inLoop, int finallyDepth) {
    for (var stmt : stmts) {
      collectStatement(stmt, scope, inLoop, finallyDepth);
    }
  }

  private static void collectStatement(Stmt stmt, FunctionScope scope,
                                       boolean inLoop, int finallyDepth) {
    switch (stmt) {
      case Stmt.Assign(var targets, var value, _, _) -> {
        collectExprBindings(value, scope, inLoop);
        for (var target : targets) {
          collectTargetBindings(target, scope, inLoop);
        }
      }
      case Stmt.AugAssign(var target, _, var value, _, _) -> {
        collectExprBindings(value, scope, inLoop);
        collectTargetBindings(target, scope, inLoop);
      }
      case Stmt.Assert(var test, var message, _, _) -> {
        collectExprBindings(test, scope, inLoop);
        if (message.isPresent()) {
          collectExprBindings(message.get(), scope, inLoop);
        }
      }
      case Stmt.Del(var targets, _, _) -> {
        for (var target : targets) {
          collectExprBindings(target.value(), scope, inLoop);
          collectExprBindings(target.index(), scope, inLoop);
        }
      }
      case Stmt.ExprStmt(var expr, _, _) -> collectExprBindings(expr, scope, inLoop);
      case Stmt.Collect(_, _, var key, var value, _, _) -> {
        if (key.isPresent()) {
          collectExprBindings(key.get(), scope, inLoop);
        }
        collectExprBindings(value, scope, inLoop);
      }
      case Stmt.Return(var value, var l, var c) -> {
        rejectTransferInFinally("'return'", finallyDepth, l, c);
        collectExprBindings(value, scope, inLoop);
      }
      case Stmt.Yield(var value, _, _) -> collectExprBindings(value, scope, inLoop);
      case Stmt.Break(var l, var c) -> rejectTransferInFinally("'break'", finallyDepth, l, c);
      case Stmt.Continue(var l, var c) -> rejectTransferInFinally("'continue'", finallyDepth, l, c);
      case Stmt.If(var test, var body, var orElse, _, _) -> {
        collectExprBindings(test, scope, inLoop);
        collectStatements(body.stmts(), scope, inLoop, finallyDepth);
        collectStatements(orElse.stmts(), scope, inLoop, finallyDepth);
      }
      case Stmt.While(var test, var body, var orElse, _, _) -> {
        collectExprBindings(test, scope, /*inLoop=*/true);  // the test is re-evaluated at every iteration
        collectStatements(body.stmts(), scope, /*inLoop=*/true, finallyDepth);
        collectStatements(orElse.stmts(), scope, inLoop, finallyDepth);
      }
      case Stmt.For(var target, var iter, var body, var orElse, _, _) -> {
        collectExprBindings(iter, scope, inLoop);  // the iterable is evaluated once, before the loop
        collectTargetBindings(target, scope, /*inLoop=*/true);
        collectStatements(body.stmts(), scope, /*inLoop=*/true, finallyDepth);
        collectStatements(orElse.stmts(), scope, inLoop, finallyDepth);
      }
      case Stmt.FunctionDef def -> {
        // a name declared global is bound to the module global, not to a local
        if (scope.globals.contains(def.name())) {
          checkGlobalBindingOrder(def.name(), def.line(), def.column(), scope);
        } else {
          scope.locals.add(def.name());
          scope.recordAssignment(def.name(), inLoop);
        }
        for (var parameter : def.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            collectExprBindings(defaultExpr.get(), scope, inLoop);
          }
        }
        collectFunction(def, scope);
      }
      case Stmt.Import(var items, _, _) -> {
        for (var item : items) {
          var name = item.boundName();
          if (scope.globals.contains(name)) {
            checkGlobalBindingOrder(name, item.line(), item.column(), scope);
          } else {
            scope.locals.add(name);
            scope.recordAssignment(name, inLoop);
          }
        }
      }
      case Stmt.ImportFrom(_, var items, _, _) -> {
        for (var item : items) {
          var name = item.boundName();
          if (scope.globals.contains(name)) {
            checkGlobalBindingOrder(name, item.line(), item.column(), scope);
          } else {
            scope.locals.add(name);
            scope.recordAssignment(name, inLoop);
          }
        }
      }
      case Stmt.Raise(var exception, _, _) -> collectExprBindings(exception, scope, inLoop);
      case Stmt.Global _ -> { }  // a compile-time declaration, no binding of its own
      case Stmt.Try(var body, var handlers, var orElse, var finallyBody, _, _) -> {
        collectStatements(body.stmts(), scope, inLoop, finallyDepth);
        for (var handler : handlers) {
          if (handler.alias().isPresent()) {
            var alias = handler.alias().get();
            // a declared global alias binds the module global, not a local of this function
            if (scope.globals.contains(alias)) {
              checkGlobalBindingOrder(alias, handler.line(), handler.column(), scope);
            } else {
              scope.addAlias(alias);
              scope.recordAssignment(alias, inLoop);
            }
          }
          collectStatements(handler.body().stmts(), scope, inLoop, finallyDepth);
        }
        if (orElse.isPresent()) {
          collectStatements(orElse.get().stmts(), scope, inLoop, finallyDepth);
        }
        if (finallyBody.isPresent()) {
          collectStatements(finallyBody.get().stmts(), scope, inLoop, finallyDepth + 1);
        }
      }
      case Stmt.With(var items, var body, _, _) -> {
        for (var item : items) {
          collectExprBindings(item.contextExpr(), scope, inLoop);
          if (item.target().isPresent()) {
            collectTargetBindings(item.target().get(), scope, inLoop);
          }
        }
        collectStatements(body.stmts(), scope, inLoop, finallyDepth);
      }
    }
  }

  /// `return`, `break` and `continue` inside a `finally` block are rejected, even when the
  /// break or the continue would target a loop declared inside the finalizer; this is
  /// deliberately stricter than CPython 3.14, which only emits a SyntaxWarning.
  private static void rejectTransferInFinally(String construct, int finallyDepth, int line, int column) {
    if (finallyDepth > 0) {
      throw new SemanticErrorException(construct + " inside a 'finally' block", line, column);
    }
  }

  private static void collectTargetBindings(Target target, FunctionScope scope, boolean inLoop) {
    switch (target) {
      case Target.NameTarget(String id, var line, var column) -> {
        // a name declared global binds the module global, it is not a local
        if (scope.globals.contains(id)) {
          checkGlobalBindingOrder(id, line, column, scope);
        } else {
          scope.locals.add(id);
          scope.recordAssignment(id, inLoop);
        }
      }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        collectExprBindings(value, scope, inLoop);
        collectExprBindings(index, scope, inLoop);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          collectTargetBindings(element, scope, inLoop);
        }
      }
      case Target.StarTarget(var inner, _, _) -> collectTargetBindings(inner, scope, inLoop);
    }
  }

  /// Registers the bindings that an expression performs in the current scope: the name of an
  /// assignment expression (walrus operator) is a local of the function it appears in.
  ///
  /// A generator expression is always visited: even without a walrus or a lambda, it creates
  /// the scope of its synthetic generator function.
  private static void collectExprBindings(Expr expr, FunctionScope scope, boolean inLoop) {
    if (!scope.hasNamedAssignment && !scope.hasLambda && !scope.hasGeneratorExpr) {
      return;
    }
    switch (expr) {
      case Expr.GeneratorExpr(var function, var iterable, _, _) -> {
        // the outermost iterable is evaluated when the generator is created, in this scope
        collectExprBindings(iterable, scope, inLoop);
        collectFunction(function, scope);
      }
      case Expr.NamedAssignment(var name, var value, var line, var column) -> {
        // a walrus target declared global binds the module global, it is not a local
        if (scope.globals.contains(name)) {
          checkGlobalBindingOrder(name, line, column, scope);
        } else {
          scope.locals.add(name);
          scope.recordAssignment(name, inLoop);
        }
        collectExprBindings(value, scope, inLoop);
      }
      case Expr.Yield(var value, _, _) -> collectExprBindings(value, scope, inLoop);
      case Expr.Lambda(var function, _, _) -> {
        for (var parameter : function.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            collectExprBindings(defaultExpr.get(), scope, inLoop);
          }
        }
        collectFunction(function, scope);
      }
      case Expr.Name _, Expr.Literal _, Expr.NoneLiteral _, Expr.EllipsisLiteral _ -> { }
      case Expr.BinOp(_, var left, var right, _, _) -> {
        collectExprBindings(left, scope, inLoop);
        collectExprBindings(right, scope, inLoop);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> collectExprBindings(operand, scope, inLoop);
      case Expr.Not(var operand, _, _) -> collectExprBindings(operand, scope, inLoop);
      case Expr.And(var left, var right, _, _) -> {
        collectExprBindings(left, scope, inLoop);
        collectExprBindings(right, scope, inLoop);
      }
      case Expr.Or(var left, var right, _, _) -> {
        collectExprBindings(left, scope, inLoop);
        collectExprBindings(right, scope, inLoop);
      }
      case Expr.Compare(var first, _, var rest, _, _) -> {
        collectExprBindings(first, scope, inLoop);
        for (var restItem : rest) {
          collectExprBindings(restItem, scope, inLoop);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        collectExprBindings(test, scope, inLoop);
        collectExprBindings(then, scope, inLoop);
        collectExprBindings(orElse, scope, inLoop);
      }
      case Expr.Call(var func, var args, _, _) -> {
        collectExprBindings(func, scope, inLoop);
        for (var arg : args.positional()) {
          collectExprBindings(arg, scope, inLoop);
        }
        for (var arg : args.keywords()) {
          collectExprBindings(arg.value(), scope, inLoop);
        }
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        collectExprBindings(receiver, scope, inLoop);
        for (var arg : args.positional()) {
          collectExprBindings(arg, scope, inLoop);
        }
        for (var arg : args.keywords()) {
          collectExprBindings(arg.value(), scope, inLoop);
        }
      }
      case Expr.Attribute(var receiver, _, _, _) -> collectExprBindings(receiver, scope, inLoop);
      case Expr.Subscript(var value, var index, _, _) -> {
        collectExprBindings(value, scope, inLoop);
        collectExprBindings(index, scope, inLoop);
      }
      case Expr.Slice(var lower, var upper, var step, _, _) -> {
        collectExprBindings(lower, scope, inLoop);
        collectExprBindings(upper, scope, inLoop);
        collectExprBindings(step, scope, inLoop);
      }
      case Expr.ListDisplay(var elements, _, _) -> {
        for (var element : elements) {
          collectExprBindings(element, scope, inLoop);
        }
      }
      case Expr.TupleDisplay(var elements, _, _) -> {
        for (var element : elements) {
          collectExprBindings(element, scope, inLoop);
        }
      }
      case Expr.SetDisplay(var elements, _, _) -> {
        for (var element : elements) {
          collectExprBindings(element, scope, inLoop);
        }
      }
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          collectExprBindings(entry.key(), scope, inLoop);
          collectExprBindings(entry.value(), scope, inLoop);
        }
      }
      case Expr.JoinedString(var parts, _, _) -> collectFStringParts(parts, scope, inLoop);
      case Expr.Comprehension(var _, var clauses, var key, var element, _, _) -> {
        var inComprehensionLoop = false;
        for (var clause : clauses) {
          collectExprBindings(clause.iterable(), scope, inComprehensionLoop);
          collectBlockExprTargetExprs(clause.target(), scope, /*inLoop=*/true);
          for (var filter : clause.filters()) {
            collectExprBindings(filter, scope, /*inLoop=*/true);
          }
          inComprehensionLoop = true;
        }
        if (key.isPresent()) {
          collectExprBindings(key.get(), scope, /*inLoop=*/true);
        }
        collectExprBindings(element, scope, /*inLoop=*/true);
      }
    }
  }

  /// The expressions read by a target, visited without binding the names it introduces
  /// (only the subscript sub-expressions of a `for` target can contain a walrus).
  private static void collectBlockExprTargetExprs(Target target, FunctionScope scope, boolean inLoop) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        collectExprBindings(value, scope, inLoop);
        collectExprBindings(index, scope, inLoop);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          collectBlockExprTargetExprs(element, scope, inLoop);
        }
      }
      case Target.StarTarget(var inner, _, _) -> collectBlockExprTargetExprs(inner, scope, inLoop);
    }
  }

  private static void collectFStringParts(List<Expr.FStringPart> parts, FunctionScope scope, boolean inLoop) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        collectExprBindings(expression, scope, inLoop);
        collectFStringParts(formatSpec, scope, inLoop);
      }
    }
  }

  // ---------------------------------------------------------------------
  // Pass 2: free-variable resolution (closure chain)
  // ---------------------------------------------------------------------

  private sealed interface Frame permits FunctionFrame, BlockFrame { }

  /// The frame of a function, `lexicalParent` is the frame in
  /// which the function was created, so a function created inside a comprehension is chained to
  /// the [BlockFrame] of that comprehension.
  private record FunctionFrame(FunctionScope function, Frame lexicalParent) implements Frame { }

  /// The frame of one comprehension appearing in the enclosing function; `visibleNames` grows
  /// clause by clause during the resolution, so a clause only sees the targets of
  /// its own and of the earlier clauses. {@code comprehension} is the AST node of that
  /// comprehension, the identity key of the capture metadata.
  private record BlockFrame(Frame lexicalParent, Set<String> visibleNames, Expr.Comprehension comprehension)
      implements Frame { }

  private static Frame lexicalParent(Frame frame) {
    return switch (frame) {
      case FunctionFrame f -> f.lexicalParent();
      case BlockFrame b -> b.lexicalParent;
    };
  }

  private static FunctionScope enclosingFunction(Frame frame) {
    return switch (frame) {
      case FunctionFrame f -> f.function;
      case BlockFrame b -> enclosingFunction(b.lexicalParent);
    };
  }

  /// Pass 2 resolves the statements of one function or module body: a statement only appears
  /// in a function or module body, so it is always resolved with a [FunctionFrame].
  private static void resolveStatements(List<Stmt> stmts, FunctionFrame frame) {
    for (var stmt : stmts) {
      resolveStatement(stmt, frame);
    }
  }

  private static void resolveStatement(Stmt stmt, FunctionFrame frame) {
    switch (stmt) {
      case Stmt.ExprStmt(var expr, _, _) -> resolveExpr(expr, frame);
      case Stmt.Collect(_, _, var key, var value, _, _) -> {
        if (key.isPresent()) {
          resolveExpr(key.get(), frame);
        }
        resolveExpr(value, frame);
      }
      case Stmt.Assign(var targets, var value, _, _) -> {
        for (var target : targets) {
          resolveTargetExprs(target, frame);
        }
        resolveExpr(value, frame);
      }
      case Stmt.AugAssign(var target, _, var value, _, _) -> {
        resolveTargetExprs(target, frame);
        resolveExpr(value, frame);
      }
      case Stmt.Del(var targets, _, _) -> {
        for (var target : targets) {
          resolveExpr(target.value(), frame);
          resolveExpr(target.index(), frame);
        }
      }
      case Stmt.Return(var value, _, _) -> resolveExpr(value, frame);
      case Stmt.Yield(var value, _, _) -> resolveExpr(value, frame);
      case Stmt.Break _, Stmt.Continue _ -> { }
      case Stmt.If(var test, var body, var orElse, _, _) -> {
        resolveExpr(test, frame);
        resolveStatements(body.stmts(), frame);
        resolveStatements(orElse.stmts(), frame);
      }
      case Stmt.While(var test, var body, var orElse, _, _) -> {
        resolveExpr(test, frame);
        resolveStatements(body.stmts(), frame);
        resolveStatements(orElse.stmts(), frame);
      }
      case Stmt.For(var target, var iter, var body, var orElse, _, _) -> {
        resolveTargetExprs(target, frame);
        resolveExpr(iter, frame);
        resolveStatements(body.stmts(), frame);
        resolveStatements(orElse.stmts(), frame);
      }
      case Stmt.FunctionDef def -> {
        for (var parameter : def.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            resolveExpr(defaultExpr.get(), frame);  // enclosing scope
          }
        }
        resolveNested(def, frame);
      }
      case Stmt.Assert(var test, var message, _, _) -> {
        resolveExpr(test, frame);
        if (message.isPresent()) {
          resolveExpr(message.get(), frame);
        }
      }
      case Stmt.Import _,
           Stmt.ImportFrom _ -> { }  // an import binds names, it evaluates no expression
      case Stmt.Global _ -> { }  // a compile-time declaration, it reads no name
      case Stmt.Raise(var exception, _, _) -> resolveExpr(exception, frame);
      case Stmt.Try(var body, var handlers, var orElse, var finallyBody, _, _) -> {
        // the exception type names are compiler metadata, they resolve no variable
        resolveStatements(body.stmts(), frame);
        for (var handler : handlers) {
          resolveStatements(handler.body().stmts(), frame);
        }
        if (orElse.isPresent()) {
          resolveStatements(orElse.get().stmts(), frame);
        }
        if (finallyBody.isPresent()) {
          resolveStatements(finallyBody.get().stmts(), frame);
        }
      }
      case Stmt.With(var items, var body, _, _) -> {
        for (var item : items) {
          resolveExpr(item.contextExpr(), frame);
        }
        resolveStatements(body.stmts(), frame);
      }
    }
  }

  private static void resolveTargetExprs(Target target, Frame frame) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        resolveExpr(value, frame);
        resolveExpr(index, frame);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          resolveTargetExprs(element, frame);
        }
      }
      case Target.StarTarget(var inner, _, _) -> resolveTargetExprs(inner, frame);
    }
  }
  /// Resolves a comprehension: the iterable of a clause, its target and its filters are
  /// resolved in the block of the comprehension, whose visible targets grow clause by clause,
  /// so the iterable of a later clause and the filters see the targets of the earlier clauses
  /// but the iterable of the first clause does not see the targets of its own comprehension.
  ///
  /// A nested function created by the key, the element or a filter is linked to the block, so
  /// a read of a target from its body is registered as a capture backed by a cell.
  ///
  /// At the end, the [ComprehensionScope] of the comprehension is built from the names each
  /// clause first introduces and from the captured target names, and associated with the
  /// comprehension node in the scope of the function that runs it; it is registered into the
  /// compilation context when the analysis of the whole tree is done.
  private static void resolveComprehension(Expr.Comprehension comprehension, Frame frame) {
    var blockFrame = new BlockFrame(frame, new HashSet<>(), comprehension);
    var newlyVisibleNamesByClause = new ArrayList<Set<String>>();
    for (var clause : comprehension.clauses()) {
      resolveExpr(clause.iterable(), blockFrame);
      resolveTargetExprs(clause.target(), blockFrame);
      var visibleNames = blockFrame.visibleNames();
      var targetNames = new LinkedHashSet<String>();
      collectComprehensionTargetNames(clause.target(), targetNames);
      targetNames.removeAll(visibleNames);  // the names first introduced by this clause
      newlyVisibleNamesByClause.add(targetNames);
      visibleNames.addAll(targetNames);
      for (var filter : clause.filters()) {
        resolveExpr(filter, blockFrame);
      }
    }
    var comprehensionKey = comprehension.key();
    if (comprehensionKey.isPresent()) {
      resolveExpr(comprehensionKey.get(), blockFrame);
    }
    resolveExpr(comprehension.element(), blockFrame);
    // every capture of a target of this comprehension is registered while its resolution is
    // in progress, so the cell names are complete once the element is resolved
    var runner = enclosingFunction(blockFrame);
    var cellNames = runner.comprehensionCellNames.get(comprehension);
    if (cellNames == null) {
      cellNames = new LinkedHashSet<>();
    }
    runner.comprehensionScopes.put(comprehension,
        new ComprehensionScope(newlyVisibleNamesByClause, cellNames));
  }

  /// The names bound by a comprehension target in target order; used to compute the names
  /// each clause first introduces and by the definite assignment pass, which only needs to
  /// skip those names: their bindings are the comprehension slots, not locals.
  private static void collectComprehensionTargetNames(Target target, Set<String> names) {
    switch (target) {
      case Target.NameTarget t -> names.add(t.id());
      case Target.SequenceTarget t -> {
        for (var element : t.elements()) {
          collectComprehensionTargetNames(element, names);
        }
      }
      case Target.StarTarget t -> collectComprehensionTargetNames(t.target(), names);
      case Target.SubscriptTarget _ -> { }
    }
  }


  private static void resolveExpr(Expr expr, Frame frame) {
    switch (expr) {
      case Expr.Name(var id, var line, var column) -> resolveReference(id, line, column, frame);
      case Expr.Literal _, Expr.NoneLiteral _, Expr.EllipsisLiteral _ -> { }
      case Expr.BinOp(_, var l, var r, _, _) -> {
        resolveExpr(l, frame);
        resolveExpr(r, frame);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> resolveExpr(operand, frame);
      case Expr.Not(var operand, _, _) -> resolveExpr(operand, frame);
      case Expr.And(var left, var right, _, _) -> {
        resolveExpr(left, frame);
        resolveExpr(right, frame);
      }
      case Expr.Or(var left, var right, _, _) -> {
        resolveExpr(left, frame);
        resolveExpr(right, frame);
      }
      case Expr.NamedAssignment(_, var value, _, _) -> resolveExpr(value, frame);
      case Expr.Yield(var value, _, _) -> resolveExpr(value, frame);
      case Expr.Lambda(var function, _, _) -> {
        // a default expression is evaluated when the function object is created, in the
        // environment enclosing the lambda
        for (var parameter : function.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            resolveExpr(defaultExpr.get(), frame);  // enclosing scope
          }
        }
        // the body is evaluated later: it inherits the lexical frame, so a read of a target of
        // an enclosing comprehension is a capture backed by a cell, but resolves its names in
        // the scope of the lambda itself
        resolveNested(function, frame);
      }
      case Expr.GeneratorExpr(var function, var iterable, _, _) -> {
        // the outermost iterable is evaluated when the generator is created, in the enclosing
        // scope, so it may use the iteration variables of an enclosing comprehension
        resolveExpr(iterable, frame);
        // the body is evaluated lazily: it inherits the lexical frame, so a read of a target of
        // an enclosing comprehension is a capture backed by a cell, but resolves its names in
        // the scope of the synthetic function
        resolveNested(function, frame);
      }
      case Expr.Compare(var first, _, var rest, _, _) -> {
        resolveExpr(first, frame);
        for (var restItem : rest) {
          resolveExpr(restItem, frame);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        resolveExpr(test, frame);
        resolveExpr(then, frame);
        resolveExpr(orElse, frame);
      }
      case Expr.Call(var func, var args, _, _) -> {
        resolveExpr(func, frame);
        for (var arg : args.positional()) {
          resolveExpr(arg, frame);
        }
        for (var arg : args.keywords()) {
          resolveExpr(arg.value(), frame);
        }
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        resolveExpr(receiver, frame);
        for (var arg : args.positional()) {
          resolveExpr(arg, frame);
        }
        for (var arg : args.keywords()) {
          resolveExpr(arg.value(), frame);
        }
      }
      case Expr.Attribute(var receiver, _, _, _) -> resolveExpr(receiver, frame);
      case Expr.Subscript(var value, var index, _, _) -> {
        resolveExpr(value, frame);
        resolveExpr(index, frame);
      }
      case Expr.Slice(var lower, var upper, var step, _, _) -> {
        resolveExpr(lower, frame);
        resolveExpr(upper, frame);
        resolveExpr(step, frame);
      }
      case Expr.ListDisplay(var elements, _, _) -> {
        for (var element : elements) {
          resolveExpr(element, frame);
        }
      }
      case Expr.TupleDisplay(var elements, _, _) -> {
        for (var element : elements) {
          resolveExpr(element, frame);
        }
      }
      case Expr.SetDisplay(var elements, _, _) -> {
        for (var element : elements) {
          resolveExpr(element, frame);
        }
      }
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          resolveExpr(entry.key(), frame);
          resolveExpr(entry.value(), frame);
        }
      }
      case Expr.JoinedString(var parts, _, _) -> resolveFStringParts(parts, frame);
      case Expr.Comprehension c -> resolveComprehension(c, frame);
    }
  }

  private static void resolveFStringParts(List<Expr.FStringPart> parts, Frame frame) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        resolveExpr(expression, frame);
        resolveFStringParts(formatSpec, frame);
      }
    }
  }

  /// Resolves the body of a function (`def` statement, lambda or the synthetic function of a
  /// generator expression) created in `frame`: when `frame` is a [BlockFrame], the function is
  /// created inside a comprehension and its [FunctionFrame] is chained to the block, so a read
  /// of one of the targets of the comprehension from the body of the function is registered as
  /// a cell-backed capture.
  private static void resolveNested(Stmt.FunctionDef def, Frame frame) {
    var child = enclosingFunction(frame).inner(def);
    resolveStatements(def.body().stmts(), new FunctionFrame(child, frame));
  }

  /// Resolves one read of `id` from `frame`: the lexical chain is walked outward, so the
  /// targets of the enclosing comprehensions shadow the locals and the globals of the
  /// enclosing functions, and are never resolved as ordinary free variables.
  ///
  /// A target read by the function that runs the comprehension resolves to the comprehension
  /// slot itself; a target read by a nested function is a capture backed by a cell allocated
  /// by the comprehension, unless a local of an intervening function shadows it first.
  private static void resolveReference(String id, int line, int column, Frame frame) {
    var crossesFunction = false;
    for (var current = frame; current != null; current = lexicalParent(current)) {
      if (current instanceof BlockFrame block && block.visibleNames().contains(id)) {
        if (crossesFunction) {
          registerComprehensionCapture(id, frame, block);
        }
        return;  // read by the function that runs the comprehension, it is not a capture
      }
      if (current instanceof FunctionFrame functionFrame) {
        if (functionFrame.function().locals.contains(id)) {
          break;  // a local of an intervening function shadows the targets of the outer comprehensions
        }
        crossesFunction = true;
      }
    }
    resolveName(id, line, column, enclosingFunction(frame));
  }

  /// Registers the capture of the target {@code id} of {@code block}'s comprehension by the
  /// function that reads it and by every function between the reading one and the
  /// comprehension: the raw [com.github.forax.orvet.rt.PyCell] flows from the comprehension
  /// through the enclosing functions to the reading one, so each of them receives it as a
  /// capture and forwards it unchanged. The capture is also recorded on the comprehension,
  /// keyed on the identity of its node, to build the cell names of its [ComprehensionScope].
  private static void registerComprehensionCapture(String id, Frame frame, BlockFrame block) {
    var chain = new ArrayList<FunctionFrame>();
    for (var current = frame; current != block; current = lexicalParent(current)) {
      if (current instanceof FunctionFrame functionFrame) {
        chain.add(functionFrame);
      }
    }
    for (var functionFrame : chain) {
      var scope = functionFrame.function();
      scope.frees.add(id);
      scope.cellFrees.add(id);
      scope.comprehensionCaptures.add(id);
    }
    var runner = enclosingFunction(block);
    runner.comprehensionCellNames.computeIfAbsent(block.comprehension(), _ -> new LinkedHashSet<>()).add(id);
  }

  private static void resolveName(String name, int line, int column, FunctionScope scope) {
    // a name declared global resolves as a module global: it is never a local and never
    // captured from an enclosing function, even if one has a local with the same spelling
    if (scope.globals.contains(name)) {
      checkGlobalReadOrder(name, line, column, scope);
      return;
    }
    if (scope.locals.contains(name)) {
      return;
    }
    for (var current = scope; current.parent != null; current = current.parent) {
      var parent = current.parent;
      if (parent.globals.contains(name)) {
        return;
      }
      if (!parent.locals.contains(name)) {
        continue;
      }
      if (parent.function != null) {  // a function scope, module names are globals
        for (var p = scope; p != parent; p = p.parent) {
          p.frees.add(name);
        }
      }
      return;
    }
  }

  // ---------------------------------------------------------------------
  // Pass 3: cell selection
  // ---------------------------------------------------------------------

  /// Selects the locals whose slots contain a PyCell instead of a plain value: the locals
  /// captured by a nested function whose binding may be reassigned after the capture.
  ///
  /// The selection is deliberately conservative and reuses the assignment-count and
  /// loop-assignment conditions. So a binding can be cell-backed even when all its assignments
  /// happen before the closure capturing it is created.
  ///
  /// Module-level names are excluded: module globals use the global-cell mechanism
  /// of the module context and are not local closure cells.
  private static void computeCells(FunctionScope scope) {
    if (scope.function != null) {  // optimization: module variables are globals
      var captured = new HashSet<String>();
      for (var child : scope.children) {
        captured.addAll(child.frees);
      }
      for (var name : scope.locals) {
        if (!captured.contains(name)) {
          continue;
        }
        var count = scope.assignmentCounts.getOrDefault(name, 0);
        var allowed = scope.params.contains(name) ? 0 : 1;
        if (count > allowed || scope.loopAssigned.contains(name)) {
          scope.cells.add(name);
        }
      }
    }
    for (var child : scope.children) {
      // a free variable is either owned by the parent or forwarded by it
      for (var name : child.frees) {
        if (scope.cells.contains(name) || scope.cellFrees.contains(name)) {
          child.cellFrees.add(name);
        }
      }
      computeCells(child);
    }
  }

  private static String functionName(FunctionScope scope) {
    return scope.function == null ? "<module>" : scope.function.name();
  }

  // ---------------------------------------------------------------------
  // Pass 4: definite assignment (flow-sensitive) + capture-at-def
  // ---------------------------------------------------------------------

  private static void checkDefiniteAssignment(List<Stmt> stmts, FunctionScope scope) {
    var assigned = new LinkedHashSet<>(scope.params);
    checkStmts(stmts, scope, assigned, /*loop=*/null);
  }

  private static Optional<Set<String>> checkStmts(
      List<Stmt> stmts, FunctionScope scope, Set<String> assigned, FlowContext loop) {
    var current = assigned;
    for (var stmt : stmts) {
      var result = checkStmt(stmt, scope, current, loop);
      if (result.isEmpty()) {
        return Optional.empty();    // unreachable tail
      }
      current = result.get();
    }
    return Optional.of(current);
  }

  private static Optional<Set<String>> checkStmt(
      Stmt stmt, FunctionScope scope, Set<String> assigned, FlowContext loop) {
    switch (stmt) {
      case Stmt.ExprStmt(var expr, _, _) -> {
        checkExpr(expr, scope, assigned, Set.of());
        return Optional.of(assigned);
      }
      case Stmt.Collect(_, _, var key, var value, _, _) -> {
        if (key.isPresent()) {
          checkExpr(key.get(), scope, assigned, Set.of());
        }
        checkExpr(value, scope, assigned, Set.of());
        return Optional.of(assigned);
      }
      case Stmt.Assign(var targets, var value, _, _) -> {
        checkExpr(value, scope, assigned, Set.of());
        var out = new LinkedHashSet<>(assigned);
        for (var target : targets) {
          checkAndBindTarget(target, scope, out, Set.of());
        }
        return Optional.of(out);
      }
      case Stmt.AugAssign(var target, _, var value, _, _) -> {
        switch (target) {
          case Target.NameTarget(String id, var line, var column) ->
              requireAssigned(id, scope, assigned, line, column);
          case Target.SubscriptTarget _ -> checkTargetExprs(target, scope, assigned, Set.of());
          case Target.SequenceTarget _, Target.StarTarget _ ->
              throw new AssertionError("augassign sequence target");
        }
        checkExpr(value, scope, assigned, Set.of());
        var out = new LinkedHashSet<>(assigned);
        bindTarget(target, out);
        return Optional.of(out);
      }
      case Stmt.Del(var targets, _, _) -> {
        for (var target : targets) {
          checkExpr(target.value(), scope, assigned, Set.of());
          checkExpr(target.index(), scope, assigned, Set.of());
        }
        return Optional.of(assigned);
      }
      case Stmt.Return(var value, _, _) -> {
        checkExpr(value, scope, assigned, Set.of());
        return Optional.empty();
      }
      case Stmt.Yield(var value, _, _) -> {
        // a yield suspends the generator, it does not terminate the control flow
        checkExpr(value, scope, assigned, Set.of());
        return Optional.of(assigned);
      }
      case Stmt.Break(_, _) -> {
        if (loop == null) {
          throw new AssertionError("break outside loop should have been rejected by ASTBuilder");
        }
        loop.breakStates.add(new LinkedHashSet<>(assigned));
        return Optional.empty();
      }
      case Stmt.Continue(_, _) -> {
        return Optional.empty();
      }
      case Stmt.If(var test, var body, var orElse, _, _) -> {
        checkExpr(test, scope, assigned, Set.of());
        var thenResult = checkStmts(body.stmts(), scope, new LinkedHashSet<>(assigned), loop);
        var elseResult = checkStmts(orElse.stmts(), scope, new LinkedHashSet<>(assigned), loop);
        if (thenResult.isPresent() && elseResult.isPresent()) {
          var merged = new LinkedHashSet<>(thenResult.get());
          merged.retainAll(elseResult.get());
          return Optional.of(merged);
        }
        return thenResult.isPresent() ? thenResult : elseResult;
      }
      case Stmt.While(var test, var body, var orElse, _, _) -> {
        checkExpr(test, scope, assigned, Set.of());
        var bodyLoop = new FlowContext();
        checkStmts(body.stmts(), scope, new LinkedHashSet<>(assigned), bodyLoop);
        var elseResult = orElse.stmts().isEmpty()
            ? Optional.<Set<String>>of(new LinkedHashSet<>(assigned))
            : checkStmts(orElse.stmts(), scope, new LinkedHashSet<>(assigned), loop);
        return loopExit(elseResult, bodyLoop);
      }
      case Stmt.For(var target, var iter, var body, var orElse, _, _) -> {
        checkExpr(iter, scope, assigned, Set.of());
        var bodyLoop = new FlowContext();
        var bodyIn = new LinkedHashSet<>(assigned);
        checkAndBindTarget(target, scope, bodyIn, Set.of());
        checkStmts(body.stmts(), scope, bodyIn, bodyLoop);
        var elseResult = orElse.stmts().isEmpty()
            ? Optional.<Set<String>>of(new LinkedHashSet<>(assigned))
            : checkStmts(orElse.stmts(), scope, new LinkedHashSet<>(assigned), loop);
        return loopExit(elseResult, bodyLoop);
      }
      case Stmt.FunctionDef s -> {
        for (var parameter : s.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            checkExpr(defaultExpr.get(), scope, assigned, Set.of());
          }
        }
        checkCaptures(s, scope, assigned);
        // no recursion into the body: it is checked when `s` is itself called
        var out = new LinkedHashSet<>(assigned);
        out.add(s.name());
        return Optional.of(out);
      }
      case Stmt.Import(var items, _, _) -> {
        var out = new LinkedHashSet<>(assigned);
        for (var item : items) {
          out.add(item.boundName());
        }
        return Optional.of(out);
      }
      case Stmt.ImportFrom(_, var items, _, _) -> {
        var out = new LinkedHashSet<>(assigned);
        for (var item : items) {
          out.add(item.boundName());
        }
        return Optional.of(out);
      }
      case Stmt.Assert(var test, var message, _, _) -> {
        checkExpr(test, scope, assigned, Set.of());
        if (message.isPresent()) {
          checkExpr(message.get(), scope, new LinkedHashSet<>(assigned), Set.of());
        }
        return Optional.of(assigned);
      }
      case Stmt.Global _ -> {
        return Optional.of(assigned);  // a compile-time declaration, it completes normally
      }
      case Stmt.Raise(var exception, _, _) -> {
        checkExpr(exception, scope, assigned, Set.of());
        return Optional.empty();  // a raise completes abruptly
      }
      case Stmt.Try(var body, var handlers, var orElse, var finallyBody, _, _) -> {
        // normal completion of the protected body
        var bodyResult = checkStmts(body.stmts(), scope, new LinkedHashSet<>(assigned), loop);

        // the states of the normally completing paths; a handler input state starts from the
        // incoming state, because an exception can occur before any assignment of the body
        var paths = new ArrayList<Set<String>>();
        if (bodyResult.isPresent()) {
          if (orElse.isPresent()) {
            // the else block runs only after a normal completion of the protected body
            var elseResult = checkStmts(orElse.get().stmts(), scope, bodyResult.get(), loop);
            if (elseResult.isPresent()) {
              paths.add(elseResult.get());
            }
          } else {
            paths.add(bodyResult.get());
          }
        }
        for (var handler : handlers) {
          var handlerIn = new LinkedHashSet<>(assigned);
          var alias = handler.alias();
          if (alias.isPresent()) {
            handlerIn.add(alias.get());
          }
          var handlerResult = checkStmts(handler.body().stmts(), scope, handlerIn, loop);
          if (handlerResult.isPresent()) {
            var state = handlerResult.get();
            // the alias is deleted after its handler, so it is not assigned anymore
            if (alias.isPresent()) {
              state.remove(alias.get());
            }
            paths.add(state);
          }
        }
        var merged = merge(paths);

        // the finalizer also runs on the exceptional path, where only the incoming state is
        // guaranteed, so only its own assignments are added to the normal state
        if (finallyBody.isPresent()) {
          var finallyResult = checkStmts(finallyBody.get().stmts(), scope, new LinkedHashSet<>(assigned), null);
          if (finallyResult.isEmpty()) {
            return Optional.empty();  // a finalizer that never completes normally
          }
          if (merged != null) {
            merged.addAll(finallyResult.get());
          }
        }
        return merged == null ? Optional.empty() : Optional.of(merged);
      }
      case Stmt.With(var items, var body, _, _) -> {
        var out = new LinkedHashSet<>(assigned);
        for (var item : items) {
          checkExpr(item.contextExpr(), scope, out, Set.of());
          if (item.target().isPresent()) {
            checkAndBindTarget(item.target().get(), scope, out, Set.of());
          }
        }
        return checkStmts(body.stmts(), scope, out, loop);
      }
    }
  }

  /// The capture-at-definition validation shared by a `def` statement and a lambda expression:
  /// every local of `scope` captured by the nested function must be definitely assigned at the
  /// point where the function object is created.
  private static void checkCaptures(Stmt.FunctionDef def, FunctionScope scope, Set<String> assigned) {
    var child = scope.inner(def);
    for (var name : child.frees) {
      // Self-recursion: the def *is* the assignment that makes the name available.
      if (name.equals(def.name())) {
        continue;
      }
      // a capture from a comprehension resolves to the comprehension slot, the state of a
      // same-named local of the enclosing scope is irrelevant
      if (child.isComprehensionCapture(name)) {
        continue;
      }
      // an exception alias is deleted after its handler, so a nested function can not
      // capture it (a local variable of the nested function with the same name is not
      // a capture, it never reaches `frees`)
      if (scope.isAlias(name)) {
        throw new SemanticErrorException("exception alias '" + name
            + "' can not be captured by '" + def.name() + "'", def.line(), def.column());
      }
      if (scope.locals.contains(name) && !assigned.contains(name)) {
        throw new SemanticErrorException(
            "variable '" + name + "' is captured by '" + def.name()
                + "' but may be unassigned at the point of definition",
            def.line(), def.column());
      }
    }
  }

  /// The intersection of the normally completing paths of a statement, or null if no path
  /// completes normally.
  private static LinkedHashSet<String> merge(List<Set<String>> paths) {
    if (paths.isEmpty()) {
      return null;
    }
    var merged = new LinkedHashSet<>(paths.getFirst());
    for (var i = 1; i < paths.size(); i++) {
      merged.retainAll(paths.get(i));
    }
    return merged;
  }

  /// Post-state of a loop: `elseResult ∩ (∩ break-states)`.
  /// A break skips the else clause, so its state is a separate exit path.
  private static Optional<Set<String>> loopExit(Optional<Set<String>> elseResult, FlowContext bodyLoop) {
    Set<String> normalExit = elseResult.orElse(null);
    Set<String> breakExit = null;
    for (var bs : bodyLoop.breakStates) {
      if (breakExit == null) {
        breakExit = new LinkedHashSet<>(bs);
      } else {
        breakExit.retainAll(bs);
      }
    }
    if (normalExit == null && breakExit == null) {
      return Optional.empty();
    }
    if (breakExit == null) {
      return Optional.of(normalExit);
    }
    if (normalExit == null) {
      return Optional.of(breakExit);
    }
    var out = new LinkedHashSet<>(normalExit);
    out.retainAll(breakExit);
    return Optional.of(out);
  }

  /// Assignment semantics for one target: check any expressions the target reads
  /// (against the current state), then bind the name(s) it introduces. Processing
  /// targets left-to-right makes `x = x[0] = []` valid.
  private static void checkAndBindTarget(Target target, FunctionScope scope,
      Set<String> assigned, Set<String> bound) {
    switch (target) {
      case Target.NameTarget(var id, _, _) -> assigned.add(id);
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        checkExpr(value, scope, assigned, bound);
        checkExpr(index, scope, assigned, bound);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          checkAndBindTarget(element, scope, assigned, bound);
        }
      }
      case Target.StarTarget(var inner, _, _) -> checkAndBindTarget(inner, scope, assigned, bound);
    }
  }

  private static void bindTarget(Target target, Set<String> assigned) {
    switch (target) {
      case Target.NameTarget(var id, _, _) -> assigned.add(id);
      case Target.SubscriptTarget _ -> { }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          bindTarget(element, assigned);
        }
      }
      case Target.StarTarget(var inner, _, _) -> bindTarget(inner, assigned);
    }
  }

  private static void checkTargetExprs(Target target, FunctionScope scope,
      Set<String> assigned, Set<String> bound) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        checkExpr(value, scope, assigned, bound);
        checkExpr(index, scope, assigned, bound);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          checkTargetExprs(element, scope, assigned, bound);
        }
      }
      case Target.StarTarget(var inner, _, _) -> checkTargetExprs(inner, scope, assigned, bound);
    }
  }

  private static void checkExpr(Expr expr, FunctionScope scope, Set<String> assigned, Set<String> bound) {
    switch (expr) {
      case Expr.Name(var id, var line, var column) -> {
        if (!bound.contains(id) && scope.locals.contains(id) && !assigned.contains(id)) {
          throw new SemanticErrorException(
              "local variable '" + id + "' may be used before assignment", line, column);
        }
      }
      case Expr.Literal _, Expr.NoneLiteral _, Expr.EllipsisLiteral _ -> { }
      case Expr.BinOp(_, var left, var right, _, _) -> {
        checkExpr(left, scope, assigned, bound);
        checkExpr(right, scope, assigned, bound);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> checkExpr(operand, scope, assigned, bound);
      case Expr.Not(var operand, _, _) -> checkExpr(operand, scope, assigned, bound);
      case Expr.And(var left, var right, _, _) -> {
        checkExpr(left, scope, assigned, bound);
        checkExpr(right, scope, new LinkedHashSet<>(assigned), bound);
      }
      case Expr.Or(var left, var right, _, _) -> {
        checkExpr(left, scope, assigned, bound);
        checkExpr(right, scope, new LinkedHashSet<>(assigned), bound);
      }
      case Expr.NamedAssignment(var name, var value, _, _) -> {
        checkExpr(value, scope, assigned, bound);
        assigned.add(name);  // the binding is definite once the value is evaluated
      }
      case Expr.Yield(var value, _, _) -> {
        // a yield suspends the generator, it does not terminate the control flow
        checkExpr(value, scope, assigned, bound);
      }
      case Expr.Lambda(var function, _, _) -> {
        for (var parameter : function.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            checkExpr(defaultExpr.get(), scope, assigned, bound);  // enclosing scope
          }
        }
        // the captures are validated here, at the point where the function object is created;
        // the body is not checked as part of the enclosing flow, it is checked independently
        // when the lambda function is compiled
        checkCaptures(function, scope, assigned);
      }
      case Expr.GeneratorExpr(var function, var iterable, _, _) -> {
        // the outermost iterable is evaluated when the generator is created, in this scope
        checkExpr(iterable, scope, assigned, bound);
        // the captures of the synthetic generator function are validated at the point where
        // the generator is created; its body is checked independently, when it is compiled
        checkCaptures(function, scope, assigned);
      }
      case Expr.Compare(var first, _, var rest, _, _) -> {
        // the first two operands are always evaluated, but the following operands are only
        // evaluated if all the previous comparisons are true, so a walrus binding performed
        // by those operands is not definite afterward (bindings still cascade: the operand
        // of comparison i+1 can read the binding of the operand of comparison i)
        checkExpr(first, scope, assigned, bound);
        if (rest.isEmpty()) {
          return;
        }
        checkExpr(rest.getFirst(), scope, assigned, bound);
        var chainState = new LinkedHashSet<>(assigned);
        for (var i = 1; i < rest.size(); i++) {
          checkExpr(rest.get(i), scope, chainState, bound);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        checkExpr(test, scope, assigned, bound);
        var thenState = new LinkedHashSet<>(assigned);
        checkExpr(then, scope, thenState, bound);
        var elseState = new LinkedHashSet<>(assigned);
        checkExpr(orElse, scope, elseState, bound);
        // only the bindings performed by both branches are definite afterward
        var thenNew = new LinkedHashSet<>(thenState);
        thenNew.removeAll(assigned);
        var elseNew = new LinkedHashSet<>(elseState);
        elseNew.removeAll(assigned);
        thenNew.retainAll(elseNew);
        assigned.addAll(thenNew);
      }
      case Expr.Call(var func, var args, _, _) -> {
        checkExpr(func, scope, assigned, bound);
        for (var arg : args.positional()) {
          checkExpr(arg, scope, assigned, bound);
        }
        for (var arg : args.keywords()) {
          checkExpr(arg.value(), scope, assigned, bound);
        }
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        checkExpr(receiver, scope, assigned, bound);
        for (var arg : args.positional()) {
          checkExpr(arg, scope, assigned, bound);
        }
        for (var arg : args.keywords()) {
          checkExpr(arg.value(), scope, assigned, bound);
        }
      }
      case Expr.Attribute(var receiver, _, _, _) -> checkExpr(receiver, scope, assigned, bound);
      case Expr.Subscript(var value, var index, _, _) -> {
        checkExpr(value, scope, assigned, bound);
        checkExpr(index, scope, assigned, bound);
      }
      case Expr.Slice(var lower, var upper, var st, _, _) -> {
        checkExpr(lower, scope, assigned, bound);
        checkExpr(upper, scope, assigned, bound);
        checkExpr(st, scope, assigned, bound);
      }
      case Expr.ListDisplay(var elements, _, _) -> {
        for (var element : elements) {
          checkExpr(element, scope, assigned, bound);
        }
      }
      case Expr.TupleDisplay(var elements, _, _) -> {
        for (var element : elements) {
          checkExpr(element, scope, assigned, bound);
        }
      }
      case Expr.SetDisplay(var elements, _, _) -> {
        for (var element : elements) {
          checkExpr(element, scope, assigned, bound);
        }
      }
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          checkExpr(entry.key(), scope, assigned, bound);
          checkExpr(entry.value(), scope, assigned, bound);
        }
      }
      case Expr.JoinedString(var parts, _, _) -> checkFStringParts(parts, scope, assigned, bound);
      case Expr.Comprehension c -> checkComprehension(c, scope, assigned, bound);
    }
  }
  /// The comprehension body executes zero or more times. Keep body assignments visible within
  /// later clauses and the element, but do not make them definite after the comprehension.
  private static void checkComprehension(
      Expr.Comprehension comprehension, FunctionScope scope, Set<String> assigned, Set<String> bound) {
    var state = new LinkedHashSet<>(assigned);
    var inner = new HashSet<>(bound);  // grows clause by clause
    for (var clause : comprehension.clauses()) {
      checkExpr(clause.iterable(), scope, state, inner);
      checkTargetExprs(clause.target(), scope, state, inner);
      collectComprehensionTargetNames(clause.target(), inner);
      for (var filter : clause.filters()) {
        checkExpr(filter, scope, state, inner);
      }
    }
    var comprehensionKey = comprehension.key();
    if (comprehensionKey.isPresent()) {
      checkExpr(comprehensionKey.get(), scope, state, inner);
    }
    checkExpr(comprehension.element(), scope, state, inner);
  }


  private static void checkFStringParts(List<Expr.FStringPart> parts, FunctionScope scope,
      Set<String> assigned, Set<String> bound) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        checkExpr(expression, scope, assigned, bound);
        checkFStringParts(formatSpec, scope, assigned, bound);
      }
    }
  }

  private static void requireAssigned(String name, FunctionScope scope, Set<String> assigned, int line, int column) {
    if (scope.locals.contains(name) && !assigned.contains(name)) {
      throw new SemanticErrorException(
          "local variable '" + name + "' may be used before assignment", line, column);
    }
  }
}