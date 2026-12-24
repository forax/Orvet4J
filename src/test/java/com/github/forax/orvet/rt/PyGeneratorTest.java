package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class PyGeneratorTest {
  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  /// The body of a test generator; it suspends itself with [PyGenerator#yieldValue].
  private interface Body {
    void run() throws Throwable;
  }

  /// Creates a generator whose body is frozen in its own continuation, like the body of a
  /// compiled generator function created by [FunctionSupport].
  private static PyGenerator generator(Body body) throws Throwable {
    return generator("gen", body);
  }

  private static PyGenerator generator(String name, Body body) throws Throwable {
    var adapter = LOOKUP.findStatic(PyGeneratorTest.class, "adaptBody",
        MethodType.methodType(void.class, Object[].class, Body.class));
    var run = MethodHandles.insertArguments(adapter, 1, body);
    return new PyGenerator(run, name, new Object[0]);
  }

  @SuppressWarnings("unused")
  private static void adaptBody(Object[] ignored, Body body) throws Throwable {
    body.run();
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

  @Test
  public void aGeneratorCanNotResumeItself() throws Throwable {
    var holder = new PyGenerator[1];
    holder[0] = generator("self", () -> holder[0].next());  // resume while mounted
    var exception = assertThrows(PyRuntimeError.class, () -> holder[0].next());
    assertTrue(exception.getMessage().contains("already executing"), exception.getMessage());
  }

  @Test
  public void aGeneratorCanNotBeResumedWhileNestedInAnotherGenerator() throws Throwable {
    var holder = new PyGenerator[1];
    var inner = generator("inner", () -> {
      PyGenerator.yieldValue("i1");
      // `outer` is mounted while `inner` runs: resuming it again is rejected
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
    assertThrows(PyRuntimeError.class, outer::next);
  }

  @Test
  public void yieldOutsideGeneratorFails() {
    var exception = assertThrows(PyRuntimeError.class, () -> PyGenerator.yieldValue(1L));
    assertEquals("yield outside generator", exception.getMessage());
  }
}
