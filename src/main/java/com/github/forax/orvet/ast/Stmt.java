package com.github.forax.orvet.ast;

import java.util.List;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

public sealed interface Stmt {
  int line();
  int column();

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

  /** A bare {@code return} carries a {@link Expr.NoneLiteral}. */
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
  record ExceptHandler(
      List<Expr.Name> names,
      Optional<String> alias,
      Block body,
      int line,
      int column
  ) {
    public ExceptHandler {
      names = List.copyOf(names);
      requireNonNull(alias);
      requireNonNull(body);
    }
  }

  record Try(
      Block body,
      List<ExceptHandler> handlers,
      Optional<Block> orElse,
      Optional<Block> finallyBody,
      int line,
      int column
  ) implements Stmt {
    public Try {
      requireNonNull(body);
      handlers = List.copyOf(handlers);
      requireNonNull(orElse);
      requireNonNull(finallyBody);
    }
  }

  /// Internal statement: appends one result inside the body of a lowered comprehension;
  /// the parser never produces it.
  ///
  /// {@code result} is the hidden local that receives the elements (the empty list, set or
  /// dictionary created at the start of the lowered body). It is emitted directly with the
  /// append/add/put paths of the displays instead of going through a method call or a
  /// subscript store, and for a dictionary the key is evaluated before the value.
  record Collect(Kind kind, String result, Optional<Expr> key, Expr value, int line, int column)
      implements Stmt {
    public Collect {
      requireNonNull(kind);
      requireNonNull(result);
      requireNonNull(key);
      requireNonNull(value);
      if (kind == Kind.DICT && key.isEmpty()) {
        throw new IllegalArgumentException("a dictionary collect needs a key");
      }
      if (kind != Kind.DICT && key.isPresent()) {
        throw new IllegalArgumentException("only a dictionary collect has a key");
      }
    }

    public enum Kind { LIST, SET, DICT }
  }

  /// `parameters` contains every declared parameter in order, including the positional-only
  /// ones (a prefix of the list) and the keyword-only ones (a suffix of the list),
  /// so it matches the parameter slots of the compiled body.
  ///
  /// `positionalOnlyCount` is the number of parameters declared before an optional `/`
  /// marker; they can only be passed by position.
  /// `keywordOnlyCount` is the number of parameters declared after an optional bare `*` marker or after a `*rest`
  /// parameter; they can only be passed by keyword.
  ///
  /// `hasNamedAssignment` is true if an `Expr.NamedAssignment` is used by this function.
  /// `hasComprehension` is true if a comprehension is used by this function.
  /// `hasGlobalDeclaration` is true if a [Global] statement is used by this function.
  record FunctionDef(String name, List<Param> parameters, int positionalOnlyCount, int keywordOnlyCount,
                     Optional<Param> rest, Optional<Param> keywordRest,
                     boolean hasNamedAssignment, boolean hasComprehension, boolean hasGlobalDeclaration,
                     Block body, int line, int column) implements Stmt {

    public record Param(String name, Optional<Expr> defaultExpr, int line, int column) {
      public Param {
        requireNonNull(name);
        requireNonNull(defaultExpr);
      }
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
}