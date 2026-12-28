package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;

import java.util.Objects;

/// A mutable variable shared between a function and its closures,
/// confined to the thread that created it.
public final class PyCell {
  private final Thread owner;
  private Object value;

  public PyCell() {
    this.owner = Thread.currentThread();
    super();
  }

  public PyCell(Object value) {
    this.value = Objects.requireNonNull(value);
    this();
  }

  public Object get() {
    checkOwner();
    return value;
  }

  public void set(Object value) {
    Objects.requireNonNull(value);
    checkOwner();
    this.value = value;
  }

  private void checkOwner() {
    if (Thread.currentThread() != owner) {
      throw new PyRuntimeError("PyCell is not owned by the current thread");
    }
  }
}
