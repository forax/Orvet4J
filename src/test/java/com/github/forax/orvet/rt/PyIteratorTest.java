package com.github.forax.orvet.rt;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

public final class PyIteratorTest {

  @Nested
  public final class TupleIteration {

    @Test
    public void tupleIteratorVisitsElementsInOrder() {
      var tuple = new PyTuple.PyTuple3("first", "second", "third");
      var iterator = new PyIterator.TupleIterator(tuple, null);

      assertEquals("first", iterator.next());
      assertEquals("second", iterator.next());
      assertEquals("third", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void tupleIteratorSupportsTheGeneralTupleRepresentation() {
      var tuple = new PyTuple.PyTupleN(new Object[]{1L, 2L, 3L, 4L, 5L});
      var iterator = new PyIterator.TupleIterator(tuple, null);

      for (var expected = 1L; expected <= 5L; expected++) {
        assertEquals(expected, iterator.next());
      }
      assertNull(iterator.next());
    }

    @Test
    public void tupleIteratorDoesNotConfusePythonNoneWithExhaustion() {
      var iterator = new PyIterator.TupleIterator(new PyTuple.PyTuple1(PyNone.INSTANCE), null);

      assertSame(PyNone.INSTANCE, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void tupleIteratorHandlesAnEmptyTuple() {
      var iterator = new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[0]), null);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }

  @Nested
  public final class ListIteration {

    @Test
    public void listIteratorVisitsElementsInOrderAndThenReturnsNull() {
      var iterator = new PyIterator.ListIterator(new PyList<>("first", "second"), null);

      assertEquals("first", iterator.next());
      assertEquals("second", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void listIteratorDoesNotConfusePythonNoneWithExhaustion() {
      var list = new PyList<>(PyNone.INSTANCE);
      var iterator = new PyIterator.ListIterator(list, null);

      assertSame(PyNone.INSTANCE, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void listIteratorObservesChangesToUnvisitedElementsAndAppends() {
      var list = new PyList<>("first", "second");
      var iterator = new PyIterator.ListIterator(list, null);

      assertEquals("first", iterator.next());

      list.set(1, "updated");
      assertEquals("updated", iterator.next());

      assertNull(iterator.next());

      // ListIterator does not become permanently exhausted: it checks the current size
      // every time next() is called.
      list.append("appended");
      assertEquals("appended", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void listIteratorHandlesAnInitiallyEmptyList() {
      var list = new PyList<>();
      var iterator = new PyIterator.ListIterator(list, null);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class StringIteration {

    @Test
    public void stringIteratorVisitsCharactersInOrder() {
      var iterator = new PyIterator.StringIterator("abc", null);

      assertEquals("a", iterator.next());
      assertEquals("b", iterator.next());
      assertEquals("c", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void stringIteratorReturnsUnicodeCodePointsRatherThanUtf16Chars() {
      var iterator = new PyIterator.StringIterator("A\uD83D\uDE00\uD834\uDD1EZ", null);

      assertEquals("A", iterator.next());
      assertEquals("\uD83D\uDE00", iterator.next());
      assertEquals("\uD834\uDD1E", iterator.next());
      assertEquals("Z", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void stringIteratorHandlesAnEmptyString() {
      var iterator = new PyIterator.StringIterator("", null);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class DictionaryIteration {

    @Test
    public void dictIteratorVisitsKeysInInsertionOrder() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      dict.put("third", 3L);
      var iterator = new PyIterator.DictIterator(dict, null);

      assertEquals("first", iterator.next());
      assertEquals("second", iterator.next());
      assertEquals("third", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void dictIteratorDoesNotConfusePythonNoneWithExhaustion() {
      var dict = new PyDict<>();
      dict.put(PyNone.INSTANCE, PyNone.INSTANCE);
      var iterator = new PyIterator.DictIterator(dict, null);

      assertSame(PyNone.INSTANCE, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void dictIteratorSkipsEntriesDeletedBeforeIterationStarts() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("deleted", 2L);
      dict.put("last", 3L);
      dict.remove("deleted");
      var iterator = new PyIterator.DictIterator(dict, null);

      assertEquals("first", iterator.next());
      assertEquals("last", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void dictIteratorAllowsReplacingValues() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      var iterator = new PyIterator.DictIterator(dict, null);

      assertEquals("first", iterator.next());

      // Replacing a value does not change the dictionary's key layout.
      dict.put("second", 20L);

      assertEquals("second", iterator.next());
      assertNull(iterator.next());
      assertEquals(20L, dict.get("second"));
    }

    @Test
    public void dictIteratorHandlesAnEmptyDictionary() {
      var dict = new PyDict<>();
      var iterator = new PyIterator.DictIterator(dict, null);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void dictIteratorFailsWhenTheDictionarySizeChanges() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      var iterator = new PyIterator.DictIterator(dict, null);

      dict.put("second", 2L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary changed size during iteration", error.getMessage());
    }

    @Test
    public void dictIteratorFailsWhenKeysChangeWithoutChangingTheSize() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      var iterator = new PyIterator.DictIterator(dict, null);

      assertEquals("first", iterator.next());

      // A deletion followed by an insertion preserves size but changes the key set.
      dict.remove("second");
      dict.put("replacement", 3L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary keys changed during iteration", error.getMessage());

      // Once iteration has failed, subsequent calls keep failing with the same error.
      var repeatedError = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals(error.getMessage(), repeatedError.getMessage());
    }

    @Test
    public void dictIteratorKeepsThrowingSizeChangeErrorAfterFirstFailure() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      var iterator = new PyIterator.DictIterator(dict, null);

      dict.put("second", 2L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary changed size during iteration", error.getMessage());

      // Restore the original size: the iterator must remain failed.
      dict.remove("second");

      for (var i = 0; i < 3; i++) {
        var repeatedError = assertThrows(PyRuntimeError.class, iterator::next);
        assertEquals(error.getMessage(), repeatedError.getMessage());
      }
    }

    @Test
    public void dictIteratorKeepsThrowingKeyChangeErrorAfterFirstFailure() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      var iterator = new PyIterator.DictIterator(dict, null);

      assertEquals("first", iterator.next());

      // Replace a key without changing the dictionary size.
      dict.remove("second");
      dict.put("replacement", 3L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary keys changed during iteration", error.getMessage());

      // Even a subsequent size change must not replace the original error.
      dict.clear();

      for (var i = 0; i < 3; i++) {
        var repeatedError = assertThrows(PyRuntimeError.class, iterator::next);
        assertEquals(error.getMessage(), repeatedError.getMessage());
      }
    }
  }


  @Nested
  public final class SmallRangeIteration {

    @Test
    public void smallRangeIteratorSupportsPositiveSteps() {
      var range = (PyRange.PyRangeSmall) PyRange.of(1, 8, 2);
      var iterator = new PyIterator.SmallRangeIterator(range, null);

      assertEquals(1L, iterator.next());
      assertEquals(3L, iterator.next());
      assertEquals(5L, iterator.next());
      assertEquals(7L, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void smallRangeIteratorSupportsNegativeSteps() {
      var range = (PyRange.PyRangeSmall) PyRange.of(10, 0, -3);
      var iterator = new PyIterator.SmallRangeIterator( range, null);

      assertEquals(10L, iterator.next());
      assertEquals(7L, iterator.next());
      assertEquals(4L, iterator.next());
      assertEquals(1L, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void smallRangeIteratorHandlesEmptyRanges() {
      var range = (PyRange.PyRangeSmall) PyRange.of(0, 10, -1);
      var iterator = new PyIterator.SmallRangeIterator( range, null);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void smallRangeIteratorHandlesLongBoundaryWithoutOverflowingAfterTheLastElement() {
      var range = (PyRange.PyRangeSmall) PyRange.of(Long.MAX_VALUE, 0, Long.MIN_VALUE);
      var iterator = new PyIterator.SmallRangeIterator( range, null);

      assertEquals(Long.MAX_VALUE, iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class BigRangeIteration {

    @Test
    public void bigRangeIteratorSupportsLargeValuesAndPositiveSteps() {
      var start = BigInteger.ONE.shiftLeft(70);
      var range = (PyRange.PyRangeBig) PyRange.of(start, start.add(BigInteger.valueOf(7)), BigInteger.valueOf(3));
      var iterator = new PyIterator.BigRangeIterator(range, null);

      assertEquals(start, iterator.next());
      assertEquals(start.add(BigInteger.valueOf(3)), iterator.next());
      assertEquals(start.add(BigInteger.valueOf(6)), iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void bigRangeIteratorNormalizesValuesThatFitInALong() {
      var start = BigInteger.valueOf(Long.MAX_VALUE);
      var range = (PyRange.PyRangeBig) PyRange.of(start, start.add(BigInteger.TWO), BigInteger.ONE);
      var iterator = new PyIterator.BigRangeIterator( range, null);

      assertEquals(Long.MAX_VALUE, iterator.next());
      assertEquals(BigInteger.ONE.shiftLeft(63), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void bigRangeIteratorSupportsNegativeSteps() {
      var start = BigInteger.ONE.shiftLeft(70);
      var range = (PyRange.PyRangeBig) PyRange.of(start, start.subtract(BigInteger.valueOf(5)), BigInteger.valueOf(-2));
      var iterator = new PyIterator.BigRangeIterator(range, null);

      assertEquals(start, iterator.next());
      assertEquals(start.subtract(BigInteger.TWO), iterator.next());
      assertEquals(start.subtract(BigInteger.valueOf(4)), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void bigRangeIteratorHandlesAnEmptyRange() {
      var start = BigInteger.ONE.shiftLeft(70);
      var range = (PyRange.PyRangeBig) PyRange.of(start, BigInteger.ZERO, BigInteger.ONE);
      var iterator = new PyIterator.BigRangeIterator( range, null);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class EnumerateIteration {

    private PyIterator iteratorOf(Object... elements) {
      return new PyIterator.TupleIterator(new PyTuple.PyTupleN(elements), null);
    }

    @Test
    public void enumerateIteratorEmitsIndexValuePairsFromTheRequestedStart() {
      var iterator = new PyIterator.EnumerateIterator(iteratorOf("a", "b", "c"), 5L);

      assertEquals(new PyTuple.PyTuple2(5L, "a"), iterator.next());
      assertEquals(new PyTuple.PyTuple2(6L, "b"), iterator.next());
      assertEquals(new PyTuple.PyTuple2(7L, "c"), iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void enumerateIteratorDoesNotConfusePythonNoneWithExhaustion() {
      var iterator = new PyIterator.EnumerateIterator(iteratorOf(PyNone.INSTANCE), 0L);

      assertEquals(new PyTuple.PyTuple2(0L, PyNone.INSTANCE), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void enumerateIteratorHandlesAnEmptyInput() {
      var iterator = new PyIterator.EnumerateIterator(iteratorOf(), 3L);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void enumerateIteratorPromotesTheCounterToABigIntegerOnOverflow() {
      var iterator = new PyIterator.EnumerateIterator(iteratorOf("first", "second"), Long.MAX_VALUE);

      assertEquals(new PyTuple.PyTuple2(Long.MAX_VALUE, "first"), iterator.next());
      assertEquals(new PyTuple.PyTuple2(BigInteger.ONE.shiftLeft(63), "second"), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void enumerateIteratorContinuesABigIntegerCounter() {
      var start = BigInteger.ONE.shiftLeft(70);
      var iterator = new PyIterator.EnumerateIterator(iteratorOf("a", "b"), start);

      assertEquals(new PyTuple.PyTuple2(start, "a"), iterator.next());
      assertEquals(new PyTuple.PyTuple2(start.add(BigInteger.ONE), "b"), iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class FilterIteration {

    private static PyFunction function(String source, String name) {
      var context = new ModuleContext();
      Engine.run(context, source);
      return (PyFunction) context.getGlobal(name);
    }

    @Test
    public void filterIteratorKeepsTheValuesThePredicateIsTruthyAbout() {
      var predicate = function("def gt_two(x):\n  return x > 2", "gt_two");
      var iterator = new PyIterator.FilterIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L, 3L, 4L}), null), predicate);

      assertEquals(3L, iterator.next());
      assertEquals(4L, iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void filterIteratorWithPythonNoneTestsTheValueItself() {
      var iterator = new PyIterator.FilterIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{0L, "", "x", PyNone.INSTANCE}), null), PyNone.INSTANCE);

      assertEquals("x", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void filterIteratorHandlesAnInputWhereEverythingIsFilteredOut() {
      var predicate = function("def always_false(x):\n  return False", "always_false");
      var iterator = new PyIterator.FilterIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L}), null), predicate);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void filterIteratorHandlesAnEmptyInput() {
      var predicate = function("def truthy(x):\n  return True", "truthy");
      var iterator = new PyIterator.FilterIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[0]), null), predicate);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void filterIteratorDoesNotConfusePythonNoneWithExhaustion() {
      var iterator = new PyIterator.FilterIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTuple1(PyNone.INSTANCE), null), PyNone.INSTANCE);

      assertNull(iterator.next());  // None is falsy, so it is filtered out
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class MapIteration {

    private static PyFunction function(String source, String name) {
      var context = new ModuleContext();
      Engine.run(context, source);
      return (PyFunction) context.getGlobal(name);
    }

    @Test
    public void mapIteratorAppliesTheFunctionToOneIterable() {
      var function = function("def double(x):\n  return x * 2", "double");
      var iterator = new PyIterator.MapIterator(
          function, new PyIterator[]{ new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L, 3L}), null) }, false);

      assertEquals(2L, iterator.next());
      assertEquals(4L, iterator.next());
      assertEquals(6L, iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void mapIteratorPassesOneValuePerIterableAsPositionalArguments() {
      var function = function("def add(a, b):\n  return a + b", "add");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L, 3L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L, 20L, 30L}), null) }, false);

      assertEquals(11L, iterator.next());
      assertEquals(22L, iterator.next());
      assertEquals(33L, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void mapIteratorStopsAtTheShortestIterable() {
      var function = function("def add(a, b):\n  return a + b", "add");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L, 3L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L}), null) }, false);

      assertEquals(11L, iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void mapIteratorDoesNotCallTheFunctionWhenASourceIsExhausted() {
      var function = function("""
          def add_or_fail(a, b):
              if a == 2:
                  raise ValueError("called after exhaustion")
              return a + b
          """, "add_or_fail");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L}), null) }, false);

      assertEquals(11L, iterator.next());
      // the second source is exhausted: the function must not be called (a == 2 would raise)
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void mapIteratorHandlesAnEmptyInput() {
      var function = function("def identity(x):\n  return x", "identity");
      var iterator = new PyIterator.MapIterator(
          function, new PyIterator[]{ new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[0]), null) }, false);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void mapIteratorInStrictModeStopsCleanlyOnEqualLengths() {
      var function = function("def add(a, b):\n  return a + b", "add");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L, 20L}), null) }, true);

      assertEquals(11L, iterator.next());
      assertEquals(22L, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void mapIteratorInStrictModeReportsALaterArgumentShorter() {
      var function = function("def add(a, b):\n  return a + b", "add");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L, 3L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L, 20L}), null) }, true);

      assertEquals(11L, iterator.next());
      assertEquals(22L, iterator.next());

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("map() argument 2 is shorter than argument 1", error.getMessage());
    }

    @Test
    public void mapIteratorInStrictModeReportsTheFirstArgumentShorter() {
      var function = function("def add(a, b):\n  return a + b", "add");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L, 20L, 30L}), null) }, true);

      assertEquals(11L, iterator.next());
      assertEquals(22L, iterator.next());

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("map() argument 2 is longer than argument 1", error.getMessage());
    }

    @Test
    public void mapIteratorInStrictModeReportsEveryLongerArgumentWithARange() {
      var function = function("def add3(a, b, c):\n  return a + b", "add3");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L, 20L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{100L}), null) }, true);

      assertEquals(11L, iterator.next());

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("map() argument 3 is shorter than arguments 1-2", error.getMessage());
    }

    @Test
    public void mapIteratorInStrictModeDoesNotCheckLargerIndexes() {
      // the strict check stops at the first longer argument, like CPython
      var function = function("def add3(a, b, c):\n  return a + b", "add3");
      var iterator = new PyIterator.MapIterator(function, new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{10L, 20L}), null),
          new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{100L, 200L}), null) }, true);

      assertEquals(11L, iterator.next());

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("map() argument 2 is longer than argument 1", error.getMessage());
    }

    @Test
    public void mapIteratorInStrictModeWithOneIterableNeverFails() {
      // with a single iterable nothing can be longer or shorter: strict mode must not raise
      var function = function("def double(x):\n  return x * 2", "double");
      var iterator = new PyIterator.MapIterator(
          function, new PyIterator[]{ new PyIterator.TupleIterator(new PyTuple.PyTupleN(new Object[]{1L, 2L}), null) }, true);

      assertEquals(2L, iterator.next());
      assertEquals(4L, iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class ZipIteration {

    private static PyIterator iteratorOf(Object... elements) {
      return new PyIterator.TupleIterator(new PyTuple.PyTupleN(elements), null);
    }

    @Test
    public void zipIteratorEmitsOneTuplePerStep() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L, 2L), iteratorOf("a", "b") }, false);

      assertEquals(new PyTuple.PyTuple2(1L, "a"), iterator.next());
      assertEquals(new PyTuple.PyTuple2(2L, "b"), iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void zipIteratorStopsAtTheShortestIterable() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L, 2L, 3L), iteratorOf("a") }, false);

      assertEquals(new PyTuple.PyTuple2(1L, "a"), iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void zipIteratorWithoutIterableIsImmediatelyExhausted() {
      var iterator = new PyIterator.ZipIterator(new PyIterator[0], false);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void zipIteratorWithOneIterableProducesOneElementTuples() {
      var iterator = new PyIterator.ZipIterator(new PyIterator[]{ iteratorOf(1L, 2L) }, false);

      assertEquals(new PyTuple.PyTuple1(1L), iterator.next());
      assertEquals(new PyTuple.PyTuple1(2L), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void zipIteratorDoesNotConfusePythonNoneWithExhaustion() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(PyNone.INSTANCE) }, false);

      assertEquals(new PyTuple.PyTuple1(PyNone.INSTANCE), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void zipIteratorInStrictModeStopsCleanlyOnEqualLengths() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L, 2L), iteratorOf("a", "b") }, true);

      assertEquals(new PyTuple.PyTuple2(1L, "a"), iterator.next());
      assertEquals(new PyTuple.PyTuple2(2L, "b"), iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void zipIteratorInStrictModeReportsALaterArgumentShorter() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L, 2L, 3L), iteratorOf("a", "b") }, true);

      iterator.next();
      iterator.next();

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("zip() argument 2 is shorter than argument 1", error.getMessage());
    }

    @Test
    public void zipIteratorInStrictModeReportsTheFirstArgumentShorter() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L, 2L), iteratorOf("a", "b", "c") }, true);

      iterator.next();
      iterator.next();

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("zip() argument 2 is longer than argument 1", error.getMessage());
    }

    @Test
    public void zipIteratorInStrictModeReportsEveryLongerArgumentWithARange() {
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L, 2L), iteratorOf("a", "b"), iteratorOf(true) }, true);

      assertEquals(new PyTuple.PyTuple3(1L, "a", true), iterator.next());

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("zip() argument 3 is shorter than arguments 1-2", error.getMessage());
    }

    @Test
    public void zipIteratorInStrictModeDoesNotCheckLargerIndexes() {
      // the strict check stops at the first longer argument, like CPython
      var iterator = new PyIterator.ZipIterator(
          new PyIterator[]{ iteratorOf(1L), iteratorOf("a", "b"), iteratorOf(true, true) }, true);

      assertEquals(new PyTuple.PyTuple3(1L, "a", true), iterator.next());

      var error = assertThrows(PyValueError.class, iterator::next);
      assertEquals("zip() argument 2 is longer than argument 1", error.getMessage());
    }
  }


  @Nested
  public final class ReversedTupleIteration {

    @Test
    public void reversedTupleIteratorVisitsElementsFromLastToFirst() {
      var iterator = new PyIterator.ReversedTupleIterator(
          new PyTuple.PyTuple3("first", "second", "third"));

      assertEquals("third", iterator.next());
      assertEquals("second", iterator.next());
      assertEquals("first", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedTupleIteratorHandlesASingleElementTuple() {
      var iterator = new PyIterator.ReversedTupleIterator(new PyTuple.PyTuple1(42L));

      assertEquals(42L, iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedTupleIteratorHandlesAnEmptyTuple() {
      var iterator = new PyIterator.ReversedTupleIterator(new PyTuple.PyTupleN(new Object[0]));

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class ReversedListIteration {

    @Test
    public void reversedListIteratorVisitsElementsFromLastToFirst() {
      var iterator = new PyIterator.ReversedListIterator(new PyList<>("first", "second", "third"));

      assertEquals("third", iterator.next());
      assertEquals("second", iterator.next());
      assertEquals("first", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedListIteratorDoesNotVisitAppendedElements() {
      var list = new PyList<>("first", "second");
      var iterator = new PyIterator.ReversedListIterator(list);

      assertEquals("second", iterator.next());

      list.append("appended");

      assertEquals("first", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedListIteratorSuspendsWhenTheListShrinksAndResumesWhenItGrowsBack() {
      var list = new PyList<>("first", "second", "third");
      var iterator = new PyIterator.ReversedListIterator(list);

      assertEquals("third", iterator.next());

      // the list shrinks below the next index: iteration suspends instead of failing
      list.remove(1);
      list.remove(1);  // now ["first"]

      assertNull(iterator.next());

      // the list grows back: iteration resumes at the next index
      list.append("appended");

      assertEquals("appended", iterator.next());
      assertEquals("first", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedListIteratorHandlesAnInitiallyEmptyList() {
      var iterator = new PyIterator.ReversedListIterator(new PyList<>());

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class ReversedStringIteration {

    @Test
    public void reversedStringIteratorVisitsCharactersFromLastToFirst() {
      var iterator = new PyIterator.ReversedStringIterator("abc");

      assertEquals("c", iterator.next());
      assertEquals("b", iterator.next());
      assertEquals("a", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedStringIteratorPreservesSurrogatePairs() {
      var iterator = new PyIterator.ReversedStringIterator("A\uD83D\uDE00Z");

      assertEquals("Z", iterator.next());
      assertEquals("\uD83D\uDE00", iterator.next());
      assertEquals("A", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedStringIteratorHandlesMixedBmpAndNonBmpText() {
      var iterator = new PyIterator.ReversedStringIterator("a\uD834\uDD1Eb");

      assertEquals("b", iterator.next());
      assertEquals("\uD834\uDD1E", iterator.next());
      assertEquals("a", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedStringIteratorHandlesAnEmptyString() {
      var iterator = new PyIterator.ReversedStringIterator("");

      assertNull(iterator.next());
      assertNull(iterator.next());
    }
  }


  @Nested
  public final class ReversedDictionaryIteration {

    @Test
    public void reversedDictIteratorVisitsKeysInReverseInsertionOrder() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      dict.put("third", 3L);
      var iterator = new PyIterator.ReversedDictIterator(dict);

      assertEquals("third", iterator.next());
      assertEquals("second", iterator.next());
      assertEquals("first", iterator.next());
      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedDictIteratorSkipsDeletedEntries() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("deleted", 2L);
      dict.put("last", 3L);
      dict.remove("deleted");
      var iterator = new PyIterator.ReversedDictIterator(dict);

      assertEquals("last", iterator.next());
      assertEquals("first", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedDictIteratorAllowsReplacingValues() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      var iterator = new PyIterator.ReversedDictIterator(dict);

      assertEquals("second", iterator.next());

      // Replacing a value does not change the dictionary's key layout.
      dict.put("second", 20L);

      assertEquals("first", iterator.next());
      assertNull(iterator.next());
      assertEquals(20L, dict.get("second"));
    }

    @Test
    public void reversedDictIteratorHandlesAnEmptyDictionary() {
      var dict = new PyDict<>();
      var iterator = new PyIterator.ReversedDictIterator(dict);

      assertNull(iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedDictIteratorFailsWhenTheDictionarySizeChanges() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      var iterator = new PyIterator.ReversedDictIterator(dict);

      dict.put("second", 2L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary changed size during iteration", error.getMessage());
    }

    @Test
    public void reversedDictIteratorFailsWhenKeysChangeWithoutChangingTheSize() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      var iterator = new PyIterator.ReversedDictIterator(dict);

      assertEquals("second", iterator.next());

      // A deletion followed by an insertion preserves size but changes the key set.
      dict.remove("first");
      dict.put("replacement", 3L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary keys changed during iteration", error.getMessage());

      // Once iteration has failed, subsequent calls keep failing with the same error.
      var repeatedError = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals(error.getMessage(), repeatedError.getMessage());
    }
  }


  @Nested
  public final class ReversedDictViewIteration {

    private static PyDict<String, Object> dict() {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("second", 2L);
      dict.put("third", 3L);
      return dict;
    }

    @Test
    public void reversedKeysViewVisitsKeysInReverseInsertionOrder() {
      var iterator = new PyIterator.ReversedDictViewIterator(dict(), PyDictView.Kind.KEYS);

      assertEquals("third", iterator.next());
      assertEquals("second", iterator.next());
      assertEquals("first", iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedValuesViewVisitsValuesInReverseInsertionOrder() {
      var iterator = new PyIterator.ReversedDictViewIterator(dict(), PyDictView.Kind.VALUES);

      assertEquals(3L, iterator.next());
      assertEquals(2L, iterator.next());
      assertEquals(1L, iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedItemsViewVisitsPairsInReverseInsertionOrder() {
      var iterator = new PyIterator.ReversedDictViewIterator(dict(), PyDictView.Kind.ITEMS);

      assertEquals(new PyTuple.PyTuple2("third", 3L), iterator.next());
      assertEquals(new PyTuple.PyTuple2("second", 2L), iterator.next());
      assertEquals(new PyTuple.PyTuple2("first", 1L), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedViewIteratorSkipsDeletedEntriesAndObservesValueReplacement() {
      var dict = dict();
      dict.remove("second");
      var iterator = new PyIterator.ReversedDictViewIterator(dict, PyDictView.Kind.ITEMS);

      assertEquals(new PyTuple.PyTuple2("third", 3L), iterator.next());

      dict.put("first", 10L);  // value replacement is allowed

      assertEquals(new PyTuple.PyTuple2("first", 10L), iterator.next());
      assertNull(iterator.next());
    }

    @Test
    public void reversedViewIteratorFailsWhenTheDictionarySizeChanges() {
      var dict = dict();
      var iterator = new PyIterator.ReversedDictViewIterator(dict, PyDictView.Kind.KEYS);

      dict.put("fourth", 4L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary changed size during iteration", error.getMessage());
    }

    @Test
    public void reversedViewIteratorFailsWhenKeysChangeWithoutChangingTheSize() {
      var dict = dict();
      var iterator = new PyIterator.ReversedDictViewIterator(dict, PyDictView.Kind.KEYS);

      assertEquals("third", iterator.next());

      dict.remove("first");
      dict.put("replacement", 4L);

      var error = assertThrows(PyRuntimeError.class, iterator::next);
      assertEquals("dictionary keys changed during iteration", error.getMessage());
    }
  }


  @Nested
  public final class ThreadOwnership {
    private static final String NOT_OWNER = "iterator is not owned by the current thread";

    /// Runs `action` on a fresh thread and rethrows its failure in the test thread.
    private static void inAnotherThread(Runnable action) throws InterruptedException {
      var failure = new AtomicReference<Throwable>();
      var thread = Thread.ofVirtual().start(() -> {
        try {
          action.run();
        } catch (Throwable t) {
          failure.set(t);
        }
      });
      thread.join();
      var thrown = failure.get();
      if (thrown instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      if (thrown instanceof Error error) {
        throw error;
      }
      if (thrown != null) {
        throw new AssertionError(thrown);
      }
    }

    /// Asserts that calling [IteratorIntrinsics#$next$] from any thread but the owner of the
    /// iterator raises the ownership error; called twice, because the failure must be consistent.
    private static void assertNextFromAnotherThreadFails(PyIterator iterator) throws InterruptedException {
      var failure = new AtomicReference<Throwable>();
      var thread = Thread.ofVirtual().start(() -> {
        try {
          IteratorIntrinsics.$next$(iterator);
        } catch (Throwable t) {
          failure.set(t);
        }
      });
      thread.join();
      var thrown = failure.get();
      assertInstanceOf(PyRuntimeError.class, thrown);
      assertEquals(NOT_OWNER, thrown.getMessage());
    }

    private static PyDict<String, Object> dictOf(String key) {
      var dict = new PyDict<String, Object>();
      dict.put(key, 1L);
      return dict;
    }


    @Test
    public void anIteratorCreatedByAThreadIsConsumableByThatThread() throws InterruptedException {
      var holder = new Object[1];
      inAnotherThread(() -> {
        var iterator = new PyIterator.TupleIterator(new PyTuple.PyTuple1("value"), Thread.currentThread());
        holder[0] = iterator.next();
        holder[0] = iterator.next();  // overwrites with the exhaustion sentinel
      });
      assertNull(holder[0], "the owner thread consumes its own iterator until exhaustion");
    }

    @Test
    public void anOwnedIteratorRejectsAnotherThreadConsistently() throws InterruptedException {
      var iterator = new PyIterator.TupleIterator(new PyTuple.PyTuple1("value"), Thread.currentThread());
      assertEquals("value", iterator.next());  // the owner consumes it

      assertNextFromAnotherThreadFails(iterator);
      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void anExhaustedIteratorStillChecksOwnership() throws InterruptedException {
      var iterator = new PyIterator.TupleIterator(new PyTuple.PyTuple1("value"), Thread.currentThread());
      assertEquals("value", iterator.next());
      assertNull(iterator.next());  // exhausted

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void anOwnerlessIteratorIsConsumableFromAnyThread() throws InterruptedException {
      var iterator = new PyIterator.TupleIterator(new PyTuple.PyTuple1("value"), null);
      var holder = new Object[1];
      inAnotherThread(() -> holder[0] = iterator.next());
      assertEquals("value", holder[0]);
    }

    @Test
    public void tupleIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.TupleIterator(new PyTuple.PyTuple1("value"), Thread.currentThread());
      assertEquals("value", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void listIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.ListIterator(new PyList<>("value"), Thread.currentThread());
      assertEquals("value", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void setIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.SetIterator(PySet.of("value"), Thread.currentThread());
      assertEquals("value", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void stringIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.StringIterator("value", Thread.currentThread());
      assertEquals("v", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void dictIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.DictIterator(dictOf("key"), Thread.currentThread());
      assertEquals("key", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void dictViewIteratorOwnership() throws InterruptedException {
      var view = new PyDictView(dictOf("key"), PyDictView.Kind.KEYS);
      var iterator = new PyIterator.DictViewIterator(view.dict(), view.kind(), Thread.currentThread());
      assertEquals("key", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void smallRangeIteratorOwnership() throws InterruptedException {
      var range = (PyRange.PyRangeSmall) PyRange.of(0, 1, 1);
      var iterator = new PyIterator.SmallRangeIterator(range, Thread.currentThread());
      assertEquals(0L, iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void bigRangeIteratorOwnership() throws InterruptedException {
      var start = BigInteger.ONE.shiftLeft(70);
      var range = (PyRange.PyRangeBig) PyRange.of(start, start.add(BigInteger.ONE), BigInteger.ONE);
      var iterator = new PyIterator.BigRangeIterator(range, Thread.currentThread());
      assertEquals(start, iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void enumerateIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.EnumerateIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTuple1("value"), null), 0L);
      assertEquals(new PyTuple.PyTuple2(0L, "value"), iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void filterIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.FilterIterator(
          new PyIterator.TupleIterator(new PyTuple.PyTuple1(1L), null), PyNone.INSTANCE);
      assertEquals(1L, iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void mapIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.MapIterator(PyType.STR,
          new PyIterator[]{ new PyIterator.TupleIterator(new PyTuple.PyTuple1(1L), null) }, false);
      assertEquals("1", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void zipIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.ZipIterator(new PyIterator[]{
          new PyIterator.TupleIterator(new PyTuple.PyTuple1(1L), null),
          new PyIterator.TupleIterator(new PyTuple.PyTuple1("a"), null) }, false);
      assertEquals(new PyTuple.PyTuple2(1L, "a"), iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void reversedTupleIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.ReversedTupleIterator(
          new PyTuple.PyTuple2("first", "last"));
      assertEquals("last", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void reversedListIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.ReversedListIterator(new PyList<>("first", "last"));
      assertEquals("last", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void reversedStringIteratorOwnership() throws InterruptedException {
      var iterator = new PyIterator.ReversedStringIterator("ab");
      assertEquals("b", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void reversedDictIteratorOwnership() throws InterruptedException {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("last", 2L);
      var iterator = new PyIterator.ReversedDictIterator(dict);
      assertEquals("last", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }

    @Test
    public void reversedDictViewIteratorOwnership() throws InterruptedException {
      var dict = new PyDict<String, Object>();
      dict.put("first", 1L);
      dict.put("last", 2L);
      var iterator = new PyIterator.ReversedDictViewIterator(dict, PyDictView.Kind.KEYS);
      assertEquals("last", iterator.next());

      assertNextFromAnotherThreadFails(iterator);
    }
  }
}
