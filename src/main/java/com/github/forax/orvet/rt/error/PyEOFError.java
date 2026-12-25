package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python EOFError exception.
public final class PyEOFError extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyEOFError(String message) {
    super(message);
  }

  public PyEOFError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyEOFError(Object[] args, String message) {
    super(args, message);
  }
}
