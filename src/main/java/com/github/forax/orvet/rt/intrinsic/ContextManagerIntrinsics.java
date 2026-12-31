package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.ResolvedContextManager;
import com.github.forax.orvet.rt.error.PyTypeError;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

/// The dispatch of the context-manager protocol, the compiled form of a `with` statement.
public final class ContextManagerIntrinsics {
  private ContextManagerIntrinsics() {
    throw new AssertionError();
  }

  /// Resolves `__enter__` and `__exit__` on the type of `manager` and returns the resolved
  /// context that carries them through [#$enter$], [#$exit$] or [#$exitWithException$].
  @Intrinsic
  public static Object $resolve$(Object manager) {
    return switch (manager) {
      case PyForeignObject foreign -> ForeignIntrinsics.resolveContextManager(foreign);
      default -> throw new PyTypeError("'" + typeName(manager)
          + "' object does not support the context manager protocol");
    };
  }

  /// Invokes the `__enter__` resolved by [$resolve$]; returns the value bound to the optional
  /// `as` target of the `with` statement.
  @Intrinsic
  public static Object $enter$(Object context) {
    switch (context) {
      case ResolvedContextManager resolved -> { return resolved.enter(); }
      default -> throw new AssertionError("not a resolved context manager: " + context);
    }
  }

  /// Invokes the `__exit__` resolved by [$resolve$] with (exceptionType, exception, traceback).
  @Intrinsic
  public static Object $exit$(Object context, Object exceptionType, Object exception, Object traceback) {
    switch (context) {
      case ResolvedContextManager resolved -> { return resolved.exit(exceptionType, exception, traceback); }
      default -> throw new AssertionError("not a resolved context manager: " + context);
    }
  }

  /// Invokes the `__exit__` resolved by [$resolve$] with (exceptionType, exception, None),
  /// the exceptionType and the exception are computed from the `throwable`.
  @Intrinsic
  public static boolean $exitWithException$(Object context, Object throwable) {
    if (!(throwable instanceof Throwable failure)) {
      throw new AssertionError("not a throwable: " + throwable);
    }
    switch (context) {
      case ResolvedContextManager resolved -> { return resolved.exit(failure); }
      default -> throw new AssertionError("not a resolved context manager: " + context);
    }
  }
}
