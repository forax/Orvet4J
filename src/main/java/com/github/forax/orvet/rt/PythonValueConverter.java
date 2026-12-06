package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.IdentityHashMap;

import jep.JepException;
import jep.python.PyCallable;
import jep.python.PyObject;

/// Converts values between the Orvet runtime representations and CPython representations.
///
/// The conversion boundary is one-way in each direction:
/// - [expose] converts a raw Python object coming from CPython: primitives become Orvet
///   values, every complex object becomes a [PyForeignObject] (lazily converted later).
/// - [#toPython] converts an Orvet value going into CPython; containers are converted
///   recursively, taking cycles and repeated references into account.
final class PythonValueConverter {
  private PythonValueConverter() {
    throw new AssertionError();
  }

  private static final Object[] EMPTY_ARGS = new Object[0];

  // ---------------------------------------------------------------------------------------------
  // CPython -> Orvet

  /// Converts a raw Python object into its Orvet representation.
  /// see [ForeignPythonRuntime#PRELUDE]
  static Object expose(ForeignPythonRuntime runtime, PyObject object) {
    runtime.checkOwnerThread();
    try {
      // `_orvet_classify` returns a (tag, value) tuple; JEP materializes the tuple
      // as an unmodifiable list. The tag selects the conversion, and the value is
      // already converted for the primitive tags. For the complex tag the element of
      // the tuple is NOT used: JEP's default conversions would have materialized
      // containers as Java collections, so the raw `object` received by this method
      // is wrapped instead, preserving the reference identity.
      var tagged = (java.util.List<?>) runtime.interpreter().invoke("_orvet_classify", object);
      var kind = (String) tagged.get(0);
      var value = tagged.get(1);
      return switch (kind) {
        case "b" -> value;                           // Boolean
        case "i" -> value;                           // Long
        case "I" -> new BigInteger((String) value);  // int too large for a long
        case "d" -> value;                           // Double
        case "s" -> value;                           // String
        case "n" -> PyNone.INSTANCE;                 // Python None
        default -> runtime.wrap(object);             // complex objects stay foreign
      };
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Orvet -> CPython

  /// Converts an Orvet value into a value passable to CPython through JEP.
  ///
  /// Primitives map to their Python equivalents, [PyNone#INSTANCE] maps to Java `null`
  /// (which JEP converts to Python `None`), containers are converted recursively and a
  /// [PyForeignObject] is passed back as the original Python object, without copying.
  static Object toPython(ForeignPythonRuntime runtime, Object value) {
    return toPython(runtime, value, new IdentityHashMap<>());
  }

  private static Object toPython(ForeignPythonRuntime runtime, Object value,
                                 IdentityHashMap<Object, Object> memo) {
    switch (value) {
      case null -> throw new AssertionError("Java null is not an Orvet value");
      case PyNone _ -> {
        return null;  // JEP converts Java null to Python None
      }
      case Boolean b -> {
        return b;
      }
      case Long l -> {
        return l;
      }
      case BigInteger big -> {
        return big;  // JEP converts BigInteger to a Python int
      }
      case Double d -> {
        return d;
      }
      case String s -> {
        return s;
      }
      case PyForeignObject foreign -> {
        if (foreign.runtime() != runtime) {
          throw new PyRuntimeError("a foreign object can not be passed to another Python runtime");
        }
        return foreign.pyObject();  // the original Python object, no copy
      }
      case PyList<?> list -> {
        return convertList(runtime, list, memo);
      }
      case PyTuple tuple -> {
        return convertTuple(runtime, tuple, memo);
      }
      case PyDict<?, ?> dict -> {
        return convertDict(runtime, dict, memo);
      }
      case PyFunction _, PyType _, PyRange _, PySlice _, PyIterator _ ->
          throw new PyTypeError("passing an Orvet '" + value.getClass().getSimpleName()
              + "' to Python is not supported yet");
      default -> throw new PyTypeError("a value of type '" + IntrinsicSupport.typeName(value)
          + "' can not be passed to Python");
    }
  }

  /// Recursive list conversion; the memo preserves the object identity of containers that
  /// appear several times, and a placeholder registered before the elements are converted
  /// terminates cycles without infinite recursion.
  private static PyObject convertList(ForeignPythonRuntime runtime, PyList<?> list,
                                      IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(list);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      // create the python list first, so cycles can refer to it while it is being filled
      var pyObject = runtime.listCallable().callAs(PyObject.class, EMPTY_ARGS);
      memo.put(list, pyObject);
      var append = pyObject.getAttr("append", PyCallable.class);
      for (var i = 0; i < list.size(); i++) {
        append.callAs(PyObject.class, new Object[] { toPython(runtime, list.get(i), memo) });
      }
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// A tuple can not participate in a cycle through itself (it is immutable), so its elements
  /// are converted eagerly and the tuple is built in one call; the memo keeps the identity
  /// of tuples appearing several times.
  private static PyObject convertTuple(ForeignPythonRuntime runtime, PyTuple tuple,
                                       IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(tuple);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      var elements = new ArrayList<Object>(tuple.size());
      for (var i = 0; i < tuple.size(); i++) {
        elements.add(toPython(runtime, tuple.get(i), memo));
      }
      var pyObject = runtime.tupleCallable().callAs(PyObject.class, new Object[] { elements });
      memo.put(tuple, pyObject);
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static PyObject convertDict(ForeignPythonRuntime runtime, PyDict<?, ?> dict,
                                      IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(dict);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      // create the python dict first, so cycles can refer to it while it is being filled
      var pyObject = runtime.dictCallable().callAs(PyObject.class, EMPTY_ARGS);
      memo.put(dict, pyObject);
      var setItem = pyObject.getAttr("__setitem__", PyCallable.class);
      for (var i = 0; i < dict.entryCount(); i++) {
        if (!dict.isLive(i)) {
          continue;
        }
        setItem.callAs(PyObject.class, new Object[] {
            toPython(runtime, dict.keyAt(i), memo),
            toPython(runtime, dict.valueAt(i), memo) });
      }
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }
}
