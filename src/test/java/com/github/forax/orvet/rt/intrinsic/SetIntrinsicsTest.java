package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public final class SetIntrinsicsTest {

  @Test
  public void intrinsicEqualsIsContentBased() {
    var a = PySet.of(1L, 2L, 3L);
    var b = PySet.of(3L, 2L, 1L);
    assertTrue(SetIntrinsics.equals(a, a));
    assertTrue(SetIntrinsics.equals(a, b));
    b.discard(2L);
    assertFalse(SetIntrinsics.equals(a, b));
    b.add(4L);
    assertFalse(SetIntrinsics.equals(a, b));  // same size, different content
  }

  @Test
  public void mutableSetMethodsReturnNoneWhenTheyMutate() {
    var set = PySet.<Object>of(1L, 2L);

    assertSame(PyNone.INSTANCE, SetIntrinsics._add_(set, 3L));
    assertTrue(set.contains(3L));
    assertSame(PyNone.INSTANCE, SetIntrinsics._discard_(set, 3L));
    assertFalse(set.contains(3L));
    assertSame(PyNone.INSTANCE, SetIntrinsics._remove_(set, 1L));
    assertThrows(PyKeyError.class, () -> SetIntrinsics._remove_(set, 42L));
    assertSame(PyNone.INSTANCE, SetIntrinsics._clear_(set));
    assertEquals(0, set.size());
  }

  @Test
  public void copyContainmentAndPopWrappersHavePythonResults() {
    var original = PySet.of(1L, 2L);
    var copy = assertInstanceOf(PySet.class, SetIntrinsics._copy_(original));

    assertNotSame(original, copy);
    assertEquals(original, copy);
    assertTrue((boolean) SetIntrinsics.___contains___(original, 1L));
    assertFalse((boolean) SetIntrinsics.___contains___(original, 3L));

    var singleton = PySet.of(7L);
    assertEquals(7L, SetIntrinsics._pop_(singleton));
    assertEquals(0, singleton.size());
    assertThrows(PyKeyError.class, () -> SetIntrinsics._pop_(singleton));
  }

  @Test
  public void setMethodsAcceptMultipleArbitraryIterables() {
    var original = PySet.<Object>of(1L, 2L);
    var iterables = new Object[]{
        new PyList<>(2L, 3L),
        TupleIntrinsics.fromArray(3L, 4L),
        PyRange.of(4L, 6L, 1L)
    };

    var union = assertInstanceOf(PySet.class, SetIntrinsics._union_(original, iterables));
    assertEquals(PySet.of(1L, 2L, 3L, 4L, 5L), union);
    assertEquals(PySet.of(1L, 2L), original);

    var updated = PySet.<Object>of(1L, 2L);
    assertSame(PyNone.INSTANCE, SetIntrinsics._update_(updated, iterables));
    assertEquals(union, updated);
  }

  @Test
  public void differenceAndIntersectionAcceptArbitraryIterables() {
    var original = PySet.<Object>of(1L, 2L, 3L, 4L, 5L);

    var difference = assertInstanceOf(PySet.class,
        SetIntrinsics._difference_(original, new Object[]{new PyList<>(2L, 5L)}));
    assertEquals(PySet.of(1L, 3L, 4L), difference);
    assertEquals(PySet.of(1L, 2L, 3L, 4L, 5L), original);

    var intersection = assertInstanceOf(PySet.class,
        SetIntrinsics._intersection_(original, new Object[]{
            new PyList<>(2L, 3L, 8L), PyRange.of(2L, 4L, 1L)}));
    assertEquals(PySet.of(2L, 3L), intersection);
  }

  @Test
  public void predicatesAcceptArbitraryIterables() {
    var set = PySet.of(1L, 2L, 3L);

    assertTrue((boolean) SetIntrinsics._issubset_(PySet.of(1L, 2L),
        TupleIntrinsics.fromArray(1L, 2L, 3L)));
    assertTrue((boolean) SetIntrinsics._issuperset_(set, PyRange.of(1L, 4L, 1L)));
    assertTrue((boolean) SetIntrinsics._isdisjoint_(set, new PyList<>(7L, 8L)));
    assertFalse((boolean) SetIntrinsics._isdisjoint_(set, new PyList<>(8L, 2L)));
  }

  @Test
  public void symmetricDifferenceMethodsAcceptArbitraryIterables() {
    var original = PySet.<Object>of(1L, 2L, 3L);
    var other = new PyList<>(2L, 3L, 4L);

    var result = assertInstanceOf(PySet.class,
        SetIntrinsics._symmetric_difference_(original, other));
    assertEquals(PySet.of(1L, 4L), result);
    assertEquals(PySet.of(1L, 2L, 3L), original);

    assertSame(PyNone.INSTANCE, SetIntrinsics._symmetric_difference_update_(original, other));
    assertEquals(result, original);
  }

  @Test
  public void updateVariantsMutateTheReceiverAndReturnNone() {
    var difference = PySet.<Object>of(1L, 2L, 3L, 4L);
    assertSame(PyNone.INSTANCE,
        SetIntrinsics._difference_update_(difference, new Object[]{new PyList<>(2L, 4L)}));
    assertEquals(PySet.of(1L, 3L), difference);

    var intersection = PySet.<Object>of(1L, 2L, 3L, 4L);
    assertSame(PyNone.INSTANCE,
        SetIntrinsics._intersection_update_(intersection, new Object[]{
            new PyList<>(2L, 3L, 5L), PyRange.of(2L, 3L, 1L)}));
    assertEquals(PySet.of(2L), intersection);
  }

  @Test
  public void emptyVarargsReturnIndependentCopies() {
    var original = PySet.<Object>of(1L, 2L);

    @SuppressWarnings("unchecked")
    var union = (PySet<Object>) assertInstanceOf(PySet.class, SetIntrinsics._union_(original, new Object[0]));
    var intersection = assertInstanceOf(PySet.class,
        SetIntrinsics._intersection_(original, new Object[0]));
    var difference = assertInstanceOf(PySet.class,
        SetIntrinsics._difference_(original, new Object[0]));

    for (var copy : new PySet<?>[]{union, intersection, difference}) {
      assertNotSame(original, copy);
      assertEquals(original, copy);
    }
    union.add(3L);
    assertFalse(original.contains(3L));
  }

  @Test
  public void frozenSetMethodsReturnFrozenSetsAndPreserveTheReceiver() {
    var frozen = PySet.<Object>of(1L, 2L, 3L).freeze();
    var copy = assertInstanceOf(PySet.class, SetIntrinsics._copy_(frozen));
    var union = assertInstanceOf(PySet.class,
        SetIntrinsics._union_(frozen, new Object[]{new PyList<>(3L, 4L)}));
    var difference = assertInstanceOf(PySet.class,
        SetIntrinsics._difference_(frozen, new Object[]{new PyList<>(2L)}));
    var intersection = assertInstanceOf(PySet.class,
        SetIntrinsics._intersection_(frozen, new Object[]{new PyList<>(2L, 3L, 9L)}));
    var symmetricDifference = assertInstanceOf(PySet.class,
        SetIntrinsics._symmetric_difference_(frozen, new PyList<>(3L, 4L)));

    assertTrue(frozen.isFrozen());
    for (var result : new PySet<?>[]{copy, union, difference, intersection, symmetricDifference}) {
      assertTrue(result.isFrozen(), "result must stay frozen");
    }
    assertEquals(frozen, copy);
    assertNotSame(frozen, copy);
    assertEquals(PySet.of(1L, 2L, 3L, 4L).freeze(), union);
    assertEquals(PySet.of(1L, 3L).freeze(), difference);
    assertEquals(PySet.of(2L, 3L).freeze(), intersection);
    assertEquals(PySet.of(1L, 2L, 4L).freeze(), symmetricDifference);
    assertEquals(PySet.of(1L, 2L, 3L).freeze(), frozen);
  }

  @Test
  public void frozenSetPredicatesAcceptArbitraryIterables() {
    var frozen = PySet.of(1L, 2L, 3L).freeze();
    assertTrue((boolean) SetIntrinsics._issubset_(PySet.of(1L, 2L).freeze(),
        TupleIntrinsics.fromArray(1L, 2L, 3L)));
    assertTrue((boolean) SetIntrinsics._issuperset_(frozen, PyRange.of(1L, 4L, 1L)));
    assertTrue((boolean) SetIntrinsics._isdisjoint_(frozen, new PyList<>(7L, 8L)));
    assertTrue((boolean) SetIntrinsics.___contains___(frozen, 2L));
    assertFalse((boolean) SetIntrinsics.___contains___(frozen, 9L));
  }

  @Test
  public void methodMapIsSharedByMutableSetsAndFrozenSets() {
    var methods = SetIntrinsics.methodMap();

    // one method table for both Python types, exposing every method implementation
    assertTrue(methods.keySet().containsAll(Set.of(
        "add", "clear", "discard", "pop", "remove", "update",
        "difference_update", "intersection_update", "symmetric_difference_update")));
    assertTrue(methods.keySet().containsAll(Set.of(
        "copy", "difference", "intersection", "isdisjoint", "issubset",
        "issuperset", "symmetric_difference", "union", "__contains__")));
  }

  @Test
  public void frozenMethodMapIsTheNonMutatingSubsetOfTheSetMethods() {
    var frozenMethods = SetIntrinsics.frozenMethodMap();

    // a frozen set exposes the non-mutating methods, like the attributes of a CPython frozenset
    assertEquals(Set.of(
        "copy", "difference", "intersection", "isdisjoint", "issubset",
        "issuperset", "symmetric_difference", "union", "__contains__"), frozenMethods.keySet());
    for (var entry : frozenMethods.entrySet()) {
      assertSame(SetIntrinsics.methodMap().get(entry.getKey()), entry.getValue());
    }
  }

  @Test
  public void mutatingMethodsRejectFrozenReceivers() {
    var frozen = PySet.<Object>of(1L, 2L, 3L).freeze();

    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._add_(frozen, 4L));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._clear_(frozen));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._discard_(frozen, 1L));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._pop_(frozen));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._remove_(frozen, 1L));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._update_(frozen, new Object[]{PySet.of(4L)}));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._difference_update_(frozen, new Object[]{PySet.of(1L)}));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._intersection_update_(frozen, new Object[]{PySet.of(1L)}));
    assertThrows(PyRuntimeError.class, () -> SetIntrinsics._symmetric_difference_update_(frozen, PySet.of(1L)));
    assertEquals(3, frozen.size());  // none of the failed calls changed the frozen set
  }
}
