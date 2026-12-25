package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python GeneratorExit exception, thrown into a generator
/// by its `close()` method so the finalizers of the body can run.
///
/// Like in CPython, it derives from BaseException (not Exception), so a bare `except` or
/// an explicit `except GeneratorExit` catches it but `except Exception` does not.
public final class PyGeneratorExit extends PyBaseException {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyGeneratorExit() {
    super(new Object[0], "");
  }

  public PyGeneratorExit(String message) {
    super(message);
  }

  public PyGeneratorExit(String message, Throwable cause) {
    super(message, cause);
  }

  public PyGeneratorExit(Object[] args, String message) {
    super(args, message);
  }
}
