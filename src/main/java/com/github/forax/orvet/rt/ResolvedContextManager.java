package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyNotImplementedError;
import jep.python.PyCallable;

public final class ResolvedContextManager {
  private final PyForeignObject manager;
  private final PyCallable enter;
  private final PyCallable exit;

  ResolvedContextManager(PyForeignObject manager, PyCallable enter, PyCallable exit) {
    this.manager = manager;
    this.enter = enter;
    this.exit = exit;
    super();
  }

  /// Invokes the resolved `__enter__` and returns its result, the value bound to the optional
  /// `as` target of the `with` statement.
  public Object enter() {
    return manager.runtime().invoke0(enter);
  }

  /// Invokes the resolved `__exit__`.
  public Object exit(Object exceptionType, Object exception, Object traceback) {
    return manager.runtime().invoke(exit, exceptionType, exception, traceback);
  }

  /// Invokes the resolved `__exit__` extracting the information from the `throwable`.
  public Object exit(Throwable throwable) {
    if (manager.runtime().exitWithException(exit, throwable)) {
      throw new PyNotImplementedError("context manager exception suppression is not implemented");
    }
    return false;
  }
}
