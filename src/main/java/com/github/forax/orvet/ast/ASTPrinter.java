package com.github.forax.orvet.ast;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/// Dumps an AST as an s-expression; with `positions`, every node is followed by `@line:column`.
final class ASTPrinter {
  private final boolean positions;

  private ASTPrinter(boolean positions) {
    this.positions = positions;
  }

  static String print(Script script, boolean positions) {
    return new ASTPrinter(positions).block(script.body());
  }

  private String at(int line, int column) {
    return positions ? "@" + line + ":" + column : "";
  }

  private String leaf(String text, int line, int column) {
    return text + at(line, column);
  }

  private String node(String head, int line, int column, List<String> parts) {
    var sb = new StringBuilder("(").append(head).append(at(line, column));
    for (var part : parts) {
      sb.append(' ').append(part);
    }
    return sb.append(')').toString();
  }

  private String node(String head, int line, int column, String... parts) {
    return node(head, line, column, List.of(parts));
  }

  private static <T> List<T> prepend(T first, List<T> rest) {
    var list = new ArrayList<T>();
    list.add(first);
    list.addAll(rest);
    return list;
  }

  @SafeVarargs
  private static <T> List<T> list(T first, T... rest) {
    return prepend(first, Arrays.asList(rest));
  }

  private static <T> String list(List<T> items, Function<? super T, String> printer) {
    return items.stream().map(printer).collect(Collectors.joining(" ", "[", "]"));
  }

  private List<String> exprs(List<Expr> exprs) {
    return exprs.stream().map(this::expr).toList();
  }

  private String block(Block block) {
    return node("block", block.line(), block.column(), block.stmts().stream().map(this::stmt).toList());
  }

  private String stmt(Stmt stmt) {
    return switch (stmt) {
      case Stmt.ExprStmt s -> node("expr", s.line(), s.column(), expr(s.expr()));
      case Stmt.Assign s -> node("assign", s.line(), s.column(), list(s.targets(), this::target), expr(s.value()));
      case Stmt.AugAssign s -> node("augassign", s.line(), s.column(), s.op().symbol(), target(s.target()), expr(s.value()));
      case Stmt.Del s -> node("del", s.line(), s.column(), s.targets().stream().map(this::target).toList());
      case Stmt.Return s -> node("return", s.line(), s.column(), expr(s.value()));
      case Stmt.Yield s -> node("yield", s.line(), s.column(), expr(s.value()));
      case Stmt.Break s -> node("break", s.line(), s.column());
      case Stmt.Continue s -> node("continue", s.line(), s.column());
      case Stmt.Raise s -> node("raise", s.line(), s.column(), expr(s.exception()));
      case Stmt.Assert s -> {
        var parts = new ArrayList<String>();
        parts.add(expr(s.test()));
        s.message().ifPresent(message -> parts.add(expr(message)));
        yield node("assert", s.line(), s.column(), parts);
      }
      case Stmt.If s -> node("if", s.line(), s.column(), expr(s.test()), block(s.body()), block(s.orElse()));
      case Stmt.While s -> node("while", s.line(), s.column(), expr(s.test()), block(s.body()), block(s.orElse()));
      case Stmt.For s ->
          node("for", s.line(), s.column(), target(s.target()), expr(s.iter()), block(s.body()), block(s.orElse()));
      case Stmt.Try s -> tryStmt(s);
      case Stmt.With s -> withStmt(s);
      case Stmt.FunctionDef s -> node("def", s.line(), s.column(), list(
          s.name(),
          parameters(s),
          "rest=" + s.rest().map(p -> leaf(p.name(), p.line(), p.column())).orElse("-"),
          "kwrest=" + s.keywordRest().map(p -> leaf(p.name(), p.line(), p.column())).orElse("-"),
          block(s.body())));
      case Stmt.Import s -> node("import", s.line(), s.column(), s.items().stream()
          .map(item ->
              leaf(item.alias() != null
                      ? item.moduleName() + " as " + item.alias()
                      : item.moduleName(),
                  item.line(), item.column()))
          .toList());
      case Stmt.ImportFrom s -> {
        var parts = new ArrayList<String>(s.items().size() + 1);
        parts.add(leaf(s.moduleName(), s.line(), s.column()));
        for (var item : s.items()) {
          parts.add(leaf(item.alias() != null
                  ? item.name() + " as " + item.alias()
                  : item.name(),
              item.line(), item.column()));
        }
        yield node("from", s.line(), s.column(), parts);
      }
      case Stmt.Global s -> node("global", s.line(), s.column(), s.names());
      case Stmt.Collect s -> s.key().isPresent()
          ? node("collect", s.line(), s.column(), s.kind().name(), leaf(s.accumulator(), s.line(), s.column()),
                 expr(s.key().orElseThrow()), expr(s.value()))
          : node("collect", s.line(), s.column(), s.kind().name(), leaf(s.accumulator(), s.line(), s.column()), expr(s.value()));
    };
  }

  /// {@code (try <body> (except [<types>] [as <alias>] <body>)* (else <block>)? (finally <block>)?)}.
  /// An empty type list is a bare {@code except}.
  private String tryStmt(Stmt.Try s) {
    var parts = new ArrayList<String>();
    parts.add(block(s.body()));
    for (var handler : s.handlers()) {
      var handlerParts = new ArrayList<String>();
      handlerParts.add(list(handler.names(), Expr.Name::id));
      handler.alias().ifPresent(name -> handlerParts.add("as " + name));
      handlerParts.add(block(handler.body()));
      parts.add(node("except", handler.line(), handler.column(), handlerParts));
    }
    s.orElse().ifPresent(orElse ->
        parts.add(node("else", orElse.line(), orElse.column(), block(orElse))));
    s.finallyBody().ifPresent(finallyBody ->
        parts.add(node("finally", finallyBody.line(), finallyBody.column(), block(finallyBody))));
    return node("try", s.line(), s.column(), parts);
  }

  /// {@code (with (item <expr> [as <target>])* <body>)}.
  private String withStmt(Stmt.With s) {
    var parts = new ArrayList<String>();
    for (var item : s.items()) {
      var itemParts = new ArrayList<String>();
      itemParts.add(expr(item.contextExpr()));
      item.target().ifPresent(target -> itemParts.add("as " + target(target)));
      parts.add(node("item", item.line(), item.column(), itemParts));
    }
    parts.add(block(s.body()));
    return node("with", s.line(), s.column(), parts);
  }

  private String parameters(Stmt.FunctionDef s) {
    var posOnlyCount = s.positionalOnlyCount();
    var keywordOnlyStart = s.parameters().size() - s.keywordOnlyCount();
    var params = new ArrayList<String>(s.parameters().size() + 2);
    for (var i = 0; i < s.parameters().size(); i++) {
      if (i == posOnlyCount && posOnlyCount != 0) {
        params.add("/");  // positional-only marker
      }
      if (i == keywordOnlyStart && s.keywordOnlyCount() != 0) {
        params.add("*");  // keyword-only marker
      }
      var parameter = s.parameters().get(i);
      params.add(parameter.defaultExpr()
          .map(defaultExpr -> node("default", parameter.line(), parameter.column(), parameter.name(), expr(defaultExpr)))
          .orElseGet(() -> leaf(parameter.name(), parameter.line(), parameter.column())));
    }
    if (posOnlyCount != 0 && posOnlyCount == s.parameters().size()) {
      params.add("/");  // every parameter is positional-only
    }
    return params.stream().collect(Collectors.joining(" ", "[", "]"));
  }

  private String target(Target target) {
    return switch (target) {
      case Target.NameTarget t -> leaf(t.id(), t.line(), t.column());
      case Target.SubscriptTarget t -> node("subscript", t.line(), t.column(), expr(t.value()), expr(t.index()));
      case Target.SequenceTarget t -> node("tuple", t.line(), t.column(), t.elements().stream().map(this::target).toList());
      case Target.StarTarget t -> node("star", t.line(), t.column(), target(t.target()));
    };
  }

  private String expr(Expr expr) {
    return switch (expr) {
      case Expr.Name e -> leaf(e.id(), e.line(), e.column());
      case Expr.Literal e -> leaf(literal(e.value()), e.line(), e.column());
      case Expr.NoneLiteral e -> leaf("None", e.line(), e.column());
      case Expr.EllipsisLiteral e -> leaf("...", e.line(), e.column());
      case Expr.BinOp e -> node(e.op().symbol(), e.line(), e.column(), expr(e.left()), expr(e.right()));
      case Expr.UnaryOp e -> node("unary" + e.op().symbol(), e.line(), e.column(), expr(e.operand()));
      case Expr.Not e -> node("not", e.line(), e.column(), expr(e.operand()));
      case Expr.And e -> node("and", e.line(), e.column(), expr(e.left()), expr(e.right()));
      case Expr.Or e -> node("or", e.line(), e.column(), expr(e.left()), expr(e.right()));
      case Expr.NamedAssignment e -> node(":=", e.line(), e.column(), leaf(e.name(), e.line(), e.column()), expr(e.value()));
      case Expr.Yield e -> node("yield", e.line(), e.column(), expr(e.value()));
      case Expr.Lambda e -> node("lambda", e.line(), e.column(), list(
          parameters(e.function()),
          "rest=" + e.function().rest().map(p -> leaf(p.name(), p.line(), p.column())).orElse("-"),
          "kwrest=" + e.function().keywordRest().map(p -> leaf(p.name(), p.line(), p.column())).orElse("-"),
          block(e.function().body())));
      case Expr.GeneratorExpr e -> node("genexp", e.line(), e.column(), prepend(expr(e.iterable()), List.of(
          parameters(e.function()),
          "rest=" + e.function().rest().map(p -> leaf(p.name(), p.line(), p.column())).orElse("-"),
          "kwrest=" + e.function().keywordRest().map(p -> leaf(p.name(), p.line(), p.column())).orElse("-"),
          block(e.function().body()))));
      case Expr.Compare e -> compare(e);
      case Expr.Conditional e -> node("conditional", e.line(), e.column(), expr(e.test()), expr(e.then()), expr(e.orElse()));
      case Expr.Call e -> node("call", e.line(), e.column(), prepend(expr(e.func()), callArguments(e.args())));
      case Expr.MethodCall e -> node("method", e.line(), e.column(), prepend(expr(e.receiver()), prepend(e.name(), callArguments(e.args()))));
      case Expr.Attribute e -> node("attribute", e.line(), e.column(), expr(e.receiver()), leaf(e.name(), e.line(), e.column()));
      case Expr.Subscript e -> node("subscript", e.line(), e.column(), expr(e.value()), expr(e.index()));
      case Expr.Slice e -> node("slice", e.line(), e.column(), expr(e.lower()), expr(e.upper()), expr(e.step()));
      case Expr.ListDisplay e -> node("list", e.line(), e.column(), exprs(e.elements()));
      case Expr.TupleDisplay e -> node("tuple", e.line(), e.column(), exprs(e.elements()));
      case Expr.SetDisplay e -> node("set", e.line(), e.column(), exprs(e.elements()));
      case Expr.DictDisplay e -> node("dict", e.line(), e.column(), e.entries().stream()
          .map(entry -> node("entry", entry.lineNumber(), entry.column(), expr(entry.key()), expr(entry.value())))
          .toList());
      case Expr.JoinedString e -> node("fstring", e.line(), e.column(), fstringParts(e.parts()));
      case Expr.Comprehension e -> comprehension(e);
    };
  }

  private String fstringParts(List<Expr.FStringPart> parts) {
    return parts.stream().map(this::fstringPart).collect(Collectors.joining(" ", "[", "]"));
  }

  private String fstringPart(Expr.FStringPart part) {
    return switch (part) {
      case Expr.FStringPart.Text t -> quote(t.text());
      case Expr.FStringPart.Field f -> {
        var parts = new ArrayList<String>();
        if (f.debugPrefix() != null) {
          parts.add(quote(f.debugPrefix()));
        }
        parts.add(expr(f.expression()));
        switch (f.conversion()) {
          case NONE -> { }
          case STR -> parts.add("!s");
          case REPR -> parts.add("!r");
          case ASCII -> parts.add("!a");
        }
        if (f.hasFormatSpec()) {
          parts.add(node(":", f.line(), f.column(), fstringParts(f.formatSpec())));
        }
        yield node("field", f.line(), f.column(), parts);
      }
    };
  }

  private String comprehension(Expr.Comprehension e) {
    var parts = new ArrayList<String>();
    parts.add(e.kind().name());
    for (var clause : e.clauses()) {
      parts.add(node("clause", clause.line(), clause.column(), list(
          target(clause.target()),
          expr(clause.iterable()),
          list(clause.filters(), this::expr))));
    }
    e.key().ifPresent(key -> parts.add(node("key", e.line(), e.column(), expr(key))));
    parts.add(node("element", e.line(), e.column(), expr(e.element())));
    return node("comprehension", e.line(), e.column(), parts);
  }

  private List<String> callArguments(Expr.CallArguments args) {
    var result = new ArrayList<String>(args.positional().size() + args.keywords().size());
    // Positional arguments first.
    result.addAll(exprs(args.positional()));
    // Then keyword arguments.
    for (var keyword : args.keywords()) {
      result.add(node(
          "keyword",
          keyword.line(),
          keyword.column(),
          keyword.name(),
          expr(keyword.value())
      ));
    }

    return result;
  }


  private String compare(Expr.Compare e) {
    var parts = new ArrayList<String>();
    parts.add(expr(e.first()));
    for (var i = 0; i < e.ops().size(); i++) {
      parts.add(e.ops().get(i).symbol());
      parts.add(expr(e.rest().get(i)));
    }
    return node("compare", e.line(), e.column(), parts);
  }

  private static String literal(Object value) {
    return switch (value) {
      case String s -> quote(s);
      case Boolean b -> b ? "True" : "False";
      case BigInteger big -> "big:" + big;
      default -> value.toString();  // Long and Double
    };
  }

  private static String quote(String s) {
    var sb = new StringBuilder("'");
    for (var i = 0; i < s.length(); i++) {
      var c = s.charAt(i);
      switch (c) {
        case '\\' -> sb.append("\\\\");
        case '\'' -> sb.append("\\'");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> sb.append(c);
      }
    }
    return sb.append('\'').toString();
  }
}