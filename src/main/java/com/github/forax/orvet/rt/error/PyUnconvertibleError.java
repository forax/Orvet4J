package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Raised when an Orvet value has no Python representation and
/// can not be passed to CPython.
///
/// It is a [PyTypeError]: for a script, passing such a value to a foreign call is a Python
/// `TypeError`. The dedicated subtype lets the runtime distinguish a value that can not
/// cross the boundary at all, see [com.github.forax.orvet.rt.ForeignIntrinsics].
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
