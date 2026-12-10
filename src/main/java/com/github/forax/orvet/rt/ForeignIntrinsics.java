package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyUnconvertibleError;

import java.math.BigInteger;

import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;

import static com.github.forax.orvet.rt.ForeignPythonRuntime.CallableKind;
import static com.github.forax.orvet.rt.ForeignPythonRuntime.OpKind;

/// The foreign operations delegated to CPython, one explicit public method per supported
/// operation.
///
/// The foreign object detected by the generic slow path of an intrinsic is always passed as
/// the first argument: its runtime is the owner of the operation (its runtime is non-null by
/// construction) and supplies the thread ownership check, the interpreter and the reference
/// lifetime management. Each method resolves the matching `operator` function or builtin
/// lazily in that runtime, and invokes it with the [ForeignPythonRuntime#invoke] method:
/// the Python operation and the classification of its result happen in one Python
/// invocation, through the `_orvet_invoke` dispatcher.
///
/// Two result disciplines coexist, following Python's protocols:
/// - the arithmetic, bitwise, shift, in-place, item and conversion operations return the
///   Python result unchanged after classification (an Orvet primitive or a [PyForeignObject]);
/// - the comparison and membership operations return a Java boolean, using the
///   [ForeignPythonRuntime#invokeBool] boolean dispatcher, which applies Python truthiness
///   to the result of the operation inside the same Python invocation, because a rich
///   comparison may return an arbitrary object whose truthiness decides the outcome.
///   The explicit [truthy] operation is still used by [logicalNot] and by the identity-aware
///   equality [sameOrEqual].
public final class ForeignIntrinsics {
  private ForeignIntrinsics() {
    throw new AssertionError();
  }

  // ---------------------------------------------------------------------------------------------
  // invocation helpers

  /// Resolves the operator function `operator` in the runtime of `foreign` and invokes it
  /// with the operands, through the runtime's single invocation method.
  private static Object invokeOperator(PyForeignObject foreign, ForeignPythonRuntime.OpKind opKind, Object... operands) {
    var runtime = foreign.runtime();
    return runtime.invoke(runtime.operator(opKind), operands);
  }

  /// Resolves the operator function `operator` in the runtime of `foreign` and invokes it
  /// through the boolean dispatcher, which applies Python truthiness to the result of the
  /// operation inside the same Python invocation; used by the comparisons and the
  /// membership test, whose results may be arbitrary objects.
  private static boolean invokeBoolOperator(PyForeignObject foreign, ForeignPythonRuntime.OpKind opKind, Object... operands) {
    var runtime = foreign.runtime();
    return runtime.invokeBool(runtime.operator(opKind), operands);
  }

  /// Resolves the callable `callable` in the runtime of `foreign` and invokes it with the
  /// operands, through the runtime's single invocation method.
  private static Object invokeCallable(PyForeignObject foreign, CallableKind callableKind, Object... operands) {
    var runtime = foreign.runtime();
    return runtime.invoke(runtime.callable(callableKind), operands);
  }

  // ---------------------------------------------------------------------------------------------
  // arithmetic (binary)

  public static Object add(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.ADD, left, right);
  }

  public static Object subtract(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.SUB, left, right);
  }

  public static Object multiply(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.MUL, left, right);
  }

  public static Object trueDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.TRUE_DIV, left, right);
  }

  public static Object floorDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.FLOOR_DIV, left, right);
  }

  public static Object modulo(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.MOD, left, right);
  }

  public static Object power(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.POW, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // shifts

  public static Object leftShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.LSHIFT, left, right);
  }

  public static Object rightShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.RSHIFT, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // bitwise

  public static Object bitAnd(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.AND, left, right);
  }

  public static Object bitOr(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.OR, left, right);
  }

  public static Object bitXor(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.XOR, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // unary arithmetic: the Python result is returned unchanged after exposure,
  // never converted with truthiness (unlike the comparisons)

  public static Object negate(PyForeignObject foreign, Object operand) {
    return invokeOperator(foreign, OpKind.NEG, operand);
  }

  public static Object positive(PyForeignObject foreign, Object operand) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.POS, operand);
  }

  public static Object invert(PyForeignObject foreign, Object operand) {
    return invokeOperator(foreign, OpKind.INVERT, operand);
  }

  // ---------------------------------------------------------------------------------------------
  // in-place arithmetic, shifts and bitwise:
  // `operator.i*` applies the `__i*__` protocol with the Python fallbacks
  // (NotImplemented falls back to the plain operation, then to the reflected one)

  public static Object inplaceAdd(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.IADD, left, right);
  }

  public static Object inplaceSubtract(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.ISUB, left, right);
  }

  public static Object inplaceMultiply(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.IMUL, left, right);
  }

  public static Object inplaceTrueDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.IDIV, left, right);
  }

  public static Object inplaceFloorDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.IFLOOR_DIV, left, right);
  }

  public static Object inplaceModulo(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.IMOD, left, right);
  }

  public static Object inplacePower(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.IPOW, left, right);
  }

  public static Object inplaceLeftShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.ILSHIFT, left, right);
  }

  public static Object inplaceRightShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.IRSHIFT, left, right);
  }

  public static Object inplaceAnd(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.IAND, left, right);
  }

  public static Object inplaceOr(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.IOR, left, right);
  }

  public static Object inplaceXor(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator(foreign, OpKind.IXOR, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // comparisons: Python rich comparisons may return any object, so every result is decided
  // by Python truthiness inside the boolean dispatcher (`_orvet_invoke_bool` applies the
  // Python `bool` builtin to the result of the operation in the same Python invocation);
  // `ne` uses `operator.ne` directly, because `__ne__` can be implemented independently
  // of `__eq__`.
  //
  // The other operand (or on of its item) may have no Python representation,
  // the invocation then raises a PyUnconvertibleError before reaching CPython.

  public static boolean equal(PyForeignObject foreign, Object left, Object right) {
    try {
      return invokeBoolOperator(foreign, OpKind.EQ, left, right);
    } catch (PyUnconvertibleError _) {
      return false;  // the other operand has no Python representation
    }
  }

  public static boolean notEqual(PyForeignObject foreign, Object left, Object right) {
    try {
      return invokeBoolOperator(foreign, OpKind.NE, left, right);
    } catch (PyUnconvertibleError _) {
      return true;  // the other operand has no Python representation
    }
  }

  public static boolean lessThan(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator(foreign, OpKind.LT, left, right);
  }

  public static boolean lessOrEqual(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator(foreign, OpKind.LE, left, right);
  }

  public static boolean greaterThan(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator(foreign, OpKind.GT, left, right);
  }

  public static boolean greaterOrEqual(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator(foreign, ForeignPythonRuntime.OpKind.GE, left, right);
  }

  /// Identity-aware equality: Java reference identity first (two references to the same
  /// wrapper denote the same Python object), then Python identity `is` (two different
  /// wrappers can represent the same underlying CPython object), then Python equality.
  /// The identity-first behavior matches the native container comparison.
  public static boolean sameOrEqual(PyForeignObject foreign, Object left, Object right) {
    if (left == right) {
      return true;
    }
    try {
      if ((Boolean) invokeOperator(foreign, OpKind.IS, left, right)) {
        return true;
      }
      return truthy(foreign, invokeOperator(foreign, ForeignPythonRuntime.OpKind.EQ, left, right));
    } catch (PyUnconvertibleError _) {
      return false;  // the other operand has no Python representation
    }
  }

  // ---------------------------------------------------------------------------------------------
  // boolean

  /// The truthiness of `value` as a Java boolean, using the Python `bool` builtin so a
  /// custom `__bool__` or `__len__` is honored. Comparison results are converted with
  /// this operation.
  public static boolean truthy(PyForeignObject foreign, Object value) {
    return (Boolean) invokeCallable(foreign, ForeignPythonRuntime.CallableKind.BOOL, value);
  }

  /// The logical negation (`not x`), distinct from the arithmetic negation of [negate].
  /// TODO implement is/is not
  public static boolean logicalNot(PyForeignObject foreign, Object value) {
    return !truthy(foreign, value);
  }

  // ---------------------------------------------------------------------------------------------
  // containers

  public static long length(PyForeignObject foreign) {
    var result = invokeCallable(foreign, ForeignPythonRuntime.CallableKind.LEN, foreign);
    if (!(result instanceof Long length)) {
      throw new PyTypeError("'" + IntrinsicSupport.typeName(result)
          + "' object cannot be interpreted as an integer");
    }
    return length;
  }

  public static Object getItem(PyForeignObject foreign, Object index) {
    return invokeOperator(foreign, OpKind.GETITEM, foreign, index);
  }

  public static Object setItem(PyForeignObject foreign, Object index, Object value) {
    return invokeOperator(foreign, ForeignPythonRuntime.OpKind.SETITEM, foreign, index, value);
  }

  public static Object deleteItem(PyForeignObject foreign, Object index) {
    return invokeOperator(foreign, OpKind.DELITEM, foreign, index);
  }

  // ---------------------------------------------------------------------------------------------
  // iteration

  /// Creates the iterator of a foreign iterable with the Python `iter` builtin and wraps
  /// it in a [PyIterator.ForeignIterator]; `iter()` itself raises the Python error when
  /// the object is not iterable.
  public static PyIterator iterator(PyForeignObject foreign) {
    var result = invokeCallable(foreign, ForeignPythonRuntime.CallableKind.ITER, foreign);
    if (!(result instanceof PyForeignObject iterator)) {
      throw new PyTypeError("'" + IntrinsicSupport.typeName(result) + "' object is not iterable");
    }
    return new PyIterator.ForeignIterator(iterator);
  }

  /// One step of a foreign iteration: the prelude helper `_orvet_next` returns the next
  /// Python value, or the private stop sentinel when the Python iterator is exhausted,
  /// which the dispatcher classification translates into the Java null of the Orvet
  /// protocol. A Python `None` is never confused with the end of the iteration.
  public static Object next(PyIterator.ForeignIterator iterator) {
    return invokeCallable(iterator.foreign(), ForeignPythonRuntime.CallableKind.NEXT, iterator.foreign());
  }

  // ---------------------------------------------------------------------------------------------
  // other operations

  /// Python membership: `operator.contains(container, item)` is `item in container`.
  /// An item with no Python representation is never contained in a foreign container,
  /// so the membership is answered locally with false instead of raising.
  public static boolean contains(PyForeignObject foreign, Object item) {
    try {
      return invokeBoolOperator(foreign, OpKind.CONTAINS, foreign, item);
    } catch (PyUnconvertibleError _) {
      return false;
    }
  }

  public static long hash(PyForeignObject foreign) {
    var result = invokeCallable(foreign, ForeignPythonRuntime.CallableKind.HASH, foreign);
    if (!(result instanceof Long hash)) {
      throw new PyTypeError("__hash__ method should return an integer, not '"
          + IntrinsicSupport.typeName(result) + "'");
    }
    return hash;
  }

  public static String str(PyForeignObject foreign) {
    return stringResult(foreign, ForeignPythonRuntime.CallableKind.STR, "__str__", foreign);
  }

  public static String repr(PyForeignObject foreign) {
    return stringResult(foreign, ForeignPythonRuntime.CallableKind.REPR, "__repr__", foreign);
  }

  /// Python `format(value, spec)`: the `__format__` protocol with the format-spec
  /// mini-language evaluated by CPython.
  public static String format(PyForeignObject foreign, Object spec) {
    return stringResult(foreign, ForeignPythonRuntime.CallableKind.FORMAT, "__format__", foreign, spec);
  }

  /// The type of a foreign object as a foreign Python type object: arbitrary Python
  /// classes can not be represented by a [PyType]. The returned foreign object remains
  /// callable and supports attribute lookup through the foreign-object mechanisms.
  public static Object type(PyForeignObject foreign) {
    return invokeCallable(foreign, ForeignPythonRuntime.CallableKind.TYPE, foreign);
  }

  /// Python `int(value)`: the result is a Long, or a BigInteger when the Python int
  /// does not fit in a long.
  public static Object intValue(PyForeignObject foreign) {
    return intResult(foreign);
  }

  /// Python `float(value)`.
  public static double floatValue(PyForeignObject foreign) {
    var result = invokeCallable(foreign, ForeignPythonRuntime.CallableKind.FLOAT, foreign);
    if (!(result instanceof Double floating)) {
      throw new PyTypeError("__float__ returned non-float (type " + IntrinsicSupport.typeName(result) + ")");
    }
    return floating;
  }

  /// The Python type name of a foreign object, for error messages.
  public static String typeName(PyForeignObject foreign) {
    return foreign.runtime().typeName(foreign);
  }

  // ---------------------------------------------------------------------------------------------
  // result helpers

  /// Checks and returns a Python result that must be a string (`__str__`, `__repr__`
  /// and `__format__` protocols).
  private static String stringResult(PyForeignObject foreign, ForeignPythonRuntime.CallableKind callableKind, String protocol,
                                     Object... operands) {
    var result = invokeCallable(foreign, callableKind, operands);
    if (!(result instanceof String text)) {
      throw new PyTypeError(protocol + " returned non-string (type " + IntrinsicSupport.typeName(result) + ")");
    }
    return text;
  }

  /// Checks and returns a Python result that must be an int (`__int__` protocol): a Long
  /// when the Python int fits in a long, a BigInteger otherwise.
  private static Object intResult(PyForeignObject foreign) {
    var result = invokeCallable(foreign, CallableKind.INT, foreign);
    if (!(result instanceof Long || result instanceof BigInteger)) {
      throw new PyTypeError("__int__ returned non-int (type " + IntrinsicSupport.typeName(result) + ")");
    }
    return result;
  }
}
