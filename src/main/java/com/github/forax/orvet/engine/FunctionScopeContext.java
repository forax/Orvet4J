package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.engine.ScopeAnalyzer.ComprehensionScope;
import com.github.forax.orvet.engine.ScopeAnalyzer.FunctionScope;

import java.util.IdentityHashMap;
import java.util.Objects;

/// Stores and retrieves the analysis scopes associated with function definitions, and the
/// comprehension scopes produced by the scope analysis.
public interface FunctionScopeContext {
  void registerScope(Stmt.FunctionDef def, FunctionScope scope);

  FunctionScope scopeOf(Stmt.FunctionDef def);

  /// Returns the scope for a function, resolving it if it is not registered yet.
  FunctionScope resolveScope(Stmt.FunctionDef def);

  /// Registers the analysis scope of a `comprehension`.
  void registerComprehensionScope(Expr.Comprehension comprehension, ComprehensionScope scope);

  /// Returns the analysis scope of a `comprehension`.
  ComprehensionScope comprehensionScope(Expr.Comprehension comprehension);

  /// A function-scope store for a single-threaded compilation pass.
  /// Unlike [com.github.forax.orvet.rt.ModuleContext], it deliberately performs no synchronization.
  static FunctionScopeContext create() {
    var scopes = new IdentityHashMap<Stmt.FunctionDef, FunctionScope>();
    var comprehensionScopes = new IdentityHashMap<Expr.Comprehension, ComprehensionScope>();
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
          scope = ScopeAnalyzer.resolveTopLevel(def, this);
          scopes.put(def, scope);
        }
        return scope;
      }

      @Override
      public void registerComprehensionScope(Expr.Comprehension comprehension, ComprehensionScope scope) {
        Objects.requireNonNull(comprehension);
        Objects.requireNonNull(scope);
        comprehensionScopes.put(comprehension, scope);
      }

      @Override
      public ComprehensionScope comprehensionScope(Expr.Comprehension comprehension) {
        Objects.requireNonNull(comprehension);
        var scope = comprehensionScopes.get(comprehension);
        if (scope == null) {
          throw new IllegalStateException("this comprehension was not analyzed by the scope analyzer");
        }
        return scope;
      }
    };
  }
}
