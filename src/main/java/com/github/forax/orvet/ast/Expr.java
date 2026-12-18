package com.github.forax.orvet.ast;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

import static java.util.Objects.requireNonNull;

public sealed interface Expr {
  int line();
  int column();

  enum BinaryOperator {
    ADD("+"), SUB("-"), MUL("*"), DIV("/"), FLOOR_DIV("//"), MOD("%"), POW("**"),
    LSHIFT("<<"), RSHIFT(">>"), BIT_AND("&"), BIT_OR("|"), BIT_XOR("^");

    private final String symbol;
    BinaryOperator(String symbol) { this.symbol = symbol; }
    public String symbol() { return symbol; }
  }

  enum UnaryOperator {
    POS("+"), NEG("-"), INVERT("~");

    private final String symbol;
    UnaryOperator(String symbol) { this.symbol = symbol; }
    public String symbol() { return symbol; }
  }

  enum CompareOperator {
    EQ("=="), NE("!="), LT("<"), LE("<="), GT(">"), GE(">="),
    IN("in"), NOT_IN("not in"), IS("is"), IS_NOT("is not");

    private final String symbol;
    CompareOperator(String symbol) { this.symbol = symbol; }
    public String symbol() { return symbol; }
  }

  record Name(String id, int line, int column) implements Expr {
    public Name {
      requireNonNull(id);
    }
  }

  /// The value is a Long, a BigInteger that does not fit in a long, a Double, a String or a Boolean.
  record Literal(Object value, int line, int column) implements Expr {
    public Literal {
      switch (value) {
        case Long _, Double _, String _, Boolean _ -> { }
        case BigInteger big -> {
          if (big.bitLength() < 64) {
            throw new IllegalArgumentException("BigInteger " + big + " fits in a long");
          }
        }
        default -> throw new IllegalArgumentException("not a canonical literal: " + value);
      }
    }
  }

  record NoneLiteral(int line, int column) implements Expr {}

  record BinOp(BinaryOperator op, Expr left, Expr right, int line, int column) implements Expr {
    public BinOp {
      requireNonNull(op);
      requireNonNull(left);
      requireNonNull(right);
    }
  }

  record UnaryOp(UnaryOperator op, Expr operand, int line, int column) implements Expr {
    public UnaryOp {
      requireNonNull(op);
      requireNonNull(operand);
    }
  }

  record Not(Expr operand, int line, int column) implements Expr {
    public Not {
      requireNonNull(operand);
    }
  }

  record And(Expr left, Expr right, int line, int column) implements Expr {
    public And {
      requireNonNull(left);
      requireNonNull(right);
    }
  }

  record Or(Expr left, Expr right, int line, int column) implements Expr {
    public Or {
      requireNonNull(left);
      requireNonNull(right);
    }
  }

  /// An assignment expression `name := value` (the walrus operator).
  record NamedAssignment(String name, Expr value, int line, int column) implements Expr {
    public NamedAssignment {
      requireNonNull(name);
      requireNonNull(value);
    }
  }

  /// A comparison chain `first ops[0] rest[0] ops[1] rest[1] ...`; a single comparison is a chain of one.
  record Compare(Expr first, List<CompareOperator> ops, List<Expr> rest, int line, int column)
      implements Expr {
    public Compare {
      requireNonNull(first);
      ops = List.copyOf(ops);
      rest = List.copyOf(rest);
      if (ops.isEmpty() || ops.size() != rest.size()) {
        throw new IllegalArgumentException("a comparison needs as many operators as right operands");
      }
    }
  }

  record Conditional(Expr test, Expr then, Expr orElse, int line, int column) implements Expr {
    public Conditional {
      requireNonNull(test);
      requireNonNull(then);
      requireNonNull(orElse);
    }
  }

  record KeywordArgument(String name, Expr value, int line, int column) {
    public KeywordArgument {
      requireNonNull(name);
      requireNonNull(value);
    }
  }

  record CallArguments(
      List<Expr> positional,
      List<KeywordArgument> keywords
  ) {
    public CallArguments {
      positional = List.copyOf(positional);
      keywords = List.copyOf(keywords);
    }
  }

  record Call(Expr func, CallArguments args, int line, int column) implements Expr {
    public Call {
      requireNonNull(func);
      requireNonNull(args);
    }
  }

  /// `receiver.name(args)`; the only form of attribute access that is accepted.
  record MethodCall(Expr receiver, String name, CallArguments args, int line, int column)
      implements Expr {
    public MethodCall {
      requireNonNull(receiver);
      requireNonNull(name);
      requireNonNull(args);
    }
  }

  /// `receiver.name`; an attribute read without calling the result.
  record Attribute(Expr receiver, String name, int line, int column) implements Expr {
    public Attribute {
      requireNonNull(receiver);
      requireNonNull(name);
    }
  }

  /// The index is an arbitrary expression, a [Slice] or a [TupleDisplay] (possibly containing slices).
  record Subscript(Expr value, Expr index, int line, int column) implements Expr {
    public Subscript {
      requireNonNull(value);
      requireNonNull(index);
    }
  }

  /// Omitted parts are [NoneLiteral]s.
  record Slice(Expr lower, Expr upper, Expr step, int line, int column) implements Expr {
    public Slice {
      requireNonNull(lower);
      requireNonNull(upper);
      requireNonNull(step);
    }
  }

  record ListDisplay(List<Expr> elements, int line, int column) implements Expr {
    public ListDisplay {
      elements = List.copyOf(elements);
    }
  }

  record TupleDisplay(List<Expr> elements, int line, int column) implements Expr {
    public TupleDisplay {
      elements = List.copyOf(elements);
    }
  }

  record SetDisplay(List<Expr> elements, int line, int column) implements Expr {
    public SetDisplay {
      elements = List.copyOf(elements);
    }
  }

  record DictEntry(Expr key, Expr value, int lineNumber, int column) {
    public DictEntry {
      requireNonNull(key);
      requireNonNull(value);
    }
  }

  record DictDisplay(List<DictEntry> entries, int line, int column) implements Expr {
    public DictDisplay {
      entries = List.copyOf(entries);
    }
  }

  /// Common interface of the three comprehension forms: `[element for ...]`, `{element for ...}`
  /// and `{key: value for ...}`.
  ///
  /// A comprehension is lowered, when the AST is built, into the synthetic [Stmt.FunctionDef]
  /// returned by [lowered]: its free variables are the implicit parameters of the generated
  /// static method, and the iterator over the outermost iterable is its only declared parameter.
  /// No closure and no [com.github.forax.orvet.rt.PyFunction] are ever created.
  sealed interface Comprehension extends Expr {
    /// One `for target in iterable if filter ...` clause of a comprehension.
    ///
    /// The first iterable is evaluated in the enclosing scope of the comprehension; every
    /// other expression (the later iterables, the filters and the produced element) belongs
    /// to the lowered function.
    record Clause(Target target, Expr iterable, List<Expr> filters, int line, int column) {
      public Clause {
        requireNonNull(target);
        requireNonNull(iterable);
        filters = List.copyOf(filters);
      }
    }

    List<Clause> clauses();

    /// The synthetic function the comprehension is lowered into; its body computes and returns
    /// the result. Its only declared parameter is the iterator over the outermost iterable.
    Stmt.FunctionDef lowered();

    /// The iterable of the first clause, the one evaluated in the enclosing scope.
    default Expr firstIterable() {
      return clauses().getFirst().iterable();
    }
  }

  /// `[element for target in iterable if filter ...]`.
  record ListComprehension(Expr element, List<Comprehension.Clause> clauses,
                           Stmt.FunctionDef lowered, int line, int column) implements Comprehension {
    public ListComprehension {
      requireNonNull(element);
      clauses = List.copyOf(clauses);
      requireNonNull(lowered);
    }
  }

  /// `{element for target in iterable if filter ...}`.
  record SetComprehension(Expr element, List<Comprehension.Clause> clauses,
                          Stmt.FunctionDef lowered, int line, int column) implements Comprehension {
    public SetComprehension {
      requireNonNull(element);
      clauses = List.copyOf(clauses);
      requireNonNull(lowered);
    }
  }

  /// `{key: value for target in iterable if filter ...}`; the key is evaluated before the value.
  record DictComprehension(Expr key, Expr value, List<Comprehension.Clause> clauses,
                           Stmt.FunctionDef lowered, int line, int column) implements Comprehension {
    public DictComprehension {
      requireNonNull(key);
      requireNonNull(value);
      clauses = List.copyOf(clauses);
      requireNonNull(lowered);
    }
  }

  /// An f-string (PEP 498 and PEP 701), possibly the concatenation of adjacent string and
  /// f-string literals, as a sequence of literal text and replacement fields. A sequence
  /// without replacement field is a [Literal] instead.
  record JoinedString(
      List<FStringPart> parts,
      int line,
      int column
  ) implements Expr {
    public JoinedString {
      parts = List.copyOf(parts);
    }
  }

  /// One part of an f-string: either literal text or a replacement field.
  ///
  /// A format specification is itself a sequence of [FStringPart], so replacement fields can be
  /// nested inside a format specification ({@code f"{value:{width}.{precision}f}"}).
  sealed interface FStringPart permits FStringPart.Text, FStringPart.Field {
    /// A piece of literal text, already escape-decoded.
    record Text(String text) implements FStringPart {
      public Text {
        Objects.requireNonNull(text);
      }
    }

    /// A replacement field; every field is one dynamic String argument of the concatenation
    /// call site of the sequence that contains it.
    ///
    /// {@code hasFormatSpec} distinguishes an absent format specification from an explicitly
    /// empty one ({@code f"{value}"} versus {@code f"{value:}"}).
    ///
    /// {@code debugPrefix} is null when the field does not use the debug syntax ({@code =});
    /// otherwise it is the exact source text between the opening brace and the {@code =},
    /// both included, with the whitespace preserved ({@code f"{ value = }"} gives {@code " value = "}).
    record Field(
        Expr expression,
        Conversion conversion,
        boolean hasFormatSpec,
        List<FStringPart> formatSpec,
        String debugPrefix,  // maybe null
        int line,
        int column
    ) implements FStringPart {
      /// The conversion of a replacement field, {@code !s}, {@code !r}, {@code !a}, or none.
      public enum Conversion {
        NONE, STR, REPR, ASCII
      }

      public Field {
        Objects.requireNonNull(expression);
        Objects.requireNonNull(conversion);
        formatSpec = List.copyOf(formatSpec);
      }
    }
  }
}