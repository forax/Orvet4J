package com.github.forax.orvet.rt;

import java.util.Objects;

/// A live view of a Python dictionary's keys, values or items.
public final class PyDictView {
  public enum Kind {
    KEYS,
    VALUES,
    ITEMS
  }

  private final PyDict<?, ?> dict;
  private final Kind kind;

  public PyDictView(PyDict<?, ?> dict, Kind kind) {
    this.dict = Objects.requireNonNull(dict);
    this.kind = Objects.requireNonNull(kind);
    super();
  }

  public PyDict<?, ?> dict() {
    return dict;
  }

  public Kind kind() {
    return kind;
  }

  public int size() {
    return dict.size();
  }

  public boolean isEmpty() {
    return dict.isEmpty();
  }

  // Java methods

  @Override
  public boolean equals(Object obj) {
    return obj instanceof PyDictView view && view.kind == kind && view.dict.equals(dict);
  }

  @Override
  public int hashCode() {
    return dict.hashCode() ^ kind.ordinal();
  }

  @Override
  public String toString() {
    return "PyDictView" + switch (kind) {
      case KEYS -> dict.asJavaMap().keySet().toString();
      case VALUES -> dict.asJavaMap().values().toString();
      case ITEMS -> dict.asJavaMap().entrySet().toString();
    };
  }
}

