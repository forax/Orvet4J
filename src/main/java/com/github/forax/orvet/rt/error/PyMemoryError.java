package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python MemoryError exception.
public final class PyMemoryError extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyMemoryError(String message) {
    super(message);
  }

  public PyMemoryError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyMemoryError(Object[] args, String message) {
    super(args, message);
  }
}
