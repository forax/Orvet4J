package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python AssertionError exception.
public final class PyAssertionError extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyAssertionError(String message) {
    super(message);
  }

  public PyAssertionError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyAssertionError(Object[] args, String message) {
    super(args, message);
  }
}
