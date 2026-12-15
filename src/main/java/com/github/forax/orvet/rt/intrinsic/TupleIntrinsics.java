package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PySlice;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyTuple.PyTuple1;
import com.github.forax.orvet.rt.PyTuple.PyTuple2;
import com.github.forax.orvet.rt.PyTuple.PyTuple3;
import com.github.forax.orvet.rt.PyTuple.PyTuple4;
import com.github.forax.orvet.rt.PyTuple.PyTupleN;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PyIndexError;
import com.github.forax.orvet.rt.error.PyValueError;

import java.util.Arrays;
import java.util.Map;

/// Python tuple operations for every tuple shape.
public final class TupleIntrinsics {
  private TupleIntrinsics() {
    throw new AssertionError();
  }

  private static final PyTuple TUPLE_EMPTY = new PyTupleN(new Object[0]);

  // -- construction (not intrinsics)

  /// Returns the canonical empty tuple.
  public static PyTuple empty() {
    return TUPLE_EMPTY;
  }

  /// Builds a tuple in its canonical shape: arity 1-4 use a fixed record, 0 and 5+ use PyTupleN.
  /// The array is not retained.
  public static PyTuple fromArray(Object... items) {
    return switch (items.length) {
      case 0 -> TUPLE_EMPTY;
      case 1 -> new PyTuple1(items[0]);
      case 2 -> new PyTuple2(items[0], items[1]);
      case 3 -> new PyTuple3(items[0], items[1], items[2]);
      case 4 -> new PyTuple4(items[0], items[1], items[2], items[3]);
      default -> new PyTupleN(items);  // copies its input
    };
  }

  /// Tuple extracted from `items[start..]`.
  public static PyTuple fromArrayRange(Object[] items, int start) {
    return switch (items.length - start) {
      case 0 -> TUPLE_EMPTY;
      case 1 -> new PyTuple1(items[start]);
      case 2 -> new PyTuple2(items[start], items[start + 1]);
      case 3 -> new PyTuple3(items[start], items[start + 1], items[start + 2]);
      case 4 -> new PyTuple4(items[start], items[start + 1], items[start + 2], items[start + 3]);
      default -> new PyTupleN(start == 0 ? items : Arrays.copyOfRange(items, start, items.length));
    };
  }


  // -- len(t), t[i]

  /// Python `len(tuple)`.
  @Intrinsic
  public static long $size$(PyTuple tuple) {
    switch (tuple) {
      case PyTuple1 _ -> { return 1L; }
      case PyTuple2 _ -> { return 2L; }
      case PyTuple3 _ -> { return 3L; }
      case PyTuple4 _ -> { return 4L; }
      case PyTupleN t -> { return t.itemCount(); }
    }
  }

  /// Python `tuple[index]` for an index that is already a `long`: negative indexes count from the end.
  /// Converting an arbitrary Python object (bool, BigInteger, slice) to an index is the job of the
  /// generic `getItem` intrinsic.
  @Intrinsic
  public static Object $get$(PyTuple tuple, long index) {
    switch (tuple) {
      case PyTuple1 t -> {
        checkedIndex(index, 1);
        return t.item0();
      }
      case PyTuple2 t -> {
        var i = checkedIndex(index, 2);
        return i == 0 ? t.item0() : t.item1();
      }
      case PyTuple3 t -> {
        var i = checkedIndex(index, 3);
        return i == 0 ? t.item0() : i == 1 ? t.item1() : t.item2();
      }
      case PyTuple4 t -> {
        var i = checkedIndex(index, 4);
        return i == 0 ? t.item0() : i == 1 ? t.item1() : i == 2 ? t.item2() : t.item3();
      }
      case PyTupleN t -> {
        var i = checkedIndex(index, t.itemCount());
        return t.itemAt(i);
      }
    }
  }


  // -- a + b, t * n

  /// Python `left + right` for two tuples (the type check for other operands belongs to `add`).
  @Intrinsic
  public static PyTuple $concat$(PyTuple left, PyTuple right) {
    var leftSize = $size$(left);
    var rightSize = $size$(right);
    if (rightSize == 0) {
      return left;
    }
    if (leftSize == 0) {
      return right;
    }
    var total = leftSize + rightSize;  // both fit in an int, so no long overflow
    if (total > Integer.MAX_VALUE) {
      throw tooLarge();
    }
    var items = new Object[(int) total];
    copyInto(left, items, 0);
    copyInto(right, items, (int) leftSize);
    return fromArray(items);
  }

  /// Python `tuple * count` (also `count * tuple`) for a count that is already a `long`.
  @Intrinsic
  public static PyTuple $repeat$(PyTuple tuple, long count) {
    var size = $size$(tuple);
    if (count <= 0 || size == 0) {
      return TUPLE_EMPTY;
    }
    if (count == 1) {
      return tuple;
    }
    if (size > Integer.MAX_VALUE / count) {
      throw tooLarge();
    }
    var n = (int) size;
    var c = (int) count;
    var items = new Object[n * c];
    copyInto(tuple, items, 0);
    for (var k = 1; k < c; k++) {
      System.arraycopy(items, 0, items, k * n, n);
    }
    return fromArray(items);
  }


  @Intrinsic
  public static boolean $in$(PyTuple tuple, Object item) {
    switch (tuple) {
      case PyTuple1 t -> {
        return ComparisonIntrinsics.$sameOrEq$(t.item0(), item);
      }
      case PyTuple2 t -> {
        return ComparisonIntrinsics.$sameOrEq$(t.item0(), item) ||
            ComparisonIntrinsics.$sameOrEq$(t.item1(), item);
      }
      case PyTuple3 t -> {
        return ComparisonIntrinsics.$sameOrEq$(t.item0(), item) ||
            ComparisonIntrinsics.$sameOrEq$(t.item1(), item) ||
            ComparisonIntrinsics.$sameOrEq$(t.item2(), item);
      }
      case PyTuple4 t -> {
        return ComparisonIntrinsics.$sameOrEq$(t.item0(), item) ||
            ComparisonIntrinsics.$sameOrEq$(t.item1(), item) ||
            ComparisonIntrinsics.$sameOrEq$(t.item2(), item) ||
            ComparisonIntrinsics.$sameOrEq$(t.item3(), item);
      }
      case PyTupleN t -> {
        return tupleNContains(t, item);
      }
    }
  }

  // -- tuple.count(value), tuple.index(value, start=0, stop=sys.maxsize)

  public static long count(PyTuple tuple, Object value) {
    return switch (tuple) {
      case PyTuple1 t -> ComparisonIntrinsics.$sameOrEq$(t.item0(), value) ? 1L : 0L;
      case PyTuple2 t ->
          (ComparisonIntrinsics.$sameOrEq$(t.item0(), value) ? 1L : 0L) +
          (ComparisonIntrinsics.$sameOrEq$(t.item1(), value) ? 1L : 0L);
      case PyTuple3 t ->
          (ComparisonIntrinsics.$sameOrEq$(t.item0(), value) ? 1L : 0L) +
          (ComparisonIntrinsics.$sameOrEq$(t.item1(), value) ? 1L : 0L) +
          (ComparisonIntrinsics.$sameOrEq$(t.item2(), value) ? 1L : 0L);
      case PyTuple4 t ->
          (ComparisonIntrinsics.$sameOrEq$(t.item0(), value) ? 1L : 0L) +
          (ComparisonIntrinsics.$sameOrEq$(t.item1(), value) ? 1L : 0L) +
          (ComparisonIntrinsics.$sameOrEq$(t.item2(), value) ? 1L : 0L) +
          (ComparisonIntrinsics.$sameOrEq$(t.item3(), value) ? 1L : 0L);
      case PyTupleN t -> tupleNCount(t, value);
    };
  }

  public static long index(PyTuple tuple, Object value, long start, long stop) {
    return switch (tuple) {
      case PyTuple1 t -> {
        var from = normalizeStart(start, 1);
        var to = normalizeStop(stop, 1);
        if (from <= 0 && 0 < to && ComparisonIntrinsics.$sameOrEq$(t.item0(), value)) {
          yield 0L;
        }
        throw tupleIndexNotFound();
      }
      case PyTuple2 t -> {
        var from = normalizeStart(start, 2);
        var to = normalizeStop(stop, 2);
        if (from <= 0 && 0 < to && ComparisonIntrinsics.$sameOrEq$(t.item0(), value)) {
          yield 0L;
        }
        if (from <= 1 && 1 < to && ComparisonIntrinsics.$sameOrEq$(t.item1(), value)) {
          yield 1L;
        }
        throw tupleIndexNotFound();
      }
      case PyTuple3 t -> {
        var from = normalizeStart(start, 3);
        var to = normalizeStop(stop, 3);
        if (from <= 0 && 0 < to && ComparisonIntrinsics.$sameOrEq$(t.item0(), value)) {
          yield 0L;
        }
        if (from <= 1 && 1 < to && ComparisonIntrinsics.$sameOrEq$(t.item1(), value)) {
          yield 1L;
        }
        if (from <= 2 && 2 < to && ComparisonIntrinsics.$sameOrEq$(t.item2(), value)) {
          yield 2L;
        }
        throw tupleIndexNotFound();
      }
      case PyTuple4 t -> {
        var from = normalizeStart(start, 4);
        var to = normalizeStop(stop, 4);
        if (from <= 0 && 0 < to && ComparisonIntrinsics.$sameOrEq$(t.item0(), value)) {
          yield 0L;
        }
        if (from <= 1 && 1 < to && ComparisonIntrinsics.$sameOrEq$(t.item1(), value)) {
          yield 1L;
        }
        if (from <= 2 && 2 < to && ComparisonIntrinsics.$sameOrEq$(t.item2(), value)) {
          yield 2L;
        }
        if (from <= 3 && 3 < to && ComparisonIntrinsics.$sameOrEq$(t.item3(), value)) {
          yield 3L;
        }
        throw tupleIndexNotFound();
      }
      case PyTupleN t -> tupleNIndex(t, value, start, stop);
    };
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  private static PyFunction method(String name, int flags, Object[] defaults,
                                   int positionalOnlyCount, String... parameterNames) {
    return RT.defineMethodFunction(TupleIntrinsics.class, PyTuple.class,
        name, flags, defaults, positionalOnlyCount, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.of(
        "count", method("count", 0, EMPTY, 2, "self", "value"),
        "index", method("index", 0, new Object[] { 0L, Long.MAX_VALUE }, 4,
            "self", "value", "start", "stop")
    );
  }

  public static Object _count_(PyTuple tuple, Object value) {
    return count(tuple, value);
  }

  public static Object _index_(PyTuple tuple, Object value, Object start, Object stop) {
    return index(tuple, value,
        ItemIntrinsics.$toIndex$(start, "tuple"),
        ItemIntrinsics.$toIndex$(stop, "tuple"));
  }


  // TupleIntrinsics
  @Intrinsic
  public static PyTuple $slice$(PyTuple tuple, PySlice slice) {
    var size = $size$(tuple);
    var resolved = slice.resolve(size);
    if (resolved.step() == 1 && resolved.count() == size) {
      return tuple;                                      // t[:] is t, as in CPython
    }
    if (resolved.count() == 0) {
      return TUPLE_EMPTY;
    }
    var items = new Object[(int) resolved.count()];
    var pos = resolved.start();
    for (var i = 0; i < items.length; i++, pos += resolved.step()) {
      items[i] = $get$(tuple, pos);
    }
    return fromArray(items);
  }


  // -- helpers

  private static long tupleNCount(PyTupleN tuple, Object value) {
    var count = 0L;
    for (var i = 0; i < tuple.itemCount(); i++) {
      if (ComparisonIntrinsics.$sameOrEq$(tuple.itemAt(i), value)) {
        count++;
      }
    }
    return count;
  }

  private static long tupleNIndex(PyTupleN tuple, Object value, long start, long stop) {
    var size = tuple.itemCount();
    var from = normalizeStart(start, size);
    var to = normalizeStop(stop, size);
    for (var i = from; i < to; i++) {
      if (ComparisonIntrinsics.$sameOrEq$(tuple.itemAt((int) i), value)) {
        return i;
      }
    }
    throw tupleIndexNotFound();
  }

  private static long normalizeStart(long start, int size) {
    if (start < 0) {
      start += size;
      if (start < 0) {
        start = 0;
      }
    }
    return start;
  }

  private static long normalizeStop(long stop, int size) {
    if (stop < 0) {
      return stop + size;
    }
    return Math.min(stop, size);
  }

  private static PyValueError tupleIndexNotFound() {
    return new PyValueError("tuple.index(x): x not in tuple");
  }

  private static boolean tupleNContains(PyTupleN tuple, Object item) {
    for (var i = 0; i < tuple.itemCount(); i++) {
      var value = tuple.itemAt(i);
      if (ComparisonIntrinsics.$sameOrEq$(value, item)) {
        return true;
      }
    }
    return false;
  }

  /// Normalizes a possibly negative index, or raises IndexError.
  private static int checkedIndex(long index, int size) {
    var normalized = index < 0 ? index + size : index;  // no overflow: index < 0 and size >= 0
    if (normalized < 0 || normalized >= size) {
      throw new PyIndexError("tuple index out of range");
    }
    return (int) normalized;
  }

  private static void copyInto(PyTuple tuple, Object[] destination, int offset) {
    switch (tuple) {
      case PyTuple1 t -> destination[offset] = t.item0();
      case PyTuple2 t -> {
        destination[offset] = t.item0();
        destination[offset + 1] = t.item1();
      }
      case PyTuple3 t -> {
        destination[offset] = t.item0();
        destination[offset + 1] = t.item1();
        destination[offset + 2] = t.item2();
      }
      case PyTuple4 t -> {
        destination[offset] = t.item0();
        destination[offset + 1] = t.item1();
        destination[offset + 2] = t.item2();
        destination[offset + 3] = t.item3();
      }
      case PyTupleN t -> {
        for (var i = 0; i < t.itemCount(); i++) {
          destination[offset + i] = t.itemAt(i);
        }
      }
    }
  }

  private static OutOfMemoryError tooLarge() {
    return new OutOfMemoryError("tuple larger than the maximum Java array size");
  }
}