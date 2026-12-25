package com.github.forax.orvet.rt.error;

import java.io.Serial;

/// Runtime representation of the Python Exception exception.
public sealed class PyException extends PyBaseException
    permits PyArithmeticError, PyAssertionError, PyAttributeError, PyEOFError, PyImportError,
            PyLookupError, PyMemoryError, PyNameError, PyRuntimeError, PyStopIteration, PySyntaxError,
            PyTypeError, PyValueError {
  @Serial
  private static final long serialVersionUID = 1L;

  public PyException(String message) {
    super(message);
  }

  public PyException(String message, Throwable cause) {
    super(message, cause);
  }

  public PyException(Object[] args, String message) {
    super(args, message);
  }
}
