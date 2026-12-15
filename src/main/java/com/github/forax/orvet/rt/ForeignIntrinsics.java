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
/// lazily in that runtime, and invokes it through one of the fixed-arity invocation methods
/// of the runtime ([#invokeOperator1], [#invokeOperator2], [#invokeCallable1],
/// [#invokeCallable2], [#invokeBoolOperator2] or [#invokeBoolCallable1]): the Python
/// operation and the classification of its result happen in one Python invocation, through
/// the `_orvet_invoke` dispatcher. When every operand is one of the four primitive types
/// eligible for the primitive fast path (Long, BigInteger, Double, String), the value is
/// passed to CPython without any conversion work; in particular an arithmetic operation
/// involving a [PyForeignObject] and a Long keeps the generic conversion path. Item
/// assignment, with its three operands, keeps the generic invocation.
///
/// Two result disciplines coexist, following Python's protocols:
/// - the arithmetic, bitwise, shift, in-place, item and conversion operations return the
///   Python result unchanged after classification (an Orvet primitive or a [PyForeignObject]);
/// - the comparison and membership operations return a Java boolean, using the
///   [ForeignPythonRuntime#invokeBool2] boolean dispatcher, which applies Python truthiness
///   to the result of the operation inside the same Python invocation, because a rich
///   comparison may return an arbitrary object whose truthiness decides the outcome.
///   The explicit [truthy] operation, backed by the same boolean dispatcher through
///   [ForeignPythonRuntime#invokeBool1], is still used by [logicalNot] and by the
///   identity-aware equality [sameOrEqual].
public final class ForeignIntrinsics {
  private ForeignIntrinsics() {
    throw new AssertionError();
  }

  // ---------------------------------------------------------------------------------------------
  // invocation helpers

  /// Resolves the operator function and invoke it
  private static Object invokeOperator1(PyForeignObject foreign, ForeignPythonRuntime.OpKind opKind, Object operand) {
    var runtime = foreign.runtime();
    return runtime.invoke1(runtime.operator(opKind), operand);
  }

  /// Resolves the operator function and invoke it
  private static Object invokeOperator2(PyForeignObject foreign, ForeignPythonRuntime.OpKind opKind, Object left, Object right) {
    var runtime = foreign.runtime();
    return runtime.invoke2(runtime.operator(opKind), left, right);
  }

  /// Resolves the operator function and invoke it
  private static Object invokeOperator3(PyForeignObject foreign, ForeignPythonRuntime.OpKind opKind, Object operand1, Object operand2, Object operand3) {
    var runtime = foreign.runtime();
    return runtime.invoke(runtime.operator(opKind), operand1, operand2, operand3);
  }

  /// Resolve the operator function using the boolean dispatcher
  private static boolean invokeBoolOperator2(PyForeignObject foreign, ForeignPythonRuntime.OpKind opKind, Object left, Object right) {
    var runtime = foreign.runtime();
    return runtime.invokeBool2(runtime.operator(opKind), left, right);
  }

  /// Resolves the callable and invoke it
  private static Object invokeCallable1(PyForeignObject foreign, CallableKind callableKind, Object operand) {
    var runtime = foreign.runtime();
    return runtime.invoke1(runtime.callable(callableKind), operand);
  }

  /// Resolves the callable and invoke it
  private static Object invokeCallable2(PyForeignObject foreign, CallableKind callableKind, Object operand1, Object operand2) {
    var runtime = foreign.runtime();
    return runtime.invoke2(runtime.callable(callableKind), operand1, operand2);
  }

  /// Resolves the callable using the boolean dispatcher
  private static boolean invokeBoolCallable1(PyForeignObject foreign, CallableKind callableKind, Object operand) {
    var runtime = foreign.runtime();
    return runtime.invokeBool1(runtime.callable(callableKind), operand);
  }

  // ---------------------------------------------------------------------------------------------
  // arithmetic (binary)

  public static Object add(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.ADD, left, right);
  }

  public static Object subtract(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.SUB, left, right);
  }

  public static Object multiply(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.MUL, left, right);
  }

  public static Object trueDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.TRUE_DIV, left, right);
  }

  public static Object floorDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.FLOOR_DIV, left, right);
  }

  public static Object modulo(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.MOD, left, right);
  }

  public static Object power(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.POW, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // shifts

  public static Object leftShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.LSHIFT, left, right);
  }

  public static Object rightShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.RSHIFT, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // bitwise

  public static Object bitAnd(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.AND, left, right);
  }

  public static Object bitOr(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.OR, left, right);
  }

  public static Object bitXor(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.XOR, left, right);
  }

  // ---------------------------------------------------------------------------------------------
  // unary arithmetic: the Python result is returned unchanged after exposure,
  // never converted with truthiness (unlike the comparisons)

  public static Object negate(PyForeignObject foreign, Object operand) {
    return invokeOperator1(foreign, OpKind.NEG, operand);
  }

  public static Object positive(PyForeignObject foreign, Object operand) {
    return invokeOperator1(foreign, ForeignPythonRuntime.OpKind.POS, operand);
  }

  public static Object invert(PyForeignObject foreign, Object operand) {
    return invokeOperator1(foreign, OpKind.INVERT, operand);
  }

  // ---------------------------------------------------------------------------------------------
  // in-place arithmetic, shifts and bitwise:
  // `operator.i*` applies the `__i*__` protocol with the Python fallbacks
  // (NotImplemented falls back to the plain operation, then to the reflected one)

  public static Object inplaceAdd(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.IADD, left, right);
  }

  public static Object inplaceSubtract(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.ISUB, left, right);
  }

  public static Object inplaceMultiply(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.IMUL, left, right);
  }

  public static Object inplaceTrueDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.IDIV, left, right);
  }

  public static Object inplaceFloorDivide(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.IFLOOR_DIV, left, right);
  }

  public static Object inplaceModulo(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.IMOD, left, right);
  }

  public static Object inplacePower(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.IPOW, left, right);
  }

  public static Object inplaceLeftShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.ILSHIFT, left, right);
  }

  public static Object inplaceRightShift(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.IRSHIFT, left, right);
  }

  public static Object inplaceAnd(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.IAND, left, right);
  }

  public static Object inplaceOr(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, ForeignPythonRuntime.OpKind.IOR, left, right);
  }

  public static Object inplaceXor(PyForeignObject foreign, Object left, Object right) {
    return invokeOperator2(foreign, OpKind.IXOR, left, right);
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
      return invokeBoolOperator2(foreign, OpKind.EQ, left, right);
    } catch (PyUnconvertibleError _) {
      return false;  // the other operand has no Python representation
    }
  }

  public static boolean notEqual(PyForeignObject foreign, Object left, Object right) {
    try {
      return invokeBoolOperator2(foreign, OpKind.NE, left, right);
    } catch (PyUnconvertibleError _) {
      return true;  // the other operand has no Python representation
    }
  }

  public static boolean lessThan(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator2(foreign, OpKind.LT, left, right);
  }

  public static boolean lessOrEqual(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator2(foreign, OpKind.LE, left, right);
  }

  public static boolean greaterThan(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator2(foreign, OpKind.GT, left, right);
  }

  public static boolean greaterOrEqual(PyForeignObject foreign, Object left, Object right) {
    return invokeBoolOperator2(foreign, ForeignPythonRuntime.OpKind.GE, left, right);
  }

  /// Python identity comparison. Unlike [#sameOrEqual], this never falls back to equality.
  public static boolean is(PyForeignObject foreign, Object left, Object right) {
    if (left == right) {
      return true;
    }
    try {
      return (Boolean) invokeOperator2(foreign, OpKind.IS, left, right);
    } catch (PyUnconvertibleError _) {
      return false;  // the other operand has no Python representation
    }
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
      if ((Boolean) invokeOperator2(foreign, OpKind.IS, left, right)) {
        return true;
      }
      return truthy(foreign, invokeOperator2(foreign, ForeignPythonRuntime.OpKind.EQ, left, right));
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
    return invokeBoolCallable1(foreign, ForeignPythonRuntime.CallableKind.BOOL, value);
  }

  /// The logical negation (`not x`), distinct from the arithmetic negation of [negate].
  /// TODO implement is/is not
  public static boolean logicalNot(PyForeignObject foreign, Object value) {
    return !truthy(foreign, value);
  }

  // ---------------------------------------------------------------------------------------------
  // containers

  public static long length(PyForeignObject foreign) {
    var result = invokeCallable1(foreign, ForeignPythonRuntime.CallableKind.LEN, foreign);
    if (!(result instanceof Long length)) {
      throw new PyTypeError("'" + IntrinsicSupport.typeName(result)
          + "' object cannot be interpreted as an integer");
    }
    return length;
  }

  public static Object getItem(PyForeignObject foreign, Object index) {
    return invokeOperator2(foreign, OpKind.GETITEM, foreign, index);
  }

  public static Object setItem(PyForeignObject foreign, Object index, Object value) {
    return invokeOperator3(foreign, ForeignPythonRuntime.OpKind.SETITEM, foreign, index, value);
  }

  public static Object deleteItem(PyForeignObject foreign, Object index) {
    return invokeOperator2(foreign, OpKind.DELITEM, foreign, index);
  }

  // ---------------------------------------------------------------------------------------------
  // iteration

  /// Creates the iterator of a foreign iterable with the Python `iter` builtin and wraps
  /// it in a [PyIterator.ForeignIterator]; `iter()` itself raises the Python error when
  /// the object is not iterable.
  public static PyIterator iterator(PyForeignObject foreign) {
    var result = invokeCallable1(foreign, ForeignPythonRuntime.CallableKind.ITER, foreign);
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
    return invokeCallable1(iterator.foreign(), ForeignPythonRuntime.CallableKind.NEXT, iterator.foreign());
  }

  // ---------------------------------------------------------------------------------------------
  // other operations

  /// Python membership: `operator.contains(container, item)` is `item in container`.
  /// An item with no Python representation is never contained in a foreign container,
  /// so the membership is answered locally with false instead of raising.
  public static boolean contains(PyForeignObject foreign, Object item) {
    try {
      return invokeBoolOperator2(foreign, OpKind.CONTAINS, foreign, item);
    } catch (PyUnconvertibleError _) {
      return false;
    }
  }

  public static long hash(PyForeignObject foreign) {
    var result = invokeCallable1(foreign, ForeignPythonRuntime.CallableKind.HASH, foreign);
    if (!(result instanceof Long hash)) {
      throw new PyTypeError("__hash__ method should return an integer, not '"
          + IntrinsicSupport.typeName(result) + "'");
    }
    return hash;
  }

  public static String str(PyForeignObject foreign) {
    return stringResult1(foreign, ForeignPythonRuntime.CallableKind.STR, "__str__", foreign);
  }

  public static String repr(PyForeignObject foreign) {
    return stringResult1(foreign, ForeignPythonRuntime.CallableKind.REPR, "__repr__", foreign);
  }

  /// Python `format(value, spec)`: the `__format__` protocol with the format-spec
  /// mini-language evaluated by CPython.
  public static String format(PyForeignObject foreign, Object spec) {
    return stringResult2(foreign, ForeignPythonRuntime.CallableKind.FORMAT, "__format__", foreign, spec);
  }

  /// The type of a foreign object as a foreign Python type object: arbitrary Python
  /// classes can not be represented by a [PyType]. The returned foreign object remains
  /// callable and supports attribute lookup through the foreign-object mechanisms.
  public static Object type(PyForeignObject foreign) {
    return invokeCallable1(foreign, ForeignPythonRuntime.CallableKind.TYPE, foreign);
  }

  /// Python `int(value)`: the result is a Long, or a BigInteger when the Python int
  /// does not fit in a long.
  public static Object intValue(PyForeignObject foreign) {
    return intResult(foreign);
  }

  /// Python `float(value)`.
  public static double floatValue(PyForeignObject foreign) {
    var result = invokeCallable1(foreign, ForeignPythonRuntime.CallableKind.FLOAT, foreign);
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

  /// Checks and returns a Python result that must be a string (`__str__` and `__repr__`
  /// protocols), invoked with one operand.
  private static String stringResult1(PyForeignObject foreign, ForeignPythonRuntime.CallableKind callableKind, String protocol,
                                      Object operand) {
    var result = invokeCallable1(foreign, callableKind, operand);
    if (!(result instanceof String text)) {
      throw new PyTypeError(protocol + " returned non-string (type " + IntrinsicSupport.typeName(result) + ")");
    }
    return text;
  }

  /// Checks and returns a Python result that must be a string (`__format__` protocol),
  /// invoked with two operands.
  private static String stringResult2(PyForeignObject foreign, ForeignPythonRuntime.CallableKind callableKind, String protocol,
                                      Object operand1, Object operand2) {
    var result = invokeCallable2(foreign, callableKind, operand1, operand2);
    if (!(result instanceof String text)) {
      throw new PyTypeError(protocol + " returned non-string (type " + IntrinsicSupport.typeName(result) + ")");
    }
    return text;
  }

  /// Checks and returns a Python result that must be an int (`__int__` protocol): a Long
  /// when the Python int fits in a long, a BigInteger otherwise.
  private static Object intResult(PyForeignObject foreign) {
    var result = invokeCallable1(foreign, CallableKind.INT, foreign);
    if (!(result instanceof Long || result instanceof BigInteger)) {
      throw new PyTypeError("__int__ returned non-int (type " + IntrinsicSupport.typeName(result) + ")");
    }
    return result;
  }
}
