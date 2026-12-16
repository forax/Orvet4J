package com.github.forax.orvet.rt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import org.junit.jupiter.api.Test;

public final class PySetTest {

  private static <E> List<E> elementsInInsertionOrder(PySet<E> set) {
    var list = new ArrayList<E>(set.size());
    for (int i = 0; i < set.size(); i++) {
      list.add(set.valueAt(i));
    }
    return list;
  }



  @Test
  public void addAndContainsPreserveInsertionOrderAndRejectDuplicates() {
    var set = new PySet<String>();

    assertEquals(0, set.size());
    assertTrue(set.add("alpha"));
    assertTrue(set.add("beta"));
    assertTrue(set.add("gamma"));
    assertEquals(3, set.size());

    assertTrue(set.contains("alpha"));
    assertTrue(set.contains("beta"));
    assertTrue(set.contains("gamma"));
    assertFalse(set.contains("delta"));

    // Duplicate insertion returns false and does not increase size
    assertFalse(set.add("beta"));
    assertEquals(3, set.size());
  }

  @Test
  public void nullElementIsRejectedInAddAndContains() {
    var set = new PySet<String>();

    assertThrows(NullPointerException.class, () -> set.add(null));
    assertThrows(NullPointerException.class, () -> set.contains(null));
  }

  @Test
  public void orAndAndRejectNullOther() {
    var set = new PySet<String>();
    set.add("a");

    assertThrows(NullPointerException.class, () -> set.or(null));
    assertThrows(NullPointerException.class, () -> set.and(null));
  }

  @Test
  public void addResizesEntryArraysAndTableCleanly() {
    var set = new PySet<Long>();

    // Crosses initial entry capacity (8) and table capacity (16)
    for (var i = 0L; i < 64L; i++) {
      assertTrue(set.add(i));
    }
    assertEquals(64, set.size());

    for (var i = 0L; i < 64L; i++) {
      assertTrue(set.contains(i), "Missing element " + i);
    }
    assertFalse(set.contains(64L));
    assertFalse(set.add(32L));
    assertEquals(64, set.size());
  }

  @Test
  public void orCombinesSetsAndDeduplicates() {
    var left = new PySet<String>();
    left.add("a");
    left.add("b");
    left.add("c");

    var right = new PySet<String>();
    right.add("b");
    right.add("c");
    right.add("d");

    PySet<String> union = left.or(right);

    assertEquals(4, union.size());
    assertTrue(union.contains("a"));
    assertTrue(union.contains("b"));
    assertTrue(union.contains("c"));
    assertTrue(union.contains("d"));

    // Original sets remain unmodified
    assertEquals(3, left.size());
    assertEquals(3, right.size());
  }

  @Test
  public void andFindsCommonElementsAndHandlesEmptySets() {
    var empty = new PySet<String>();
    var a = new PySet<String>();
    a.add("one");
    a.add("two");
    a.add("three");

    var b = new PySet<String>();
    b.add("two");
    b.add("three");
    b.add("four");

    PySet<String> both = a.and(b);
    assertEquals(2, both.size());
    assertTrue(both.contains("two"));
    assertTrue(both.contains("three"));
    assertFalse(both.contains("one"));
    assertFalse(both.contains("four"));

    // Empty intersection cases
    assertEquals(0, empty.and(a).size());
    assertEquals(0, a.and(empty).size());
    assertEquals(0, empty.and(empty).size());
  }

  @Test
  public void nullOtherThrowsNullPointerException() {
    var set = PySet.of("a", "b");

    assertThrows(NullPointerException.class, () -> set.contains(null));
    assertThrows(NullPointerException.class, () -> set.add(null));
    assertThrows(NullPointerException.class, () -> set.or(null));
    assertThrows(NullPointerException.class, () -> set.and(null));
    assertThrows(NullPointerException.class, () -> set.xor(null));
    assertThrows(NullPointerException.class, () -> set.sub(null));
  }

  @Test
  public void checkOwnerThrowsPyRuntimeErrorOnForeignThread() {
    var local = PySet.of("a", "b");
    var otherLocal = PySet.of("b", "c");

    try (var executor = Executors.newSingleThreadExecutor()) {
      executor.execute(() -> {
        assertThrows(PyRuntimeError.class, () -> local.contains("owned"));
        assertThrows(PyRuntimeError.class, () -> local.add("foreign"));
        assertThrows(PyRuntimeError.class, () -> local.or(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> new PySet<String>().or(otherLocal));
        assertThrows(PyRuntimeError.class, () -> local.and(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> new PySet<String>().and(otherLocal));
        assertThrows(PyRuntimeError.class, () -> local.xor(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> new PySet<String>().xor(otherLocal));
        assertThrows(PyRuntimeError.class, () -> local.sub(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> new PySet<String>().sub(otherLocal));
      });
    }
  }

  @Test
  public void xorDisjointSetsIncludesAllElementsInOrder() {
    var left = PySet.of("a", "b", "c");
    var right = PySet.of("d", "e", "f");

    PySet<String> result = left.xor(right);

    assertEquals(List.of("a", "b", "c", "d", "e", "f"), elementsInInsertionOrder(result));
    assertEquals(List.of("a", "b", "c"), elementsInInsertionOrder(left));
    assertEquals(List.of("d", "e", "f"), elementsInInsertionOrder(right));
  }

  @Test
  public void xorIdenticalSetsProducesEmptySet() {
    var left = PySet.of("x", "y", "z");
    var right = PySet.of("x", "y", "z");

    var result = left.xor(right);

    assertEquals(0, result.size());
    assertTrue(elementsInInsertionOrder(result).isEmpty());
  }

  @Test
  public void xorEmptySetsPreservesNonEmptySet() {
    var empty = new PySet<String>();
    var nonEmpty = PySet.of("first", "second", "third");

    assertEquals(List.of("first", "second", "third"), elementsInInsertionOrder(empty.xor(nonEmpty)));
    assertEquals(List.of("first", "second", "third"), elementsInInsertionOrder(nonEmpty.xor(empty)));
    assertEquals(0, empty.xor(empty).size());
  }

  @Test
  public void xorPreservesLeftUniqueOrderThenRightUniqueOrder() {
    var left = PySet.of("l1", "shared1", "l2", "shared2", "l3");
    var right = PySet.of("r1", "shared2", "r2", "shared1", "r3");

    PySet<String> result = left.xor(right);

    assertEquals(
        List.of("l1", "l2", "l3", "r1", "r2", "r3"),
        elementsInInsertionOrder(result));
  }

  @Test
  public void subDisjointSetsPreservesLeftInOrder() {
    var left = PySet.of("a", "b", "c");
    var right = PySet.of("d", "e");

    PySet<String> result = left.sub(right);

    assertEquals(List.of("a", "b", "c"), elementsInInsertionOrder(result));
    assertEquals(List.of("d", "e"), elementsInInsertionOrder(right));
  }

  @Test
  public void subIdenticalSetsProducesEmptySet() {
    var left = PySet.of("k1", "k2", "k3");
    var right = PySet.of("k1", "k2", "k3");

    PySet<String> result = left.sub(right);

    assertEquals(0, result.size());
    assertTrue(elementsInInsertionOrder(result).isEmpty());
  }

  @Test
  public void subEmptySetsHandlesBothSides() {
    var empty = new PySet<String>();
    var nonEmpty = PySet.of("one", "two");

    assertEquals(0, empty.sub(nonEmpty).size());
    assertEquals(List.of("one", "two"), elementsInInsertionOrder(nonEmpty.sub(empty)));
    assertEquals(0, empty.sub(empty).size());
  }

  @Test
  public void subPreservesLeftInsertionOrderWhenRemovingElements() {
    var left = PySet.of("first", "drop1", "second", "drop2", "third");
    var right = PySet.of("drop2", "unrelated", "drop1");

    var result = left.sub(right);

    assertEquals(List.of("first", "second", "third"), elementsInInsertionOrder(result));
  }
}