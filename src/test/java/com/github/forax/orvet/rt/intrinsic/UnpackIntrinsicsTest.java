package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyIterator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyTuple.PyTupleN;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$iterator$;
import static com.github.forax.orvet.rt.intrinsic.TupleIntrinsics.fromArray;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpack$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackGet$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackIterator$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackPostCheck$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackStar$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackStarGet$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackStarRest$;
import static com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics.$unpackStarSuffix$;
import static org.junit.jupiter.api.Assertions.*;

public final class UnpackIntrinsicsTest {

  private static PyList<Object> pyList(Object... elements) {
    return new PyList<>(elements);
  }

  private static PyTuple tuple(Object... elements) {
    return fromArray(elements);
  }

  private static int size(Object sequence) {
    return switch (sequence) {
      case PyTuple tuple -> tuple.size();
      case PyList<?> list -> list.size();
      default -> throw new AssertionError("not a native sequence: " + sequence);
    };
  }

  @Test
  public void unpackReturnsNativeTuplesAndListsAfterCheckingTheirSize() {
    var sequences = List.of(
        tuple(1L),
        tuple(1L, 2L),
        tuple(1L, 2L, 3L),
        tuple(1L, 2L, 3L, 4L),
        new PyTupleN(new Object[0]),
        new PyTupleN(new Object[]{1L, 2L}),  // non-canonical tuple shape
        new PyTupleN(new Object[]{1L, 2L, 3L, 4L, 5L}),
        pyList(),
        pyList(1L, 2L, 3L));

    for (var sequence : sequences) {
      assertSame(sequence, $unpack$(sequence, size(sequence)));
    }
  }

  @Test
  public void unpackRejectsNativeSequencesWithTooFewOrTooManyValues() {
    var notEnoughTuple = assertThrows(
        PyValueError.class, () -> $unpack$(tuple(1L, 2L), 3));
    assertEquals("not enough values to unpack (expected 3, got 2)",
        notEnoughTuple.getMessage());

    var tooManyTuple = assertThrows(
        PyValueError.class, () -> $unpack$(tuple(1L, 2L, 3L), 2));
    assertEquals("too many values to unpack (expected 2)",
        tooManyTuple.getMessage());

    var notEnoughList = assertThrows(
        PyValueError.class, () -> $unpack$(pyList(1L), 2));
    assertEquals("not enough values to unpack (expected 2, got 1)",
        notEnoughList.getMessage());

    var tooManyList = assertThrows(
        PyValueError.class, () -> $unpack$(pyList(1L, 2L), 1));
    assertEquals("too many values to unpack (expected 1)",
        tooManyList.getMessage());
  }

  @Test
  public void unpackUsesAnIteratorForOtherIterables() {
    var unpacked = $unpack$("abc", 3);

    assertInstanceOf(PyIterator.StringIterator.class, unpacked);
    assertEquals("a", $unpackGet$(unpacked, 0, 3));
    assertEquals("b", $unpackGet$(unpacked, 1, 3));
    assertEquals("c", $unpackGet$(unpacked, 2, 3));
    assertDoesNotThrow(() -> $unpackPostCheck$(unpacked, 3));
  }

  @Test
  public void unpackGetReportsTooFewValuesFromAnIterator() {
    var unpacked = $unpack$("a", 2);

    assertEquals("a", $unpackGet$(unpacked, 0, 2));

    var error = assertThrows(PyValueError.class,
        () -> $unpackGet$(unpacked, 1, 2));
    assertEquals("not enough values to unpack (expected 2, got 1)",
        error.getMessage());
  }

  @Test
  public void unpackPostCheckReportsTooManyValuesFromAnIterator() {
    var unpacked = $unpack$("abc", 2);

    assertEquals("a", $unpackGet$(unpacked, 0, 2));
    assertEquals("b", $unpackGet$(unpacked, 1, 2));

    var error = assertThrows(PyValueError.class,
        () -> $unpackPostCheck$(unpacked, 2));
    assertEquals("too many values to unpack (expected 2)",
        error.getMessage());
  }

  @Test
  public void unpackPostCheckDoesNothingForNativeSequences() {
    assertDoesNotThrow(() -> $unpackPostCheck$(tuple(1L, 2L), 0));
    assertDoesNotThrow(() -> $unpackPostCheck$(pyList(1L, 2L), 0));
  }

  @Test
  public void unpackGetReadsEveryNativeTupleShapeAndLists() {
    var sequences = List.of(
        tuple(10L),
        tuple(10L, 20L),
        tuple(10L, 20L, 30L),
        tuple(10L, 20L, 30L, 40L),
        new PyTupleN(new Object[]{10L, 20L}),
        new PyTupleN(new Object[]{10L, 20L, 30L, 40L, 50L}),
        pyList(10L, 20L, 30L, 40L, 50L));

    for (var sequence : sequences) {
      var unpacked = $unpack$(sequence, size(sequence));

      for (var index = 0; index < size(sequence); index++) {
        var expected = switch (sequence) {
          case PyTuple tuple -> tuple.get(index);
          case PyList<?> list -> list.get(index);
          default -> throw new AssertionError();
        };

        assertSame(expected, $unpackGet$(unpacked, index, size(sequence)));
      }
    }
  }

  // -- values that are not iterable

  @Test
  public void unpackRejectsNonIterableValuesWithTheUnpackingMessage() {
    Object[][] cases = {
        {5L, "int"},
        {2.5, "float"},
        {true, "bool"},
        {PyNone.INSTANCE, "NoneType"},
    };
    for (var c : cases) {
      var value = c[0];
      var expected = "cannot unpack non-iterable " + c[1] + " object";

      var fixed = assertThrows(PyTypeError.class, () -> $unpack$(value, 2));
      assertEquals(expected, fixed.getMessage());

      var starred = assertThrows(PyTypeError.class, () -> $unpackStar$(value, 1, 1));
      assertEquals(expected, starred.getMessage());
    }
  }

  @Test
  public void unpackIteratorAndIteratorAgreeOnWhatIsIterable() {
    // unpackIterator re-lists the iterable classes of $iterator$: this keeps the two in sync.
    // A foreign Python object is deliberately not covered, its iterability is decided by CPython.
    var iterables = List.<Object>of(
        "abc",
        tuple(1L, 2L),
        pyList(1L),
        new PyDict<Object, Object>(),
        PyRange.of(0L, 3L, 1L));
    for (var iterable : iterables) {
      assertEquals($iterator$(iterable).getClass(), $unpackIterator$(iterable).getClass());
    }

    var nonIterables = List.<Object>of(5L, 2.5, true, PyNone.INSTANCE);
    for (var value : nonIterables) {
      var forError = assertThrows(PyTypeError.class, () -> $iterator$(value));
      assertTrue(forError.getMessage().endsWith(" object is not iterable"));

      var unpackError = assertThrows(PyTypeError.class, () -> $unpackIterator$(value));
      assertTrue(unpackError.getMessage().startsWith("cannot unpack non-iterable "));
    }
  }

  @Test
  public void unpackStarAcceptsNativeTuplesAndListsWhenTheMinimumFits() {
    var sequences = List.of(
        tuple(1L),
        tuple(1L, 2L),
        tuple(1L, 2L, 3L),
        tuple(1L, 2L, 3L, 4L),
        new PyTupleN(new Object[0]),
        new PyTupleN(new Object[]{1L, 2L, 3L, 4L, 5L}),
        pyList(),
        pyList(1L, 2L, 3L));

    for (var sequence : sequences) {
      assertSame(sequence, $unpackStar$(sequence, 0, 0));
    }

    var singleton = tuple(1L);
    assertSame(singleton, $unpackStar$(singleton, 1, 0));

    var list = pyList(1L, 2L);
    assertSame(list, $unpackStar$(list, 1, 1));
  }

  @Test
  public void unpackStarRejectsNativeSequencesShorterThanTheMinimum() {
    var tupleError = assertThrows(PyValueError.class,
        () -> $unpackStar$(tuple(1L, 2L), 1, 2));
    assertEquals("not enough values to unpack (expected at least 3, got 2)",
        tupleError.getMessage());

    var listError = assertThrows(PyValueError.class,
        () -> $unpackStar$(pyList(1L), 1, 1));
    assertEquals("not enough values to unpack (expected at least 2, got 1)",
        listError.getMessage());
  }

  @Test
  public void unpackStarGetReadsNativePrefixValues() {
    var tuple = tuple(10L, 20L, 30L);
    var unpackedTuple = $unpackStar$(tuple, 1, 1);
    assertEquals(10L, $unpackStarGet$(unpackedTuple, 0, 2));

    var list = pyList(10L, 20L, 30L);
    var unpackedList = $unpackStar$(list, 1, 1);
    assertEquals(10L, $unpackStarGet$(unpackedList, 0, 2));
  }

  @Test
  public void unpackStarGetReportsTooFewValuesFromAnIterator() {
    var unpacked = $unpackStar$("a", 2, 0);

    assertEquals("a", $unpackStarGet$(unpacked, 0, 2));

    var error = assertThrows(PyValueError.class,
        () -> $unpackStarGet$(unpacked, 1, 2));
    assertEquals("not enough values to unpack (expected at least 2, got 1)",
        error.getMessage());
  }

  @Test
  public void unpackStarRestCopiesOnlyTheMiddleOfNativeTuple() {
    var tuple = tuple("first", "middle-1", "middle-2", "last");
    var unpackedTuple = $unpackStar$(tuple, 1, 1);
    var tupleRest = (PyList<?>) $unpackStarRest$(unpackedTuple, 1, 1);

    assertArrayEquals(new Object[]{"middle-1", "middle-2"}, tupleRest.toArray());
  }

  @Test
  public void unpackStarRestCopiesOnlyTheMiddleOfNativeList() {
    var tuple = tuple("first", "middle-1", "middle-2", "last");
    var list = pyList("first", "middle-1", "middle-2", "last");
    var unpackedList = $unpackStar$(list, 1, 1);
    var listRest = (PyList<?>) $unpackStarRest$(unpackedList, 1, 1);

    assertArrayEquals(new Object[]{"middle-1", "middle-2"}, listRest.toArray());
    assertNotSame(list, listRest);
  }

  @Test
  public void unpackStarRestSupportsAnEmptyMiddle() {
    var tuple = tuple("first", "last");
    var unpacked = $unpackStar$(tuple, 1, 1);
    var rest = (PyList<?>) $unpackStarRest$(unpacked, 1, 1);

    assertEquals(0, rest.size());
  }

  @Test
  public void unpackStarSuffixReadsNativeSuffixTuple() {
    var tuple = tuple("first", "middle", "penultimate", "last");
    var unpackedTuple = $unpackStar$(tuple, 1, 2);
    var tupleRest = $unpackStarRest$(unpackedTuple, 1, 2);

    // Suffixes are extracted in reverse target order.
    assertEquals("last", $unpackStarSuffix$(unpackedTuple, tupleRest, 2, 1));
    assertEquals("penultimate", $unpackStarSuffix$(unpackedTuple, tupleRest, 2, 0));
  }

  @Test
  public void unpackStarSuffixReadsNativeSuffixList() {
    var list = pyList("first", "middle", "penultimate", "last");
    var unpackedList = $unpackStar$(list, 1, 2);
    var listRest = $unpackStarRest$(unpackedList, 1, 2);

    // Suffixes are extracted in reverse target order.
    assertEquals("last", $unpackStarSuffix$(unpackedList, listRest, 2, 1));
    assertEquals("penultimate", $unpackStarSuffix$(unpackedList, listRest, 2, 0));
  }

  @Test
  public void unpackStarRestStagesIteratorValuesAndSuffixExtractionRemovesThem() {
    var unpacked = $unpackStar$("abcdef", 1, 2);

    assertEquals("a", $unpackStarGet$(unpacked, 0, 3));

    var rest = (PyList<?>) $unpackStarRest$(unpacked, 1, 2);
    assertArrayEquals(
        new Object[]{"b", "c", "d", "e", "f"},
        rest.toArray());

    assertEquals("f", $unpackStarSuffix$(unpacked, rest, 2, 1));
    assertEquals("e", $unpackStarSuffix$(unpacked, rest, 2, 0));

    assertArrayEquals(
        new Object[]{"b", "c", "d"},
        rest.toArray());
  }

  @Test
  public void unpackStarRestReportsTooFewSuffixValuesFromAnIterator() {
    var unpacked = $unpackStar$("ab", 1, 2);

    assertEquals("a", $unpackStarGet$(unpacked, 0, 3));

    var error = assertThrows(
        PyValueError.class, () -> $unpackStarRest$(unpacked, 1, 2));
    assertEquals(
        "not enough values to unpack (expected at least 3, got 2)",
        error.getMessage());
  }
}