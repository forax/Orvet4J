package com.github.forax.orvet.rt.error;

import java.io.Serial;
import java.util.Arrays;

/// Runtime representation of the Python BaseException exception
public sealed class PyBaseException extends RuntimeException permits PyException, PyGeneratorExit, PySystemExit {
  @Serial
  private static final long serialVersionUID = 1L;

  private final Object[] args;

  /// An exception raised by the runtime itself: its message is diagnostic and its Python
  /// `args` only contain that message.
  public PyBaseException(String message) {
    this.args = null;
    super(message);
  }

  public PyBaseException(String message, Throwable cause) {
    this.args = null;
    super(message, cause);
  }

  /// An exception created by Python code (`ValueError(42)`): `args` are the raw arguments
  /// of the constructor, exposed by the Python `args` attribute, and the message is derived
  /// from them by the caller.
  public PyBaseException(Object[] args, String message) {
    this.args = Arrays.copyOf(args, args.length);
    super(message);
  }

  /// The tuple of the constructor arguments, the Python `args` attribute of the exception.
  public Object[] args() {
    if (args == null) {
      return new Object[] { getMessage() };
    }
    return Arrays.copyOf(args, args.length);
  }
}
