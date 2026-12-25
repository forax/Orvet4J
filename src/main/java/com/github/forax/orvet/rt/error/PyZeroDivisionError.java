package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python ZeroDivisionError exception.
public final class PyZeroDivisionError extends PyArithmeticError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyZeroDivisionError(String message) {
    super(message);
  }

  public PyZeroDivisionError(String message, Throwable cause) {
    super(message, cause);
  }

  public PyZeroDivisionError(Object[] args, String message) {
    super(args, message);
  }
}
