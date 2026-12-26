package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyGeneratorExit;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class PyGeneratorTest {
  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  /// The body of a test generator; it suspends itself with [PyGenerator#yieldValue].
  public interface Body {
    void run() throws Throwable;
  }

  /// Creates a generator whose body is frozen in its own continuation, like the body of a
  /// compiled generator function created by [FunctionSupport].
  public static PyGenerator generator(Body body) throws Throwable {
    return generator("gen", body);
  }

  private static PyGenerator generator(String name, Body body) throws Throwable {
    var adapter = LOOKUP.findStatic(PyGeneratorTest.class, "adaptBody",
        MethodType.methodType(void.class, Object[].class, Body.class));
    var run = MethodHandles.insertArguments(adapter, 1, body);
    return new PyGenerator(run, name, new Object[0]);
  }

  /// Creates a generator whose body reports a return value through `result` when it completes,
  /// like a compiled body ending with a `return value`.
  private static PyGenerator generator(AtomicReference<Object> result, Body body) throws Throwable {
    var adapter = LOOKUP.findStatic(PyGeneratorTest.class, "adaptBodyWithResult",
        MethodType.methodType(Object.class, Object[].class, AtomicReference.class, Body.class));
    var run = MethodHandles.insertArguments(adapter, 1, result, body);
    return new PyGenerator(run, "gen", new Object[0]);
  }

  @SuppressWarnings("unused")
  private static void adaptBody(Object[] ignored, Body body) throws Throwable {
    body.run();
  }

  @SuppressWarnings("unused")
  private static Object adaptBodyWithResult(Object[] ignored, AtomicReference<Object> result, Body body)
      throws Throwable {
    body.run();
    return result.get();
  }

  /// Runs `runnable` on another thread and returns the throwable it raised, or null.
  private static Throwable inOtherThread(ThrowingRunnable runnable) throws InterruptedException {
    var box = new Throwable[1];
    var thread = Thread.ofVirtual().start(() -> {
      try {
        runnable.run();
      } catch (Throwable t) {
        box[0] = t;
      }
    });
    thread.join();
    return box[0];
  }

  private interface ThrowingRunnable {
    void run() throws Throwable;
  }

  /// Drains the generator, collecting every yielded value until exhaustion.
  private static List<Object> collect(PyGenerator generator) {
    var values = new ArrayList<>();
    Object value;
    while ((value = generator.next()) != null) {
      values.add(value);
    }
    return values;
  }


  @Nested
  public final class Iteration {

    @Test
    public void multipleYields() throws Throwable {
      var generator = generator(() -> {
        PyGenerator.yieldValue(1L);
        PyGenerator.yieldValue(2L);
        PyGenerator.yieldValue(3L);
      });
      assertEquals(List.of(1L, 2L, 3L), collect(generator));
    }

    @Test
    public void bareYieldYieldsPythonNone() throws Throwable {
      var generator = generator(() -> {
        PyGenerator.yieldValue(PyNone.INSTANCE);
        PyGenerator.yieldValue(42L);
      });
      assertEquals(List.of(PyNone.INSTANCE, 42L), collect(generator));
    }

    @Test
    public void explicitYieldNoneYieldsPythonNone() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(PyNone.INSTANCE));
      assertEquals(List.of(PyNone.INSTANCE), collect(generator));
    }

    @Test
    public void bodyIsNotExecutedBeforeTheFirstNext() throws Throwable {
      var executed = new boolean[1];
      var generator = generator(() -> executed[0] = true);
      assertFalse(executed[0]);
      assertNull(generator.next());  // the body runs, then completes
      assertTrue(executed[0]);
    }

    @Test
    public void localsArePreservedAcrossSuspensions() throws Throwable {
      var trace = new StringBuilder();
      var generator = generator(() -> {
        for (var i = 0; i < 3; i++) {
          PyGenerator.yieldValue((long) i);
          trace.append(i);  // executed when the generator is resumed
        }
      });
      assertEquals(0L, generator.next());
      assertEquals("", trace.toString());
      assertEquals(1L, generator.next());
      assertEquals("0", trace.toString());
      assertEquals(2L, generator.next());
      assertEquals("01", trace.toString());
      assertNull(generator.next());
      assertEquals("012", trace.toString());
    }

    @Test
    public void codeAfterTheLastYieldRunsBeforeExhaustion() throws Throwable {
      var finished = new boolean[1];
      var generator = generator(() -> {
        PyGenerator.yieldValue("last");
        finished[0] = true;
      });
      assertEquals("last", generator.next());
      assertFalse(finished[0]);
      assertNull(generator.next());  // resumes after the yield, the body returns
      assertTrue(finished[0]);
    }

    @Test
    public void repeatedNextAfterCompletionStaysExhausted() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      assertEquals(List.of(1L), collect(generator));
      assertNull(generator.next());
      assertNull(generator.next());
      assertNull(generator.next());
    }

    @Test
    public void aGeneratorWithoutYieldCompletesOnTheFirstNext() throws Throwable {
      var executed = new boolean[1];
      var generator = generator(() -> executed[0] = true);
      assertNull(generator.next());
      assertTrue(executed[0]);
      assertNull(generator.next());  // already exhausted
    }

    @Test
    public void anExceptionRaisedByTheBodyPropagates() throws Throwable {
      var generator = generator(() -> {
        PyGenerator.yieldValue("before");
        throw new IllegalStateException("boom");
      });
      assertEquals("before", generator.next());
      var exception = assertThrows(IllegalStateException.class, generator::next);
      assertEquals("boom", exception.getMessage());
      assertNull(generator.next());  // the generator is exhausted after an exception
      assertNull(generator.next());
    }

    @Test
    public void yieldOutsideGeneratorFails() {
      var exception = assertThrows(PyRuntimeError.class, () -> PyGenerator.yieldValue(1L));
      assertEquals("yield outside generator", exception.getMessage());
    }
  }


  @Nested
  public final class Nesting {

    @Test
    public void interleavedGeneratorsAreIndependent() throws Throwable {
      var counter = new int[1];
      var first = generator("first", () -> {
        for (var i = 0; i < 2; i++) {
          PyGenerator.yieldValue("a" + counter[0]++);
        }
      });
      var second = generator("second", () -> {
        for (var i = 0; i < 2; i++) {
          PyGenerator.yieldValue("b" + counter[0]++);
        }
      });
      assertEquals("a0", first.next());
      assertEquals("b1", second.next());
      assertEquals("a2", first.next());
      assertEquals("b3", second.next());
      assertNull(first.next());
      assertNull(second.next());
      assertEquals(4, counter[0]);
    }

    @Test
    public void nestedGeneratorIteration() throws Throwable {
      var inner = generator("inner", () -> {
        PyGenerator.yieldValue(1L);
        PyGenerator.yieldValue(2L);
      });
      var outer = generator("outer", () -> {
        Object value;
        while ((value = inner.next()) != null) {
          PyGenerator.yieldValue(value);
        }
        PyGenerator.yieldValue(3L);
      });
      assertEquals(List.of(1L, 2L, 3L), collect(outer));
    }

    @Test
    public void theEnclosingContextIsRestoredAfterNestedExecution() throws Throwable {
      // while `inner` runs, the current generator is `inner`; when it returns, `outer`
      // must become the current generator again so its own yield still works
      var inner = generator("inner", () -> {
        PyGenerator.yieldValue("i1");
        PyGenerator.yieldValue("i2");
      });
      var outer = generator("outer", () -> {
        PyGenerator.yieldValue("o1");
        Object value;
        while ((value = inner.next()) != null) {
          assertNotNull(value);
        }
        PyGenerator.yieldValue("o2");
      });
      assertEquals("o1", outer.next());
      // the body drained inner without re-yielding its values; the point of the test is
      // that the outer generator can still yield after the nested execution
      assertEquals(List.of("o2"), collect(outer));
    }
  }


  @Nested
  public final class Reentrant {

    @Test
    public void aGeneratorCanNotResumeItself() throws Throwable {
      var holder = new PyGenerator[1];
      holder[0] = generator("self", () -> holder[0].next());  // resume while mounted
      var exception = assertThrows(PyValueError.class, () -> holder[0].next());
      assertEquals("generator 'self' already executing", exception.getMessage());
    }

    @Test
    public void aGeneratorCanNotBeResumedWhileNestedInAnotherGenerator() throws Throwable {
      var holder = new PyGenerator[1];
      var inner = generator("inner", () -> {
        PyGenerator.yieldValue("i1");
        // `outer` is running while `inner` runs: resuming it again is rejected
        holder[0].next();
      });
      var outer = generator("outer", () -> {
        PyGenerator.yieldValue("o1");
        Object value;
        while ((value = inner.next()) != null) {
          assertNotNull(value);
        }
      });
      holder[0] = outer;  // assigned before any body runs
      assertEquals("o1", outer.next());
      var exception = assertThrows(PyValueError.class, outer::next);
      assertEquals("generator 'outer' already executing", exception.getMessage());
    }
  }


  @Nested
  public final class Confinement {

    @Test
    public void aGeneratorIsConfinedToItsCreatingThread() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue("a"));

      var nextError = assertInstanceOf(PyRuntimeError.class, inOtherThread(generator::next));
      assertEquals("iterator is not owned by the current thread", nextError.getMessage());

      var sendError = assertInstanceOf(PyRuntimeError.class,
          inOtherThread(() -> generator.send(PyNone.INSTANCE)));
      assertEquals("iterator is not owned by the current thread", sendError.getMessage());

      var closeError = assertInstanceOf(PyRuntimeError.class, inOtherThread(generator::close));
      assertEquals("iterator is not owned by the current thread", closeError.getMessage());

      var throwError = assertInstanceOf(PyRuntimeError.class,
          inOtherThread(() -> generator.throwInto(new Object[]{new PyValueError("boom")})));
      assertEquals("iterator is not owned by the current thread", throwError.getMessage());

      // the failed cross-thread accesses left no trace: the owner thread can still use it
      assertEquals("a", generator.next());
      assertNull(generator.next());
    }

    @Test
    public void nextOrThrowIsConfinedToItsCreatingThread() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue("a"));
      var error = assertInstanceOf(PyRuntimeError.class, inOtherThread(generator::nextOrThrow));
      assertEquals("iterator is not owned by the current thread", error.getMessage());
    }
  }


  @Nested
  public final class StopIterating {

    @Test
    public void aStopIterationRaisedByTheBodyBecomesARuntimeError() throws Throwable {
      var generator = generator(() -> {
        PyGenerator.yieldValue(1L);
        throw new PyStopIteration(42L);
      });
      assertEquals(1L, generator.next());
      var exception = assertThrows(PyRuntimeError.class, generator::next);
      assertEquals("generator raised StopIteration", exception.getMessage());
      assertInstanceOf(PyStopIteration.class, exception.getCause());
      assertNull(generator.next());  // the generator is exhausted after the failure
    }

    @Test
    public void aStopIterationEscapingDuringACloseBecomesARuntimeError() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyGeneratorExit _) {
          throw new PyStopIteration(3L);  // escapes the finalizer
        }
      });
      assertEquals(1L, generator.next());
      var exception = assertThrows(PyRuntimeError.class, generator::close);
      assertEquals("generator raised StopIteration", exception.getMessage());
      assertInstanceOf(PyStopIteration.class, exception.getCause());
    }

    @Test
    public void aNormalReturnIsNotTranslatedToARuntimeError() throws Throwable {
      var result = new AtomicReference<Object>(PyNone.INSTANCE);
      var generator = generator(result, () -> {
        PyGenerator.yieldValue("only");
        result.set(42L);  // the body `return 42`
      });
      assertEquals("only", generator.nextOrThrow());
      // the completion of the body raises a StopIteration carrying the return value,
      // not a RuntimeError
      var exception = assertThrows(PyStopIteration.class, generator::nextOrThrow);
      assertEquals(42L, exception.args()[0]);
      assertEquals("42", exception.getMessage());
    }

    @Test
    public void theCallerSideStopIterationIsNotTranslated() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      assertEquals(1L, generator.nextOrThrow());
      // the Python-facing boundary raises StopIteration on an exhausted generator,
      // it is not the PEP 479 translation
      assertThrows(PyStopIteration.class, generator::nextOrThrow);
    }

    @Test
    public void theMessageOfTheValueUsesThePythonSpelling() {
      assertEquals("True", new PyStopIteration(true).getMessage());
      assertEquals("False", new PyStopIteration(false).getMessage());
      assertEquals("None", new PyStopIteration(PyNone.INSTANCE).getMessage());
      assertEquals("42", new PyStopIteration(42L).getMessage());
      assertEquals("text", new PyStopIteration("text").getMessage());
    }

    @Test
    public void theValueBecomesTheOnlyArg() {
      assertEquals(1L, new PyStopIteration(1L).args()[0]);
      assertEquals(1, new PyStopIteration(1L).args().length);
      assertEquals(0, new PyStopIteration().args().length);
    }
  }


  @Nested
  public final class Throw {
    @Test
    public void throwingIntoAnUnstartedGeneratorClosesIt() throws Throwable {
      var executed = new boolean[1];
      var generator = generator(() -> {
        executed[0] = true;
        PyGenerator.yieldValue(1L);
      });
      var exception = assertThrows(PyValueError.class,
          () -> generator.throwInto(new Object[] { new PyValueError("too soon") }));
      assertEquals("too soon", exception.getMessage());
      assertFalse(executed[0]);  // the body never runs
      assertNull(generator.next());  // a later next() observes a closed generator
      assertThrows(PyStopIteration.class, generator::nextOrThrow);
      assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
      assertEquals(PyNone.INSTANCE, generator.close());
    }

    @Test
    public void throwDeliversTheExceptionAtThePausedYield() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyValueError e) {
          PyGenerator.yieldValue("caught " + e.getMessage());
        }
        PyGenerator.yieldValue("after");
      });
      assertEquals(1L, generator.next());
      assertEquals("caught boom", generator.throwInto(new Object[] { new PyValueError("boom") }));
      assertEquals("after", generator.next());
      assertNull(generator.next());
    }

    @Test
    public void throwRaisesStopIterationWhenTheBodyCompletesAfterCatching() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyValueError _) {
          // swallowed, the body completes
        }
      });
      assertEquals(1L, generator.next());
      // the body catches the exception and completes without yielding again,
      // so the throw() must stop the generator, not return a stale yielded value
      assertThrows(PyStopIteration.class,
          () -> generator.throwInto(new Object[] { new PyValueError("boom") }));
    }

    @Test
    public void throwWithAnExceptionClassInstantiatesIt() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyValueError _) {
          PyGenerator.yieldValue("caught");
        }
      });
      assertEquals(1L, generator.next());
      var valueError = Builtins.BUILTINS.get("ValueError");
      assertInstanceOf(PyFunction.class, valueError);
      assertEquals("caught", generator.throwInto(new Object[] { valueError }));
    }

    @Test
    public void throwRejectsInvalidArity() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyValueError e) {
          PyGenerator.yieldValue("caught " + e.getMessage());
        }
      });
      assertEquals(1L, generator.next());
      // the arguments are validated before any state change, so the generator stays usable
      var noArgument = assertThrows(PyTypeError.class, () -> generator.throwInto(new Object[0]));
      assertEquals("not enough arguments to throw", noArgument.getMessage());
      var twoArguments = assertThrows(PyTypeError.class,
          () -> generator.throwInto(new Object[] { new PyValueError("a"), "second" }));
      assertEquals("throw() takes exactly one argument (2 given)", twoArguments.getMessage());
      assertEquals("caught a", generator.throwInto(new Object[] { new PyValueError("a") }));
    }

    @Test
    public void throwOnAnExhaustedGeneratorRaisesImmediately() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      generator.next();
      var exception = assertThrows(PyValueError.class,
          () -> generator.throwInto(new Object[] { new PyValueError("late") }));
      assertEquals("late", exception.getMessage());
    }

    @Test
    public void throwWithANonExceptionArgumentRaisesTypeError() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      assertEquals(1L, generator.next());
      var exception = assertThrows(PyTypeError.class,
          () -> generator.throwInto(new Object[] { "not an exception" }));
      assertEquals("exceptions must derive from BaseException, not 'str'", exception.getMessage());
    }
  }


  @Nested
  public final class Close {
    @Test
    public void closeAnUnstartedGeneratorDoesNotRunItsBody() throws Throwable {
      var executed = new boolean[1];
      var generator = generator(() -> executed[0] = true);
      assertEquals(PyNone.INSTANCE, generator.close());
      assertFalse(executed[0]);  // the body never runs
      assertNull(generator.next());  // closed without a resume
      assertEquals(PyNone.INSTANCE, generator.close());  // closing an exhausted generator returns None
      assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
    }

    @Test
    public void closeAnExhaustedGeneratorReturnsNone() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      generator.next();
      assertEquals(PyNone.INSTANCE, generator.close());
    }

    @Test
    public void closeAGeneratorWhoseBodyLetsGeneratorExitPropagateReturnsNone() throws Throwable {
      var generator = generator(() -> {
        PyGenerator.yieldValue(1L);  // the GeneratorExit raised at the yield propagates out
        PyGenerator.yieldValue(2L);
      });
      assertEquals(1L, generator.next());
      assertEquals(PyNone.INSTANCE, generator.close());
      assertNull(generator.next());  // the generator is closed
    }

    @Test
    public void closeReturnsTheValueReturnedAfterCatchingGeneratorExit() throws Throwable {
      var result = new AtomicReference<Object>(PyNone.INSTANCE);
      var generator = generator(result, () -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyGeneratorExit _) {
          result.set(42L);  // the body catches the GeneratorExit and returns 42
        }
      });
      assertEquals(1L, generator.next());
      assertEquals(42L, generator.close());
    }

    @Test
    public void closeReturnsNoneForABareReturnAfterCatchingGeneratorExit() throws Throwable {
      var result = new AtomicReference<Object>(PyNone.INSTANCE);
      var generator = generator(result, () -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyGeneratorExit _) {
          // the body catches the GeneratorExit and returns without a value
        }
      });
      assertEquals(1L, generator.next());
      assertEquals(PyNone.INSTANCE, generator.close());
    }

    @Test
    public void aGeneratorYieldingDuringCloseRaisesRuntimeError() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyGeneratorExit _) {
          PyGenerator.yieldValue("ignored");  // yielding during a close is forbidden
        }
        PyGenerator.yieldValue("after");
      });
      assertEquals(1L, generator.next());
      var exception = assertThrows(PyRuntimeError.class, generator::close);
      assertEquals("generator ignored GeneratorExit", exception.getMessage());
      assertEquals("after", generator.next());  // it can still be resumed
    }

    @Test
    public void closePropagatesAnExceptionRaisedByTheFinalizer() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } catch (PyGeneratorExit _) {
          throw new IllegalStateException("cleanup boom");
        }
      });
      assertEquals(1L, generator.next());
      var exception = assertThrows(IllegalStateException.class, generator::close);
      assertEquals("cleanup boom", exception.getMessage());
    }

    @Test
    public void aReentrantCloseRaisesValueError() throws Throwable {
      var holder = new PyGenerator[1];
      holder[0] = generator("self", () -> holder[0].close());  // close while running
      var exception = assertThrows(PyValueError.class, () -> holder[0].next());
      assertEquals("generator 'self' already executing", exception.getMessage());
    }

    @Test
    public void closeAGeneratorSuspendedInsideAFinalizerBodyClosesIt() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } finally {
          PyGenerator.yieldValue(2L);  // the body suspends inside its finalizer
        }
      });
      assertEquals(1L, generator.next());
      assertEquals(2L, generator.next());  // now suspended inside the finalizer
      // the GeneratorExit is raised at the suspended yield of the finalizer, which is no
      // longer protected by the try/finally, so it propagates and closes the generator
      assertEquals(PyNone.INSTANCE, generator.close());
      assertNull(generator.next());
    }

    @Test
    public void aGeneratorYieldingInsideAFinalizerDuringCloseRaisesRuntimeError() throws Throwable {
      var generator = generator(() -> {
        try {
          PyGenerator.yieldValue(1L);
        } finally {
          PyGenerator.yieldValue(2L);  // started by the injected GeneratorExit, then suspends again
        }
      });
      assertEquals(1L, generator.next());
      var exception = assertThrows(PyRuntimeError.class, generator::close);
      assertEquals("generator ignored GeneratorExit", exception.getMessage());
      // the generator stays suspended inside the finalizer, which was entered on the
      // exceptional path: resuming it completes the finalizer and rethrows the pending
      // GeneratorExit, then the generator is exhausted
      assertThrows(PyGeneratorExit.class, generator::next);
      assertNull(generator.next());
    }
  }


  @Nested
  public final class Send {
    @Test
    public void sendNoneStartsTheGenerator() throws Throwable {
      var generator = generator(() -> {
        PyGenerator.yieldValue(1L);
        PyGenerator.yieldValue(2L);
      });
      assertEquals(1L, generator.send(PyNone.INSTANCE));
      assertEquals(2L, generator.send(PyNone.INSTANCE));
      assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
    }

    @Test
    public void sendDeliversTheValueAsTheResultOfTheSuspendedYield() throws Throwable {
      var received = new ArrayList<>();
      var generator = generator(() -> {
        received.add(PyGenerator.yieldValue(1L));  // the value sent while suspended here
        received.add(PyGenerator.yieldValue(2L));
      });
      assertEquals(1L, generator.send(PyNone.INSTANCE));
      // `send` returns the next yielded value, the sent value goes to the suspended yield
      assertEquals(2L, generator.send(10L));
      assertThrows(PyStopIteration.class, () -> generator.send(20L));
      assertEquals(List.of(10L, 20L), received);
    }

    @Test
    public void sendReturnsTheCompletionValue() throws Throwable {
      var result = new AtomicReference<Object>(PyNone.INSTANCE);
      var generator = generator(result, () -> {
        PyGenerator.yieldValue(1L);
        result.set("done");  // the body `return "done"`
      });
      assertEquals(1L, generator.send(PyNone.INSTANCE));
      var exception = assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
      assertEquals("done", exception.args()[0]);
    }

    @Test
    public void sendingANonNoneValueToAJustStartedGeneratorRaisesTypeError() throws Throwable {
      var executed = new boolean[1];
      var generator = generator(() -> {
        executed[0] = true;
        PyGenerator.yieldValue(1L);
      });
      var exception = assertThrows(PyTypeError.class, () -> generator.send(10L));
      assertEquals("can't send non-None value to a just-started generator", exception.getMessage());
      assertFalse(executed[0]);  // the body never started
      assertEquals(1L, generator.send(PyNone.INSTANCE));  // still startable with None
    }

    @Test
    public void sendOnAnExhaustedGeneratorRaisesStopIteration() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      generator.next();
      assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
      assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
    }

    @Test
    public void sendOnAClosedUnstartedGeneratorRaisesStopIteration() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      generator.close();  // closed without a resume
      assertThrows(PyStopIteration.class, () -> generator.send(PyNone.INSTANCE));
    }

    @Test
    public void aReentrantSendRaisesValueError() throws Throwable {
      var holder = new PyGenerator[1];
      holder[0] = generator("self", () -> holder[0].send(PyNone.INSTANCE));  // send while running
      var exception = assertThrows(PyValueError.class, () -> holder[0].next());
      assertEquals("generator 'self' already executing", exception.getMessage());
    }

    @Test
    public void sendIsConfinedToItsCreatingThread() throws Throwable {
      var generator = generator(() -> PyGenerator.yieldValue(1L));
      var error = assertInstanceOf(PyRuntimeError.class,
          inOtherThread(() -> generator.send(PyNone.INSTANCE)));
      assertEquals("iterator is not owned by the current thread", error.getMessage());
    }
  }
}
