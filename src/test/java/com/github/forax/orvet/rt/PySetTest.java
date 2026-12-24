package com.github.forax.orvet.rt;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Array;
import java.time.Duration;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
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

  /// The elements without any order: Orvet does not guarantee an iteration order for the result
  /// of a binary operation (or, and, xor, sub), so those results are compared as sets.
  private static <E> Set<E> unorderedElements(PySet<E> set) {
    return new HashSet<>(elementsInInsertionOrder(set));
  }

  /// Runs the task on another thread and rethrows its failure (assertion errors included) in the
  /// calling thread. `executor.execute(task)` is not enough: an exception thrown by the task
  /// kills the worker thread but never fails the test.
  private static void onAnotherThread(Runnable task) {
    try (var executor = Executors.newSingleThreadExecutor()) {
      executor.submit(task).get();
    } catch (ExecutionException e) {
      switch (e.getCause()) {
        case RuntimeException exception -> throw exception;
        case Error error -> throw error;
        default -> throw new AssertionError(e.getCause());
      }
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  private static Object field(PySet<?> set, String fieldName) throws ReflectiveOperationException {
    var field = PySet.class.getDeclaredField(fieldName);
    field.setAccessible(true);
    return field.get(set);
  }

  private static int arrayLength(PySet<?> set, String fieldName) throws ReflectiveOperationException {
    return Array.getLength(field(set, fieldName));
  }

  /// Checks the internal invariants of the storage (parallel arrays + probe table + pop finger).
  /// It reads the private fields by reflection: update the names here if the fields are renamed.
  private static void assertInvariants(PySet<?> set) throws ReflectiveOperationException {
    var values = (Object[]) field(set, "values");
    var hashes = (long[]) field(set, "hashes");
    var table = (int[]) field(set, "table");
    var size = (int) field(set, "size");
    var entryCount = (int) field(set, "entryCount");
    var usedSlots = (int) field(set, "usedSlots");
    var popFinger = (int) field(set, "popFinger");

    assertEquals(values.length, hashes.length, "parallel arrays");
    assertTrue(entryCount <= values.length, "entryCount");
    var live = 0;
    for (var i = 0; i < entryCount; i++) {
      if (values[i] != null) {
        live++;
      }
    }
    for (var i = entryCount; i < values.length; i++) {
      assertNull(values[i], "garbage value after entryCount at " + i);
      assertEquals(0L, hashes[i], "garbage hash after entryCount at " + i);
    }
    assertEquals(size, live, "size is the number of live entries");

    assertEquals(1, Integer.bitCount(table.length), "the table length is a power of two");
    var occupied = 0;
    var liveSlots = 0;
    var referenced = new boolean[entryCount];
    for (var slot = 0; slot < table.length; slot++) {
      var raw = table[slot];
      if (raw != 0) {
        occupied++;
      }
      if (raw > 0) {
        liveSlots++;
        var entryIndex = raw - 1;
        assertTrue(entryIndex < entryCount && values[entryIndex] != null, "slot " + slot + " points to a dead entry");
        assertFalse(referenced[entryIndex], "entry " + entryIndex + " is referenced twice");
        referenced[entryIndex] = true;
        assertTrue(slot >= popFinger, "live slot " + slot + " below popFinger " + popFinger);
      }
    }
    assertEquals(usedSlots, occupied, "usedSlots is the number of live slots and tombstones");
    assertEquals(size, liveSlots, "one live slot per live entry");
    assertTrue(occupied < table.length, "there is always an empty slot, so a probe terminates");
  }

  /// A fresh set {1, 2, 3, 4} for each way of building a set (constructor, binary operations, copies).
  /// All the elements are lower than the smallest table length (16) and a Long hashes to itself,
  /// so every element sits in its own table slot, the one with the same number.
  private static List<PySet<Long>> setsOfOneTwoThreeFour() {
    return List.of(
        PySet.of(1L, 2L, 3L, 4L),
        PySet.of(1L, 2L).or(PySet.of(3L, 4L)),
        PySet.of(1L, 2L, 3L, 4L, 5L).and(PySet.of(1L, 2L, 3L, 4L)),
        PySet.of(1L, 2L, 9L).xor(PySet.of(3L, 4L, 9L)),
        PySet.of(1L, 2L, 3L, 4L, 9L).sub(PySet.of(9L)),
        PySet.of(1L, 2L, 3L, 4L).copy(),
        PySet.frozen(1L, 2L, 3L, 4L).mutableCopy(),
        PySet.of(1L, 2L, 3L, 4L).freeze().mutableCopy());
  }


  @Nested
  public final class Basic {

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
    public void lookupsWorkAcrossTombstonesOfCollidingElements() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 50L; i++) {
        set.add(i << 20);  // the same first probe slot for all of them, then the perturbation diverges
      }
      for (var i = 0L; i < 50L; i += 2L) {
        assertTrue(set.discard(i << 20));
      }
      for (var i = 0L; i < 50L; i++) {
        assertEquals(i % 2L == 1L, set.contains(i << 20), "element " + i);
      }

      // adding the removed ones back never creates a duplicate of a survivor behind a tombstone
      for (var i = 0L; i < 50L; i++) {
        assertEquals(i % 2L == 0L, set.add(i << 20), "element " + i);
      }
      assertEquals(50, set.size());
      for (var i = 0L; i < 50L; i++) {
        assertTrue(set.contains(i << 20));
      }
    }

    @Test
    public void booleanAndNumericValuesAreEquivalent() {
      var set = new PySet<>();

      assertTrue(set.add(true));
      assertFalse(set.add(1L));
      assertFalse(set.add(1.0d));
      assertEquals(1, set.size());
      assertTrue(set.contains(1L));
      assertTrue(set.contains(1.0d));
    }

    @Test
    public void nestedSetIsATypeErrorLikeCPython() {
      var inner = PySet.of(1L);
      var outer = new PySet<>();
      var thrown = assertThrows(PyTypeError.class, () -> outer.add(inner));
      assertEquals("unhashable type: 'set'", thrown.getMessage());
    }

    @Test
    public void addOrContainsNullThrowsNullPointerException() {
      var set = PySet.of("a", "b");

      assertThrows(NullPointerException.class, () -> set.contains(null));
      assertThrows(NullPointerException.class, () -> set.add(null));
    }
  }


  @Nested
  public final class Factories {

    @Test
    public void ofDeduplicatesAndKeepsTheOrderOfTheFirstOccurrences() {
      var set = PySet.of("b", "a", "b", "c", "a");

      assertEquals(3, set.size());
      assertEquals(List.of("b", "a", "c"), elementsInInsertionOrder(set));
    }

    @Test
    public void setsCreatedByOfGrowPastTheirInitialCapacity() {
      // 8 and 16 are exact capacities: the very first add must grow the set
      for (var n : new int[] {0, 1, 7, 8, 9, 11, 16, 17, 100}) {
        var elements = new Long[n];
        for (var i = 0; i < n; i++) {
          elements[i] = (long) i;
        }
        var set = PySet.of(elements);
        assertEquals(n, set.size());

        for (var i = 0L; i < 20L; i++) {
          assertTrue(set.add(n + i), "n = " + n + ", element " + (n + i));
        }
        assertEquals(n + 20, set.size());
        for (var i = 0L; i < n + 20L; i++) {
          assertTrue(set.contains(i), "n = " + n + ", element " + i);
        }
      }
    }

    @Test
    public void everyWayOfBuildingASetGivesASetThatCanGrowAndShrink() {
      for (var set : setsOfOneTwoThreeFour()) {
        assertEquals(4, set.size());
        for (var i = 5L; i < 200L; i++) {
          assertTrue(set.add(i));
        }
        for (var i = 1L; i < 200L; i += 2L) {
          assertTrue(set.discard(i));
        }
        assertEquals(99, set.size());  // the 99 even numbers from 2 to 198
        assertTrue(set.contains(2L));
        assertFalse(set.contains(3L));
        assertTrue(set.contains(198L));
      }
    }

    @Test
    public void ofAndFrozenRejectNullArrayAndNullElements() {
      assertThrows(NullPointerException.class, () -> PySet.of((String[]) null));
      assertThrows(NullPointerException.class, () -> PySet.of("a", null));
      assertThrows(NullPointerException.class, () -> PySet.frozen("a", null));
    }
  }


  @Nested
  public final class Removal {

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
    public void removeAndDiscardDeleteThePresentElement() {
      var set = PySet.of("a", "b", "c");

      set.remove("b");
      assertEquals(List.of("a", "c"), elementsInInsertionOrder(set));
      assertFalse(set.contains("b"));
      assertThrows(PyKeyError.class, () -> set.remove("b"));  // already gone

      assertTrue(set.discard("a"));
      assertFalse(set.discard("a"));       // discard never raises, it reports
      assertFalse(set.discard("missing"));
      assertEquals(List.of("c"), elementsInInsertionOrder(set));
      assertEquals(1, set.size());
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
  }


  @Nested
  public final class Owner {

    @Test
    public void checkOwnerThrowsPyRuntimeErrorOnAnotherThread() {
      var local = PySet.of("a", "b");
      var otherLocal = PySet.of("b", "c");

      onAnotherThread(() -> {
        assertThrows(PyRuntimeError.class, local::size);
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

  @Nested
  public final class Iterators {

    @Test
    public void pythonIteratorRaisesRuntimeErrorOnMutationDuringIteration() {
      var set = PySet.of("a", "b", "c");
      var iterator = new PyIterator.SetIterator(set, null);
      assertEquals("a", iterator.next());
      set.add("d");
      var thrown = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("Set changed size during iteration", thrown.getMessage());
    }

    @Test
    public void pythonIteratorSkipsDeletedPositions() {
      var set = PySet.of("a", "b", "c");
      set.discard("a");
      var iterator = new PyIterator.SetIterator(set, null);
      assertEquals("b", iterator.next());
      assertEquals("c", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void pythonIteratorCompletesTheLoopWhenADiscardedElementIsAddedBack() {
      // discarding then adding an element keeps the live count unchanged, so the
      // iteration continues
      var set = PySet.of("a", "b", "c");
      var iterator = new PyIterator.SetIterator(set, null);
      assertEquals("a", iterator.next());
      set.discard("c");
      set.add("c");

      var visited = new ArrayList<String>();
      String value;
      while ((value = (String) iterator.next()) != null) {
        visited.add(value);
      }
      assertEquals(List.of("b", "c"), visited);
    }

    @Test
    public void pythonIteratorStaysExhaustedAfterTheSetIsModified() {
      // once ended, a set iterator never comes back to life
      var set = PySet.of("a", "b");
      var iterator = new PyIterator.SetIterator(set, null);
      assertEquals("a", iterator.next());
      assertEquals("b", iterator.next());
      assertNull(iterator.next());

      set.add("c");
      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class Relations {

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
  }


  @Nested
  public final class Churn {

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

  @Nested
  public final class Pop {

    @Test
    public void drainingALargeSetIsLinear() {
      // The set is created inside the lambda: assertTimeoutPreemptively runs it on another
      // thread and a mutable set is confined to the thread that created it.
      // Scanning the table from slot 0 at each pop makes this quadratic (minutes, not milliseconds).
      assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
        var set = new PySet<Long>();
        for (var i = 0L; i < 300_000L; i++) {
          set.add(i);
        }
        var popped = new HashSet<Long>();
        while (set.size() > 0) {
          popped.add(set.pop());
        }
        assertEquals(300_000, popped.size());
        assertEquals(0, set.size());
      });
    }

    @Test
    public void popReturnsTheLowestSlotAfterAddingBelowThePreviousPop() {
      var set = PySet.of(5L, 6L, 7L);
      assertEquals(5L, set.pop());

      set.add(2L);                  // slot 2 is below the slot where the last pop stopped
      assertEquals(2L, set.pop());
      assertEquals(6L, set.pop());

      set.add(5L);                  // reuses the tombstone left by the first pop
      assertEquals(5L, set.pop());
      assertEquals(7L, set.pop());
      assertEquals(0, set.size());
    }

    @Test
    public void popReturnsTheLowestSlotOnSetsBuiltByEveryOperation() {
      var index = 0;
      for (var set : setsOfOneTwoThreeFour()) {
        for (var expected = 1L; expected <= 4L; expected++) {
          assertEquals(expected, set.pop(), "set #" + index);
        }
        assertEquals(0, set.size());
        index++;
      }
    }

    @Test
    public void popEmptySetThrowsPyKeyError() {
      var thrown = assertThrows(PyKeyError.class, () -> new PySet<String>().pop());
      assertEquals("'pop from an empty set'", thrown.getMessage());
    }

    @Test
    public void popWorkOnCollidingElements() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 200L; i++) {
        set.add(i << 20);
      }
      for (var i = 0L; i < 200L; i += 4L) {
        set.remove(i << 20);
      }
      assertEquals(150, set.size());

      var popped = new HashSet<Long>();
      while (set.size() > 0) {
        var element = set.pop();
        assertEquals(0L, element & 0xFFFFFL);
        assertTrue(popped.add(element));
      }
      assertEquals(150, popped.size());
      for (var i = 0L; i < 200L; i++) {
        assertEquals(i % 4L != 0L, popped.contains(i << 20), "element " + i);
      }
    }
  }

  @Nested
  public final class Clear {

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
    public void clearOfABigSetGoesBackToTheDefaultCapacities() throws ReflectiveOperationException {
      var set = new PySet<Long>();
      for (var i = 0L; i < 10_000L; i++) {
        set.add(i);
      }
      assertTrue(arrayLength(set, "values") > 8);  // sanity check of the reflection helper

      set.clear();

      assertEquals(8, arrayLength(set, "values"));
      assertEquals(8, arrayLength(set, "hashes"));
      assertEquals(16, arrayLength(set, "table"));
      assertEquals(0, set.size());
      assertEquals(0, set.entryCount());
      assertInvariants(set);

      for (var i = 0L; i < 100L; i++) {  // and the set is fully usable afterward
        assertTrue(set.add(i));
      }
      assertEquals(100, set.size());
      assertTrue(set.contains(99L));
    }

    @Test
    public void clearOfASmallSetKeepsItUsable() {
      var set = PySet.of(1L, 2L, 3L);
      set.discard(2L);
      set.clear();

      assertEquals(0, set.size());
      assertEquals(0, set.entryCount());
      assertFalse(set.contains(1L));
      assertTrue(set.add(2L));
      assertEquals(List.of(2L), elementsInInsertionOrder(set));
    }

    @Test
    public void clearInvalidatesTheJavaIterators() {
      for (var count : new int[] {3, 1_000}) {  // the storage is kept, then replaced
        var set = new PySet<Long>();
        for (var i = 0L; i < count; i++) {
          set.add(i);
        }
        var iterator = set.asJavaSet().iterator();
        assertTrue(iterator.hasNext());
        set.clear();
        assertThrows(ConcurrentModificationException.class, iterator::next);
      }
    }
  }

  @Nested
  public final class Copies {

    @Test
    public void copiesDropTheHolesOfTheirSource() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 10L; i++) {
        set.add(i);
      }
      set.discard(1L);
      set.discard(4L);
      set.discard(5L);
      assertEquals(10, set.entryCount());  // the source still holds its holes

      var expected = List.of(0L, 2L, 3L, 6L, 7L, 8L, 9L);
      for (var copy : List.of(set.copy(), set.mutableCopy(), set.freeze())) {
        assertEquals(expected, elementsInInsertionOrder(copy));
        assertEquals(7, copy.size());
        assertEquals(7, copy.entryCount());
        for (var i = 0L; i < 10L; i++) {
          assertEquals(expected.contains(i), copy.contains(i), "element " + i);
        }
      }
    }

    @Test
    public void copyDropsTheHolesEvenWhenARemovedSlotWasReused() {
      // 17 and 1 share the home slot 1 in a 16 slots table: after the discard of 1, adding 17 reuses
      // the tombstone, so the table has no tombstone left but the entry arrays still have a hole
      var set = PySet.of(0L, 1L, 2L);
      set.discard(1L);
      set.add(17L);
      assertEquals(3, set.size());
      assertTrue(set.entryCount() > set.size());

      for (var copy : List.of(set.copy(), set.mutableCopy(), set.freeze())) {
        assertEquals(List.of(0L, 2L, 17L), elementsInInsertionOrder(copy));
        assertEquals(3, copy.entryCount());
        assertTrue(copy.contains(17L));
        assertFalse(copy.contains(1L));
      }
    }

    @Test
    public void copyOfASetWithoutGarbageIsIndependentOfItsSource() {
      var set = PySet.of(1L, 2L, 3L);
      var copy = set.copy();

      for (var i = 4L; i < 100L; i++) {  // grows the copy past its capacity
        copy.add(i);
      }
      copy.discard(1L);
      set.add(500L);

      assertEquals(List.of(1L, 2L, 3L, 500L), elementsInInsertionOrder(set));
      assertEquals(98, copy.size());
      assertFalse(copy.contains(1L));
      assertFalse(copy.contains(500L));
      assertTrue(set.contains(1L));
    }

    @Test
    public void copyDropsTheTombstoneLeftByAPopOfTheLastEntry() throws ReflectiveOperationException {
      // The entries are [5, 3] and pop() removes 3, the lowest slot: it is the last entry, so the
      // entry arrays are trimmed and no hole is left, but the table still holds a tombstone.
      var set = PySet.of(5L, 3L);
      assertEquals(3L, set.pop());
      assertEquals(set.size(), set.entryCount());
      assertTrue((int) field((PySet<?>) set, "usedSlots") > set.size());  // the tombstone is there

      for (var copy : List.of(set.copy(), set.mutableCopy(), set.freeze())) {
        assertEquals(List.of(5L), elementsInInsertionOrder(copy));
        assertEquals(1, (int) field((PySet<?>) copy, "usedSlots"));
        assertInvariants(copy);
      }
    }

    @Test
    public void copyOfASetAfterPopsHasAWorkingHashTable() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 10L; i++) {
        set.add(i);
      }
      var popped = new ArrayList<Long>();
      for (var i = 0; i < 3; i++) {
        popped.add(set.pop());  // leaves tombstones in the table, the tail entries are reclaimed
      }

      for (var copy : List.of(set.copy(), set.mutableCopy(), set.freeze())) {
        assertEquals(7, copy.size());
        for (var i = 0L; i < 10L; i++) {
          assertEquals(!popped.contains(i), copy.contains(i), "element " + i);
        }
      }
      var copy = set.copy();
      for (var element : popped) {
        assertTrue(copy.add(element));
      }
      assertEquals(10, copy.size());
    }

    @Test
    public void copiesOfASetWithCollidingElementsKeepFindingThem() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 60L; i++) {
        set.add(i << 20);  // all of them start probing from the slot 0
      }
      for (var i = 0L; i < 60L; i += 3L) {
        set.discard(i << 20);
      }
      for (var copy : List.of(set.copy(), set.mutableCopy(), set.freeze())) {
        assertEquals(40, copy.size());
        for (var i = 0L; i < 60L; i++) {
          assertEquals(i % 3L != 0L, copy.contains(i << 20), "element " + i);
        }
      }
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
  }


  @Nested
  public final class Operators {

    @Test
    public void binaryOperationsTreatNumericallyEqualElementsAsTheSameElement() {
      var longs = PySet.<Object>of(1L, 2L);
      var doubles = PySet.<Object>of(1.0d, 3.0d);

      var union = longs.or(doubles);
      assertEquals(3, union.size());   // {1, 2, 3}
      assertTrue(union.contains(1L));
      assertTrue(union.contains(2L));
      assertTrue(union.contains(3L));

      assertEquals(1, longs.and(doubles).size());   // {1}
      assertEquals(1, doubles.and(longs).size());

      var xor = longs.xor(doubles);
      assertEquals(2, xor.size());     // {2, 3}
      assertTrue(xor.contains(2L));
      assertTrue(xor.contains(3L));
      assertFalse(xor.contains(1L));

      assertEquals(1, longs.sub(doubles).size());   // {2}
      assertTrue(longs.sub(doubles).contains(2L));
      assertEquals(1, doubles.sub(longs).size());   // {3.0}
      assertTrue(doubles.sub(longs).contains(3L));
    }

    @Test
    public void andGivesTheSameElementsWhicheverOperandIsTheSmallerOne() {
      var big = PySet.of(1L, 2L, 3L, 4L, 5L, 6L);
      var small = PySet.of(4L, 6L, 9L);

      assertEquals(Set.of(4L, 6L), unorderedElements(big.and(small)));
      assertEquals(Set.of(4L, 6L), unorderedElements(small.and(big)));
      assertEquals(2, big.and(small).size());
      assertEquals(2, small.and(big).size());
    }

    @Test
    public void binaryOperationsOnSetsLargerThanTheDefaultCapacity() {
      var left = new PySet<Long>();
      var right = new PySet<Long>();
      var leftModel = new HashSet<Long>();
      var rightModel = new HashSet<Long>();
      for (var i = 0L; i < 1_000L; i++) {
        left.add(i);
        leftModel.add(i);
        right.add(i + 500L);
        rightModel.add(i + 500L);
      }

      var union = new HashSet<>(leftModel);
      union.addAll(rightModel);
      var intersection = new HashSet<>(leftModel);
      intersection.retainAll(rightModel);
      var difference = new HashSet<>(leftModel);
      difference.removeAll(rightModel);
      var symmetricDifference = new HashSet<>(union);
      symmetricDifference.removeAll(intersection);

      assertEquals(union, unorderedElements(left.or(right)));
      assertEquals(intersection, unorderedElements(left.and(right)));
      assertEquals(intersection, unorderedElements(right.and(left)));
      assertEquals(difference, unorderedElements(left.sub(right)));
      assertEquals(symmetricDifference, unorderedElements(left.xor(right)));
      assertEquals(1_500, left.or(right).size());
      assertEquals(500, left.and(right).size());
      assertEquals(500, left.sub(right).size());
      assertEquals(1_000, left.xor(right).size());
    }

    @Test
    public void binaryOperationsDoNotModifyTheirOperands() {
      var left = PySet.of("a", "b", "c");
      var right = PySet.of("b", "c", "d");

      left.or(right);
      left.and(right);
      left.xor(right);
      left.sub(right);

      assertEquals(List.of("a", "b", "c"), elementsInInsertionOrder(left));
      assertEquals(List.of("b", "c", "d"), elementsInInsertionOrder(right));
    }

    @Test
    public void ixorAddsTheMissingAndRemovesThePresentElements() {
      var set = PySet.of("a", "b", "c");

      set.ixor(PySet.of("b", "d", "e"));

      // in-place operators keep the insertion order: the survivors, then the new ones in the order of the argument
      assertEquals(List.of("a", "c", "d", "e"), elementsInInsertionOrder(set));
    }

    @Test
    public void ixorIorIandAndIsubAcrossSeveralRebuildsKeepTheInsertionOrder() {
      var set = new PySet<Long>();
      var model = new LinkedHashSet<Long>();
      for (var i = 0L; i < 300L; i += 2L) {
        set.add(i);
        model.add(i);
      }
      var other = new PySet<Long>();
      var otherModel = new LinkedHashSet<Long>();
      for (var i = 0L; i < 300L; i += 3L) {
        other.add(i);
        otherModel.add(i);
      }

      set.ixor(other);
      for (var element : otherModel) {
        if (!model.remove(element)) {
          model.add(element);
        }
      }
      assertEquals(new ArrayList<>(model), elementsInInsertionOrder(set));

      set.ior(other);
      model.addAll(otherModel);
      assertEquals(new ArrayList<>(model), elementsInInsertionOrder(set));

      set.isub(PySet.of(0L, 2L, 3L, 150L));
      model.removeAll(Set.of(0L, 2L, 3L, 150L));
      assertEquals(new ArrayList<>(model), elementsInInsertionOrder(set));

      set.iand(other);
      model.retainAll(otherModel);
      assertEquals(new ArrayList<>(model), elementsInInsertionOrder(set));
    }

    @Test
    public void iorWithItselfDoesNothing() {
      var set = PySet.of("a", "b", "c");
      assertSame(set, set.ior(set));
      assertEquals(List.of("a", "b", "c"), elementsInInsertionOrder(set));
    }

    @Test
    public void iandWithAnEmptySetClearsTheSet() {
      var set = PySet.of("a", "b", "c");
      assertSame(set, set.iand(new PySet<>()));
      assertEquals(0, set.size());
      assertTrue(set.add("d"));
      assertEquals(List.of("d"), elementsInInsertionOrder(set));
    }

    @Test
    public void resultsOfOperationsOnSetsWithHolesAreCorrect() {
      var left = new PySet<Long>();
      var right = new PySet<Long>();
      for (var i = 0L; i < 50L; i++) {
        left.add(i);
        right.add(i + 25L);
      }
      for (var i = 0L; i < 50L; i += 2L) {  // holes and tombstones in both operands
        left.discard(i);
        right.discard(i + 25L);
      }

      var leftElements = unorderedElements(left);
      var rightElements = unorderedElements(right);
      var union = new HashSet<>(leftElements);
      union.addAll(rightElements);
      var intersection = new HashSet<>(leftElements);
      intersection.retainAll(rightElements);
      var difference = new HashSet<>(leftElements);
      difference.removeAll(rightElements);
      var symmetricDifference = new HashSet<>(union);
      symmetricDifference.removeAll(intersection);

      assertEquals(union, unorderedElements(left.or(right)));
      assertEquals(intersection, unorderedElements(left.and(right)));
      assertEquals(intersection, unorderedElements(right.and(left)));
      assertEquals(difference, unorderedElements(left.sub(right)));
      assertEquals(symmetricDifference, unorderedElements(left.xor(right)));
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
    public void xorDisjointSetsIncludesAllElementsOfBothSides() {
      var left = PySet.of("a", "b", "c");
      var right = PySet.of("d", "e", "f");

      PySet<String> result = left.xor(right);

      assertEquals(Set.of("a", "b", "c", "d", "e", "f"), unorderedElements(result));
      assertEquals(6, result.size());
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

      assertEquals(Set.of("first", "second", "third"), unorderedElements(empty.xor(nonEmpty)));
      assertEquals(Set.of("first", "second", "third"), unorderedElements(nonEmpty.xor(empty)));
      assertEquals(0, empty.xor(empty).size());
    }

    @Test
    public void xorKeepsExactlyTheElementsThatAreInOnlyOneSide() {
      var left = PySet.of("l1", "shared1", "l2", "shared2", "l3");
      var right = PySet.of("r1", "shared2", "r2", "shared1", "r3");

      PySet<String> result = left.xor(right);

      assertEquals(Set.of("l1", "l2", "l3", "r1", "r2", "r3"), unorderedElements(result));
      assertEquals(6, result.size());
    }

    @Test
    public void subDisjointSetsKeepsTheWholeLeftSide() {
      var left = PySet.of("a", "b", "c");
      var right = PySet.of("d", "e");

      PySet<String> result = left.sub(right);

      assertEquals(Set.of("a", "b", "c"), unorderedElements(result));
      assertEquals(3, result.size());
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
      assertEquals(Set.of("one", "two"), unorderedElements(nonEmpty.sub(empty)));
      assertEquals(0, empty.sub(empty).size());
    }

    @Test
    public void subRemovesTheElementsOfTheRightSideOnly() {
      var left = PySet.of("first", "drop1", "second", "drop2", "third");
      var right = PySet.of("drop2", "unrelated", "drop1");

      var result = left.sub(right);

      assertEquals(Set.of("first", "second", "third"), unorderedElements(result));
      assertEquals(3, result.size());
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
    public void nullOtherThrowsNullPointerException() {
      var set = PySet.of("a", "b");

      assertThrows(NullPointerException.class, () -> set.or(null));
      assertThrows(NullPointerException.class, () -> set.and(null));
      assertThrows(NullPointerException.class, () -> set.xor(null));
      assertThrows(NullPointerException.class, () -> set.sub(null));
    }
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
    public void frozenSetCanBeAddedAsAnElementButMutableSetCannot() {
      var frozen = PySet.frozen(1L, 2L);
      var outer = new PySet<>();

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

      onAnotherThread(() -> {
        assertEquals(2, frozen.size());
        assertTrue(frozen.contains("a"));
        assertFalse(frozen.contains("c"));
        assertEquals(List.of("a", "b"), elementsInInsertionOrder(frozen));
        assertEquals(PySet.of("b", "a").hashCode(), frozen.hashCode());
        assertEquals(frozen, PySet.frozen("b", "a"));
        assertTrue(frozen.asJavaSet().contains("a"));
        assertEquals(List.of("a", "b"), new ArrayList<>(frozen.asJavaSet()));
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
        // while it still rejects the mutations
        assertThrows(PyRuntimeError.class, () -> frozen.add("c"));
      });
    }

    @Test
    public void mutableSetStillRejectsReadsAndWritesFromAnotherThread() {
      var local = PySet.of("a", "b");

      onAnotherThread(() -> {
        assertThrows(PyRuntimeError.class, local::size);
        assertThrows(PyRuntimeError.class, () -> local.contains("a"));
        assertThrows(PyRuntimeError.class, () -> local.add("c"));
        assertThrows(PyRuntimeError.class, () -> local.remove("a"));
        assertThrows(PyRuntimeError.class, () -> local.discard("a"));
        assertThrows(PyRuntimeError.class, local::pop);
        assertThrows(PyRuntimeError.class, local::clear);
        assertThrows(PyRuntimeError.class, local::copy);
        assertThrows(PyRuntimeError.class, local::mutableCopy);
        assertThrows(PyRuntimeError.class, local::freeze);
        assertThrows(PyRuntimeError.class, local::entryCount);
        assertThrows(PyRuntimeError.class, () -> local.valueAt(0));
        assertThrows(PyRuntimeError.class, local::layoutVersion);
        assertThrows(PyRuntimeError.class, () -> local.isdisjoint(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> local.issubset(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> local.issuperset(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> local.ior(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> local.iand(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> local.ixor(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> local.isub(new PySet<>()));
      });
      // the failed calls from the other thread changed nothing
      assertEquals(List.of("a", "b"), elementsInInsertionOrder(local));
    }

    @Test
    public void freezingAnAlreadyFrozenSetProducesAnIndependentFrozenCopy() {
      var frozen = PySet.frozen("a", "b");
      var refrozen = frozen.freeze();

      assertNotSame(frozen, refrozen);
      assertTrue(frozen.isFrozen());
      assertTrue(refrozen.isFrozen());
      assertEquals(frozen, refrozen);
      assertEquals(List.of("a", "b"), elementsInInsertionOrder(frozen));
      assertEquals(List.of("a", "b"), elementsInInsertionOrder(refrozen));
    }

    @Test
    public void mutableCopyOfFrozenSetIsMutableAndIndependent() {
      var frozen = PySet.frozen("a", "b");
      var mutable = frozen.mutableCopy();

      assertNotSame(frozen, mutable);
      assertTrue(frozen.isFrozen());
      assertFalse(mutable.isFrozen());
      assertEquals(frozen, mutable);
      assertTrue(mutable.add("c"));
      assertEquals(2, frozen.size());
      assertEquals(3, mutable.size());
    }

    @Test
    public void frozenCopyOfAChurnedSetHasNoHolesAndStaysFrozen() {
      var set = new PySet<Long>();
      for (var i = 0L; i < 100L; i++) {
        set.add(i);
      }
      for (var i = 0L; i < 100L; i += 2L) {
        set.discard(i);
      }
      var frozen = set.freeze();

      assertEquals(50, frozen.size());
      assertEquals(50, frozen.entryCount());
      assertThrows(PyRuntimeError.class, () -> frozen.add(1_000L));
      for (var i = 0L; i < 100L; i++) {
        assertEquals(i % 2L == 1L, frozen.contains(i), "element " + i);
      }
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


  @Nested
  public final class JavaBasic {
    @Test
    public void equalsAndHashCodeAreContentBased() {
      var a = PySet.of("a", "b");
      var b = PySet.of("b", "a");
      assertEquals(a, b);
      assertNotEquals(PySet.of("a", "c"), a);
      assertNotEquals("not a set", a);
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
    public void hashDoesNotDependOnTheInsertionOrderOrOnTheHoles() {
      var churned = new PySet<String>();
      for (var i = 0; i < 100; i++) {
        churned.add("element " + i);
      }
      for (var i = 0; i < 100; i += 2) {
        churned.discard("element " + i);
      }
      churned.add("element 0");
      churned.add("element 2");

      var fresh = new PySet<String>();
      for (var i = 99; i >= 0; i--) {
        if (i % 2 == 1 || i < 3) {
          fresh.add("element " + i);
        }
      }

      assertEquals(fresh, churned);
    }

    @Test
    public void toStringFollowsHouseStyle() {
      assertEquals("PySet{}", new PySet<String>().toString());
      assertEquals("PySet{a, b}", PySet.of("a", "b").toString());
    }

    @Test
    public void sizeAndHashCodeCheckOwnerOnForeignThread() {
      var local = PySet.of("a");
      var other = PySet.of("a");
      onAnotherThread(() -> {
        assertThrows(PyRuntimeError.class, () -> local.equals(new PySet<>()));
        assertThrows(PyRuntimeError.class, () -> new PySet<>().equals(other));
        assertThrows(PyRuntimeError.class, local::hashCode);
        assertThrows(PyRuntimeError.class, local::toString);
      });
    }
  }


  @Nested
  public final class JavaView {

    @Test
    public void viewIteratorDetectsMutationDuringIteration() {
      var set = PySet.of("a", "b", "c");
      var view = set.asJavaSet();
      var iterator = view.iterator();
      assertTrue(iterator.hasNext());
      assertEquals("a", iterator.next());
      set.add("d");
      assertThrows(ConcurrentModificationException.class, iterator::next);
    }

    @Test
    public void containsFollowsPythonEqualityAndRejectsNull() {
      var view = PySet.<Object>of(1L, 2L).asJavaSet();

      assertTrue(view.contains(1L));
      assertTrue(view.contains(1.0d));  // a linear scan with equals() would say false: Long(1) is not Double(1.0)
      assertTrue(view.contains(true));
      assertFalse(view.contains(3L));
      assertTrue(view.containsAll(List.of(1L, 2L)));
      assertFalse(view.containsAll(List.of(1L, 3L)));
    }

    @Test
    public void containsOnAMutableSetIsCheckedAgainstTheOwnerThread() {
      var view = PySet.of(1L, 2L).asJavaSet();

      onAnotherThread(() -> {
        assertThrows(PyRuntimeError.class, view::size);
        assertThrows(PyRuntimeError.class, view::iterator);
        assertThrows(PyRuntimeError.class, () -> view.contains(1L));
      });
    }

    @Test
    public void viewStaysConsistentWithTheSetItViews() {
      var set = PySet.of(1L, 2L, 3L);
      var view = set.asJavaSet();

      set.discard(2L);
      set.add(4L);

      assertEquals(3, view.size());
      assertFalse(view.contains(2L));
      assertTrue(view.contains(4L));
      assertEquals(List.of(1L, 3L, 4L), new ArrayList<>(view));
    }
  }
}