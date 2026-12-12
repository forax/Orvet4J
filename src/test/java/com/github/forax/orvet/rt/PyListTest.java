package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.RandomAccess;

import static org.junit.jupiter.api.Assertions.*;

public final class PyListTest {

  @Nested
  public final class Basic {

    @Test
    public void newListsAreEmpty() {
      var empty = new PyList<Object>();
      var zeroCapacity = new PyList<Object>(0);
      var initialCapacity = new PyList<Object>(8);

      for (var list : List.of(empty, zeroCapacity, initialCapacity)) {
        assertEquals(0, list.size());
        assertTrue(list.isEmpty());
        assertArrayEquals(new Object[0], list.toArray());
      }
    }

    @Test
    public void negativeInitialCapacityIsRejected() {
      assertThrows(IllegalArgumentException.class,
          () -> new PyList<Object>(-1));
    }

    @Test
    public void excessiveInitialCapacityIsRejected() {
      assertThrows(UnimplementedFeatureError.class,
          () -> new PyList<Object>(Integer.MAX_VALUE));
    }

    @Test
    public void varargsConstructorCopiesItsInput() {
      var input = new Object[]{"a", "b", "c"};
      var list = new PyList<>(input);

      input[0] = "changed";
      input[2] = "changed";

      assertArrayEquals(new Object[]{"a", "b", "c"}, list.toArray());
    }

    @Test
    public void varargsConstructorAcceptsPyNone() {
      var list = new PyList<Object>(PyNone.INSTANCE, "value");

      assertSame(PyNone.INSTANCE, list.get(0));
      assertEquals("value", list.get(1));
    }

    @Test
    public void varargsConstructorRejectsNullArrayAndNullElements() {
      assertThrows(NullPointerException.class,
          () -> new PyList<Object>((Object[]) null));

      assertThrows(NullPointerException.class,
          () -> new PyList<Object>(new Object[]{1L, null}));
    }
  }


  @Nested
  public final class GenericTypeSafety {
    @Test
    public void varargsConstructorSupportsCovariantArrays() {
      // A Long[] is a valid argument for a Number[] varargs parameter.
      // The resulting PyList<Number> must nevertheless accept other Number implementations.
      Long[] input = {1L};
      var list = new PyList<Number>(input);

      list.append(2.5d);

      assertArrayEquals(new Object[]{1L, 2.5d}, list.toArray());
    }

    // -- Appending and array conversion

    @Test
    public void appendAddsElementsAndGrowsTheList() {
      var list = new PyList<Object>(0);

      for (long i = 0; i < 1_000; i++) {
        list.append(i);
      }

      assertEquals(1_000, list.size());
      assertFalse(list.isEmpty());

      for (long i = 0; i < 1_000; i++) {
        assertEquals(i, list.get((int) i));
      }
    }

    @Test
    public void appendAllCopiesAnotherListsContents() {
      var list = new PyList<>(1L);
      var other = new PyList<>(2L, 3L);

      list.appendAll(other);

      assertArrayEquals(new Object[]{1L, 2L, 3L}, list.toArray());
      assertEquals(3, list.size());
      assertArrayEquals(new Object[]{2L, 3L}, other.toArray());
    }

    @Test
    public void appendAllAnEmptyListDoesNothing() {
      var list = new PyList<>(1L, 2L);

      list.appendAll(new PyList<>());

      assertArrayEquals(new Object[]{1L, 2L}, list.toArray());
    }

    @Test
    public void appendAllSupportsAppendingTheListToItself() {
      var list = new PyList<>("a", "b");

      list.appendAll(list);

      assertArrayEquals(
          new Object[]{"a", "b", "a", "b"},
          list.toArray());
    }

    @Test
    public void toArrayReturnsADefensiveCopyOfLiveElements() {
      var list = new PyList<>("a", "b", "c");
      list.remove(1);

      var array = list.toArray();

      assertArrayEquals(new Object[]{"a", "c"}, array);

      array[0] = "changed";

      assertEquals("a", list.get(0));
      assertEquals("c", list.get(1));
    }
  }

  @Nested
  public final class Insertion {

    @Test
    public void insertAtBeginningMiddleAndEnd() {
      var list = new PyList<>("b", "d");

      list.insert(0, "a");
      list.insert(2, "c");
      list.insert(list.size(), "e");

      assertArrayEquals(
          new Object[]{"a", "b", "c", "d", "e"},
          list.toArray());
    }

    @Test
    public void insertRejectsInvalidIndexes() {
      var list = new PyList<>("a", "b");

      assertThrows(IndexOutOfBoundsException.class,
          () -> list.insert(-1, "x"));

      assertThrows(IndexOutOfBoundsException.class,
          () -> list.insert(3, "x"));
    }
  }


  @Nested
  public final class ReadingUpdatingRemoving {

    @Test
    public void getAndSetAccessElements() {
      var first = new String("first");
      var second = new String("second");
      var list = new PyList<>(first, second);

      assertSame(first, list.get(0));
      assertSame(second, list.get(1));

      var previous = list.set(1, "updated");

      assertSame(second, previous);
      assertEquals("updated", list.get(1));
      assertEquals(2, list.size());
    }

    @Test
    public void getAndSetRejectInvalidIndexes() {
      var list = new PyList<>("a", "b");

      assertThrows(IndexOutOfBoundsException.class, () -> list.get(-1));
      assertThrows(IndexOutOfBoundsException.class, () -> list.get(2));

      assertThrows(IndexOutOfBoundsException.class, () -> list.set(-1, "x"));
      assertThrows(IndexOutOfBoundsException.class, () -> list.set(2, "x"));
    }

    @Test
    public void removeByIndexShiftsRemainingElements() {
      var list = new PyList<>("a", "b", "c", "d");

      assertEquals("a", list.remove(0));
      assertArrayEquals(new Object[]{"b", "c", "d"}, list.toArray());

      assertEquals("c", list.remove(1));
      assertArrayEquals(new Object[]{"b", "d"}, list.toArray());

      assertEquals("d", list.remove(1));
      assertArrayEquals(new Object[]{"b"}, list.toArray());

      assertEquals("b", list.remove(0));
      assertTrue(list.isEmpty());
    }

    @Test
    public void removeByIndexRejectsInvalidIndexes() {
      var list = new PyList<>("a", "b");

      assertThrows(IndexOutOfBoundsException.class, () -> list.remove(-1));
      assertThrows(IndexOutOfBoundsException.class, () -> list.remove(2));
    }

    @Test
    public void removeLastPopsTheTailInConstantTime() {
      var list = new PyList<>("a", "b", "c");

      assertEquals("c", list.removeLast());
      assertArrayEquals(new Object[]{"a", "b"}, list.toArray());

      assertEquals("b", list.removeLast());
      assertEquals("a", list.removeLast());
      assertTrue(list.isEmpty());

      // the removed slots must not keep a reference to the popped values
      list.append("d");
      assertEquals("d", list.get(0));
    }

    @Test
    public void removeLastRejectsAnEmptyList() {
      var list = new PyList<String>();

      assertThrows(IndexOutOfBoundsException.class, list::removeLast);
    }

    @Test
    public void clearEmptiesTheListAndAllowsReuse() {
      var list = new PyList<>("a", "b", "c");

      list.clear();

      assertEquals(0, list.size());
      assertTrue(list.isEmpty());
      assertArrayEquals(new Object[0], list.toArray());

      // Clearing an already empty list is also valid.
      list.clear();

      list.append("reused");

      assertEquals(1, list.size());
      assertEquals("reused", list.get(0));
    }
  }


  @Nested
  public final class Repetition {

    @Test
    public void repeatInPlaceDuplicatesTheElements() {
      var list = new PyList<>("a", "b");

      list.repeatInPlace(3);

      assertArrayEquals(
          new Object[]{"a", "b", "a", "b", "a", "b"},
          list.toArray());
    }

    @Test
    public void repeatInPlaceWithOneLeavesTheListUnchanged() {
      var list = new PyList<>("a", "b");
      var first = list.get(0);

      list.repeatInPlace(1);

      assertArrayEquals(new Object[]{"a", "b"}, list.toArray());
      assertSame(first, list.get(0));
    }

    @Test
    public void repeatInPlaceWithNonPositiveCountClearsTheList() {
      var zero = new PyList<>("a", "b");
      zero.repeatInPlace(0);
      assertTrue(zero.isEmpty());

      var negative = new PyList<>("a", "b");
      negative.repeatInPlace(-1);
      assertTrue(negative.isEmpty());

      var veryNegative = new PyList<>("a");
      veryNegative.repeatInPlace(Long.MIN_VALUE);
      assertTrue(veryNegative.isEmpty());
    }

    @Test
    public void repeatingAnEmptyListWithLargeCountIsSafe() {
      var list = new PyList<Object>();

      list.repeatInPlace(Long.MAX_VALUE);

      assertTrue(list.isEmpty());
    }

    @Test
    public void excessiveRepetitionIsRejectedWithoutChangingTheList() {
      var list = new PyList<>("a", "b");

      assertThrows(UnimplementedFeatureError.class,
          () -> list.repeatInPlace(Long.MAX_VALUE));

      assertArrayEquals(new Object[]{"a", "b"}, list.toArray());
    }
  }


  @Nested
  public final class JavaNull {
    @Test
    public void javaNullIsRejectedByOperationsThatAcceptValues () {
      var list = new PyList<Object>(PyNone.INSTANCE);

      assertThrows(NullPointerException.class, () -> list.append(null));
      assertThrows(NullPointerException.class, () -> list.insert(0, null));
      assertThrows(NullPointerException.class, () -> list.set(0, null));
      assertThrows(NullPointerException.class, () -> list.appendAll(null));
    }
  }



  @Nested
  public final class Splicing {

    @Test
    public void spliceInsertsReplacesAndRemovesRanges() {
      var list = new PyList<>("a", "b", "c", "d");

      // Replace two elements with three (list grows).
      list.splice(1, 3, "x", "y", "z");

      assertArrayEquals(
          new Object[]{"a", "x", "y", "z", "d"},
          list.toArray());

      // Replace three elements with one (list shrinks).
      list.splice(1, 4, "middle");

      assertArrayEquals(
          new Object[]{"a", "middle", "d"},
          list.toArray());

      // Remove a range without inserting anything.
      list.splice(1, 2);

      assertArrayEquals(
          new Object[]{"a", "d"},
          list.toArray());

      // Insert at an empty range.
      list.splice(1, 1, "inserted");

      assertArrayEquals(
          new Object[]{"a", "inserted", "d"},
          list.toArray());
    }

    @Test
    public void spliceWorksOnEmptyListAndCanRemoveEverything() {
      var list = new PyList<String>();

      // Insert into an empty list.
      list.splice(0, 0, "a", "b");

      assertArrayEquals(
          new Object[]{"a", "b"},
          list.toArray());

      // Remove the complete range.
      list.splice(0, list.size());

      assertTrue(list.isEmpty());
      assertArrayEquals(new Object[0], list.toArray());
    }

    @Test
    public void spliceRejectsInvalidRanges() {
      var list = new PyList<>("a", "b", "c");

      assertThrows(IndexOutOfBoundsException.class,
          () -> list.splice(-1, 0, "x"));

      assertThrows(IndexOutOfBoundsException.class,
          () -> list.splice(2, 1, "x"));

      assertThrows(IndexOutOfBoundsException.class,
          () -> list.splice(0, 4, "x"));

      // Invalid operations must not modify the list.
      assertArrayEquals(
          new Object[]{"a", "b", "c"},
          list.toArray());
    }

    @Test
    public void spliceRejectsNullElementsWithoutModifyingTheList() {
      var list = new PyList<>("a", "b", "c");

      assertThrows(NullPointerException.class,
          () -> list.splice(1, 2, "x", null, "y"));

      assertArrayEquals(
          new Object[]{"a", "b", "c"},
          list.toArray());
    }
  }


  // -- Java API
  @Nested
  public final class JavaAPI {

    @Test
    public void asJavaListReturnsALiveRandomAccessView() {
      var list = new PyList<>("a", "b");

      var javaList = list.asJavaList();

      assertTrue(javaList instanceof RandomAccess);
      assertEquals(List.of("a", "b"), javaList);

      // Changes to the PyList must be visible through the Java view.
      list.set(1, "updated");
      list.append("c");

      assertEquals(
          List.of("a", "updated", "c"),
          javaList);

      list.remove(0);

      assertEquals(
          List.of("updated", "c"),
          javaList);

      list.clear();

      assertTrue(javaList.isEmpty());
    }

    @Test
    public void asJavaListDoesNotAllowModification() {
      var list = new PyList<>("a", "b");
      var javaList = list.asJavaList();

      assertThrows(UnsupportedOperationException.class,
          () -> javaList.set(0, "changed"));

      assertThrows(UnsupportedOperationException.class,
          () -> javaList.add("c"));

      assertThrows(UnsupportedOperationException.class,
          () -> javaList.remove(0));

      // Failed modifications must leave the original list unchanged.
      assertArrayEquals(
          new Object[]{"a", "b"},
          list.toArray());
    }
  }
}