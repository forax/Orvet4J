package com.github.forax.orvet.rt;

import java.util.Objects;
import java.util.Set;
import java.util.AbstractSet;
import java.util.Iterator;

/// Runtime representation of a Python frozenset.
///
/// For now let's delegate to PySet
public final class PyFrozenSet<E> {
  private final PySet<E> delegate;  // never structurally modified after construction

  private PyFrozenSet(PySet<E> delegate) {
    this.delegate = delegate;
  }

  /// Creates an empty frozenset.
  public static <E> PyFrozenSet<E> of() {
    return new PyFrozenSet<>(new PySet<>());
  }

  /// Freezes `delegate`; the set must not be structurally modified afterwards, so the caller
  /// has to hand over a set it no longer mutates.
  public static <E> PyFrozenSet<E> of(PySet<E> delegate) {
    return new PyFrozenSet<>(delegate);
  }

  /// The underlying storage, exposed for the runtime intrinsics only. It must never be
  /// structurally modified.
  public PySet<E> delegate() {
    return delegate;
  }

  public int size() {
    return delegate.size();
  }

  public boolean contains(Object element) {
    return delegate.contains(element);
  }

  public PyFrozenSet<E> or(PySet<? extends E> other) {
    return new PyFrozenSet<>(delegate.or(other));
  }

  public PyFrozenSet<E> and(PySet<? extends E> other) {
    return new PyFrozenSet<>(delegate.and(other));
  }

  public PyFrozenSet<E> xor(PySet<? extends E> other) {
    return new PyFrozenSet<>(delegate.xor(other));
  }

  /// The hash of a frozenset: order-independent, so two frozensets with the same elements have
  /// the same hash (a frozenset is used as a dictionary key). [PySet.hashCode] already
  /// aggregates the element hashes without regard to order.
  public int hash() {
    return delegate.hashCode();
  }

  @Override
  public boolean equals(Object obj) {
    return switch (obj) {
      case PyFrozenSet<?> frozen -> delegate.equals(frozen.delegate);
      case PySet<?> set -> delegate.equals(set);
      default -> false;
    };
  }

  @Override
  public int hashCode() {
    return hash();
  }

  @Override
  public String toString() {
    var builder = new StringBuilder().append("PyFrozenSet{");
    var separator = "";
    for (var i = 0; i < delegate.entryCount(); i++) {
      var value = delegate.rawValueAt(i);
      if (value == null) {
        continue;
      }
      builder.append(separator);
      builder.append(value);
      separator = ", ";
    }
    builder.append('}');
    return builder.toString();
  }

  /// A read-only Java view; the iterator fails on the (impossible) structural change of the
  /// delegate.
  public Set<E> asJavaSet() {
    return new AbstractSet<>() {
      @Override
      public int size() {
        return PyFrozenSet.this.size();
      }

      @Override
      public Iterator<E> iterator() {
        return delegate.asJavaSet().iterator();
      }
    };
  }
}
