package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python IndentationError exception.
public final class PyIndentationError extends PySyntaxError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyIndentationError(String message) {
    super(message);
  }

  public PyIndentationError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyIndentationError(Object[] args, String message) {
    super(args, message);
  }
}
