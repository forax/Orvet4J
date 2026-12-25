package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python SystemExit exception.
public final class PySystemExit extends PyBaseException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PySystemExit(String message) {
    super(message);
  }

  public PySystemExit(String message, Throwable cause) {
    super(message, cause);
  }

  public PySystemExit(Object[] args, String message) {
    super(args, message);
  }
}
