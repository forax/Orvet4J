package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyGenerator;
import com.github.forax.orvet.rt.RT;

import java.util.Map;

public final class GeneratorIntrinsics {
  private GeneratorIntrinsics() { throw new AssertionError(); }

  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name) {
    return RT.defineMethodFunction(GeneratorIntrinsics.class, PyGenerator.class, name, 0, EMPTY, 0, "self");
  }

  static PyFunction variadicMethod(String name) {
    return RT.defineMethodFunction(GeneratorIntrinsics.class, PyGenerator.class, name,
        PyFunction.VARARGS, EMPTY, 0, "self");
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        Map.entry("__iter__", method("__iter__")),
        Map.entry("__next__", method("__next__")),
        Map.entry("close", method("close")),
        Map.entry("throw", variadicMethod("throw"))
    );
  }

  /// Python `generator.__iter__()`: a generator is its own iterator.
  public static Object ___iter___(PyGenerator generator) {
    return generator;
  }

  /// Python `generator.__next__()`: raises StopIteration carrying the value of the body
  /// `return` when the generator completes.
  public static Object ___next___(PyGenerator generator) {
    return generator.nextOrThrow();
  }

  /// Python `generator.close()`.
  public static Object _close_(PyGenerator generator) {
    return generator.close();
  }

  /// Python `generator.throw(exc[, value[, tb]])`, the extra arguments collected into `args`.
  public static Object _throw_(PyGenerator generator, Object[] args) {
    return generator.throwInto(args);
  }
}
