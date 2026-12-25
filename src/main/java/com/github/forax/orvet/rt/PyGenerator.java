package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyGeneratorExit;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyRuntimeError;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.NoSuchElementException;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

/// A Python generator: the lazy iterator returned by calling a function containing `yield`.
public final class PyGenerator implements PyIterator {
  /// The generator currently being resumed on this thread, innermost first.
  private static final ScopedValue<PyGenerator> CURRENT = ScopedValue.newInstance();

  private static final MethodHandle CONSTRUCTOR;
  static {
    var lookup = MethodHandles.lookup();
    try {
      CONSTRUCTOR = lookup.findConstructor(PyGenerator.class,
          MethodType.methodType(void.class, MethodHandle.class, String.class, Object[].class));
    } catch (NoSuchMethodException | IllegalAccessException e) {
      throw new AssertionError(e);
    }
  }

  /// The OpenJDK continuation of this generator, opaque here: every operation on it goes
  /// through [ContinuationSupport], the only class referencing the internal API.
  private final Object continuation;
  private final String name;
  private Object yielded;  // the value of the last yield, null at exhaustion
  private boolean started;  // true once the body has been resumed at least once
  private boolean closed;  // true if closed before its first resume, so the body never runs
  private Object returned;  // the value of the body `return`, only set when the body completes
  private Throwable injected;  // an exception to deliver at the next yield, set by throw/close

  PyGenerator(MethodHandle run, String name, Object[] args) {
    this.continuation = ContinuationSupport.newContinuation(() -> {
      try {
        // `run` may return the value of the body `return` (compiled bodies) or nothing
        // (the test fixtures), `invoke` adapts both to Object
        returned = run.invoke(args);
        return;
      } catch (Throwable t) {
        throw ContinuationSupport.rethrow(t);
      }
    });
    this.name = name;
  }

  /// Creates a generator for a compiled body: `run` takes one `Object[]` holding the captured
  /// variables, the `PyFunction` self and the arguments of the generator function, and runs
  /// the body (its return value is the value of the body `return`). Created once per compiled
  /// function by [FunctionSupport], the returned handle is the factory the call sites invoke.
  static MethodHandle factory(MethodHandle run, String functionName) {
    return MethodHandles.insertArguments(CONSTRUCTOR, 0, run, functionName);
  }

  /// Resumes the generator: runs the body until the next yield (returning the yielded value)
  /// or until it returns`null`.
  ///
  /// A generator that has raised or completed stays exhausted, so calling [PyGenerator#next]
  /// after the end of the iteration keeps returning null.
  public Object next() {
    if (closed || ContinuationSupport.isDone(continuation)) {
      return null;  // completed, closed without running, or aborted by an exception raised by the body
    }
    if (CURRENT.isBound() && ContinuationSupport.isMounted(continuation)) {
      // this continuation is already mounted on this thread: resuming it would corrupt its frames
      throw new PyRuntimeError("generator '" + name + "' already executing");
    }
    started = true;
    yielded = null;
    ScopedValue.where(CURRENT, this).run(() -> ContinuationSupport.resume(continuation));
    return yielded;
  }

  /// Python `next()`: the next yielded value, or a [PyStopIteration] once the generator is
  /// exhausted, carrying the value of the body `return` when the body completes during this call.
  public Object nextOrThrow() {
    var resuming = !closed && !ContinuationSupport.isDone(continuation);
    var value = next();
    if (value != null) {
      return value;
    }
    if (resuming) {
      var returned = this.returned;  // the body completed during this resume
      if (returned != null && returned != PyNone.INSTANCE) {
        throw new PyStopIteration(returned);
      }
    }
    throw new PyStopIteration();
  }

  /// Python `close()`: resumes a paused generator with a `GeneratorExit` so its finalizers run.
  ///
  /// A generator that has not started is closed without running its body. A generator that
  /// swallows the `GeneratorExit` and yields again raises a `RuntimeError`; any other exception
  /// raised by the body propagates to the caller, a re-raised `GeneratorExit` or a completion
  /// of the body makes `close` return `None`.
  public Object close() {
    if (closed || ContinuationSupport.isDone(continuation)) {
      return PyNone.INSTANCE;  // already exhausted
    }
    if (CURRENT.isBound() && ContinuationSupport.isMounted(continuation)) {
      throw new PyValueError("generator '" + name + "' already executing");
    }
    if (!started) {
      closed = true;  // the body never runs, the generator is closed without a resume
      return PyNone.INSTANCE;
    }
    injected = new PyGeneratorExit();
    try {
      ScopedValue.where(CURRENT, this).run(() -> ContinuationSupport.resume(continuation));
    } catch (PyGeneratorExit | PyStopIteration _) {
      // the body let the GeneratorExit propagate or completed, both close the generator
      return PyNone.INSTANCE;
    }
    if (!ContinuationSupport.isDone(continuation)) {
      throw new PyRuntimeError("generator ignored GeneratorExit");
    }
    return PyNone.INSTANCE;
  }

  /// Python `throw(exc[, value[, tb]])`: raises an exception at the point of the paused yield.
  ///
  /// The exception is either an instance, or an exception class instantiated from `value`
  /// (or without arguments when `value` is `None`, following the deprecated 2/3 arguments
  /// form). The value yielded by the body after catching the exception is returned to the
  /// caller, a body that completes raises a [PyStopIteration] carrying its return value, and
  /// a body that lets the exception propagate makes it propagate to the caller.
  public Object throwInto(Object[] args) {
    var exception = exceptionInstance(args);
    if (closed || ContinuationSupport.isDone(continuation) || !started) {
      throw ContinuationSupport.rethrow(exception);  // exhausted or not started: raise immediately
    }
    if (CURRENT.isBound() && ContinuationSupport.isMounted(continuation)) {
      throw new PyValueError("generator '" + name + "' already executing");
    }
    injected = exception;
    ScopedValue.where(CURRENT, this).run(() -> ContinuationSupport.resume(continuation));
    if (!ContinuationSupport.isDone(continuation)) {
      return yielded;  // the body caught the exception and yielded again
    }
    var returned = this.returned;  // the body completed, so it ends the iteration
    if (returned != null && returned != PyNone.INSTANCE) {
      throw new PyStopIteration(returned);
    }
    throw new PyStopIteration();
  }

  /// The exception instance to raise into the generator, from the 1, 2 or 3 arguments of
  /// Python `throw()`: an exception instance is raised as is, an exception class is
  /// instantiated from the second argument (or without argument if it is absent or `None`),
  /// an instance passed as second argument is raised as is.
  private static PyBaseException exceptionInstance(Object[] args) {
    return switch (args.length) {
      case 0 -> throw new PyTypeError("not enough arguments to throw");
      case 1 -> exceptionInstance(args[0], PyNone.INSTANCE);
      default -> {
        var type = args[0];
        var value = args[1] == null ? PyNone.INSTANCE : args[1];  // the traceback argument is ignored
        if (type instanceof PyBaseException && value != PyNone.INSTANCE) {
          throw new PyTypeError("instance exception may not be paired with an exception value");
        }
        yield exceptionInstance(type, value);
      }
    };
  }

  private static PyBaseException exceptionInstance(Object type, Object value) {
    switch (type) {
      case PyBaseException exception -> {
        return exception;
      }
      case PyFunction function when function.isBuiltin() && Builtins.isExceptionName(function.name()) -> {
        // the deprecated 2/3 arguments form: an exception value is raised as is
        if (value instanceof PyBaseException exception) {
          return exception;
        }
        var instance = function.call(value == PyNone.INSTANCE ? new Object[0] : new Object[]{ value });
        if (!(instance instanceof PyBaseException exception)) {
          throw new PyTypeError("exceptions must derive from BaseException");
        }
        return exception;
      }
      default -> throw new PyTypeError("exceptions must derive from BaseException, not '"
          + typeName(type) + "'");
    }
  }

  /// The yield operation of the generated bytecode: stores `value` and suspends the
  /// continuation of the currently running generator; execution continues after this call
  /// when the generator is resumed.
  ///
  /// Called without an active generator (a compiled generator body escaping its iterator),
  /// it raises a Python `RuntimeError`.
  ///
  /// An exception injected by [PyGenerator#throwInto] or [PyGenerator#close] is raised on
  /// resume, at the yield point, so the handlers of the body see it as raised by the `yield`.
  public static void yieldValue(Object value) {
    PyGenerator generator;
    try {
      generator = CURRENT.get();
    } catch (NoSuchElementException _) {
      throw new PyRuntimeError("yield outside generator");
    }
    generator.yielded = value;
    ContinuationSupport.yield();
    var injected = generator.injected;
    if (injected != null) {
      generator.injected = null;
      throw ContinuationSupport.rethrow(injected);
    }
  }

  /// Verifies that the Continuation API is accessible before a script containing `yield`
  /// is compiled, failing with the JVM option needed to run it otherwise.
  ///
  /// The check links [ContinuationSupport] through reflection, so it works even when the
  /// classes that reference the internal API directly can not be linked.
  public static void checkSupported(int line, int column) {
    try {
      Class.forName(ContinuationSupport.class.getName(), true, PyGenerator.class.getClassLoader());
    } catch (ClassNotFoundException | LinkageError e) {
      throw new UnsupportedSyntaxException(
          "yield (the OpenJDK Continuation API is not accessible, start the JVM with --add-opens=java.base/jdk.internal.vm=ALL-UNNAMED)",
          line, column);
    }
  }

  @Override
  public String toString() {
    return "<generator object " + name + ">";
  }
}
