package com.github.forax.orvet.rt.error;

import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;

import java.io.Serial;

/// Runtime representation of the Python StopIteration exception, raised by the
/// Python-facing iteration boundary (`iterator.__next__()` and `next()`) when the
/// internal iteration protocol reports exhaustion with Java null.
///
/// A generator ending with `return value` reports that value as the argument of the
/// [PyStopIteration] raised at the completion of the body.
public final class PyStopIteration extends PyException {
  @Serial
  private static final long serialVersionUID = 1L;

  private static final Object[] EMPTY = new Object[0];

  public PyStopIteration() {
    super(EMPTY, "");
  }

  /// A StopIteration carrying a value, the Python `StopIteration(value)`: the raw value
  /// becomes the only element of `args`.
  public PyStopIteration(Object value) {
    super(new Object[] { value }, StringIntrinsics.$str$(value));
  }

  public PyStopIteration(String message) {
    super(message);
  }

  public PyStopIteration(String message, Throwable cause) {
    super(message, cause);
  }

  public PyStopIteration(Object[] args, String message) {
    super(args, message);
  }
}
