package com.github.forax.orvet.rt;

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

  /// Invokes the retained `__enter__` and returns its result, the value bound to the optional
  /// `as` target of the `with` statement.
  public Object enter() {
    return manager.runtime().invoke0(enter);
  }

  /// Invokes the retained `__exit__` with the exception triple `(excType, exc, traceback)`:
  /// `(None, None, None)` on the normal path, the values of [ContextManagerIntrinsics#exceptionTriple]
  /// when the suite failed. Returns the raw result of `__exit__`; the caller decides, with
  /// Python truthiness, whether the exception is suppressed.
  public Object exit(Object excType, Object exc, Object traceback) {
    return manager.runtime().invoke(exit, excType, exc, traceback);
  }

  /// The Python exception triple `(type, value, traceback)` of `throwable`, built inside
  /// CPython by the runtime; the single exception-conversion helper between the Java exception
  /// of the protected range and the values a foreign `__exit__` expects.
  public Object exceptionTriple(Throwable throwable) {
    return manager.runtime().exceptionTriple(throwable);
  }
}
