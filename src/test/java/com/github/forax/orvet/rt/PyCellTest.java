package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public final class PyCellTest {
  @Test
  public void constructionWithAnInitialValueAndReadOnTheOwnerThread() {
    var value = new Object();
    var cell = new PyCell(value);

    assertSame(value, cell.get());
  }

  @Test
  public void emptyConstructionThenSetAndGetOnTheOwnerThread() {
    var first = new Object();
    var second = new Object();
    var cell = new PyCell();

    assertNull(cell.get());
    cell.set(first);
    assertSame(first, cell.get());
    cell.set(second);
    assertSame(second, cell.get());
  }

  @Test
  public void setNullIsRejected() {
    var cell = new PyCell("value");

    assertThrows(NullPointerException.class, () -> cell.set(null));
    assertSame("value", cell.get());
  }

  @Test
  public void constructorRejectsNullValue() {
    assertThrows(NullPointerException.class, () -> new PyCell(null));
  }

  @Test
  public void getFromAnotherThreadIsRejected() throws InterruptedException {
    var cell = new PyCell("value");
    var failure = new AtomicReference<Throwable>();

    var thread = Thread.ofVirtual().start(() -> {
      try {
        cell.get();
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    thread.join();

    assertInstanceOf(PyRuntimeError.class, failure.get());
  }

  @Test
  public void setFromAnotherThreadIsRejected() throws InterruptedException {
    var cell = new PyCell("value");
    var failure = new AtomicReference<Throwable>();

    var thread = Thread.ofVirtual().start(() -> {
      try {
        cell.set("other");
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    thread.join();

    assertInstanceOf(PyRuntimeError.class, failure.get());
    assertSame("value", cell.get());
  }

  @Test
  public void crossThreadFailureNamesTheOwnerRestriction() throws InterruptedException {
    var cell = new PyCell();
    var failure = new AtomicReference<Throwable>();

    var thread = Thread.ofVirtual().start(() -> {
      try {
        cell.get();
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    thread.join();

    var error = assertInstanceOf(PyRuntimeError.class, failure.get());
    assertEquals("PyCell is not owned by the current thread", error.getMessage());
  }
}
