package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python RecursionError exception.
public final class PyRecursionError extends PyRuntimeError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyRecursionError(String message) {
    super(message);
  }

  public PyRecursionError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyRecursionError(Object[] args, String message) {
    super(args, message);
  }
}
