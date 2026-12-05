package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.PyFunction.Code;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import com.github.forax.orvet.rt.intrinsic.ArithmeticIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ComparisonIntrinsics;
import com.github.forax.orvet.rt.intrinsic.FormattingIntrinsics;
import com.github.forax.orvet.rt.intrinsic.HashingIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import com.github.forax.orvet.rt.intrinsic.ItemIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.RangeIntrinsics;
import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TruthinessIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TypeIntrinsics;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

final class Builtins {
  // There is a circular dependency between Builtins and PyType.
  // PyTuple function (constructor) are initialized from builtin codes.
  // Builtin PyTypes need to be stored in the BUILTINS MAP.
  // This class solved that issue by being the source of truth for both
  // Builtins and PyType.
  // While this class is syntactically declared inside Builtins,
  // it should *never* access fields/methods from Builtins
  static final class CodeInitialization {
    static final Object MISSING = new Object();
    static final Object[] EMPTY = new Object[0];

    static final HashMap<String, PyFunction> CONSTRUCTOR_FUNCTIONS;
    static final PyFunction[] BUILTINS_FUNCTIONS;
    static {
      var constructors = new PyFunction[]{
          specializedVariadic("bool", TypeIntrinsics.class),
          fixedWithDefaults("int", 0, 1, 2, new Object[] { MISSING, MISSING }, "number", "base"),
          specializedVariadic("float", TypeIntrinsics.class),
          specializedWithDefaults("str", StringIntrinsics.class, String.class,  new Object[] { "" }, "object"),
          variadic("tuple"),
          variadic("list"),
          fixedWithDefaults("dict", PyFunction.VARARGS | PyFunction.KWARGS, 0, 0, EMPTY),
          variadic("range"),
          variadic("slice"),
          fixed("NoneType"),
          fixed("function"),
          fixed("builtin_function_or_method"),
          specialized("type", TypeIntrinsics.class, PyType.class, "object")
      };
      var constructorFunctions = new HashMap<String, PyFunction>();
      for (var constructor : constructors) {
        constructorFunctions.put(constructor.name(), constructor);
      }
      CONSTRUCTOR_FUNCTIONS = constructorFunctions;

      BUILTINS_FUNCTIONS = new PyFunction[]{
          fixed("abs", "x"),
          fixed("all", "iterable"),
          fixed("any", "iterable"),
          fixed("ascii", "object"),
          fixed("bin", "x"),
          fixed("callable", "object"),
          fixed("chr", "i"),
          fixed("divmod", "a", "b"),
          variadic("format"),
          specialized("hash", HashingIntrinsics.class, long.class, "object"),
          fixed("hex", "x"),
          fixed("id", "object"),
          fixed("isinstance", "obj", "classinfo"),
          fixed("issubclass", "cls", "classinfo"),
          specialized("len", ItemIntrinsics.class, long.class, "object"),
          fixedWithDefaults("max", PyFunction.VARARGS, 1, 1,
              new Object[] { PyNone.INSTANCE, MISSING }, "iterable", "key", "default"),
          fixedWithDefaults("min", PyFunction.VARARGS, 1, 1,
              new Object[] { PyNone.INSTANCE, MISSING }, "iterable", "key", "default"),
          fixed("oct", "x"),
          fixed("ord", "c"),
          fixedWithDefaults("pow", 0, 0, 3, new Object[] { PyNone.INSTANCE }, "base", "exp", "mod"),
          variadicAndKeywordRest("print"),
          specialized("repr", StringIntrinsics.class, String.class, "object"),
          fixedWithDefaults("round", 0, 0, 2, new Object[] { PyNone.INSTANCE }, "number", "ndigits"),
          fixedWithDefaults("sum", 0, 1, 2, new Object[] { 0L }, "iterable", "start"),

          // -- Not yet implemented --

          // Asynchronous and iterator-related
          variadic("aiter"),
          variadic("anext"),
          variadic("enumerate"),
          variadic("filter"),
          variadic("iter"),
          variadic("map"),
          variadic("next"),
          variadic("sorted"),
          variadic("reversed"),
          variadic("zip"),

          // Types
          variadic("bytearray"),
          variadic("bytes"),
          variadic("complex"),
          variadic("frozenset"),
          variadic("frozendict"),  // 3.15
          variadic("memoryview"),
          variadic("object"),
          variadic("set"),

          // Class and descriptor mechanisms
          variadic("classmethod"),
          variadic("property"),
          variadic("staticmethod"),
          variadic("super"),

          // Attribute and introspection
          variadic("delattr"),
          variadic("dir"),
          variadic("getattr"),
          variadic("globals"),
          variadic("hasattr"),
          variadic("locals"),
          variadic("setattr"),
          variadic("vars"),

          // Execution, I/O and other
          variadic("breakpoint"),
          variadic("compile"),
          variadic("eval"),
          variadic("exec"),
          variadic("help"),
          variadic("input"),
          variadic("open"),
          variadic("__import__"),
          variadic("sentinel")  // 3.15
      };
    }

    private static PyFunction fixed(String name, String... parameters) {
      return fixedWithDefaults(name, 0,
          parameters.length, parameters.length, EMPTY, parameters);
    }

    private static PyFunction fixedWithDefaults(String name, int flags,
                                                int positionalOnlyCount, int keywordOnlyStart,
                                                Object[] defaults, String... parameters) {
      var code = Code.builtin(name, List.of(parameters), flags,
          defaults.length, positionalOnlyCount, keywordOnlyStart,
          null);
      return new PyFunction(code, EMPTY, defaults);
    }

    private static PyFunction variadic(String name) {
      var code = Code.builtin(name, List.of(), PyFunction.VARARGS,
          0, 0, 0,
          null);
      return new PyFunction(code, EMPTY, EMPTY);
    }

    private static PyFunction specialized(String name, Class<?> intrinsicClass, Class<?> returnType, String... parameters) {
      var context = new PyFunction.SpecializationContext(intrinsicClass, returnType);
      var code = Code.builtin(name, List.of(parameters), 0,
          0, parameters.length, parameters.length,
          context);
      return new PyFunction(code, EMPTY, EMPTY);
    }

    private static PyFunction specializedWithDefaults(String name, Class<?> intrinsicClass, Class<?> returnType,
                                                Object[] defaults, String... parameters) {
      var context = new PyFunction.SpecializationContext(intrinsicClass, returnType);
      var code = Code.builtin(name, List.of(parameters), 0,
          defaults.length, 0, parameters.length,
          context);
      return new PyFunction(code, EMPTY, defaults);
    }

    private static PyFunction specializedVariadic(String name, Class<?> intrinsicClass) {
      var context = new PyFunction.SpecializationContext(intrinsicClass, Object.class);
      var code = Code.builtin(name, List.of(), PyFunction.VARARGS,
          0, 0, 0, context);
      return new PyFunction(code, EMPTY, EMPTY);
    }

    private static PyFunction variadicAndKeywordRest(String name) {
      var code = Code.builtin(name, List.of(), PyFunction.VARARGS | PyFunction.KWARGS,
          0, 0, 0,
          null);
      return new PyFunction(code, EMPTY, EMPTY);
    }
  }

  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
  static final HashMap<String, Object> BUILTINS;
  static {
    var builtins = new HashMap<String, Object>();
    var types = PyType.ALL;  // force initialization
    for(var type : types) {
      switch (type) {
        case NONE_TYPE, FUNCTION, BUILTIN_FUNCTION_OR_METHOD -> { continue; }  // those are not builtins
      }
      builtins.put(type.function().name(), type);
    }
    for(var function : CodeInitialization.BUILTINS_FUNCTIONS) {
      builtins.put(function.name(), function);
    }
    BUILTINS = builtins;
  }

  /// The entry of a builtin: always a fixed-arity handle. For a variadic builtin the last parameter
  /// is an Object[] that call sites fill explicitly (never through the varargs-collector bit).
  static MethodHandle resolve(Code code) {
    var name = code.name();
    var mh = switch (code.context()) {
      case PyFunction.SpecializationContext(var intrinsicClass, var returnType) ->
          SpecializationSupport.specialize("$" + name + "$", builtinMethodType(code, returnType), intrinsicClass);
      case PyFunction.MethodContext context ->
          MethodSupport.MethodCallSite.resolve(name, builtinMethodType(code, Object.class), context);
      case ModuleContext _ -> throw new AssertionError("module context");
      case null -> {
        var methodType = builtinMethodType(code, Object.class);
        try {
          yield LOOKUP.findStatic(Builtins.class, "_" +name + "_", methodType).asFixedArity();
        } catch (NoSuchMethodException e) {
          throw new UnimplementedFeatureError("builtin '" + name + "' not yet implemented", e);
        } catch (IllegalAccessException e) {
          throw new AssertionError(e);
        }
      }
    };
    var target = mh.asType(mh.type().changeReturnType(Object.class));
    return MethodHandles.dropArguments(target, 0, PyFunction.class);
  }

  private static MethodType builtinMethodType(Code code, Class<?> returnType) {
    var types = new ArrayList<Class<?>>();
    for (var i = 0; i < code.arity(); i++) {
      types.add(Object.class);
    }
    if (code.isVariadic()) {
      types.add(Object[].class);
    }
    if (code.hasKeywordRest()) {
      types.add(PyDict.class);
    }
    return MethodType.methodType(returnType, types);
  }


  // -- Builtins

  @SuppressWarnings("unused")
  public static Object _print_(Object[] args, PyDict<Object, Object> kwargs) {
    var sep = (Object) null;
    var end = (Object) null;
    var flush = (Object) null;
    var hasFileObject = false;
    for (var i = 0; i < kwargs.entryCount(); i++) {
      if (!kwargs.isLive(i)) {
        continue;
      }
      var keyAt = kwargs.keyAt(i);
      if (!(keyAt instanceof String key)) {
        throw new PyTypeError("'" + StringIntrinsics.$str$(keyAt) +
            "' is an invalid keyword argument for print()");
      }
      switch (key) {
        case "sep" -> sep = kwargs.valueAt(i);
        case "end" -> end = kwargs.valueAt(i);
        case "flush" -> flush = kwargs.valueAt(i);
        case "file" -> hasFileObject = kwargs.valueAt(i) != PyNone.INSTANCE;
        default -> throw new PyTypeError("'" + key + "' is an invalid keyword argument for print()");
      }
    }
    var flushRequested = flush == null ? false : TruthinessIntrinsics.$truthy$(flush);
    var sepString = extractStringOption("sep", sep, " ");
    var endString = extractStringOption("end", end, "\n");
    if (hasFileObject) {
      throw new UnimplementedFeatureError("print(file=...)");
    }

    var builder = new StringBuilder();
    var separator = "";
    for (var arg : args) {
      builder.append(separator).append(StringIntrinsics.$str$(arg));
      separator = sepString;
    }
    builder.append(endString);
    System.out.print(builder);
    if (flushRequested) {
      System.out.flush();
    }
    return PyNone.INSTANCE;
  }

  private static String extractStringOption(String name, Object value, String defaultValue) {
    if (value == null || value == PyNone.INSTANCE) {
      return defaultValue;
    }
    if (!(value instanceof String string)) {
      throw new PyTypeError(name + " must be None or a string, not " + typeName(value));
    }
    return string;
  }

  @SuppressWarnings("unused")
  public static Object _range_(Object... args) {
    requireCount("range", args.length, 1, 3);
    return switch (args.length) {
      case 1 -> RangeIntrinsics.newRange(0L, args[0], 1L);
      case 2 -> RangeIntrinsics.newRange(args[0], args[1], 1L);
      default -> RangeIntrinsics.newRange(args[0], args[1], args[2]);
    };
  }

  @SuppressWarnings("unused")
  public static Object _abs_(Object value) {
    return switch (value) {
      case Boolean b -> b ? 1L : 0L;
      case Long l -> l == Long.MIN_VALUE ? BigInteger.valueOf(l).negate() : Math.abs(l);
      case BigInteger b -> normalizeInt(b.abs());
      case Double d -> Math.abs(d);
      default -> throw new PyTypeError("bad operand type for abs(): '" + typeName(value) + "'");
    };
  }

  @SuppressWarnings("unused")
  public static Object _bin_(Object value) {
    return formatInteger(value, 2, "0b");
  }

  @SuppressWarnings("unused")
  public static Object _hex_(Object value) {
    return formatInteger(value, 16, "0x");
  }

  @SuppressWarnings("unused")
  public static Object _oct_(Object value) {
    return formatInteger(value, 8, "0o");
  }

  @SuppressWarnings("unused")
  public static Object _pow_(Object baseArg, Object expArg, Object modArg) {
    if (modArg == PyNone.INSTANCE) {
      return ArithmeticIntrinsics.$pow$(baseArg, expArg);
    }

    if (!isInteger(baseArg) || !isInteger(expArg) || !isInteger(modArg)) {
      throw new PyTypeError("pow() 3rd argument not allowed unless all arguments are integers");
    }
    var base = asBigInteger(baseArg);
    var exponent = asBigInteger(expArg);
    var modulus = asBigInteger(modArg);
    if (modulus.signum() == 0) {
      throw new PyValueError("pow() 3rd argument cannot be 0");
    }

    var positiveModulus = modulus.abs();
    try {
      var result = exponent.signum() < 0
          ? base.modInverse(positiveModulus).modPow(exponent.negate(), positiveModulus)
          : base.modPow(exponent, positiveModulus);
      if (modulus.signum() < 0 && result.signum() != 0) {
        result = result.subtract(positiveModulus);
      }
      return normalizeInt(result);
    } catch (ArithmeticException e) {
      throw new PyValueError("base is not invertible for the given modulus");
    }
  }

  @SuppressWarnings("unused")
  public static Object _round_(Object value, Object ndigits) {
    var hasNdigits = ndigits != PyNone.INSTANCE;
    if (!hasNdigits) {
      return roundWithoutNdigits(value);
    }
    var digits = asIndex(ndigits);
    return switch (value) {
      case Boolean _, Long _, BigInteger _ -> roundInteger(asBigInteger(value), digits);
      case Double d -> roundFloat(d, digits);
      default -> throw new PyTypeError("type " + typeName(value) + " doesn't define __round__ method");
    };
  }

  @SuppressWarnings("unused")
  public static Object _ord_(Object value) {
    if (!(value instanceof String string)) {
      throw new PyTypeError("ord() expected string of length 1, but " + typeName(value) + " found");
    }
    var length = string.codePointCount(0, string.length());
    if (length != 1) {
      throw new PyTypeError("ord() expected a character, but string of length " + length + " found");
    }
    return (long) string.codePointAt(0);
  }

  @SuppressWarnings("unused")
  public static Object _int_(Object number, Object base) {
    if (number == CodeInitialization.MISSING) {
      if (base != CodeInitialization.MISSING) {
        throw new PyTypeError("int() missing string argument");
      }
      return TypeIntrinsics.$int$();
    }
    if (base == CodeInitialization.MISSING) {
      return TypeIntrinsics.$int$(number);
    }
    return TypeIntrinsics.$int$(number, base);
  }

  @SuppressWarnings("unused")
  public static Object _dict_(Object[] args, PyDict<Object, Object> kwargs) {
    requireCount("dict", args.length, 0, 1);
    var result = new PyDict<>();
    if (args.length != 0) {
      var source = args[0];
      if (source instanceof PyDict<?,?> dictionary) {
        for (var i = 0; i < dictionary.entryCount(); i++) {
          if (dictionary.isLive(i)) {
            result.put(dictionary.keyAt(i), dictionary.valueAt(i));
          }
        }
      } else {
        var iterator = IteratorIntrinsics.$iterator$(source);
        Object element;
        var index = 0;
        while ((element = IteratorIntrinsics.$next$(iterator)) != null) {
          var size = pairSize(element);
          if (size < 0) {
            throw new PyTypeError("cannot convert dictionary update sequence element #" + index + " to a sequence");
          }
          if (size != 2) {
            throw new PyValueError("dictionary update sequence element #" + index
                + " has length " + size + "; 2 is required");
          }
          result.put(pairAt(element, 0), pairAt(element, 1));
          index++;
        }
      }
    }
    for (var i = 0; i < kwargs.entryCount(); i++) {
      if (kwargs.isLive(i)) {
        result.put(kwargs.keyAt(i), kwargs.valueAt(i));
      }
    }
    return result;
  }

  @SuppressWarnings("unused")
  public static Object _divmod_(Object a, Object b) {
    if (!isNumeric(a) || !isNumeric(b)) {
      throw new PyTypeError(
          "unsupported operand type(s) for divmod(): '"
              + IntrinsicSupport.typeName(a) + "' and '"
              + IntrinsicSupport.typeName(b) + "'");
    }

    if (isZero(b)) {
      var message = a instanceof Double || b instanceof Double
          ? "float divmod()"
          : "integer division or modulo by zero";
      throw new PyZeroDivisionError(message);
    }

    var quotient = ArithmeticIntrinsics.$floorDiv$(a, b);
    var remainder = ArithmeticIntrinsics.$mod$(a, b);

    return new PyTuple.PyTuple2(quotient, remainder);
  }

  @SuppressWarnings("unused")
  public static Object _NoneType_() {
    return PyNone.INSTANCE;
  }

  @SuppressWarnings("unused")
  public static Object _slice_(Object... a) {
    requireCount("slice", a.length, 1, 3);
    return switch (a.length) {
      case 1 -> PySlice.of(PyNone.INSTANCE, a[0], PyNone.INSTANCE);
      case 2 -> PySlice.of(a[0], a[1], PyNone.INSTANCE);
      default -> PySlice.of(a[0], a[1], a[2]);
    };
  }

  @SuppressWarnings("unused")
  public static Object _list_(Object... args) {
    requireCount("list", args.length, 0, 1);
    if (args.length == 0) {
      return new PyList<>();
    }
    var result = new PyList<>();
    var it = IteratorIntrinsics.$iterator$(args[0]);
    Object item;
    while ((item = IteratorIntrinsics.$next$(it)) != null) {
      result.append(item);
    }
    return result;
  }

  @SuppressWarnings("unused")
  public static Object _tuple_(Object... args) {
    requireCount("tuple", args.length, 0, 1);
    if (args.length == 0) {
      return TupleIntrinsics.empty();
    }
    var arrayList = new ArrayList<>();
    var it = IteratorIntrinsics.$iterator$(args[0]);
    Object item;
    while ((item = IteratorIntrinsics.$next$(it)) != null) {
      arrayList.add(item);
    }
    return TupleIntrinsics.fromArray(arrayList.toArray());
  }

  @SuppressWarnings("unused")
  public static Object _all_(Object iterable) {
    var iterator = IteratorIntrinsics.$iterator$(iterable);
    Object item;
    while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
      if (!TruthinessIntrinsics.$truthy$(item)) {
        return false;
      }
    }
    return true;
  }

  @SuppressWarnings("unused")
  public static Object _any_(Object iterable) {
    var iterator = IteratorIntrinsics.$iterator$(iterable);
    Object item;
    while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
      if (TruthinessIntrinsics.$truthy$(item)) {
        return true;
      }
    }
    return false;
  }

  @SuppressWarnings("unused")
  public static Object _ascii_(Object value) {
    return StringIntrinsics.ascii(value);
  }

  @SuppressWarnings("unused")
  public static Object _callable_(Object value) {
    return value instanceof PyFunction || value instanceof PyType;
  }

  @SuppressWarnings("unused")
  public static Object _chr_(Object value) {
    var codePoint = asIndex(value);

    if (codePoint.signum() < 0 ||
        codePoint.compareTo(BigInteger.valueOf(Character.MAX_CODE_POINT)) > 0) {
      throw new PyValueError("chr() arg not in range(0x110000)");
    }

    return new String(Character.toChars(codePoint.intValue()));
  }

  @SuppressWarnings("unused")
  public static Object _min_(Object iterable, Object key, Object defaultValue, Object[] rest) {
    if (rest.length != 0 && defaultValue != CodeInitialization.MISSING) {
      throw new PyTypeError("Cannot specify a default for min() with multiple positional arguments");
    }
    Object best;
    Object bestKey;
    if (rest.length == 0) {
      var iterator = IteratorIntrinsics.$iterator$(iterable);
      best = IteratorIntrinsics.$next$(iterator);
      if (best == null) {
        if (defaultValue != CodeInitialization.MISSING) {
          return defaultValue;
        }
        throw new PyValueError("min() arg is an empty sequence");
      }
      bestKey = applyKey(key, best);
      Object item;
      while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
        var itemKey = applyKey(key, item);
        var better = ComparisonIntrinsics.$lt$(itemKey, bestKey);
        if (better) {
          best = item;
          bestKey = itemKey;
        }
      }
      return best;
    }

    best = iterable;
    bestKey = applyKey(key, best);
    for (var item : rest) {
      var itemKey = applyKey(key, item);
      var better = ComparisonIntrinsics.$lt$(itemKey, bestKey);
      if (better) {
        best = item;
        bestKey = itemKey;
      }
    }
    return best;
  }

  @SuppressWarnings("unused")
  public static Object _max_(Object iterable, Object key, Object defaultValue, Object[] rest) {
    if (rest.length != 0 && defaultValue != CodeInitialization.MISSING) {
      throw new PyTypeError("Cannot specify a default for max() with multiple positional arguments");
    }
    Object best;
    Object bestKey;
    if (rest.length == 0) {
      var iterator = IteratorIntrinsics.$iterator$(iterable);
      best = IteratorIntrinsics.$next$(iterator);
      if (best == null) {
        if (defaultValue != CodeInitialization.MISSING) {
          return defaultValue;
        }
        throw new PyValueError("max() arg is an empty sequence");
      }
      bestKey = applyKey(key, best);
      Object item;
      while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
        var itemKey = applyKey(key, item);
        var better = ComparisonIntrinsics.$gt$(itemKey, bestKey);
        if (better) {
          best = item;
          bestKey = itemKey;
        }
      }
      return best;
    }

    best = iterable;
    bestKey = applyKey(key, best);
    for (var item : rest) {
      var itemKey = applyKey(key, item);
      var better = ComparisonIntrinsics.$lt$(bestKey, itemKey);
      if (better) {
        best = item;
        bestKey = itemKey;
      }
    }
    return best;
  }

  private static Object applyKey(Object key, Object value) {
    if (key == PyNone.INSTANCE) {
      return value;
    }
    return switch (key) {
      case PyFunction function -> function.call(value);
      case PyType type -> type.function().call(value);
      default -> throw new PyTypeError("'" + typeName(key) + "' object is not callable");
    };
  }

  @SuppressWarnings("unused")
  public static Object _sum_(Object iterable, Object start) {
    var iterator = IteratorIntrinsics.$iterator$(iterable);
    if (start instanceof String) {
      throw new PyTypeError("sum() can't sum strings [use ''.join(seq) instead]");
    }

    // Select the fast path
    return switch (start) {
      case Long l -> sumLongFastPath(iterator, l);
      case BigInteger b -> sumBigIntegerFastPath(iterator, b);
      case Double d -> sumDoubleFastPath(iterator, d);
      default -> sumGeneric(iterator, start);
    };
  }

  private static Object sumBigIntegerFastPath(Object iterator, BigInteger start) {
    if (start.bitLength() > 63) {
      return sumGeneric(iterator, start);
    }
    return sumLongFastPath(iterator, start.longValue());
  }

  private static Object sumLongFastPath(Object iterator, long total) {
    Object item;
    while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
      switch (item) {
        case Long l -> {
          try {
            total = Math.addExact(total, l);
            continue;
          } catch (ArithmeticException _) {
            return sumGenericFrom(iterator, total, item);
          }
        }
        case BigInteger b -> {
          // A signed long has at most 63 value bits
          if (b.bitLength() > 63) {
            return sumGenericFrom(iterator, total, item);
          }
          try {
            total = Math.addExact(total, b.longValue());
            continue;
          } catch (ArithmeticException _) {
            return sumGenericFrom(iterator, total, item);
          }
        }
        case Boolean b -> {
          if (b) {
            if (total == Long.MAX_VALUE) {
              return sumGenericFrom(iterator, total, item);
            }
            total++;
          }
          continue;
        }
        default -> {
          // First non-integer: perform ordinary Python addition.
          var next = ArithmeticIntrinsics.$add$(total, item);

          // Enter the float fast path if addition produced a Double.
          if (next instanceof Double d) {
            return sumDoubleFastPath(iterator, d);
          }
          return sumGeneric(iterator, next);
        }
      }
    }
    return total;
  }

  private static Object sumDoubleFastPath(Object iterator, double hi) {
    // Neumaier compensated summation.
    var lo = 0.0;
    Object item;
    while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
      double value;
      switch (item) {
        case Double d -> value = d;
        case Long l -> value = (double) l;
        case BigInteger b -> {
          value = b.doubleValue();
          if (Double.isInfinite(value)) {
            throw new PyOverflowError("int too large to convert to float");
          }
        }
        case Boolean b -> value = b ? 1.0 : 0.0;
        default -> {
          return sumGenericFrom(iterator, compensatedSumValue(hi, lo), item);
        }
      };
      var t = hi + value;
      lo += Math.abs(hi) >= Math.abs(value)
          ? (hi - t) + value
          : (value - t) + hi;
      hi = t;
    }
    return compensatedSumValue(hi, lo);
  }

  /**
   * Generic addition from the current accumulator.
   */
  private static Object sumGeneric(Object iterator, Object total) {
    Object item;
    while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
      total = ArithmeticIntrinsics.$add$(total, item);
    }
    return total;
  }

  /**
   * Generic addition when a fast path has already consumed an item
   * but could not process it using its optimized algorithm.
   */
  private static Object sumGenericFrom(Object iterator, Object total, Object item) {
    total = ArithmeticIntrinsics.$add$(total, item);
    return sumGeneric(iterator, total);
  }

  private static double compensatedSumValue(double hi, double lo) {
    // Match CPython's cs_to_double().
    // Do not let a non-finite compensation alter the running sum.
    return lo != 0.0 && Double.isFinite(lo) ? hi + lo : hi;
  }

  @SuppressWarnings("unused")
  public static Object _format_(Object... args) {
    requireCount("format", args.length, 1, 2);
    var spec = args.length == 2 ? args[1] : "";
    if (!(spec instanceof String s)) {
      throw new PyTypeError("format() argument 2 must be str, not " + typeName(spec));
    }
    return FormattingIntrinsics.formatValue(args[0], s);
  }

  @SuppressWarnings("unused")
  public static Object _id_(Object object) {
    // Let's fake it
    return ((long) System.identityHashCode(object.getClass())) << 32L |
        (long) System.identityHashCode(object);
  }

  // -- Helpers

  private static boolean isNumeric(Object value) {
    return value instanceof Boolean ||
        value instanceof Long ||
        value instanceof BigInteger ||
        value instanceof Double;
  }

  /// Mirrors IntrinsicSupport.toDouble (not reachable from this package).
  private static double toDouble(Object value) {
    return switch (value) {
      case Double d -> d;
      case Long l -> (double) l;
      case Boolean b -> b ? 1.0 : 0.0;
      case BigInteger b -> {
        var d = b.doubleValue();  // correctly rounded, infinite if out of range
        if (Double.isInfinite(d)) {
          throw new PyOverflowError("int too large to convert to float");
        }
        yield d;
      }
      default -> throw new AssertionError("not a number: " + value);
    };
  }

  private static boolean isZero(Object value) {
    return switch (value) {
      case Boolean b -> !b;
      case Long l -> l == 0L;
      case BigInteger b -> b.signum() == 0;
      case Double d -> d == 0.0;
      default -> false;
    };
  }

  private static Object formatInteger(Object value, int radix, String prefix) {
    if (!isInteger(value)) {
      throw new PyTypeError("'" + typeName(value) + "' object cannot be interpreted as an integer");
    }
    var integer = asBigInteger(value);
    var sign = integer.signum() < 0 ? "-" : "";
    return sign + prefix + integer.abs().toString(radix);
  }

  private static void requireCount(String name, int count, int minimum, int maximum) {
    if (count < minimum || count > maximum) {
      if (minimum == maximum) {
        throw new PyTypeError(name + "() takes " + minimum + " argument"
            + (minimum == 1 ? "" : "s") + " (" + count + " given)");
      }
      throw new PyTypeError(name + " expected " + (minimum == 0 ? "at most " : "from ")
          + (minimum == 0 ? maximum : minimum + " to " + maximum)
          + " argument" + (maximum == 1 ? "" : "s") + ", got " + count);
    }
  }

  private static boolean isInteger(Object value) {
    return value instanceof Boolean || value instanceof Long || value instanceof BigInteger;
  }

  private static BigInteger asIndex(Object value) {
    if (isInteger(value)) {
      return asBigInteger(value);
    }
    throw new PyTypeError("'" + typeName(value) + "' object cannot be interpreted as an integer");
  }

  private static BigInteger asBigInteger(Object value) {
    return switch (value) {
      case Boolean b -> b ? BigInteger.ONE : BigInteger.ZERO;
      case Long l -> BigInteger.valueOf(l);
      case BigInteger b -> b;
      default -> throw new AssertionError("not an integer: " + value);
    };
  }

  private static Object normalizeInt(BigInteger value) {
    return value.bitLength() < 64 ? value.longValue() : value;
  }

  private static PyList<Long> bytesToList(byte[] bytes) {
    var result = new PyList<Long>(bytes.length);
    for (var value : bytes) {
      result.append((long) Byte.toUnsignedInt(value));
    }
    return result;
  }

  private static Object roundWithoutNdigits(Object value) {
    return switch (value) {
      case Boolean _, Long _, BigInteger _ -> normalizeInt(asBigInteger(value));
      case Double d -> {
        if (!Double.isFinite(d)) {
          throw new PyOverflowError(Double.isNaN(d)
              ? "cannot convert float NaN to integer"
              : "cannot convert float infinity to integer");
        }
        var rounded = Math.rint(d);
        yield normalizeInt(new BigDecimal(rounded).toBigIntegerExact());
      }
      default -> throw new PyTypeError("type " + typeName(value) + " doesn't define __round__ method");
    };
  }

  private static Object roundInteger(BigInteger value, BigInteger ndigits) {
    if (ndigits.signum() >= 0 || value.signum() == 0) {
      return normalizeInt(value);
    }
    var places = ndigits.negate();
    var decimalDigits = value.abs().toString().length();
    if (places.compareTo(BigInteger.valueOf(decimalDigits)) > 0) {
      return 0L;
    }
    var divisor = BigInteger.TEN.pow(places.intValueExact());
    var parts = value.abs().divideAndRemainder(divisor);
    var comparison = parts[1].shiftLeft(1).compareTo(divisor);
    var quotient = parts[0];
    if (comparison > 0 || comparison == 0 && quotient.testBit(0)) {
      quotient = quotient.add(BigInteger.ONE);
    }
    var rounded = quotient.multiply(divisor);
    return normalizeInt(value.signum() < 0 ? rounded.negate() : rounded);
  }

  private static Object roundFloat(double value, BigInteger ndigits) {
    if (!Double.isFinite(value)) {
      return value;
    }
    if (ndigits.compareTo(BigInteger.valueOf(324)) >= 0) {
      return value;
    }
    if (ndigits.compareTo(BigInteger.valueOf(-324)) <= 0) {
      return Double.doubleToRawLongBits(value) < 0 ? -0.0d : 0.0d;
    }
    var scale = ndigits.intValueExact();
    var rounded = new BigDecimal(value).setScale(scale, RoundingMode.HALF_EVEN).doubleValue();
    if (rounded == 0.0 && Double.doubleToRawLongBits(value) < 0) {
      return -0.0d;
    }
    return rounded;
  }



  private static int pairSize(Object pair) {
    return switch (pair) {
      case PyTuple tuple -> (int) TupleIntrinsics.$size$(tuple);
      case PyList<?> list -> list.size();
      case String string -> string.codePointCount(0, string.length());
      default -> -1;
    };
  }

  private static Object pairAt(Object pair, int index) {
    return switch (pair) {
      case PyTuple tuple -> TupleIntrinsics.$get$(tuple, index);
      case PyList<?> list -> list.get(index);
      case String string -> {
        var offset = string.offsetByCodePoints(0, index);
        var end = string.offsetByCodePoints(offset, 1);
        yield string.substring(offset, end);
      }
      default -> throw new AssertionError("not a pair sequence: " + pair);
    };
  }

  private static String typeName(Object value) {
    return IntrinsicSupport.typeName(value);
  }


  // -- argument clinic

  /// A CPython C function declared with Argument Clinic whose error messages differ
  /// from the ones used for Python functions calls.
  static final class ArgumentClinic {

    /// True if `code` has the shape of a CPython C function declared with Argument Clinic
    static boolean isClinicSignature(PyFunction.Code code) {
      return !code.isVariadic() && !code.hasKeywordRest() && code.keywordOnlyStart() == code.arity();
    }

    /// Validates a call to a fixed builtin with the calling conventions of the CPython C functions
    static void validateClinicCall(PyFunction.Code code, int positionalCount, String[] keywordNames) {
      if (code.positionalOnlyCount() == code.arity()) {
        if (keywordNames.length != 0) {
          throw takesNoKeywordArguments(code);
        }
        checkArityNoKeywords(code, positionalCount);
        return;
      }

      var parameters = code.parameters();
      var posOnly = code.positionalOnlyCount();
      var maxArgs = code.arity();
      var minPos = code.firstDefaultSlot();
      var minPosOnly = Math.min(posOnly, minPos);
      var total = positionalCount + keywordNames.length;

      if (total > maxArgs) {
        throw takesAtMostArguments(code, total, positionalCount);
      }
      if (positionalCount < minPosOnly) {
        throw takesAtLeastPositional(code, minPosOnly, positionalCount);
      }

      // bind the keyword-capable slots `[max(positionalCount, posOnly), maxArgs[` by name
      var nkwargs = keywordNames.length;
      for (var slot = Math.max(positionalCount, posOnly); slot < maxArgs; slot++) {
        var index = nkwargs == 0 ? -1 : indexOfKeyword(keywordNames, parameters.get(slot));
        if (index >= 0) {
          nkwargs--;
          continue;
        }
        if (nkwargs == 0 && slot >= minPos) {
          break;   // every remaining slot has a default value
        }
        if (slot < minPos) {
          throw missingRequiredArgument(code, slot);
        }
      }

      if (nkwargs > 0) {
        // make sure there are no arguments given by name and position
        for (var slot = posOnly; slot < positionalCount; slot++) {
          if (indexOfKeyword(keywordNames, parameters.get(slot)) >= 0) {
            throw givenByNameAndPosition(code, slot);
          }
        }
        // the remaining keyword arguments are not keyword-capable parameters
        for (var name : keywordNames) {
          if (code.parameterIndex(name) < posOnly) {
            throw unexpectedKeyword(code, name);
          }
        }
      }
    }

    /// Call with no keyword argument to a builtin without keyword-capable parameters
    private static void checkArityNoKeywords(PyFunction.Code code, int argCount) {
      if (code.arity() == 1 && code.firstDefaultSlot() == 1) {
        if (argCount != 1) {
          throw takesExactlyOneArgument(code, argCount);
        }
        return;
      }
      if (code.arity() == 0) {
        if (argCount != 0) {
          throw takesNoArguments(code, argCount);
        }
        return;
      }
      var min = code.firstDefaultSlot();
      var max = code.arity();
      if (argCount < min) {
        throw expectedArguments(code, "at least ", min, min, argCount);
      }
      if (argCount > max) {
        throw expectedArguments(code, "at most ", max, min, argCount);
      }
    }

    private static int indexOfKeyword(String[] keywordNames, String keyword) {
      for (var i = 0; i < keywordNames.length; i++) {
        if (keywordNames[i].equals(keyword)) {
          return i;
        }
      }
      return -1;
    }

    private static PyTypeError takesAtMostArguments(PyFunction.Code code, int given, int positionalCount) {
      return new PyTypeError(code.name() + "() takes at most " + code.arity()
          + (positionalCount == 0 ? " keyword " : " ") + "argument" + (code.arity() == 1 ? "" : "s")
          + " (" + given + " given)");
    }

    private static PyTypeError takesAtLeastPositional(PyFunction.Code code, int minPosOnly, int given) {
      return new PyTypeError(code.name() + "() takes " + (minPosOnly < code.arity() ? "at least " : "exactly ")
          + minPosOnly + " positional argument" + (minPosOnly == 1 ? "" : "s")
          + " (" + given + " given)");
    }

    private static PyTypeError takesNoKeywordArguments(PyFunction.Code code) {
      return new PyTypeError(code.name() + "() takes no keyword arguments");
    }

    private static PyTypeError takesExactlyOneArgument(PyFunction.Code code, int given) {
      return new PyTypeError(code.name() + "() takes exactly one argument (" + given + " given)");
    }

    private static PyTypeError takesNoArguments(PyFunction.Code code, int given) {
      return new PyTypeError(code.name() + "() takes no arguments (" + given + " given)");
    }

    private static PyTypeError expectedArguments(PyFunction.Code code, String qualifier,
                                                 int expected, int min, int given) {
      return new PyTypeError(code.name() + " expected " + (min == code.arity() ? "" : qualifier)
          + expected + " argument" + (expected == 1 ? "" : "s") + ", got " + given);
    }

    private static PyTypeError missingRequiredArgument(PyFunction.Code code, int slot) {
      return new PyTypeError(code.name() + "() missing required argument '"
          + code.parameters().get(slot) + "' (pos " + (slot + 1) + ")");
    }

    private static PyTypeError givenByNameAndPosition(PyFunction.Code code, int slot) {
      return new PyTypeError("argument for " + code.name() + "() given by name ('"
          + code.parameters().get(slot) + "') and position (" + (slot + 1) + ")");
    }

    private static PyTypeError unexpectedKeyword(PyFunction.Code code, String name) {
      var suggestion = calculateSuggestion(code, name);
      return new PyTypeError(code.name() + "() got an unexpected keyword argument '" + name + "'"
          + (suggestion == null ? "" : ". Did you mean '" + suggestion + "'?"));
    }


    // Direct port of _Py_CalculateSuggestions() and levenshtein_distance()

    private static final int MAX_CANDIDATE_ITEMS = 750;
    private static final int MAX_STRING_SIZE = 40;
    private static final int MOVE_COST = 2;
    private static final int CASE_COST = 1;

    /// Finds among the keyword-capable parameters of `code` the name closest to `name`
    /// (when close enough), or `null`.
    private static String calculateSuggestion(PyFunction.Code code, String name) {
      var candidates = code.parameters().subList(code.positionalOnlyCount(), code.arity());
      if (candidates.size() >= MAX_CANDIDATE_ITEMS) {
        return null;
      }
      var nameBytes = name.getBytes(StandardCharsets.UTF_8);
      var suggestion = (String) null;
      var suggestionDistance = Integer.MAX_VALUE;
      for (var candidate : candidates) {
        if (candidate.equals(name)) {
          continue;
        }
        var candidateBytes = candidate.getBytes(StandardCharsets.UTF_8);
        // no more than 1/3 of the involved characters should need changed
        var maxDistance = (nameBytes.length + candidateBytes.length + 3) * MOVE_COST / 6;
        // do not take matches we have already beaten
        maxDistance = Math.min(maxDistance, suggestionDistance - 1);
        var distance = levenshteinDistance(nameBytes, candidateBytes, maxDistance);
        if (distance > maxDistance) {
          continue;
        }
        if (suggestion == null || distance < suggestionDistance) {
          suggestion = candidate;
          suggestionDistance = distance;
        }
      }
      return suggestion;
    }

    private static int substitutionCost(byte a, byte b) {
      if ((a & 31) != (b & 31)) {
        // not the same, not a case flip
        return MOVE_COST;
      }
      if (a == b) {
        return 0;
      }
      if ('A' <= a && a <= 'Z') {
        a += 'a' - 'A';
      }
      if ('A' <= b && b <= 'Z') {
        b += 'a' - 'A';
      }
      return a == b ? CASE_COST : MOVE_COST;
    }

    private static int levenshteinDistance(byte[] a, byte[] b, int maxCost) {
      // trim away common affixes
      var aOffset = 0;
      var bOffset = 0;
      var aSize = a.length;
      var bSize = b.length;
      while (aSize != 0 && bSize != 0 && a[aOffset] == b[bOffset]) {
        aOffset++; bOffset++; aSize--; bSize--;
      }
      while (aSize != 0 && bSize != 0 && a[aOffset + aSize - 1] == b[bOffset + bSize - 1]) {
        aSize--; bSize--;
      }
      if (aSize == 0 || bSize == 0) {
        return (aSize + bSize) * MOVE_COST;
      }
      if (aSize > MAX_STRING_SIZE || bSize > MAX_STRING_SIZE) {
        return maxCost + 1;
      }
      // prefer shorter buffer
      if (bSize < aSize) {
        var t = a; a = b; b = t;
        var tOffset = aOffset; aOffset = bOffset; bOffset = tOffset;
        var tSize = aSize; aSize = bSize; bSize = tSize;
      }
      // quick fail when a match is impossible
      if ((bSize - aSize) * MOVE_COST > maxCost) {
        return maxCost + 1;
      }
      // instead of producing the whole len(a)-by-len(b) matrix, update just one row in place
      var buffer = new int[aSize];
      var tmp = MOVE_COST;
      for (var i = 0; i < aSize; i++) {
        buffer[i] = tmp;   // cost from b[:0] to a[:i+1]
        tmp += MOVE_COST;
      }
      var result = 0;
      for (var bIndex = 0; bIndex < bSize; bIndex++) {
        var code = b[bOffset + bIndex];
        // cost(b[:b_index], a[:0]) == b_index * MOVE_COST
        var distance = result = bIndex * MOVE_COST;
        var minimum = Integer.MAX_VALUE;
        for (var index = 0; index < aSize; index++) {
          // 1) substitute: cost(b[:b_index], a[:index]) + substitution_cost(b[b_index], a[index])
          var substitute = distance + substitutionCost(code, a[aOffset + index]);
          // 2) delete from b: cost(b[:b_index], a[:index+1]) from the previous row
          distance = buffer[index];
          // 3) delete from a: min of the two neighbours + MOVE_COST
          var insertDelete = Math.min(result, distance) + MOVE_COST;
          result = Math.min(insertDelete, substitute);
          buffer[index] = result;
          if (result < minimum) {
            minimum = result;
          }
        }
        if (minimum > maxCost) {
          // everything in this row is too big, bail early
          return maxCost + 1;
        }
      }
      return result;
    }
  }
}
