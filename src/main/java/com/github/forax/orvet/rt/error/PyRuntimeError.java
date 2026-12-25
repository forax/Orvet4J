package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python RuntimeError exception.
public sealed class PyRuntimeError extends PyException permits PyNotImplementedError, PyRecursionError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyRuntimeError(String message) {
    super(message);
  }

  public PyRuntimeError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyRuntimeError(Object[] args, String message) {
    super(args, message);
  }
}
