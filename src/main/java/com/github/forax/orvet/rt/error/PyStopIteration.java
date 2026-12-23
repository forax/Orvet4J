package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python StopIteration exception, raised by the
/// Python-facing iteration boundary (`iterator.__next__()` and `next()`) when the
/// internal iteration protocol reports exhaustion with Java null.
public final class PyStopIteration extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyStopIteration() {
    super("");
  }

  public PyStopIteration(String message) {
    super(message);
  }

  public PyStopIteration(String message, Throwable cause) {
    super(message, cause);
  }
}
