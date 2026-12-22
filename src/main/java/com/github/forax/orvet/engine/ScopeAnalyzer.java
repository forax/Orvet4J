package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.ast.Target;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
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

  public record FunctionAnalysis(Set<String> locals, Set<String> freeVariables) {
    public FunctionAnalysis {
      locals = Collections.unmodifiableSet(new LinkedHashSet<>(locals));
      freeVariables = Collections.unmodifiableSet(new LinkedHashSet<>(freeVariables));
    }
  }

  // ---------------------------------------------------------------------
  // FunctionScope: result of passes 1-3 for one function
  // ---------------------------------------------------------------------

  /// A lexical scope participates in name lookup; it does not necessarily own a runtime
  /// environment or support closure capture.
  private sealed interface LexicalScope permits FunctionScope, ComprehensionScope {
    LexicalScope parent();
    boolean contains(String name);

    default LexicalScope resolve(String name) {
      if (contains(name)) {
        return this;
      }
      var parent = parent();
      return parent == null ? null : parent.resolve(name);
    }
  }

  /// Comprehension bindings are visible progressively while clauses are analyzed. The set is
  /// populated after each clause's iterable has been resolved.
  private record ComprehensionScope(LexicalScope parent, Set<String> names) implements LexicalScope {
    @Override
    public boolean contains(String name) {
      return names.contains(name);
    }
  }

  /// The result of passes 1, 2 and 3 for one function. It can only be obtained from
  /// [#resolveTopLevel(Stmt.FunctionDef)] or from [#inner(Stmt.FunctionDef)],
  /// so holding one guarantees that the resolution has been done.
  ///
  /// The module scope (only used by [#analyzeAll(Script)]) is a FunctionScope
  /// with a null function.
  public static final class FunctionScope implements LexicalScope {
    private final FunctionScope parent;       // null for a top-level function (and for the module scope)
    private final Stmt.FunctionDef function;  // null only for the module scope
    private final boolean hasNamedAssignment;
    private final boolean hasLambda;
    private final LinkedHashSet<String> locals ;
    private final LinkedHashSet<String> params;
    private final LinkedHashSet<String> frees;
    private final LinkedHashSet<String> aliases;
    private final LinkedHashSet<String> globals;
    private final LinkedHashMap<String, GlobalPosition> globalPositions;
    private final LinkedHashMap<String, Integer> assignmentCounts;
    private final LinkedHashSet<String> loopAssigned;
    private final ArrayList<FunctionScope> children;
    // identity based, FunctionDef is a record so two identical defs are equals()
    private final IdentityHashMap<Stmt.FunctionDef, FunctionScope> childByDef;
    private final ArrayDeque<ComprehensionScope> comprehensionScopes;

    private FunctionScope(FunctionScope parent, Stmt.FunctionDef function,
                          boolean hasNamedAssignment, boolean hasLambda) {
      this.parent = parent;
      this.function = function;
      this.hasNamedAssignment = hasNamedAssignment;
      this.hasLambda = hasLambda;
      this.locals = new LinkedHashSet<>();
      this.params = new LinkedHashSet<>();
      this.frees = new LinkedHashSet<>();
      this.aliases = new LinkedHashSet<>();
      this.globals = new LinkedHashSet<>();
      this.globalPositions = new LinkedHashMap<>();
      this.assignmentCounts = new LinkedHashMap<>();
      this.loopAssigned = new LinkedHashSet<>();
      this.children = new ArrayList<>();
      this.childByDef = new IdentityHashMap<>();
      this.comprehensionScopes = new ArrayDeque<>();
      super();
    }

    @Override
    public FunctionScope parent() {
      return parent;
    }

    @Override
    public boolean contains(String name) {
      return locals.contains(name);
    }

    private boolean isComprehensionLocal(String name) {
      return !comprehensionScopes.isEmpty()
          && comprehensionScopes.peek().resolve(name) instanceof ComprehensionScope;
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

    /** The names declared {@code global} in this function, empty if it declares none. */
    public Set<String> globals() {
      return Collections.unmodifiableSet(globals);
    }

    private void recordAssignment(String name, boolean inLoop) {
      assignmentCounts.merge(name, 1, Integer::sum);
      if (inLoop) {
        loopAssigned.add(name);
      }
    }

    /** The locals (parameters first) and the free variables of this function. */
    public FunctionAnalysis analysis() {
      return new FunctionAnalysis(locals, frees);
    }

    /** The scope of a function directly nested in this one; no analysis is run. */
    private FunctionScope inner(Stmt.FunctionDef def) {
      var child = childByDef.get(def);
      if (child == null) {
        throw new IllegalArgumentException(
            "'" + def.name() + "' is not directly nested in '" + functionName(this) + "'");
      }
      return child;
    }

    /** The function represented by this scope; the module scope has no function. */
    public Stmt.FunctionDef definition() {
      if (function == null) {
        throw new IllegalStateException("the module scope has no function definition");
      }
      return function;
    }

    /** The scopes of functions directly nested in this function. */
    public List<FunctionScope> children() {
      return List.copyOf(children);
    }

    Map<Stmt.FunctionDef, FunctionScope> childByDef() {
      return childByDef;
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
  public static FunctionScope resolveTopLevel(Stmt.FunctionDef function) {
    Objects.requireNonNull(function);
    var scope = collectFunction(function, /*parent=*/null);   // pass 1
    resolveStatements(function.body().stmts(), scope);                      // pass 2
    checkEffectivelyFinal(scope);                                           // pass 3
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
        script.hasNamedAssignment(), script.hasLambda());  // never escapes
    discoverGlobals(stmts, module);
    collectStatements(stmts, module, /*inLoop=*/false, /*finallyDepth=*/0);
    resolveStatements(stmts, module);
    checkEffectivelyFinal(module);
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

  // ---------------------------------------------------------------------
  // Pass 1: locals / params / assignment counts / scope tree
  // ---------------------------------------------------------------------

  private static FunctionScope collectFunction(Stmt.FunctionDef function, FunctionScope parent) {
    var scope = new FunctionScope(parent, function, function.hasNamedAssignment(), function.hasLambda());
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
        case Stmt.Assign _, Stmt.AugAssign _, Stmt.Assert _, Stmt.Break _, Stmt.Collect _,
             Stmt.Continue _, Stmt.Del _, Stmt.ExprStmt _, Stmt.FunctionDef _, Stmt.Import _,
             Stmt.Raise _, Stmt.Return _ -> { }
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
      case Stmt.Return(var value, _, _) -> {
        rejectTransferInFinally("'return'", finallyDepth, stmt);
        collectExprBindings(value, scope, inLoop);
      }
      case Stmt.Break _ -> rejectTransferInFinally("'break'", finallyDepth, stmt);
      case Stmt.Continue _ -> rejectTransferInFinally("'continue'", finallyDepth, stmt);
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
      case Stmt.Raise _ -> { }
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
    }
  }

  /// `return`, `break` and `continue` inside a `finally` block are rejected, even when the
  /// break or the continue would target a loop declared inside the finalizer; this is
  /// deliberately stricter than CPython 3.14, which only emits a SyntaxWarning.
  private static void rejectTransferInFinally(String construct, int finallyDepth, Stmt stmt) {
    if (finallyDepth > 0) {
      throw new SemanticErrorException(construct + " inside a 'finally' block", stmt.line(), stmt.column());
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
      case Target.SubscriptTarget _ -> { }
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
  private static void collectExprBindings(Expr expr, FunctionScope scope, boolean inLoop) {
    if (!scope.hasNamedAssignment && !scope.hasLambda) {
      return;
    }
    switch (expr) {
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
      case Expr.Lambda(var function, _, _) -> {
        for (var parameter : function.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            collectExprBindings(defaultExpr.get(), scope, inLoop);
          }
        }
        collectFunction(function, scope);
      }
      case Expr.Name _, Expr.Literal _, Expr.NoneLiteral _ -> { }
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
        key.ifPresent(k -> collectExprBindings(k, scope, /*inLoop=*/true));
        collectExprBindings(element, scope, /*inLoop=*/true);
      }
      case Expr.BlockExpr(var body, var result, _, _, _) -> {
        collectBlockExprBindings(body.stmts(), scope, inLoop);
        collectExprBindings(result, scope, /*inLoop=*/true);
      }
    }
  }

  /// Registers the bindings of the statements of a [Expr.BlockExpr] without registering the
  /// block's own targets: the generated names of a comprehension are backed by JVM local
  /// slots and never appear in [FunctionScope#locals].
  private static void collectBlockExprBindings(List<Stmt> stmts, FunctionScope scope, boolean inLoop) {
    for (var stmt : stmts) {
      switch (stmt) {
        case Stmt.Assign(_, var value, _, _) -> collectExprBindings(value, scope, inLoop);
        case Stmt.For(var target, var iter, var body, _, _, _) -> {
          collectExprBindings(iter, scope, inLoop);  // the iterable is evaluated once
          collectBlockExprTargetExprs(target, scope, /*inLoop=*/true);
          collectBlockExprBindings(body.stmts(), scope, /*inLoop=*/true);
        }
        case Stmt.If(var test, var body, var orElse, _, _) -> {
          collectExprBindings(test, scope, inLoop);
          collectBlockExprBindings(body.stmts(), scope, inLoop);
          collectBlockExprBindings(orElse.stmts(), scope, inLoop);
        }
        case Stmt.Collect(_, _, var key, var value, _, _) -> {
          if (key.isPresent()) {
            collectExprBindings(key.get(), scope, inLoop);
          }
          collectExprBindings(value, scope, inLoop);
        }
        case Stmt.ExprStmt(var expr, _, _) -> collectExprBindings(expr, scope, inLoop);
        default -> throw new AssertionError("unexpected statement in a block expression: " + stmt);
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

  private static void resolveStatements(List<Stmt> stmts, FunctionScope scope) {
    for (var stmt : stmts) {
      resolveStatement(stmt, scope);
    }
  }

  private static void resolveStatement(Stmt stmt, FunctionScope scope) {
    switch (stmt) {
      case Stmt.ExprStmt(var expr, _, _) -> resolveExpr(expr, scope);
      case Stmt.Collect(_, _, var key, var value, _, _) -> {
        if (key.isPresent()) {
          resolveExpr(key.get(), scope);
        }
        resolveExpr(value, scope);
      }
      case Stmt.Assign(var targets, var value, _, _) -> {
        for (var target : targets) {
          resolveTargetExprs(target, scope);
        }
        resolveExpr(value, scope);
      }
      case Stmt.AugAssign(var target, _, var value, _, _) -> {
        resolveTargetExprs(target, scope);
        resolveExpr(value, scope);
      }
      case Stmt.Del(var targets, _, _) -> {
        for (var target : targets) {
          resolveExpr(target.value(), scope);
          resolveExpr(target.index(), scope);
        }
      }
      case Stmt.Return(var value, _, _) -> resolveExpr(value, scope);
      case Stmt.Break _, Stmt.Continue _ -> { }
      case Stmt.If(var test, var body, var orElse, _, _) -> {
        resolveExpr(test, scope);
        resolveStatements(body.stmts(), scope);
        resolveStatements(orElse.stmts(), scope);
      }
      case Stmt.While(var test, var body, var orElse, _, _) -> {
        resolveExpr(test, scope);
        resolveStatements(body.stmts(), scope);
        resolveStatements(orElse.stmts(), scope);
      }
      case Stmt.For(var target, var iter, var body, var orElse, _, _) -> {
        resolveTargetExprs(target, scope);
        resolveExpr(iter, scope);
        resolveStatements(body.stmts(), scope);
        resolveStatements(orElse.stmts(), scope);
      }
      case Stmt.FunctionDef def -> {
        for (var parameter : def.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            resolveExpr(defaultExpr.get(), scope);  // enclosing scope
          }
        }
        resolveStatements(def.body().stmts(), scope.inner(def));
      }
      case Stmt.Assert(var test, var message, _, _) -> {
        resolveExpr(test, scope);
        if (message.isPresent()) {
          resolveExpr(message.get(), scope);
        }
      }
      case Stmt.Import _ -> { }  // an import binds a name, it evaluates no expression
      case Stmt.Global _ -> { }  // a compile-time declaration, it reads no name
      case Stmt.Raise(var exception, _, _) -> resolveExpr(exception, scope);
      case Stmt.Try(var body, var handlers, var orElse, var finallyBody, _, _) -> {
        // the exception type names are compiler metadata, they resolve no variable
        resolveStatements(body.stmts(), scope);
        for (var handler : handlers) {
          resolveStatements(handler.body().stmts(), scope);
        }
        if (orElse.isPresent()) {
          resolveStatements(orElse.get().stmts(), scope);
        }
        if (finallyBody.isPresent()) {
          resolveStatements(finallyBody.get().stmts(), scope);
        }
      }
    }
  }

  private static void resolveTargetExprs(Target target, FunctionScope scope) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        resolveExpr(value, scope);
        resolveExpr(index, scope);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          resolveTargetExprs(element, scope);
        }
      }
      case Target.StarTarget(var inner, _, _) -> resolveTargetExprs(inner, scope);
    }
  }
  private static void resolveComprehension(Expr.Comprehension comprehension, FunctionScope scope) {
    var parent = scope.comprehensionScopes.isEmpty()
        ? scope : scope.comprehensionScopes.peek();
    var names = new LinkedHashSet<String>();
    var lexicalScope = new ComprehensionScope(parent, names);
    scope.comprehensionScopes.push(lexicalScope);
    try {
      for (var clause : comprehension.clauses()) {
        resolveExpr(clause.iterable(), scope);
        resolveTargetExprs(clause.target(), scope);
        collectComprehensionTargetNames(clause.target(), names);
        for (var filter : clause.filters()) {
          resolveExpr(filter, scope);
        }
      }
      comprehension.key().ifPresent(key -> resolveExpr(key, scope));
      resolveExpr(comprehension.element(), scope);
    } finally {
      scope.comprehensionScopes.pop();
    }
  }

  private static void collectComprehensionTargetNames(Target target, Set<String> names) {
    switch (target) {
      case Target.NameTarget t -> names.add(t.id());
      case Target.SequenceTarget t -> t.elements().forEach(element -> collectComprehensionTargetNames(element, names));
      case Target.StarTarget t -> collectComprehensionTargetNames(t.target(), names);
      case Target.SubscriptTarget _ -> { }
    }
  }


  private static void resolveExpr(Expr expr, FunctionScope scope) {
    switch (expr) {
      case Expr.Name(var id, var line, var column) -> resolveName(id, line, column, scope);
      case Expr.Literal _, Expr.NoneLiteral _ -> { }
      case Expr.BinOp(_, var l, var r, _, _) -> {
        resolveExpr(l, scope);
        resolveExpr(r, scope);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> resolveExpr(operand, scope);
      case Expr.Not(var operand, _, _) -> resolveExpr(operand, scope);
      case Expr.And(var left, var right, _, _) -> {
        resolveExpr(left, scope);
        resolveExpr(right, scope);
      }
      case Expr.Or(var left, var right, _, _) -> {
        resolveExpr(left, scope);
        resolveExpr(right, scope);
      }
      case Expr.NamedAssignment(_, var value, _, _) -> resolveExpr(value, scope);
      case Expr.Lambda(var function, _, _) -> {
        for (var parameter : function.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            resolveExpr(defaultExpr.get(), scope);  // enclosing scope
          }
        }
        resolveStatements(function.body().stmts(), scope.inner(function));
      }
      case Expr.Compare(var first, _, var rest, _, _) -> {
        resolveExpr(first, scope);
        for (var restItem : rest) {
          resolveExpr(restItem, scope);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        resolveExpr(test, scope);
        resolveExpr(then, scope);
        resolveExpr(orElse, scope);
      }
      case Expr.Call(var func, var args, _, _) -> {
        resolveExpr(func, scope);
        for (var arg : args.positional()) {
          resolveExpr(arg, scope);
        }
        for (var arg : args.keywords()) {
          resolveExpr(arg.value(), scope);
        }
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        resolveExpr(receiver, scope);
        for (var arg : args.positional()) {
          resolveExpr(arg, scope);
        }
        for (var arg : args.keywords()) {
          resolveExpr(arg.value(), scope);
        }
      }
      case Expr.Attribute(var receiver, _, _, _) -> resolveExpr(receiver, scope);
      case Expr.Subscript(var value, var index, _, _) -> {
        resolveExpr(value, scope);
        resolveExpr(index, scope);
      }
      case Expr.Slice(var lower, var upper, var step, _, _) -> {
        resolveExpr(lower, scope);
        resolveExpr(upper, scope);
        resolveExpr(step, scope);
      }
      case Expr.ListDisplay(var elements, _, _) -> {
        for (var element : elements) {
          resolveExpr(element, scope);
        }
      }
      case Expr.TupleDisplay(var elements, _, _) -> {
        for (var element : elements) {
          resolveExpr(element, scope);
        }
      }
      case Expr.SetDisplay(var elements, _, _) -> {
        for (var element : elements) {
          resolveExpr(element, scope);
        }
      }
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          resolveExpr(entry.key(), scope);
          resolveExpr(entry.value(), scope);
        }
      }
      case Expr.JoinedString(var parts, _, _) -> resolveFStringParts(parts, scope);
      case Expr.Comprehension c -> resolveComprehension(c, scope);
      case Expr.BlockExpr(var body, var result, _, _, _) -> {
        resolveStatements(body.stmts(), scope);  // the generated names resolve as non-locals
        resolveExpr(result, scope);
      }
    }
  }

  private static void resolveFStringParts(List<Expr.FStringPart> parts, FunctionScope scope) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        resolveExpr(expression, scope);
        resolveFStringParts(formatSpec, scope);
      }
    }
  }

  private static void resolveName(String name, int line, int column, FunctionScope scope) {
    // A comprehension binding shadows function locals and globals, but is not a function local
    // and must not become a free variable.
    if (scope.isComprehensionLocal(name)) return;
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
  // Pass 3: effectively-final check
  // ---------------------------------------------------------------------

  private static void checkEffectivelyFinal(FunctionScope scope) {
    if (scope.function != null) {  // optimization: module variables are globals
      for (var name : scope.locals) {
        var capturing = findCapturingChild(scope, name);
        if (capturing == null) {
          continue;
        }
        var count = scope.assignmentCounts.getOrDefault(name, 0);
        var allowed = scope.params.contains(name) ? 0 : 1;
        if (count > allowed) {
          var msg = scope.params.contains(name)
              ? "parameter '" + name + "' is captured by '" + capturing.function.name()
              + "' but reassigned in '" + functionName(scope) + "'"
              : "local variable '" + name + "' is captured by '" + capturing.function.name()
              + "' but assigned " + count + " times (at most " + allowed + " allowed)";
          throw new SemanticErrorException(msg, capturing.function.line(), capturing.function.column());
        }
        if (scope.loopAssigned.contains(name)) {
          throw new SemanticErrorException(
              "variable '" + name + "' is captured by '" + capturing.function.name()
                  + "' but assigned inside a loop in '" + functionName(scope) + "'",
              capturing.function.line(), capturing.function.column());
        }
      }
    }
    for (var child : scope.children) {
      checkEffectivelyFinal(child);
    }
  }

  private static FunctionScope findCapturingChild(FunctionScope scope, String name) {
    for (var child : scope.children) {
      if (child.frees.contains(name)) {
        return child;
      }
    }
    return null;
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
        checkExpr(expr, scope, assigned);
        return Optional.of(assigned);
      }
      case Stmt.Collect(_, _, var key, var value, _, _) -> {
        if (key.isPresent()) {
          checkExpr(key.get(), scope, assigned);
        }
        checkExpr(value, scope, assigned);
        return Optional.of(assigned);
      }
      case Stmt.Assign(var targets, var value, _, _) -> {
        checkExpr(value, scope, assigned);
        var out = new LinkedHashSet<>(assigned);
        for (var target : targets) {
          checkAndBindTarget(target, scope, out);
        }
        return Optional.of(out);
      }
      case Stmt.AugAssign(var target, _, var value, _, _) -> {
        switch (target) {
          case Target.NameTarget(String id, var line, var column) ->
              requireAssigned(id, scope, assigned, line, column);
          case Target.SubscriptTarget _ -> checkTargetExprs(target, scope, assigned);
          case Target.SequenceTarget _, Target.StarTarget _ ->
              throw new AssertionError("augassign sequence target");
        }
        checkExpr(value, scope, assigned);
        var out = new LinkedHashSet<>(assigned);
        bindTarget(target, out);
        return Optional.of(out);
      }
      case Stmt.Del(var targets, _, _) -> {
        for (var target : targets) {
          checkExpr(target.value(), scope, assigned);
          checkExpr(target.index(), scope, assigned);
        }
        return Optional.of(assigned);
      }
      case Stmt.Return(var value, _, _) -> {
        checkExpr(value, scope, assigned);
        return Optional.empty();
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
        checkExpr(test, scope, assigned);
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
        checkExpr(test, scope, assigned);
        var bodyLoop = new FlowContext();
        checkStmts(body.stmts(), scope, new LinkedHashSet<>(assigned), bodyLoop);
        var elseResult = orElse.stmts().isEmpty()
            ? Optional.<Set<String>>of(new LinkedHashSet<>(assigned))
            : checkStmts(orElse.stmts(), scope, new LinkedHashSet<>(assigned), loop);
        return loopExit(elseResult, bodyLoop);
      }
      case Stmt.For(var target, var iter, var body, var orElse, _, _) -> {
        checkExpr(iter, scope, assigned);
        var bodyLoop = new FlowContext();
        var bodyIn = new LinkedHashSet<>(assigned);
        checkAndBindTarget(target, scope, bodyIn);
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
            checkExpr(defaultExpr.get(), scope, assigned);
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
      case Stmt.Assert(var test, var message, _, _) -> {
        checkExpr(test, scope, assigned);
        if (message.isPresent()) {
          checkExpr(message.get(), scope, assigned);
        }
        return Optional.of(assigned);
      }
      case Stmt.Global _ -> {
        return Optional.of(assigned);  // a compile-time declaration, it completes normally
      }
      case Stmt.Raise(var exception, _, _) -> {
        checkExpr(exception, scope, assigned);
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
        if (merged != null && finallyBody.isPresent()) {
          var finallyResult = checkStmts(finallyBody.get().stmts(), scope, new LinkedHashSet<>(assigned), null);
          if (finallyResult.isEmpty()) {
            return Optional.empty();  // a finalizer that never completes normally
          }
          merged.addAll(finallyResult.get());
        }
        return merged == null ? Optional.empty() : Optional.of(merged);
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
  private static void checkAndBindTarget(Target target, FunctionScope scope, Set<String> assigned) {
    switch (target) {
      case Target.NameTarget(var id, _, _) -> assigned.add(id);
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        checkExpr(value, scope, assigned);
        checkExpr(index, scope, assigned);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          checkAndBindTarget(element, scope, assigned);
        }
      }
      case Target.StarTarget(var inner, _, _) -> checkAndBindTarget(inner, scope, assigned);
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

  private static void checkTargetExprs(Target target, FunctionScope scope, Set<String> assigned) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        checkExpr(value, scope, assigned);
        checkExpr(index, scope, assigned);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          checkTargetExprs(element, scope, assigned);
        }
      }
      case Target.StarTarget(var inner, _, _) -> checkTargetExprs(inner, scope, assigned);
    }
  }

  private static void checkExpr(Expr expr, FunctionScope scope, Set<String> assigned) {
    switch (expr) {
      case Expr.Name(var id, var line, var column) -> {
        if (!scope.isComprehensionLocal(id) && scope.locals.contains(id) && !assigned.contains(id)) {
          throw new SemanticErrorException(
              "local variable '" + id + "' may be used before assignment", line, column);
        }
      }
      case Expr.Literal _, Expr.NoneLiteral _ -> { }
      case Expr.BinOp(_, var left, var right, _, _) -> {
        checkExpr(left, scope, assigned);
        checkExpr(right, scope, assigned);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> checkExpr(operand, scope, assigned);
      case Expr.Not(var operand, _, _) -> checkExpr(operand, scope, assigned);
      case Expr.And(var left, var right, _, _) -> {
        checkExpr(left, scope, assigned);
        checkExpr(right, scope, new LinkedHashSet<>(assigned));
      }
      case Expr.Or(var left, var right, _, _) -> {
        checkExpr(left, scope, assigned);
        checkExpr(right, scope, new LinkedHashSet<>(assigned));
      }
      case Expr.NamedAssignment(var name, var value, _, _) -> {
        checkExpr(value, scope, assigned);
        assigned.add(name);  // the binding is definite once the value is evaluated
      }
      case Expr.Lambda(var function, _, _) -> {
        for (var parameter : function.parameters()) {
          var defaultExpr = parameter.defaultExpr();
          if (defaultExpr.isPresent()) {
            checkExpr(defaultExpr.get(), scope, assigned);  // enclosing scope
          }
        }
        // the captures are validated here, at the point where the function object is created;
        // the body is not checked as part of the enclosing flow, it is checked independently
        // when the lambda function is compiled
        checkCaptures(function, scope, assigned);
      }
      case Expr.Compare(var first, _, var rest, _, _) -> {
        checkExpr(first, scope, assigned);
        for (var restItem : rest) {
          checkExpr(restItem, scope, assigned);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        checkExpr(test, scope, assigned);
        var thenState = new LinkedHashSet<>(assigned);
        checkExpr(then, scope, thenState);
        var elseState = new LinkedHashSet<>(assigned);
        checkExpr(orElse, scope, elseState);
        // only the bindings performed by both branches are definite afterward
        var thenNew = new LinkedHashSet<>(thenState);
        thenNew.removeAll(assigned);
        var elseNew = new LinkedHashSet<>(elseState);
        elseNew.removeAll(assigned);
        thenNew.retainAll(elseNew);
        assigned.addAll(thenNew);
      }
      case Expr.Call(var func, var args, _, _) -> {
        checkExpr(func, scope, assigned);
        for (var arg : args.positional()) {
          checkExpr(arg, scope, assigned);
        }
        for (var arg : args.keywords()) {
          checkExpr(arg.value(), scope, assigned);
        }
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        checkExpr(receiver, scope, assigned);
        for (var arg : args.positional()) {
          checkExpr(arg, scope, assigned);
        }
        for (var arg : args.keywords()) {
          checkExpr(arg.value(), scope, assigned);
        }
      }
      case Expr.Attribute(var receiver, _, _, _) -> checkExpr(receiver, scope, assigned);
      case Expr.Subscript(var value, var index, _, _) -> {
        checkExpr(value, scope, assigned);
        checkExpr(index, scope, assigned);
      }
      case Expr.Slice(var lower, var upper, var st, _, _) -> {
        checkExpr(lower, scope, assigned);
        checkExpr(upper, scope, assigned);
        checkExpr(st, scope, assigned);
      }
      case Expr.ListDisplay(var elements, _, _) -> {
        for (var element : elements) {
          checkExpr(element, scope, assigned);
        }
      }
      case Expr.TupleDisplay(var elements, _, _) -> {
        for (var element : elements) {
          checkExpr(element, scope, assigned);
        }
      }
      case Expr.SetDisplay(var elements, _, _) -> {
        for (var element : elements) {
          checkExpr(element, scope, assigned);
        }
      }
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          checkExpr(entry.key(), scope, assigned);
          checkExpr(entry.value(), scope, assigned);
        }
      }
      case Expr.JoinedString(var parts, _, _) -> checkFStringParts(parts, scope, assigned);
      case Expr.Comprehension c -> checkComprehension(c, scope, assigned);
      case Expr.BlockExpr(var body, var result, var locals, _, _) -> {
        // the post-state of the loop body is the entry state intersected with the break
        // states, so a walrus assigned by the comprehension is not definite afterwards,
        // while everything assigned before it still is; the body always completes normally
        var state = checkStmts(body.stmts(), scope, new LinkedHashSet<>(assigned), /*loop=*/null)
            .orElseThrow();  // a block expression always completes normally
        for (var local : locals) {
          state.remove(local);  // the block's own names never escape
        }
        assigned.addAll(state);
        checkExpr(result, scope, assigned);
      }
    }
  }
  /// The comprehension body executes zero or more times. Keep body assignments visible within
  /// later clauses and the element, but do not make them definite after the comprehension.
  private static void checkComprehension(
      Expr.Comprehension comprehension, FunctionScope scope, Set<String> assigned) {
    var state = new LinkedHashSet<>(assigned);
    var parent = scope.comprehensionScopes.isEmpty()
        ? scope : scope.comprehensionScopes.peek();
    var names = new LinkedHashSet<String>();
    scope.comprehensionScopes.push(new ComprehensionScope(parent, names));
    try {
      for (var clause : comprehension.clauses()) {
        checkExpr(clause.iterable(), scope, state);
        checkTargetExprs(clause.target(), scope, state);
        collectComprehensionTargetNames(clause.target(), names);
        for (var filter : clause.filters()) {
          checkExpr(filter, scope, state);
        }
      }
      comprehension.key().ifPresent(key -> checkExpr(key, scope, state));
      checkExpr(comprehension.element(), scope, state);
    } finally {
      scope.comprehensionScopes.pop();
    }
  }


  private static void checkFStringParts(List<Expr.FStringPart> parts, FunctionScope scope, Set<String> assigned) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        checkExpr(expression, scope, assigned);
        checkFStringParts(formatSpec, scope, assigned);
      }
    }
  }

  private static void requireAssigned(
      String name, FunctionScope scope, Set<String> assigned, int line, int column) {
    if (scope.locals.contains(name) && !assigned.contains(name)) {
      throw new SemanticErrorException(
          "local variable '" + name + "' may be used before assignment", line, column);
    }
  }
}