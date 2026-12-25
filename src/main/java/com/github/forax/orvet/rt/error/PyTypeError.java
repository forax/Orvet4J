package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python TypeError exception.
public sealed class PyTypeError extends PyException permits PyUnconvertibleError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyTypeError(String message) {
    super(message);
  }

  public PyTypeError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyTypeError(Object[] args, String message) {
    super(args, message);
  }
}
