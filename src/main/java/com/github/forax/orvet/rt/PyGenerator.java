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
  /// The generator whose body is currently suspended on this thread, innermost first.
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

  private final String name;
  private final Thread ownerThread;  // like the other external iterators, a generator is confined to its creating thread
  /// The OpenJDK continuation of this generator, opaque here: every operation on it goes
  /// through [ContinuationSupport], the only class referencing the internal API.
  private Object continuation;
  private Object yielded;  // the value of the last yield, consumed and cleared by resumeBody so the generator never retains it
  private Object sent;  // the value delivered to the suspended yield on the next resume, set by every resume entry point
  private boolean started;  // true once the body has been resumed at least once
  private boolean running;  // true from the beginning to the end of a resume of this generator
  private Object returned;  // the value of the body `return`, only set when the body completes
  private Throwable injected;  // an exception to deliver at the next yield, set by throw/close

  PyGenerator(MethodHandle run, String name, Object[] args) {
    this.name = name;
    this.ownerThread = Thread.currentThread();
    super();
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
    checkOwner();
    if (continuation == null) {
      return null;  // completed, closed without running, or aborted by an exception raised by the body
    }
    checkNotRunning();
    started = true;
    sent = PyNone.INSTANCE;  // a resume from `next()` makes the suspended yield evaluate to None
    return resumeBody();
  }

  /// Python `next()`: the next yielded value, or a [PyStopIteration] once the generator is
  /// exhausted, carrying the value of the body `return` when the body completes during this call.
  public Object nextOrThrow() {
    checkOwner();
    var resuming = continuation != null;  // snapshot before the resume, the generator may complete during it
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

  /// Python `send(value)`: resumes the generator, the value becomes the result of the
  /// suspended `yield` expression.
  ///
  /// A generator that has not started can only be started with `send(None)`, sending any
  /// other value raises a `TypeError`. The next yielded value is returned to the caller, a
  /// body that completes raises a [PyStopIteration] carrying its return value, and a
  /// generator that is already exhausted raises a [PyStopIteration] too.
  public Object send(Object value) {
    checkOwner();
    if (continuation == null) {
      throw new PyStopIteration();  // a closed or completed generator never resumes
    }
    checkNotRunning();
    if (!started && value != PyNone.INSTANCE) {
      throw new PyTypeError("can't send non-None value to a just-started generator");
    }
    started = true;
    sent = value;
    return yieldOrStopIteration(resumeBody());
  }

  /// Python `close()`: resumes a paused generator with a `GeneratorExit` so its finalizers run.
  ///
  /// A generator that has not started is closed without running its body. A generator that
  /// swallows the `GeneratorExit` and yields again raises a `RuntimeError`; any other exception
  /// raised by the body propagates to the caller. A re-raised `GeneratorExit` makes `close`
  /// return `None`, and following Python 3.13, a body that catches the `GeneratorExit` and
  /// returns makes `close` return that value.
  public Object close() {
    checkOwner();
    if (continuation == null) {
      return PyNone.INSTANCE;  // already exhausted
    }
    checkNotRunning();
    if (!started) {
      // the body never runs, the generator is closed without a resume
      continuation = null;
      return PyNone.INSTANCE;
    }
    injected = new PyGeneratorExit();
    sent = PyNone.INSTANCE;
    try {
      resumeBody();  // a value yielded while handling GeneratorExit is consumed and discarded here
    } catch (PyGeneratorExit _) {
      // the body let the GeneratorExit propagate, so the generator is closed
      return PyNone.INSTANCE;
    }
    if (continuation == null) {
      // the body completed: it caught the GeneratorExit and returned, so `returned` holds
      // the value of the body `return` (None for a bare return)
      return returned == null ? PyNone.INSTANCE : returned;
    }
    // the body suspended at another yield instead of finishing its finalizers
    throw new PyRuntimeError("generator ignored GeneratorExit");
  }

  /// Python `throw(exc)`: raises the exception at the point of the paused yield.
  ///
  /// The argument is either an exception instance, or a builtin exception class instantiated
  /// without arguments. The value yielded by the body after catching the exception is returned
  /// to the caller, a body that completes raises a [PyStopIteration] carrying its return value,
  /// and a body that lets the exception propagate makes it propagate to the caller.
  public Object throwInto(Object[] args) {
    checkOwner();
    var exception = exceptionInstance(args);
    if (continuation == null) {
      throw ContinuationSupport.rethrow(exception);  // exhausted: raise immediately
    }
    checkNotRunning();
    if (!started) {
      // the body never runs, the generator is terminated before the exception propagates
      continuation = null;
      throw ContinuationSupport.rethrow(exception);
    }
    injected = exception;
    sent = PyNone.INSTANCE;
    return yieldOrStopIteration(resumeBody());
  }

  /// The exception instance to raise into the generator, from the only argument of Python
  /// `throw()`: an exception instance is raised as is, an exception class is instantiated
  /// without arguments.
  private static PyBaseException exceptionInstance(Object[] args) {
    return switch (args.length) {
      case 0 -> throw new PyTypeError("not enough arguments to throw");
      case 1 -> exceptionInstance(args[0]);
      default -> throw new PyTypeError("throw() takes exactly one argument (" + args.length + " given)");
    };
  }

  private static PyBaseException exceptionInstance(Object type) {
    switch (type) {
      case PyBaseException exception -> {
        return exception;
      }
      case PyFunction function when function.isBuiltin() && Builtins.isExceptionName(function.name()) -> {
        var instance = function.call();
        if (!(instance instanceof PyBaseException exception)) {
          throw new PyTypeError("exceptions must derive from BaseException");
        }
        return exception;
      }
      default -> throw new PyTypeError("exceptions must derive from BaseException, not '"
          + typeName(type) + "'");
    }
  }

  /// Resumes the continuation and returns the value yielded at the new suspension point,
  /// or null if the body completed or raised instead of yielding.
  private Object resumeBody() {
    running = true;
    try {
      ScopedValue.where(CURRENT, this).run(() -> ContinuationSupport.resume(continuation));
      return yielded;
    } catch (PyStopIteration stopIteration) {
      throw new PyRuntimeError("generator raised StopIteration", stopIteration);
    } finally {
      running = false;
      yielded = null;
      if (ContinuationSupport.isDone(continuation)) {
        continuation = null;  // completed or failed, the continuation can never resume again
      }
    }
  }

  /// Returns the value yielded during the resume, or raises a [PyStopIteration] carrying the
  /// value of the body `return` if the body completed without yielding.
  private Object yieldOrStopIteration(Object yielded) {
    if (yielded != null) {
      return yielded;
    }
    var returned = this.returned;  // the body completed during this resume
    if (returned != null && returned != PyNone.INSTANCE) {
      throw new PyStopIteration(returned);
    }
    throw new PyStopIteration();
  }

  private void checkOwner() {
    if (Thread.currentThread() != ownerThread) {
      throw new PyRuntimeError("iterator is not owned by the current thread");
    }
  }

  private void checkNotRunning() {
    if (running) {
      throw new PyValueError("generator '" + name + "' already executing");
    }
  }

  /// The yield operation of the generated bytecode: stores `value` and suspends the
  /// continuation of the currently running generator; execution continues after this call
  /// when the generator is resumed, and this call then returns the value passed to
  /// [PyGenerator#send] (Python `None` when resumed by `next()`, `close()` or `throw()`),
  /// so it is the result of the suspended `yield` expression.
  ///
  /// Called without an active generator (a compiled generator body escaping its iterator),
  /// it raises a Python `RuntimeError`.
  ///
  /// An exception injected by [PyGenerator#throwInto] or [PyGenerator#close] is raised on
  /// resume, at the yield point, so the handlers of the body see it as raised by the `yield`.
  public static Object yieldValue(Object value) {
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
    var sent = generator.sent;
    generator.sent = null;
    return sent;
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
