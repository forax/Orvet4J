package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyDictView;
import com.github.forax.orvet.rt.PyIterator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyType;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;

import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$iterator$;
import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$reversedIterator$;
import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$unpackIterator$;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class IteratorIntrinsicTest {
  private static PyList<Object> pyList(Object... elements) {
    return new PyList<>(elements);
  }

  private static PyTuple tuple(Object... elements) {
    return TupleIntrinsics.fromArray(elements);
  }

  @Test
  public void unpackIteratorAndIteratorAgreeOnWhatIsIterable() {
    // unpackIterator re-lists the iterable classes of $iterator$: this keeps the two in sync.
    // A foreign Python object is deliberately not covered, its iterability is decided by CPython.
    var iterables = List.of(
        "abc",
        tuple(1L, 2L),
        pyList(1L),
        new PyDict<>(),
        PySet.of(1L, 2L),
        PySet.frozen(1L, 2L),
        PyRange.of(0L, 3L, 1L),
        $iterator$(tuple(1L, 2L)));
    for (var iterable : iterables) {
      assertEquals($iterator$(iterable).getClass(), $unpackIterator$(iterable).getClass());
    }

    var nonIterables = List.of(5L, 2.5, true, PyNone.INSTANCE);
    for (var value : nonIterables) {
      var forError = assertThrows(PyTypeError.class, () -> $iterator$(value));
      assertTrue(forError.getMessage().endsWith(" object is not iterable"));

      var unpackError = assertThrows(PyTypeError.class, () -> $unpackIterator$(value));
      assertTrue(unpackError.getMessage().startsWith("cannot unpack non-iterable "));
    }
  }

  @Test
  public void unpackIteratorOfAnIteratorIsTheIteratorItself() {
    for (var iterator : List.of(
        $iterator$(tuple(1L, 2L)),
        $iterator$("ab"),
        $iterator$(pyList(1L, 2L)),
        $reversedIterator$(tuple(1L, 2L)),
        new PyIterator.EnumerateIterator((PyIterator) $iterator$(tuple(1L, 2L)), 0L),
        new PyIterator.ZipIterator(new PyIterator[]{ (PyIterator) $iterator$("ab"), (PyIterator) $iterator$(tuple(1L, 2L)) }, false))) {
      assertSame(iterator, $unpackIterator$(iterator), iterator.getClass().getSimpleName());
    }
  }

  @Test
  public void unpackIteratorAnswersTheSameValuesAsTheIteratorItself() {
    // a, b = map(int, '12') eventually fetches the values with $next$, as a for loop does
    var iterator = (PyIterator) $unpackIterator$($iterator$(tuple("one", "two")));
    assertEquals("one", IteratorIntrinsics.$next$(iterator));
    assertEquals("two", IteratorIntrinsics.$next$(iterator));
    assertNull(IteratorIntrinsics.$next$(iterator));
  }

  @Test
  public void setIteratorPreservesInsertionOrder() {
    var iterator = $iterator$(PySet.of(3L, 1L, 2L));

    assertEquals(3L, IteratorIntrinsics.$next$(iterator));
    assertEquals(1L, IteratorIntrinsics.$next$(iterator));
    assertEquals(2L, IteratorIntrinsics.$next$(iterator));
    assertNull(IteratorIntrinsics.$next$(iterator));
  }

  @Test
  public void frozenSetIteratorPreservesInsertionOrder() {
    var frozen = PySet.frozen(3L, 1L, 2L);
    var iterator = $iterator$(frozen);

    assertEquals(3L, IteratorIntrinsics.$next$(iterator));
    assertEquals(1L, IteratorIntrinsics.$next$(iterator));
    assertEquals(2L, IteratorIntrinsics.$next$(iterator));
    assertNull(IteratorIntrinsics.$next$(iterator));
  }

  @Test
  public void setIteratorDetectsSizeChanges() {
    var set = PySet.of(1L, 2L);
    var iterator = $iterator$(set);
    assertEquals(1L, IteratorIntrinsics.$next$(iterator));
    set.add(3L);

    var error = assertThrows(PyRuntimeError.class,
        () -> IteratorIntrinsics.$next$(iterator));
    assertEquals("Set changed size during iteration", error.getMessage());
  }

  /// Every concrete iterator of [PyIterator] must have its own case in the `$next$`
  /// dispatcher, so this test exercises each one of them through the central dispatch.
  /// Every source has exactly one element, so each iterator answers one value then null.
  @Test
  public void nextDispatchCoversEveryConcreteIterator() {
    var dict = new PyDict<String, Object>();
    dict.put("first", 1L);

    var iterators = List.of(
        $iterator$("a"),
        $iterator$(tuple(1L)),
        $iterator$(pyList(1L)),
        $iterator$(dict),
        $iterator$(new PyDictView(dict, PyDictView.Kind.KEYS)),
        $iterator$(PySet.of(1L)),
        $iterator$(PyRange.of(0L, 1L, 1L)),
        $iterator$(PyRange.of(BigInteger.ONE.shiftLeft(70),
            BigInteger.ONE.shiftLeft(70).add(BigInteger.ONE), BigInteger.ONE)),
        $reversedIterator$(tuple(1L)),
        $reversedIterator$(pyList(1L)),
        $reversedIterator$("a"),
        $reversedIterator$(dict),
        $reversedIterator$(new PyDictView(dict, PyDictView.Kind.KEYS)),
        $reversedIterator$(PyRange.of(0L, 1L, 1L)),
        new PyIterator.EnumerateIterator((PyIterator) $iterator$(tuple(1L)), 0L),
        new PyIterator.FilterIterator((PyIterator) $iterator$(tuple(1L)), PyNone.INSTANCE),
        new PyIterator.MapIterator(PyType.STR, new PyIterator[]{ (PyIterator) $iterator$(tuple(1L)) }, false),
        new PyIterator.ZipIterator(new PyIterator[]{ (PyIterator) $iterator$(tuple(1L)) }, false));
    for (var iterator : iterators) {
      // each dispatch case answers with a value first, then with the Java null sentinel
      var value = IteratorIntrinsics.$next$(iterator);
      assertNotNull(value, iterator.getClass().getSimpleName() + " produced no first value");
      assertNull(IteratorIntrinsics.$next$(iterator), iterator.getClass().getSimpleName() + " did not report exhaustion");
    }
  }

  @Test
  public void nextRejectsNonIterators() {
    var error = assertThrows(PyTypeError.class, () -> IteratorIntrinsics.$next$(5L));
    assertTrue(error.getMessage().endsWith(" object has no next"));
  }

  @Test
  public void iterOfAnIteratorIsTheIteratorItself() {
    var iterator = (PyIterator) $iterator$(tuple(1L, 2L));
    assertSame(iterator, $iterator$(iterator));
  }

  @Test
  public void pythonNextRaisesStopIterationOnlyAtThePythonFacingBoundary() {
    var iterator = (PyIterator) $iterator$(tuple("a", "b"));
    assertEquals("a", IteratorIntrinsics.___next___(iterator));
    assertEquals("b", IteratorIntrinsics.___next___(iterator));
    assertThrows(PyStopIteration.class, () -> IteratorIntrinsics.___next___(iterator));
    assertThrows(PyStopIteration.class, () -> IteratorIntrinsics.___next___(iterator));
  }

  @Test
  public void pythonIterIsExposedThroughTheMethodMap() {
    var iterator = (PyIterator) $iterator$(tuple(1L));
    assertTrue(IteratorIntrinsics.methodMap().containsKey("__iter__"));
    assertTrue(IteratorIntrinsics.methodMap().containsKey("__next__"));
    assertSame(iterator, IteratorIntrinsics.___iter___(iterator));
  }

  @Test
  public void reversedIteratorUsesADedicatedClassForEachReversibleValue() {
    var dict = new PyDict<String, Object>();
    dict.put("first", 1L);
    var view = new PyDictView(dict, PyDictView.Kind.ITEMS);

    assertSame(PyIterator.ReversedTupleIterator.class, $reversedIterator$(tuple(1L)).getClass());
    assertSame(PyIterator.ReversedListIterator.class, $reversedIterator$(pyList(1L)).getClass());
    assertSame(PyIterator.ReversedStringIterator.class, $reversedIterator$("ab").getClass());
    assertSame(PyIterator.ReversedDictIterator.class, $reversedIterator$(dict).getClass());
    assertSame(PyIterator.ReversedDictViewIterator.class, $reversedIterator$(view).getClass());
  }

  @Test
  public void reversedIteratorSmallRangeUsesADedicatedClassForEachReversibleValue() {
    var smallReversed = $reversedIterator$(PyRange.of(0L, 3L, 1L));
    assertSame(PyIterator.SmallRangeIterator.class, smallReversed.getClass());
    assertEquals(2L, IteratorIntrinsics.$next$(smallReversed));
    assertEquals(1L, IteratorIntrinsics.$next$(smallReversed));
    assertEquals(0L, IteratorIntrinsics.$next$(smallReversed));
    assertNull(IteratorIntrinsics.$next$(smallReversed));
  }

  @Test
  public void reversedIteratorBigRangeUsesADedicatedClassForEachReversibleValue() {
    var bigReversed = $reversedIterator$(PyRange.of(BigInteger.ONE.shiftLeft(70),
        BigInteger.ONE.shiftLeft(70).add(BigInteger.valueOf(3)), BigInteger.ONE));
    assertSame(PyIterator.BigRangeIterator.class, bigReversed.getClass());
    assertEquals(BigInteger.ONE.shiftLeft(70).add(BigInteger.TWO), IteratorIntrinsics.$next$(bigReversed));
    assertEquals(BigInteger.ONE.shiftLeft(70).add(BigInteger.ONE), IteratorIntrinsics.$next$(bigReversed));
    assertEquals(BigInteger.ONE.shiftLeft(70), IteratorIntrinsics.$next$(bigReversed));
    assertNull(IteratorIntrinsics.$next$(bigReversed));
  }

  @Test
  public void reversedIteratorRejectsSetsAndNonReversibleValues() {
    for (var value : List.of(PySet.of(1L, 2L), PySet.frozen(1L), 5L, 2.5, true, PyNone.INSTANCE)) {
      var error = assertThrows(PyTypeError.class, () -> $reversedIterator$(value));
      assertTrue(error.getMessage().endsWith(" object is not reversible"));
    }
  }

  @Test
  public void reversedRangeSupportsNegativeSteps() {
    // a range with a negative step reverses to a range with a positive step
    var negativeStep = $reversedIterator$(PyRange.of(4L, 0L, -1L));
    assertEquals(1L, IteratorIntrinsics.$next$(negativeStep));
    assertEquals(2L, IteratorIntrinsics.$next$(negativeStep));
    assertEquals(3L, IteratorIntrinsics.$next$(negativeStep));
    assertEquals(4L, IteratorIntrinsics.$next$(negativeStep));
    assertNull(IteratorIntrinsics.$next$(negativeStep));
  }

  @Test
  public void reversedRangeSupportsEmptyRange() {
    var empty = $reversedIterator$(PyRange.of(0L, 0L, 1L));
    assertNull(IteratorIntrinsics.$next$(empty));
  }

  @Test
  public void reversedRangeSupportsSingleRange() {
    var single = $reversedIterator$(PyRange.of(7L, 8L, 3L));
    assertEquals(7L, IteratorIntrinsics.$next$(single));
    assertNull(IteratorIntrinsics.$next$(single));
  }

  @Test
  public void reversedRangeHandlesValuesBeyondTheLongLimits() {
    // the reverse of range(Long.MIN_VALUE, Long.MAX_VALUE) starts just below Long.MAX_VALUE
    var start = BigInteger.valueOf(Long.MIN_VALUE);
    var stop = BigInteger.valueOf(Long.MAX_VALUE);
    var reversed = $reversedIterator$(PyRange.of(start, stop, BigInteger.ONE));

    assertEquals(stop.subtract(BigInteger.ONE).longValue(), IteratorIntrinsics.$next$(reversed));
    assertEquals(stop.subtract(BigInteger.TWO).longValue(), IteratorIntrinsics.$next$(reversed));
    assertEquals(stop.subtract(BigInteger.valueOf(3)).longValue(), IteratorIntrinsics.$next$(reversed));
  }

  @Test
  public void reversedViewRaisesTheSameErrorsAsTheForwardView() {
    var dict = new PyDict<String, Object>();
    dict.put("first", 1L);
    var iterator = $reversedIterator$(new PyDictView(dict, PyDictView.Kind.VALUES));

    dict.put("second", 2L);

    var error = assertThrows(PyRuntimeError.class, () -> IteratorIntrinsics.$next$(iterator));
    assertEquals("dictionary changed size during iteration", error.getMessage());
  }

  @Test
  public void zipStrictErrorsAreValueErrors() {
    var iterator = new PyIterator.ZipIterator(
        new PyIterator[] {
            (PyIterator) $iterator$(tuple(1L, 2L)),
            (PyIterator) $iterator$(tuple("a")) },
        /*strict*/ true);

    assertEquals(new PyTuple.PyTuple2(1L, "a"), IteratorIntrinsics.$next$(iterator));

    var error = assertThrows(PyValueError.class, () -> IteratorIntrinsics.$next$(iterator));
    assertEquals("zip() argument 2 is shorter than argument 1", error.getMessage());
  }
}
