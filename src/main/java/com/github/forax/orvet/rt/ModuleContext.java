package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.engine.FunctionScopeContext;
import com.github.forax.orvet.engine.ScopeAnalyzer;
import com.github.forax.orvet.engine.ScopeAnalyzer.FunctionScope;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/// Everything a module owns: global cells, builtins, the registered functions and their compiled bodies.
public final class ModuleContext
    implements PyFunction.CodeContext, FunctionScopeContext {

  // can only be get()/put() under a synchronized
  private final IdentityHashMap<Stmt.FunctionDef, FunctionScope> scopes;

  // can only be get()/put() under a synchronized
  private final IdentityHashMap<Expr.Comprehension, Set<String>> comprehensionCellNames;

  private final ConcurrentHashMap<String, GlobalSupport.GlobalCell> globals;

  public ModuleContext() {
    scopes = new IdentityHashMap<>();
    comprehensionCellNames = new IdentityHashMap<>();
    globals = new ConcurrentHashMap<>();
    super();
  }

  // ---- globals

  GlobalSupport.GlobalCell cell(String name) {
    return globals.computeIfAbsent(name,
        n -> new GlobalSupport.GlobalCell(n, Builtins.BUILTINS.get(n)));
  }

  public Object getGlobal(String name) {
    Objects.requireNonNull(name);
    return cell(name).get();
  }
  public void setGlobal(String name, Object value) {
    Objects.requireNonNull(name);
    Objects.requireNonNull(value);
    cell(name).set(value);
  }

  // ---- functions

  /// Scopes of nested functions are registered while their enclosing function is compiled.
  public void registerScope(Stmt.FunctionDef def, FunctionScope scope) {
    Objects.requireNonNull(def);
    Objects.requireNonNull(scope);
    synchronized (scopes) {
      scopes.put(def, scope);
    }
  }

  public FunctionScope scopeOf(Stmt.FunctionDef def) {
    FunctionScope scope;
    synchronized (scopes) {
      scope = scopes.get(def);
    }
    if (scope == null) {
      throw new IllegalStateException("no scope for '" + def.name() + "': its enclosing function is not compiled");
    }
    return scope;
  }

  /// The scope of a function, resolving it now if it is a module-level function.
  @Override
  public FunctionScope resolveScope(Stmt.FunctionDef def) {
    synchronized (scopes) {
      var scope = scopes.get(def);
      if (scope == null) {
        scope = ScopeAnalyzer.resolveTopLevel(def, this);  // passes 1-3 for the function and everything nested in it
        scopes.put(def, scope);
      }
      return scope;
    }
  }

  /// The capture metadata is produced by the scope analysis and read by the bytecode emitter.
  @Override
  public void registerComprehensionCellNames(Expr.Comprehension comprehension, Set<String> names) {
    Objects.requireNonNull(comprehension);
    Objects.requireNonNull(names);
    synchronized (comprehensionCellNames) {
      comprehensionCellNames.computeIfAbsent(comprehension, _ -> new LinkedHashSet<>()).addAll(names);
    }
  }

  @Override
  public Set<String> comprehensionCellNames(Expr.Comprehension comprehension) {
    Objects.requireNonNull(comprehension);
    synchronized (comprehensionCellNames) {
      var names = comprehensionCellNames.get(comprehension);
      return names == null ? Set.of() : Collections.unmodifiableSet(names);
    }
  }
}