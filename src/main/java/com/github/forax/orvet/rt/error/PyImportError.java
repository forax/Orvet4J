package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python ImportError exception.
public non-sealed class PyImportError extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyImportError(String message) {
    super(message);
  }

  public PyImportError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyImportError(Object[] args, String message) {
    super(args, message);
  }
}
