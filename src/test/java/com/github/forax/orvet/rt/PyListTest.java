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
      var zeroCapacity = PyList.withCapacity(Object.class, 0);
      var initialCapacity = PyList.withCapacity(Object.class, 8);

      for (var list : List.of(empty, zeroCapacity, initialCapacity)) {
        assertEquals(0, list.size());
        assertTrue(list.isEmpty());
        assertArrayEquals(new Object[0], list.toArray());
      }
    }

    @Test
    public void negativeInitialCapacityIsRejected() {
      assertThrows(IllegalArgumentException.class,
          () -> PyList.withCapacity(Object.class, -1));
    }

    @Test
    public void excessiveInitialCapacityIsRejected() {
      assertThrows(UnimplementedFeatureError.class,
          () -> PyList.withCapacity(Object.class, Integer.MAX_VALUE));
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

      Double value = 2.5d;
      list.append(value);

      assertArrayEquals(new Object[]{1L, 2.5d}, list.toArray());
    }

    // -- Appending and array conversion

    @Test
    public void appendAddsElementsAndGrowsTheList() {
      var list = new PyList<Object>();

      for (long i = 0; i < 1_000; i++) {
        list.appendLong(i);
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


  // -- specialized backing array storage
  @Nested
  public final class Storage {

    @Test
    public void newListsUseTheSharedEmptyArray() {
      assertSame(RT.backingArray(new PyList<Object>()), RT.backingArray(new PyList<Object>()));
    }

    @Test
    public void appendingALongSelectsALongBackingArray() {
      var list = new PyList<Object>();

      list.appendLong(42L);

      assertInstanceOf(long[].class, RT.backingArray(list));
      assertEquals(42L, list.get(0));
    }

    @Test
    public void appendingAFiniteDoubleSelectsADoubleBackingArray() {
      var list = new PyList<Object>();

      list.appendDouble(0.5d);

      assertInstanceOf(double[].class, RT.backingArray(list));
      assertEquals(0.5d, list.get(0));
    }

    @Test
    public void appendingAnotherTypeSelectsAnObjectBackingArray() {
      var list = new PyList<Object>();

      list.append("value");

      assertInstanceOf(Object[].class, RT.backingArray(list));
      assertEquals("value", list.get(0));
    }

    @Test
    public void primitiveArraysGrowWithoutChangingRepresentation() {
      var list = new PyList<Object>();

      for (long i = 0; i < 1_000; i++) {
        list.appendLong(i);
      }

      assertInstanceOf(long[].class, RT.backingArray(list));
      assertEquals(1_000, list.size());
      for (long i = 0; i < 1_000; i++) {
        assertEquals(i, list.get((int) i));
      }

      var doubles = new PyList<Object>();
      for (var i = 0; i < 1_000; i++) {
        doubles.appendDouble(i / 4.0d);
      }
      assertInstanceOf(double[].class, RT.backingArray(doubles));
      assertEquals(1_000, doubles.size());
      assertEquals(0.0d, doubles.get(0));
      assertEquals(999 / 4.0d, doubles.get(999));
    }

    @Test
    public void incompatibleGenericAppendsPromoteToObjectArray() {
      var list = new PyList<Object>();
      list.appendLong(1L);
      list.appendLong(2L);
      assertInstanceOf(long[].class, RT.backingArray(list));

      list.append("promoted");

      assertInstanceOf(Object[].class, RT.backingArray(list));
      assertArrayEquals(new Object[]{1L, 2L, "promoted"}, list.toArray());

      // an Object[] is never specialized back to a primitive array
      Object three = 3L;
      list.append(three);
      assertInstanceOf(Object[].class, RT.backingArray(list));
      assertArrayEquals(new Object[]{1L, 2L, "promoted", 3L}, list.toArray());
    }

    @Test
    public void primitiveSetAndInsertWork() {
      var list = new PyList<Long>();
      list.appendLong(1L);
      list.appendLong(3L);

      list.setLong(1, 2L);
      list.insertLong(0, 0L);
      list.insertLong(3, 10L);

      assertInstanceOf(long[].class, RT.backingArray(list));
      assertArrayEquals(new Object[]{0L, 1L, 2L, 10L}, list.toArray());

      var doubles = new PyList<Double>();
      doubles.appendDouble(1.5d);
      doubles.setDouble(0, 2.5d);
      doubles.insertDouble(0, 0.5d);

      assertInstanceOf(double[].class, RT.backingArray(doubles));
      assertArrayEquals(new Object[]{0.5d, 2.5d}, doubles.toArray());
    }

    @Test
    public void primitiveOperationsRejectAnIncompatibleRepresentation() {
      var longs = new PyList<Long>();
      longs.appendLong(1L);
      var doubles = new PyList<Double>();
      doubles.appendDouble(1.5d);
      var objects = new PyList<String>();
      objects.append("value");

      // the primitive operations must not silently convert an incompatible backing array
      assertThrows(IllegalStateException.class, () -> longs.appendDouble(1.5d));
      assertThrows(IllegalStateException.class, () -> longs.setDouble(0, 1.5d));
      assertThrows(IllegalStateException.class, () -> longs.insertDouble(0, 1.5d));
      assertThrows(IllegalStateException.class, () -> doubles.appendLong(1L));
      assertThrows(IllegalStateException.class, () -> doubles.setLong(0, 1L));
      assertThrows(IllegalStateException.class, () -> objects.appendLong(1L));
      assertThrows(IllegalStateException.class, () -> objects.appendDouble(1.5d));
      assertThrows(IllegalStateException.class, () -> objects.setLong(0, 1L));
      assertThrows(IllegalStateException.class, () -> objects.insertLong(0, 1L));

      assertArrayEquals(new Object[]{1L}, longs.toArray());
      assertArrayEquals(new Object[]{1.5d}, doubles.toArray());
      assertArrayEquals(new Object[]{"value"}, objects.toArray());
    }

    @Test
    public void removingTheFinalElementResetsToTheEmptyArray() {
      var list = new PyList<Object>();
      list.appendLong(1L);

      list.removeLast();

      assertSame(RT.backingArray(new PyList<Object>()), RT.backingArray(list));

      var doubles = new PyList<Object>();
      doubles.appendDouble(1.5d);
      doubles.remove(0);

      assertSame(RT.backingArray(new PyList<Object>()), RT.backingArray(doubles));
    }

    @Test
    public void clearingAllowsSpecializationAgain() {
      var list = new PyList<Object>();
      list.append("value");
      list.clear();

      list.appendLong(1L);
      assertInstanceOf(long[].class, RT.backingArray(list));

      list.clear();
      list.appendDouble(1.5d);
      assertInstanceOf(double[].class, RT.backingArray(list));
    }

    @Test
    public void withCapacityAllocatesTheRequestedRepresentation() {
      assertInstanceOf(long[].class, RT.backingArray(PyList.withCapacity(long.class, 8)));
      assertInstanceOf(double[].class, RT.backingArray(PyList.withCapacity(double.class, 8)));
      assertInstanceOf(Object[].class, RT.backingArray(PyList.withCapacity(Object.class, 8)));

      // an explicitly allocated backing array must respect the requested representation
      var longs = PyList.withCapacity(long.class, 8);
      longs.appendLong(1L);
      assertInstanceOf(long[].class, RT.backingArray(longs));

      var doubles = PyList.withCapacity(double.class, 8);
      doubles.appendDouble(1.5d);
      assertInstanceOf(double[].class, RT.backingArray(doubles));

      var objects = PyList.withCapacity(Object.class, 8);
      objects.append("kept generic");
      assertInstanceOf(Object[].class, RT.backingArray(objects));
    }

    @Test
    public void withCapacityRejectsUnsupportedElementClassesAndNegativeCapacities() {
      assertThrows(IllegalArgumentException.class, () -> PyList.withCapacity(String.class, 4));
      assertThrows(IllegalArgumentException.class, () -> PyList.withCapacity(int.class, 4));
      assertThrows(NullPointerException.class, () -> PyList.withCapacity(null, 4));
      assertThrows(IllegalArgumentException.class, () -> PyList.withCapacity(long.class, -1));
      assertThrows(IllegalArgumentException.class, () -> PyList.withCapacity(double.class, -1));
    }

    @Test
    public void mixedRepresentationListsAreEqualsByValue() {
      var longBacked = new PyList<Object>();
      longBacked.appendLong(1L);
      longBacked.appendLong(2L);
      var objectBacked = pyListOf(1L, 2L);

      assertEquals(longBacked, objectBacked);
      assertEquals(objectBacked, longBacked);
      assertEquals(longBacked.hashCode(), objectBacked.hashCode());
      assertEquals("PyList[1, 2]", longBacked.toString());
    }

    private static PyList<Object> pyListOf(Object... elements) {
      return new PyList<>(elements);
    }
  }
}