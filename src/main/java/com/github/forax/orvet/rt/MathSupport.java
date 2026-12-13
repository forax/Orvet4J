package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.intrinsic.MathIntrinsics;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Native replacements for the scalar functions of Python's math module that have a
/// corresponding StrictMath operation (or a small, well-defined Java implementation).
/// Functions not listed here continue to be supplied by CPython.
final class MathSupport {
  private static final Object[] EMPTY = new Object[0];
  private static final Map<String, Object> ATTRIBUTES = createAttributes();

  private MathSupport() {
    throw new AssertionError();
  }

  /// Returns a native function or constant for a selected math-module attribute, or null
  /// when the attribute should be obtained from CPython.
  static Object attribute(String name) {
    return ATTRIBUTES.get(name);
  }

  private static Map<String, Object> createAttributes() {
    var attributes = new HashMap<String, Object>();

    attributes.put("e", StrictMath.E);
    attributes.put("pi", StrictMath.PI);
    attributes.put("tau", StrictMath.TAU);
    attributes.put("inf", Double.POSITIVE_INFINITY);
    attributes.put("nan", Double.NaN);

    addUnary(attributes,
        "acos", "acosh", "asin", "asinh", "atan", "atanh",
        "cbrt", "ceil", "cos", "cosh", "degrees", "exp", "exp2",
        "expm1", "fabs", "floor", "frexp", "isfinite", "isinf", "isnan",
        "log10", "log1p", "log2", "modf", "radians", "sin", "sinh",
        "sqrt", "tan", "tanh", "trunc", "ulp");

    addFixed(attributes,
        "atan2", "copysign", "fmod", "pow", "remainder");
    addFixed(attributes, "fma");
    attributes.put("ldexp", fixed("ldexp", new Object[0], 2, 2, "x", "i"));

    attributes.put("hypot", variadic("hypot"));
    attributes.put("log", fixed("log", new Object[] { PyNone.INSTANCE },
        1, 2, "x", "base"));

    return Map.copyOf(attributes);
  }

  private static void addUnary(Map<String, Object> attributes, String... names) {
    for (var name : names) {
      attributes.put(name, fixed(name, new Object[0], 1, 1, "x"));
    }
  }

  private static void addFixed(Map<String, Object> attributes, String... names) {
    for (var name : names) {
      var parameters = switch (name) {
        case "fma" -> new String[] { "x", "y", "z" };
        default -> new String[] { "x", "y" };
      };
      attributes.put(name, fixed(name, new Object[0], parameters.length,
          parameters.length, parameters));
    }
  }

  private static PyFunction variadic(String name) {
    var context = new PyFunction.SpecializationContext(MathIntrinsics.class, Object.class);
    var code = PyFunction.Code.builtin(name, List.of(), PyFunction.VARARGS,
        0, 0, 0, context);
    return new PyFunction(code, EMPTY, EMPTY);
  }

  private static PyFunction fixed(String name, Object[] defaults,
                                  int positionalOnlyCount, int keywordOnlyStart,
                                  String... parameters) {
    var context = new PyFunction.SpecializationContext(MathIntrinsics.class, Object.class);
    var code = PyFunction.Code.builtin(name, List.of(parameters), 0,
        defaults.length, positionalOnlyCount, keywordOnlyStart, context);
    return new PyFunction(code, EMPTY, defaults);
  }
}
