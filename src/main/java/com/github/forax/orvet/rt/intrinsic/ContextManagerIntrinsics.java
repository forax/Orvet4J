package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.ResolvedContextManager;
import com.github.forax.orvet.rt.error.PyTypeError;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

/// The dispatch of the context-manager protocol, the compiled form of a `with` statement.
///
/// The three steps mirror CPython's `with` lowering: [$resolve$] resolves both special methods
/// on the **type** of the manager and retains them, [$enter$] invokes the retained `__enter__`,
/// and [$exit$] invokes the retained `__exit__` with the exception triple `(None, None, None)`
/// on the normal path or the triple built by [$exceptionTriple$] when the suite failed.
/// Because the operations are resolved once, before entering, a class mutated by `__enter__`
/// does not change which `__exit__` runs.
///
/// Only foreign (CPython) context managers are supported: the native object system has no
/// type-level special-method dispatch yet, so a native manager is rejected with the CPython
/// `TypeError` instead of falling back to an ordinary attribute lookup that instance
/// attributes could shadow.
public final class ContextManagerIntrinsics {
  private ContextManagerIntrinsics() {
    throw new AssertionError();
  }

  /// Resolves `__enter__` and `__exit__` on the type of `manager` and returns the resolved
  /// context that carries them through [$enter$] and [$exit$].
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

  /// Invokes the `__exit__` resolved by [$resolve$] with the exception triple
  /// `(excType, exc, traceback)` and returns its raw result; the caller applies Python
  /// truthiness to decide whether an in-flight exception is suppressed.
  @Intrinsic
  public static Object $exit$(Object context, Object excType, Object exc, Object traceback) {
    switch (context) {
      case ResolvedContextManager resolved -> { return resolved.exit(excType, exc, traceback); }
      default -> throw new AssertionError("not a resolved context manager: " + context);
    }
  }

  /// The Python exception triple `(type, value, traceback)` of the Java `Throwable` thrown by
  /// the protected range of a `with` statement, as the foreign `__exit__` of `context` expects
  /// it; the traceback is `None` because no Python traceback is carried on the Java side.
  @Intrinsic
  public static Object $exceptionTriple$(Object context, Object throwable) {
    if (!(throwable instanceof Throwable failure)) {
      throw new AssertionError("not a throwable: " + throwable);
    }
    switch (context) {
      case ResolvedContextManager resolved -> { return resolved.exceptionTriple(failure); }
      default -> throw new AssertionError("not a resolved context manager: " + context);
    }
  }
}
