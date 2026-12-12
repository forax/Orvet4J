package com.github.forax.orvet.ast;

import java.util.List;

import static java.util.Objects.requireNonNull;

/// Assignment targets, kept apart from expressions so that a literal can never be assigned to.
public sealed interface Target {
  int line();
  int column();

  record NameTarget(String id, int line, int column) implements Target {
    public NameTarget {
      requireNonNull(id);
    }
  }

  record SubscriptTarget(Expr value, Expr index, int line, int column) implements Target {
    public SubscriptTarget {
      requireNonNull(value);
      requireNonNull(index);
    }
  }

  /// Fixed-size unpacking, tuple-style `a, b = value` or list-style `[a, b] = value`.
  record SequenceTarget(List<Target> elements, int line, int column) implements Target {
    public SequenceTarget {
      elements = List.copyOf(elements);
    }
  }

  /// Star unpacking, `rest` in `first, *rest, last = value`.
  record StarTarget(Target target, int line, int column) implements Target {
    public StarTarget {
      requireNonNull(target);
    }
  }
}