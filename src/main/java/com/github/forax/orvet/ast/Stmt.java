package com.github.forax.orvet.ast;

import java.util.List;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

public sealed interface Stmt {

  record ExprStmt(Expr expr, int line, int column) implements Stmt {
    public ExprStmt {
      requireNonNull(expr);
    }
  }

  /// `t1 = t2 = value`: the value is evaluated once, then assigned to the targets left to right.
  record Assign(List<Target> targets, Expr value, int line, int column) implements Stmt {
    public Assign {
      targets = List.copyOf(targets);
      requireNonNull(value);
      if (targets.isEmpty()) {
        throw new IllegalArgumentException("no target");
      }
    }
  }

  /// The target is a name or a subscript.
  record AugAssign(Target target, Expr.BinaryOperator op, Expr value, int line, int column)
      implements Stmt {
    public AugAssign {
      requireNonNull(target);
      requireNonNull(op);
      requireNonNull(value);
      if (target instanceof Target.SequenceTarget) {
        throw new IllegalArgumentException("a sequence can not be an augmented assignment target");
      }
      if (target instanceof Target.StarTarget) {
        throw new IllegalArgumentException("a starred target can not be an augmented assignment target");
      }
    }
  }

  record Del(List<Target.SubscriptTarget> targets, int line, int column) implements Stmt {
    public Del {
      targets = List.copyOf(targets);
    }
  }

  /// A bare `return` carries a {@link Expr.NoneLiteral}.
  record Return(Expr value, int line, int column) implements Stmt {
    public Return {
      requireNonNull(value);
    }
  }

  record Break(int line, int column) implements Stmt {}

  record Continue(int line, int column) implements Stmt {}

  record Raise(Expr exception, int line, int column) implements Stmt {
    public Raise {
      requireNonNull(exception);
    }
  }

  record Assert(Expr test, Optional<Expr> message, int line, int column) implements Stmt {
    public Assert {
      requireNonNull(test);
      requireNonNull(message);
    }
  }

  /** {@code elif} is a nested {@link If} alone in {@code orElse}. */
  record If(Expr test, Block body, Block orElse, int line, int column) implements Stmt {
    public If {
      requireNonNull(test);
      requireNonNull(body);
      requireNonNull(orElse);
    }
  }

  record While(Expr test, Block body, Block orElse, int line, int column) implements Stmt {
    public While {
      requireNonNull(test);
      requireNonNull(body);
      requireNonNull(orElse);
    }
  }

  record For(Target target, Expr iter, Block body, Block orElse, int line, int column)
      implements Stmt {
    public For {
      requireNonNull(target);
      requireNonNull(iter);
      requireNonNull(body);
      requireNonNull(orElse);
    }
  }

  /// One `except` clause of a [Try].
  ///
  /// An empty `names` list is a bare `except`; more than one name is
  /// either an exception tuple or anunparenthesized list.
  /// The names are statically recognized builtin exception names.
  /// `alias` is the optional exception alias `except ... as alias`).
  record ExceptHandler(List<Expr.Name> names, Optional<String> alias, Block body,
      int line, int column
  ) {
    public ExceptHandler {
      names = List.copyOf(names);
      requireNonNull(alias);
      requireNonNull(body);
    }
  }

  record Try(Block body, List<ExceptHandler> handlers, Optional<Block> orElse, Optional<Block> finallyBody,
      int line, int column
  ) implements Stmt {
    public Try {
      requireNonNull(body);
      handlers = List.copyOf(handlers);
      requireNonNull(orElse);
      requireNonNull(finallyBody);
    }
  }

  record WithItem(Expr contextExpr, Optional<Target> target, int line, int column) {
    public WithItem {
      requireNonNull(contextExpr);
      requireNonNull(target);
    }
  }

  record With(List<WithItem> items, Block body, int line, int column) implements Stmt {
    public With {
      items = List.copyOf(items);
      if (items.isEmpty()) {
        throw new IllegalArgumentException("no with item");
      }
      requireNonNull(body);
    }
  }

  /// @param parameters contains every declared parameter in order, including the positional-only
  /// ones (a prefix of the list) and the keyword-only ones (a suffix of the list),
  /// so it matches the parameter slots of the compiled body.
  ///
  /// @param positionalOnlyCount is the number of parameters declared before an optional `/`
  /// marker; they can only be passed by position.
  /// @param keywordOnlyCount is the number of parameters declared after an optional bare `*` marker or after a `*rest`
  /// parameter; they can only be passed by keyword.
  ///
  /// @param hasNamedAssignment is true if an [Expr.NamedAssignment] is used by this function.
  /// @param hasLambda is true if an [Expr.Lambda] is used by this function.
  /// @param hasGeneratorExpr is true if an [Expr.GeneratorExpr] is used by this function.
  /// @param hasGlobalDeclaration is true if a [Global] statement is used by this function.
  /// @param hasYield is true if the function is a generator function.
  record FunctionDef(String name, List<Param> parameters, int positionalOnlyCount, int keywordOnlyCount,
                     Optional<Param> rest, Optional<Param> keywordRest,
                     boolean hasNamedAssignment, boolean hasLambda, boolean hasGeneratorExpr,
                     boolean hasGlobalDeclaration,
                     boolean hasYield,
                     Block body, int line, int column) implements Stmt {

    public record Param(String name, Optional<Expr> defaultExpr, SpeculativeType speculativeType, int line, int column) {
      public Param {
        requireNonNull(name);
        requireNonNull(defaultExpr);
        requireNonNull(speculativeType);
      }
    }

    /// The speculative type extracted from parameter annotation.
    public enum SpeculativeType {
      OTHER_OR_NONE,
      INT,
      FLOAT
    }

    public FunctionDef {
      requireNonNull(name);
      parameters = List.copyOf(parameters);
      if (positionalOnlyCount < 0 || positionalOnlyCount > parameters.size()) {
        throw new IllegalArgumentException("invalid positional-only parameter count " + positionalOnlyCount);
      }
      if (keywordOnlyCount < 0 || positionalOnlyCount + keywordOnlyCount > parameters.size()) {
        throw new IllegalArgumentException("invalid keyword-only parameter count " + keywordOnlyCount);
      }
      requireNonNull(rest);
      requireNonNull(keywordRest);
      requireNonNull(body);
    }
  }

  /// `yield value` inside a function whose body is a generator.
  /// A bare `yield` yields [Expr.NoneLiteral].
  record Yield(Expr value, int line, int column) implements Stmt {
    public Yield {
      requireNonNull(value);
    }
  }

  record Global(List<String> names, int line, int column) implements Stmt {
    public Global {
      names = List.copyOf(names);
      if (names.isEmpty()) {
        throw new IllegalArgumentException("no global name");
      }
    }
  }

  /// One item of an import statement.
  record ImportItem(String moduleName, String alias, int line, int column) {
    public ImportItem {
      requireNonNull(moduleName);
    }

    /// The name the imported module is bound to: the alias if present, the first segment
    /// of a dotted module name otherwise (like CPython).
    public String boundName() {
      if (alias != null) {
        return alias;
      }
      var dot = moduleName.indexOf('.');
      return dot < 0 ? moduleName : moduleName.substring(0, dot);
    }
  }

  /// `import module`, `import module as alias`, or a comma-separated list of those.
  record Import(List<ImportItem> items, int line, int column) implements Stmt {
    public Import {
      items = List.copyOf(items);
      if (items.isEmpty()) {
        throw new IllegalArgumentException("no import item");
      }
    }
  }

  record ImportFromItem(String name, String alias, int line, int column) {
    public ImportFromItem {
      requireNonNull(name);
    }

    public String boundName() {
      return alias == null ? name : alias;
    }
  }

  /// `from module import name`, `from module import name as alias`.
  record ImportFrom(String moduleName, List<ImportFromItem> items, int line, int column)
      implements Stmt {
    public ImportFrom {
      requireNonNull(moduleName);
      items = List.copyOf(items);
      if (items.isEmpty()) {
        throw new IllegalArgumentException("no import item");
      }
    }
  }



  /// Adds one element to the accumulator held by the local `accumulator`.
  /// Only valid inside an [Expr.Comprehension] that declares `accumulator` as one of its locals.
  ///
  /// A LIST appends `value`, a SET adds `value`, and a DICT associates `key` with `value`
  /// (the key is evaluated before the value); `key` is required for a DICT and forbidden
  /// for the other kinds.
  record Collect(Kind kind, String accumulator, Optional<Expr> key, Expr value,
                 int line, int column) implements Stmt {

    /// The kind of collection an element is added to by a [Collect].
    public enum Kind { LIST, SET, DICT }

    public Collect {
      requireNonNull(kind);
      requireNonNull(accumulator);
      requireNonNull(key);
      requireNonNull(value);
      if ((kind == Kind.DICT) != key.isPresent()) {
        throw new IllegalArgumentException("a key is required for DICT and forbidden otherwise");
      }
    }
  }
}