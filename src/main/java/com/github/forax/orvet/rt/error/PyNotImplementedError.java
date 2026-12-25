package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python NotImplementedError exception.
public final class PyNotImplementedError extends PyRuntimeError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyNotImplementedError(String message) {
    super(message);
  }

  public PyNotImplementedError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyNotImplementedError(Object[] args, String message) {
    super(args, message);
  }
}
