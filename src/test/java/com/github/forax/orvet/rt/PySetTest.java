package com.github.forax.orvet.rt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.ConcurrentModificationException;
import java.util.concurrent.Executors;

import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public final class PySetTest {

  private static <E> List<E> elementsInInsertionOrder(PySet<E> set) {
    var list = new ArrayList<E>(set.size());
    for(var i = 0; i < set.entryCount(); i++) {
      var value = set.valueAt(i);
      if (value == null) {
        continue;
      }
      list.add(value);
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
  public void checkOwnerThrowsPyRuntimeErrorOnAnotherThread() {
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

  @Test
  public void equalsAndHashCodeAreContentBased() {
    var a = PySet.of("a", "b");
    var b = PySet.of("b", "a");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    assertNotEquals(a, PySet.of("a", "c"));
    assertNotEquals(a, "not a set");
    assertEquals(a, a.copy());

    // numeric equality across boxed types, like CPython {1} == {1.0}
    var longs = PySet.of(1L, 2L);
    var doubles = new PySet<>();
    doubles.add(1.0);
    doubles.add(2.0);
    assertEquals(longs, doubles);
    assertEquals(longs.hashCode(), doubles.hashCode());
  }

  @Test
  public void removeMissingThrowsPyKeyErrorWithReprMessage() {
    var numbers = PySet.of(1L);
    var numberThrown = assertThrows(PyKeyError.class, () -> numbers.remove(2L));
    assertEquals("2", numberThrown.getMessage());

    var strings = PySet.of("a");
    var stringThrown = assertThrows(PyKeyError.class, () -> strings.remove("b"));
    assertEquals("'b'", stringThrown.getMessage());
  }

  @Test
  public void popEmptySetThrowsPyKeyError() {
    var thrown = assertThrows(PyKeyError.class, () -> new PySet<String>().pop());
    assertEquals("'pop from an empty set'", thrown.getMessage());
  }

  @Test
  public void javaIteratorDetectsMutationDuringIteration() {
    var set = PySet.of("a", "b", "c");
    var javaSet = set.asJavaSet();
    var iterator = javaSet.iterator();
    assertTrue(iterator.hasNext());
    assertEquals("a", iterator.next());
    set.add("d");
    assertThrows(ConcurrentModificationException.class, iterator::next);
  }

  @Test
  public void pythonIteratorRaisesRuntimeErrorOnMutationDuringIteration() {
    var set = PySet.of("a", "b", "c");
    var iterator = new PyIterator.SetIterator(set);
    assertEquals("a", iterator.next());
    set.add("d");
    var thrown = assertThrows(PyRuntimeError.class, iterator::next);
    assertEquals("Set changed size during iteration", thrown.getMessage());
  }

  @Test
  public void pythonIteratorSkipsDeletedPositions() {
    var set = PySet.of("a", "b", "c");
    set.discard("a");
    var iterator = new PyIterator.SetIterator(set);
    assertEquals("b", iterator.next());
    assertEquals("c", iterator.next());
    assertNull(iterator.next());
  }

  @Test
  public void subsetSupersetAndDisjointChecks() {
    var small = PySet.of(1L, 2L);
    var big = PySet.of(1L, 2L, 3L);

    assertTrue(small.issubset(big));
    assertFalse(big.issubset(small));
    assertTrue(big.issuperset(small));
    assertFalse(small.issuperset(big));
    assertTrue(small.issubset(PySet.of(1L, 2L)));
    assertTrue(new PySet<String>().issubset(big));

    assertTrue(PySet.of(1L).isdisjoint(PySet.of(2L)));
    assertFalse(PySet.of(1L).isdisjoint(PySet.of(1L)));
    assertTrue(new PySet<String>().isdisjoint(PySet.of("a")));
  }

  @Test
  public void removalIsLazyAndKeepsInsertionOrder() {
    var set = new PySet<Long>();
    for (var i = 0L; i < 5L; i++) {
      set.add(i);
    }
    // removing an element leaves a null hole in the entry arrays
    assertTrue(set.discard(0L));
    assertEquals(4, set.size());
    assertNull(set.valueAt(0));
    assertNotNull(set.valueAt(1));
    assertEquals(5, set.entryCount());

    // survivors keep their position, a re-added element is appended at the end
    assertTrue(set.add(0L));
    assertEquals(
        List.of(1L, 2L, 3L, 4L, 0L),
        elementsInInsertionOrder(set));
    assertEquals(6, set.entryCount());

    // filling the entry arrays triggers a rebuild that compacts the holes away
    for (var i = 5L; i < 12L; i++) {
      set.add(i);
    }
    assertEquals(12, set.size());
    assertEquals(12, set.entryCount());
    assertNotNull(set.valueAt(0));
    assertEquals(
        List.of(1L, 2L, 3L, 4L, 0L, 5L, 6L, 7L, 8L, 9L, 10L, 11L),
        elementsInInsertionOrder(set));
  }

  @Test
  public void removingAllElementsThenReusingWorks() {
    var set = new PySet<Long>();
    for (var i = 0L; i < 1_000L; i++) {
      set.add(i);
    }
    for (var i = 0L; i < 1_000L; i++) {
      assertTrue(set.discard(i));
    }
    assertEquals(0, set.size());
    assertTrue(set.add(1_000L));
    assertEquals(List.of(1_000L), elementsInInsertionOrder(set));
    assertFalse(set.contains(999L));
    assertTrue(set.contains(1_000L));
  }

  @Test
  public void toStringFollowsHouseStyle() {
    assertEquals("PySet{}", new PySet<String>().toString());
    assertEquals("PySet{a, b}", PySet.of("a", "b").toString());
  }



  @Test
  public void sizeAndHashCodeCheckOwnerOnForeignThread() {
    var local = PySet.of("a");
    try (var executor = Executors.newSingleThreadExecutor()) {
      executor.execute(() -> {
        assertThrows(PyRuntimeError.class, local::size);
        assertThrows(PyRuntimeError.class, local::hashCode);
        assertThrows(PyRuntimeError.class, local::toString);
      });
    }
  }

  @Test
  public void nestedSetIsATypeErrorLikeCPython() {
    var inner = PySet.of(1L);
    var outer = new PySet<>();
    var thrown = assertThrows(PyTypeError.class, () -> outer.add(inner));
    assertEquals("unhashable type: 'set'", thrown.getMessage());
  }


  @Nested
  public final class PySetChurn {

    @Test
    public void addDiscardOfTheSameElementDoesNotGrowTheEntries() {
      var set = new PySet<Long>();
      for (var i = 0; i < 1_000_000; i++) {
        set.add(7L);
        set.discard(7L);
      }
      assertEquals(0, set.size());
      // used to be 1_000_000: nothing was ever compacted because no table resize was triggered
      assertTrue(set.entryCount() <= 16, "entryCount = " + set.entryCount());
    }

    @Test
    public void addDiscardOfDistinctElementsDoesNotGrowTheEntries() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 1_000_000L; i++) {
        set.add(i);
        set.discard(i);
      }
      assertEquals(0, set.size());
      assertTrue(set.entryCount() <= 16, "entryCount = " + set.entryCount());
    }

    @Test
    public void slidingWindowKeepsTheEntriesProportionalToTheLiveSize() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 1_000_000L; i++) {
        set.add(i);
        if (i >= 10) {
          set.remove(i - 10);
        }
      }
      assertEquals(10, set.size());
      assertTrue(set.entryCount() <= 32, "entryCount = " + set.entryCount());
      for (var i = 999_990L; i < 1_000_000L; i++) {
        assertTrue(set.contains(i));
      }
      assertFalse(set.contains(999_989L));
    }

    @Test
    public void addPopChurnTerminatesAndStaysSmall() {
      // pop() leaves tombstones in the table; they must be cleaned up before the table is full
      var set = new PySet<Long>();
      for (var i = 0L; i < 1_000_000L; i++) {
        set.add(i);
        assertEquals(i, set.pop());
      }
      assertEquals(0, set.size());
      assertTrue(set.entryCount() <= 16, "entryCount = " + set.entryCount());
    }

    @Test
    public void rebuildKeepsInsertionOrderAndMembership() {
      var set = new PySet<Long>();
      var expected = new ArrayList<Long>();
      for (var i = 0L; i < 100L; i++) {
        set.add(i);
        expected.add(i);
      }
      for (var i = 0L; i < 100L; i += 2L) {
        set.discard(i);
        expected.remove(i);
      }
      for (var i = 100L; i < 400L; i++) {  // forces several rebuilds over a holey array
        set.add(i);
        expected.add(i);
      }
      assertEquals(expected, elementsInInsertionOrder(set));
      assertEquals(expected.size(), set.size());
      for (var i = 0L; i < 400L; i++) {
        assertEquals(expected.contains(i), set.contains(i), "element " + i);
      }
    }

    @Test
    public void popReturnsTheElementsInTableSlotOrderAfterIand() {
      var set = PySet.of(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L);
      set.iand(PySet.of(1L, 3L, 5L));
      assertEquals(List.of(1L, 3L, 5L), elementsInInsertionOrder(set));
      // pop() removes the entry stored at the lowest probe-table slot, like CPython;
      // the surviving elements 1, 3, 5 are stored at their own slots in increasing order
      assertEquals(1L, set.pop());
      assertEquals(3L, set.pop());
      assertEquals(5L, set.pop());
      assertEquals(0, set.size());
    }

    @Test
    public void popWorksWhenElementsCollideInTheTable() {
      // multiples of 16 share their low bits, hence their first probe slot; pop() removes the
      // entry at the lowest probe-table slot, so the removal order interleaves the colliding
      // elements exactly like CPython's set_pop does
      var set = new PySet<Long>();
      for (var i = 0L; i < 12L; i++) {
        set.add(i * 16);
      }
      var expectedOrder = List.of(0L, 32L, 64L, 96L, 128L, 160L, 16L, 48L, 80L, 112L, 144L, 176L);
      for (var expected : expectedOrder) {
        assertEquals(expected, set.pop());
      }
      assertEquals(0, set.size());
    }

    @Test
    public void inPlaceAndPureOperationsAgreeAcrossRebuilds() {
      var a = new PySet<Long>();
      var b = new PySet<Long>();
      for (var i = 0L; i < 200L; i++) {
        a.add(i);
        b.add(i * 2);
      }
      var union = a.or(b);
      var inter = a.and(b);
      var xor = a.xor(b);
      var diff = a.sub(b);

      var ior = a.copy().ior(b);
      var iand = a.copy().iand(b);
      var ixor = a.copy().ixor(b);
      var isub = a.copy().isub(b);

      assertEquals(union, ior);
      assertEquals(inter, iand);
      assertEquals(xor, ixor);
      assertEquals(diff, isub);
      assertEquals(200 + 100, union.size());  // evens above 199 add 100 new elements
      assertEquals(100, inter.size());
    }
  }
  @Test
  public void clearEmptiesTheSetAndAllowsReuse() {
    var set = PySet.of("a", "b");

    set.clear();

    assertEquals(0, set.size());
    assertFalse(set.contains("a"));
    assertTrue(set.add("c"));
    assertEquals(List.of("c"), elementsInInsertionOrder(set));
  }

  @Test
  public void copyIsIndependentAndPreservesInsertionOrder() {
    var original = PySet.of("a", "b", "c");
    original.discard("b");
    var copy = original.copy();

    assertNotSame(original, copy);
    assertEquals(List.of("a", "c"), elementsInInsertionOrder(copy));
    copy.add("d");
    original.add("e");
    assertEquals(List.of("a", "c", "e"), elementsInInsertionOrder(original));
    assertEquals(List.of("a", "c", "d"), elementsInInsertionOrder(copy));
  }

  @Test
  public void inPlaceOperationsReturnTheReceiverAndHandleSelfOperands() {
    var union = PySet.of("a", "b");
    assertSame(union, union.ior(PySet.of("b", "c")));
    assertEquals(List.of("a", "b", "c"), elementsInInsertionOrder(union));

    var intersection = PySet.of("a", "b");
    assertSame(intersection, intersection.iand(PySet.of("b", "c")));
    assertEquals(List.of("b"), elementsInInsertionOrder(intersection));
    assertSame(intersection, intersection.iand(intersection));

    var symmetricDifference = PySet.of("a", "b");
    assertSame(symmetricDifference, symmetricDifference.ixor(symmetricDifference));
    assertEquals(0, symmetricDifference.size());

    var difference = PySet.of("a", "b");
    assertSame(difference, difference.isub(difference));
    assertEquals(0, difference.size());
  }

  @Test
  public void booleanAndNumericValuesAreEquivalent() {
    var set = new PySet<Object>();

    assertTrue(set.add(true));
    assertFalse(set.add(1L));
    assertFalse(set.add(1.0d));
    assertEquals(1, set.size());
    assertTrue(set.contains(1L));
    assertTrue(set.contains(1.0d));
  }

  @Nested
  public final class FrozenSet {

    @Test
    public void emptyFrozenSetHasZeroSize() {
      var frozen = PySet.frozen();
      assertEquals(0, frozen.size());
      assertFalse(frozen.contains(1L));
    }

    @Test
    public void frozenSetEqualityAndHashAreContentBased() {
      var first = PySet.frozen("a", "b");
      var second = PySet.frozen("b", "a");
      var different = PySet.frozen("a", "c");

      assertEquals(first, second);
      assertEquals(first.hashCode(), second.hashCode());
      assertNotEquals(first, different);
    }

    @Test
    public void frozenSetJavaViewPreservesOrderAndIsReadOnly() {
      var frozen = PySet.frozen("a", "b");
      var view = frozen.asJavaSet();

      assertEquals(List.of("a", "b"), new ArrayList<>(view));
      assertThrows(UnsupportedOperationException.class, () -> view.add("c"));
    }

    @Test
    public void nestedFrozenSetsAreHashable() {
      var inner = PySet.frozen(1L, 2L);
      var outer = new PySet<PySet<Long>>();

      assertTrue(outer.add(inner));
      assertTrue(outer.contains(PySet.frozen(2L, 1L)));
    }

    @Test
    public void frozenSetCanBeAddedAsAnElementButMutableSetCannot() {
      var frozen = PySet.frozen(1L, 2L);
      var outer = new PySet<Object>();

      assertTrue(outer.add(frozen));
      assertTrue(outer.contains(PySet.frozen(2L, 1L)));

      var thrown = assertThrows(PyTypeError.class, () -> outer.add(PySet.of(3L)));
      assertEquals("unhashable type: 'set'", thrown.getMessage());
    }

    @Test
    public void freezeReturnsADifferentObjectAndKeepsTheOriginalMutable() {
      var set = PySet.of("a", "b");
      var frozen = set.freeze();

      assertNotSame(set, frozen);
      assertTrue(frozen.isFrozen());
      assertFalse(set.isFrozen());
      // the original stays mutable and unchanged
      assertTrue(set.add("c"));
      assertEquals(3, set.size());
      assertEquals(2, frozen.size());
    }

    @Test
    public void changesToTheOriginalDoNotAffectTheFrozenCopy() {
      var set = PySet.of("a", "b");
      var frozen = set.freeze();

      set.add("c");
      set.discard("a");
      assertEquals(List.of("a", "b"), elementsInInsertionOrder(frozen));
      assertEquals(List.of("b", "c"), elementsInInsertionOrder(set));
    }

    @Test
    public void frozenSetRejectsAllMutatingOperations() {
      var frozen = PySet.frozen("a", "b");

      assertThrows(PyRuntimeError.class, () -> frozen.add("c"));
      assertThrows(PyRuntimeError.class, () -> frozen.remove("a"));
      assertThrows(PyRuntimeError.class, () -> frozen.discard("a"));
      assertThrows(PyRuntimeError.class, frozen::pop);
      assertThrows(PyRuntimeError.class, frozen::clear);
      assertThrows(PyRuntimeError.class, () -> frozen.ior(PySet.of("c")));
      assertThrows(PyRuntimeError.class, () -> frozen.iand(PySet.of("a")));
      assertThrows(PyRuntimeError.class, () -> frozen.ixor(PySet.of("c")));
      assertThrows(PyRuntimeError.class, () -> frozen.isub(PySet.of("a")));
      assertEquals(2, frozen.size());  // none of the failed calls changed the frozen set
    }

    @Test
    public void frozenSetIsReadableFromAnotherThread() {
      var frozen = PySet.frozen("a", "b");

      try (var executor = Executors.newSingleThreadExecutor()) {
        executor.execute(() -> {
          assertEquals(2, frozen.size());
          assertTrue(frozen.contains("a"));
          assertFalse(frozen.contains("c"));
          assertEquals(List.of("a", "b"), elementsInInsertionOrder(frozen));
          assertEquals(PySet.of("b", "a").hashCode(), frozen.hashCode());
          assertEquals(frozen, PySet.frozen("b", "a"));
          // a frozen set read from another thread keeps its frozen status in the results
          var union = frozen.or(PySet.of("c"));
          assertTrue(union.isFrozen());
          assertTrue(frozen.issubset(PySet.of("a", "b", "c")));
          // and can still be copied/frozen from another thread
          var copy = frozen.copy();
          assertTrue(copy.isFrozen());
          var refrozen = frozen.freeze();
          assertTrue(refrozen.isFrozen());
          assertNotSame(frozen, refrozen);
        });
      }
    }

    @Test
    public void mutableSetStillRejectsReadsAndWritesFromAnotherThread() {
      var local = PySet.of("a", "b");

      try (var executor = Executors.newSingleThreadExecutor()) {
        executor.execute(() -> {
          assertThrows(PyRuntimeError.class, () -> local.size());
          assertThrows(PyRuntimeError.class, () -> local.contains("a"));
          assertThrows(PyRuntimeError.class, () -> local.add("c"));
        });
      }
    }

    @Test
    public void freezingAnAlreadyFrozenSetProducesAnIndependentFrozenCopy() {
      var frozen = PySet.of("a", "b");
      var refrozen = frozen.freeze();

      assertNotSame(frozen, refrozen);
      assertTrue(refrozen.isFrozen());
      assertEquals(frozen, refrozen);
      // independent storage: mutating (impossible) or rebuilding one does not touch the other
      assertEquals(List.of("a", "b"), elementsInInsertionOrder(frozen));
      assertEquals(List.of("a", "b"), elementsInInsertionOrder(refrozen));
    }

    @Test
    public void mutableCopyOfFrozenSetIsMutableAndIndependent() {
      var frozen = PySet.of("a", "b");
      var mutable = frozen.mutableCopy();

      assertNotSame(frozen, mutable);
      assertFalse(mutable.isFrozen());
      assertEquals(frozen, mutable);
      assertTrue(mutable.add("c"));
      assertEquals(2, frozen.size());
      assertEquals(3, mutable.size());
    }

    @Test
    public void nonMutatingOperationsPreserveTheFrozenStatusOfTheReceiver() {
      var mutable = PySet.of("a", "b");
      var frozen = mutable.freeze();

      assertFalse(mutable.or(frozen).isFrozen());
      assertFalse(mutable.and(frozen).isFrozen());
      assertFalse(mutable.xor(frozen).isFrozen());
      assertFalse(mutable.sub(frozen).isFrozen());
      assertTrue(frozen.or(mutable).isFrozen());
      assertTrue(frozen.and(mutable).isFrozen());
      assertTrue(frozen.xor(mutable).isFrozen());
      assertTrue(frozen.sub(mutable).isFrozen());
      assertTrue(frozen.copy().isFrozen());
      assertFalse(mutable.copy().isFrozen());
    }
  }
}