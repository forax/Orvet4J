package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.UndeclaredThrowableException;

/// The only class that accesses the OpenJDK internal Continuation API
/// (`jdk.internal.vm.Continuation` / `jdk.internal.vm.ContinuationScope``).
///
/// These classes live in a non-exported package of `java.base`, so the JVM must be
/// started with `--add-opens=java.base/jdk.internal.vm=ALL-UNNAMED` for this class
/// to initialize; [PyGenerator#checkSupported] verifies that before the first generator
/// is used.
///
/// The operations are resolved once, at class initialization, into method handles: no
/// reference to an internal class appears in the bytecode, the rest of the runtime only
/// sees values of type `Object` and the methods of this class.
final class ContinuationSupport {
  private ContinuationSupport() { throw new AssertionError(); }

  private static final MethodHandle NEW_CONTINUATION, RESUME, IS_DONE, CURRENT, PARENT, YIELD;
  static {
    var lookup = MethodHandles.lookup();
    try {
      var continuationClass = Class.forName("jdk.internal.vm.Continuation");
      var scopeClass = Class.forName("jdk.internal.vm.ContinuationScope");
      var newScope = lookup.findConstructor(scopeClass, MethodType.methodType(void.class, String.class));
      var scope = newScope.invoke("orvet4j-generator");

      NEW_CONTINUATION = MethodHandles.insertArguments(
          lookup.findConstructor(continuationClass,
              MethodType.methodType(void.class, scopeClass, Runnable.class)), 0, scope)
          .asType(MethodType.methodType(Object.class, Runnable.class))    // (Runnable)Continuation
          .asType(MethodType.methodType(Object.class, Object.class));
      RESUME = lookup.findVirtual(continuationClass, "run", MethodType.methodType(void.class))
          .asType(MethodType.methodType(void.class, Object.class));
      IS_DONE = lookup.findVirtual(continuationClass, "isDone", MethodType.methodType(boolean.class))
          .asType(MethodType.methodType(boolean.class, Object.class));
      CURRENT = MethodHandles.insertArguments(
          lookup.findStatic(continuationClass, "getCurrentContinuation",
              MethodType.methodType(continuationClass, scopeClass)), 0, scope)
          .asType(MethodType.methodType(Object.class));                   // ()Continuation
      PARENT = lookup.findVirtual(continuationClass, "getParent",
              MethodType.methodType(continuationClass))
          .asType(MethodType.methodType(Object.class, Object.class));
      YIELD = MethodHandles.insertArguments(
          lookup.findStatic(continuationClass, "yield",
              MethodType.methodType(boolean.class, scopeClass)), 0, scope);
    } catch (Throwable e) {
      throw new IllegalStateException("the OpenJDK Continuation API is not accessible", e);
    }
  }

  /// Creates a suspended continuation whose body is `target`, a `() -> void` method handle.
  static Object newContinuation(Runnable target) {
    return invoke(NEW_CONTINUATION, target);
  }

  /// Resumes `continuation`: the frames frozen at the last yield run again, either until
  /// the next yield or until the body returns.
  static void resume(Object continuation) {
    try {
      RESUME.invokeExact(continuation);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new UndeclaredThrowableException(t);
    }
  }

  /// `true` if `continuation` has run to completion, so the generator is exhausted.
  /// A continuation whose body has raised is also marked done, so the generator stays exhausted.
  static boolean isDone(Object continuation) {
    try {
      return (boolean) IS_DONE.invokeExact(continuation);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new UndeclaredThrowableException(t);
    }
  }

  /// `true` if `continuation` is currently mounted on this thread, i.e. its frames are on
  /// the stack: it is being executed, possibly nested inside another generator. Resuming a
  /// mounted continuation again would corrupt its frames, so the caller rejects that.
  static boolean isMounted(Object continuation) {
    for (var current = currentContinuation(); current != null; current = parent(current)) {
      if (current == continuation) {
        return true;
      }
    }
    return false;
  }

  /// The innermost continuation of the generator scope mounted on this thread, or null.
  private static Object currentContinuation() {
    try {
      return CURRENT.invokeExact();
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new UndeclaredThrowableException(t);
    }
  }

  /// The continuation `continuation` is nested in, or null.
  private static Object parent(Object continuation) {
    return invoke(PARENT, continuation);
  }

  /// Suspends the currently running generator continuation, called with the yielded value
  /// already stored by [PyGenerator#yieldValue]; execution continues here on resume.
  static void yield() {
    try {
      if (!(boolean) YIELD.invokeExact()) {
        throw new PyRuntimeError("the generator could not be suspended");
      }
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new UndeclaredThrowableException(t);
    }
  }

  private static Object invoke(MethodHandle handle, Object argument) {
    try {
      return handle.invokeExact(argument);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new UndeclaredThrowableException(t);
    }
  }
}
