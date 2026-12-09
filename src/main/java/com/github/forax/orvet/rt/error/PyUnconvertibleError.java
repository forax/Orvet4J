package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Raised when a Java value has no representation in the Orvet runtime.
///
/// It is a [PyTypeError]: the script sees a Python `TypeError` when an operation
/// requires a value that cannot be represented. The dedicated subtype lets the
/// runtime distinguish this situation from ordinary Python type errors, notably
/// when crossing the CPython boundary.
public final class PyUnconvertibleError extends PyTypeError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyUnconvertibleError(String message) {
    super(message);
  }

  public PyUnconvertibleError(String message, Throwable cause) {
    super(message, cause);
  }
}
