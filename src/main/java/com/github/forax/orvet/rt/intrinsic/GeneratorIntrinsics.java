package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyGenerator;
import com.github.forax.orvet.rt.RT;

import java.util.Map;

public final class GeneratorIntrinsics {
  private GeneratorIntrinsics() { throw new AssertionError(); }

  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(GeneratorIntrinsics.class, PyGenerator.class, name,
        0, EMPTY, 0, parameterNames);
  }

  static PyFunction variadicMethod(String name, String... parameterNames) {
    return RT.defineMethodFunction(GeneratorIntrinsics.class, PyGenerator.class, name,
        PyFunction.VARARGS, EMPTY, 0, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        Map.entry("__iter__", method("__iter__", "self")),
        Map.entry("__next__", method("__next__", "self")),
        Map.entry("close", method("close", "self")),
        Map.entry("send", method("send", "self", "value")),
        Map.entry("throw", variadicMethod("throw", "self"))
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

  /// Resumes the generator by injecting a `GeneratorExit`,
  /// allowing it to catch the exception and perform cleanup; see `PyGenerator.close()`.
  public static Object _close_(PyGenerator generator) {
    return generator.close();
  }

  /// Resumes the generator, the sent value becomes the
  /// result of the suspended `yield` expression; `send(None)` starts an unstarted generator.
  public static Object _send_(PyGenerator generator, Object value) {
    return generator.send(value);
  }

  /// Raises `exc` at the point of the paused yield, the only
  /// argument collected into `args`.
  public static Object _throw_(PyGenerator generator, Object[] args) {
    return generator.throwInto(args);
  }
}
