package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python ModuleNotFoundError exception.
public final class PyModuleNotFoundError extends PyImportError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyModuleNotFoundError(String message) {
    super(message);
  }

  public PyModuleNotFoundError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyModuleNotFoundError(Object[] args, String message) {
    super(args, message);
  }
}
