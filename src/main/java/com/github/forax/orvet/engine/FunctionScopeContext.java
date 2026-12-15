package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.engine.ScopeAnalyzer.FunctionScope;

import java.util.IdentityHashMap;
import java.util.Objects;

/// Stores and retrieves the analysis scopes associated with function definitions.
public interface FunctionScopeContext {
  void registerScope(Stmt.FunctionDef def, FunctionScope scope);

  FunctionScope scopeOf(Stmt.FunctionDef def);

  /// Returns the scope for a function, resolving it if it is not registered yet.
  FunctionScope resolveScope(Stmt.FunctionDef def);

  /// A function-scope store for a single-threaded compilation pass.
  /// Unlike [com.github.forax.orvet.rt.ModuleContext], it deliberately performs no synchronization.
  static FunctionScopeContext create() {
    var scopes = new IdentityHashMap<Stmt.FunctionDef, FunctionScope>();
    return new FunctionScopeContext() {

      @Override
      public void registerScope(Stmt.FunctionDef def, FunctionScope scope) {
        Objects.requireNonNull(def);
        Objects.requireNonNull(scope);
        scopes.put(def, scope);
      }

      @Override
      public FunctionScope scopeOf(Stmt.FunctionDef def) {
        Objects.requireNonNull(def);
        var scope = scopes.get(def);
        if (scope == null) {
          throw new IllegalStateException("no scope for '" + def.name() + "': its enclosing function is not compiled");
        }
        return scope;
      }

      @Override
      public FunctionScope resolveScope(Stmt.FunctionDef def) {
        Objects.requireNonNull(def);
        var scope = scopes.get(def);
        if (scope == null) {
          scope = ScopeAnalyzer.resolveTopLevel(def);
          scopes.put(def, scope);
        }
        return scope;
      }
    };
  }
}
