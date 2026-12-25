package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python SyntaxError exception.
public sealed class PySyntaxError extends PyException permits PyIndentationError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PySyntaxError(String message) {
    super(message);
  }

  public PySyntaxError(String message, Throwable cause) {
    super(message, cause);
  }

  public PySyntaxError(Object[] args, String message) {
    super(args, message);
  }
}
