package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyArithmeticError;
import com.github.forax.orvet.rt.error.PyAssertionError;
import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyEOFError;
import com.github.forax.orvet.rt.error.PyException;
import com.github.forax.orvet.rt.error.PyImportError;
import com.github.forax.orvet.rt.error.PyIndentationError;
import com.github.forax.orvet.rt.error.PyIndexError;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyLookupError;
import com.github.forax.orvet.rt.error.PyMemoryError;
import com.github.forax.orvet.rt.error.PyModuleNotFoundError;
import com.github.forax.orvet.rt.error.PyNameError;
import com.github.forax.orvet.rt.error.PyNotImplementedError;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyRecursionError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PySyntaxError;
import com.github.forax.orvet.rt.error.PySystemExit;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import com.github.forax.orvet.rt.intrinsic.GeneratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import jep.JepException;

/// Implements the foreign operations delegated to CPython: attribute access, callable
/// adaptation entry resolution and function invocation.
///
/// JEP exceptions never leak into the Orvet language runtime: [translate] maps a Python
/// exception to the matching Orvet exception, preserving the Python exception type, the
/// message and the traceback (JEP installs the Python stack frames as Java stack trace
/// elements, which are carried over as the cause).
final class ForeignSupport {
  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  private ForeignSupport() {
    throw new AssertionError();
  }

  private static final MethodHandle INVOKE_FOREIGN;
  static {
    try {
      INVOKE_FOREIGN = LOOKUP.findStatic(ForeignSupport.class, "invokeForeign",
          MethodType.methodType(Object.class, PyFunction.class, Object[].class, PyDict.class));
    } catch (NoSuchMethodException | IllegalAccessException ex) {
      throw new AssertionError(ex);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // attribute access

  /// Python attribute lookup for the `getAttribute` call sites.
  /// The `args` attribute of an exception is supported natively, along with the `value`
  /// attribute of a [PyStopIteration]; the methods of a [PyGenerator] are returned as bound
  /// callables. Any other attribute read on a non-foreign receiver has no generic support yet.
  static Object getAttribute(Object receiver, String name) {
    //FIXME attributes should use a similar mechanism than methodMap (attributeMap?)
    if (receiver instanceof PyBaseException exception) {
      if (name.equals("args")) {
        return TupleIntrinsics.fromArray(exception.args());
      }
      if (exception instanceof PyStopIteration && name.equals("value")) {
        var args = exception.args();
        return args.length == 0 ? PyNone.INSTANCE : args[0];
      }
      throw new PyAttributeError("'" + IntrinsicSupport.typeName(receiver)
          + "' object has no attribute '" + name + "'");
    }
    if (receiver instanceof PyGenerator generator) {
      //FIXME the generator map is recreated each call
      var function = GeneratorIntrinsics.methodMap().get(name);
      if (function == null) {
        throw new PyAttributeError("'" + IntrinsicSupport.typeName(receiver)
            + "' object has no attribute '" + name + "'");
      }
      return function.boundMethod(generator);
    }
    if (!(receiver instanceof PyForeignObject foreign)) {
      throw new UnimplementedFeatureError("'" + IntrinsicSupport.typeName(receiver)
          + "' attribute '" + name + "' not yet implemented");
    }
    return foreign.getAttribute(name);
  }

  // ---------------------------------------------------------------------------------------------
  // invocation

  static MethodHandle resolve() {
    return INVOKE_FOREIGN;
  }

  /// Invokes the foreign callable of the adapter `function` with Orvet values.
  static Object invokeForeign(PyFunction function, Object[] args, PyDict<?,?> kwargs) {
    if (!(function.code.context() instanceof PyFunction.ForeignContext(var runtime, var callable, _))) {
      throw new AssertionError("not a foreign context");
    }

    return runtime.call(callable, args, kwargs);
  }

  // ---------------------------------------------------------------------------------------------
  // exception translation

  /// Prefix JEP puts in front of the message of a Python exception, with the Python type name.
  private static final String CLASS_PREFIX = "<class '";

  /// Maps a JEP exception to an Orvet Python exception.
  ///
  /// The Python exception type, the message and the traceback are preserved: the JEP
  /// exception becomes the cause, and its stack trace contains the Python frames.
  /// Thread-ownership violations and other JVM-side failures become [PyRuntimeError].
  static PyBaseException translate(JepException e) {
    var message = String.valueOf(e.getMessage());
    if (message.startsWith(CLASS_PREFIX)) {
      var end = message.indexOf("'>: ", CLASS_PREFIX.length());
      if (end > 0) {
        var typeName = message.substring(CLASS_PREFIX.length(), end);
        var detail = message.substring(end + "'>: ".length());
        var translated = fromPythonType(typeName, detail, e);
        if (translated != null) {
          return translated;
        }
        // an exception type without an Orvet equivalent keeps its type name in the message
        return new PyException(typeName + ": " + detail, e);
      }
    }
    return new PyRuntimeError(message, e);
  }

  private static PyBaseException fromPythonType(String typeName, String detail, JepException cause) {
    return switch (typeName) {
      case "BaseException" -> new PyBaseException(detail, cause);
      case "Exception" -> new PyException(detail, cause);
      case "SystemExit" -> new PySystemExit(detail, cause);
      case "TypeError" -> new PyTypeError(detail, cause);
      case "AttributeError" -> new PyAttributeError(detail, cause);
      case "ImportError" -> new PyImportError(detail, cause);
      case "ModuleNotFoundError" -> new PyModuleNotFoundError(detail, cause);
      case "ValueError" -> new PyValueError(detail, cause);
      case "IndexError" -> new PyIndexError(detail, cause);
      case "KeyError" -> new PyKeyError(detail, cause);
      case "ZeroDivisionError" -> new PyZeroDivisionError(detail, cause);
      case "NameError" -> new PyNameError(detail, cause);
      case "OverflowError" -> new PyOverflowError(detail, cause);
      case "ArithmeticError" -> new PyArithmeticError(detail, cause);
      case "LookupError" -> new PyLookupError(detail, cause);
      case "AssertionError" -> new PyAssertionError(detail, cause);
      case "EOFError" -> new PyEOFError(detail, cause);
      case "MemoryError" -> new PyMemoryError(detail, cause);
      case "NotImplementedError" -> new PyNotImplementedError(detail, cause);
      case "RecursionError" -> new PyRecursionError(detail, cause);
      case "SyntaxError" -> new PySyntaxError(detail, cause);
      case "IndentationError" -> new PyIndentationError(detail, cause);
      case "RuntimeError" -> new PyRuntimeError(detail, cause);
      case "StopIteration" -> new PyStopIteration(detail, cause);
      default -> null;
    };
  }
}
