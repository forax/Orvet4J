package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python AttributeError exception.
public final class PyAttributeError extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyAttributeError(String message) {
    super(message);
  }

  public PyAttributeError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyAttributeError(Object[] args, String message) {
    super(args, message);
  }
}
