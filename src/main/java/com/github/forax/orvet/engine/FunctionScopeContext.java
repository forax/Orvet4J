package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.engine.ScopeAnalyzer.FunctionScope;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/// Stores and retrieves the analysis scopes associated with function definitions, and the
/// comprehension capture metadata produced by the scope analysis.
public interface FunctionScopeContext {
  void registerScope(Stmt.FunctionDef def, FunctionScope scope);

  FunctionScope scopeOf(Stmt.FunctionDef def);

  /// Returns the scope for a function, resolving it if it is not registered yet.
  FunctionScope resolveScope(Stmt.FunctionDef def);

  /// Registers the target names of {@code comprehension} whose bindings are captured by nested
  /// functions; the emitter stores each captured target in one [com.github.forax.orvet.rt.PyCell]
  /// per comprehension evaluation. The metadata is keyed on the identity of the comprehension
  /// node, two structurally equal comprehensions are two distinct evaluations.
  /// The scope analyzer is the only producer of this metadata.
  default void registerComprehensionCellNames(Expr.Comprehension comprehension, Set<String> names) {
    Objects.requireNonNull(comprehension);
    Objects.requireNonNull(names);
  }

  /// The target names of {@code comprehension} captured by nested functions, empty if no target
  /// is captured. The returned set is immutable.
  default Set<String> comprehensionCellNames(Expr.Comprehension comprehension) {
    Objects.requireNonNull(comprehension);
    return Set.of();
  }

  /// A function-scope store for a single-threaded compilation pass.
  /// Unlike [com.github.forax.orvet.rt.ModuleContext], it deliberately performs no synchronization.
  static FunctionScopeContext create() {
    var scopes = new IdentityHashMap<Stmt.FunctionDef, FunctionScope>();
    var comprehensionCellNames = new IdentityHashMap<Expr.Comprehension, Set<String>>();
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
      public void registerComprehensionCellNames(Expr.Comprehension comprehension, Set<String> names) {
        Objects.requireNonNull(comprehension);
        Objects.requireNonNull(names);
        comprehensionCellNames.merge(comprehension, Set.copyOf(names), (existing, registered) -> {
          var merged = new LinkedHashSet<String>(existing);
          merged.addAll(registered);
          return Collections.unmodifiableSet(merged);
        });
      }

      @Override
      public Set<String> comprehensionCellNames(Expr.Comprehension comprehension) {
        Objects.requireNonNull(comprehension);
        var names = comprehensionCellNames.get(comprehension);
        return names == null ? Set.of() : names;
      }
    };
  }
}
