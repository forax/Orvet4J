package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyTypeError;

import java.util.List;

import jep.python.PyCallable;
import jep.python.PyObject;

/// A reference to a complex Python object owned by CPython.
///
/// Every complex Python value crossing from CPython into Orvet is represented by this class:
/// modules, functions, classes, instances, bound methods, lists, dictionaries, tuples,
/// iterators, NumPy arrays and extension objects.
///
/// The wrapper preserves the identity of the underlying Python object: it is a reference,
/// not a copy. Python equality and identity are different operations, so `equals()` is not
/// delegated to CPython; the default Java identity semantics apply until foreign equality
/// is implemented with Python semantics.
///
/// JEP objects are an implementation detail and are never exposed through the public API.
public final class PyForeignObject {
  private final ForeignPythonRuntime runtime;
  final PyObject object;

  /// The [PyFunction] adapter, created on the first call, `null` until then.
  private volatile PyFunction function;

  PyForeignObject(ForeignPythonRuntime runtime, PyObject object) {
    this.runtime = runtime;
    this.object = object;
  }

  /// The runtime that owns the underlying Python object; the single source of truth for
  /// interpreter ownership, thread ownership, object access validation and reference lifetime.
  ForeignPythonRuntime runtime() {
    return runtime;
  }

  /// The underlying JEP object; package-private, the JEP types never leave the runtime package.
  PyObject pyObject() {
    return object;
  }

  /// Python attribute lookup; the result is an Orvet primitive or a [PyForeignObject].
  ///
  /// @throws com.github.forax.orvet.rt.error.PyAttributeError if the Python attribute lookup fails
  public Object getAttribute(String name) {
    return runtime.getAttribute(this, name);
  }

  /// Adapts this foreign object into an Orvet [PyFunction] when Orvet attempts to call it.
  ///
  /// The object itself remains a [PyForeignObject]: a callable instance keeps supporting
  /// attribute access, and the cached adapter is only an invocation adapter. The adapter is
  /// created once and reused for subsequent calls.
  ///
  /// @throws PyTypeError if the underlying Python object is not callable
  public PyFunction asFunction() {
    var cached = function;  // volatile read
    if (cached != null) {
      return cached;
    }
    runtime.checkOwnerThread();
    synchronized (this) {
      cached = function;  // volatile read
      if (cached != null) {
        return cached;
      }
      if (!(object instanceof PyCallable callable)) {
        throw new PyTypeError("'" + runtime.typeName(this) + "' object is not callable");
      }
      // a variadic function with a keyword-rest parameter: CPython itself performs the
      // argument binding (positional, keywords, defaults, validation)
      var code = PyFunction.Code.builtin("<foreign>", List.of(), PyFunction.VARARGS | PyFunction.KWARGS,
          0, 0, 0,
          new PyFunction.ForeignContext(runtime, callable, this /*not GCable*/));
      cached = new PyFunction(code, new Object[0], new Object[0]);

      function = cached;  // volatile write
      return cached;
    }
  }

  /// True if this wrapper was already adapted into a [PyFunction]; does not access CPython.
  boolean hasFunctionAdapter() {
    return function != null;
  }

  @Override
  public String toString() {
    // never access CPython from toString: the current thread may not be the owner thread
    return "<foreign python object>";
  }
}
