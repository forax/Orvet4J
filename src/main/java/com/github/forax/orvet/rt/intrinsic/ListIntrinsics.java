package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySlice;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PyIndexError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;

import java.util.Map;
import java.util.Objects;

/// Python-list operations.
///
/// These methods are the semantic boundary between PyList's storage operations and the rest of
/// the runtime. Index arguments here are already converted to a Java long; converting arbitrary
/// Python objects (including bool and BigInteger) belongs in the generic item-operation layer.
///
/// The intrinsics that receive or produce elements dispatch on the backing-array representation
/// ({@code long[]}, {@code double[]} or {@code Object[]}) and on the runtime class of the
/// incoming elements using pattern-matching switch statements, so a list made of Longs or of
/// finite Doubles keeps a primitive backing array. A {@code double[]} never contains NaN: a NaN
/// is always routed to the generic Object path, which promotes the backing array while
/// preserving the original reference.
public final class ListIntrinsics {
  private ListIntrinsics() {
    throw new AssertionError("no instances");
  }

  public static <E> PyList<E> newList() {
    return new PyList<>();
  }

  /// Python len(list).
  @Intrinsic
  public static long $size$(PyList<?> list) {
    return list.size();
  }

  /// Python `list[index]` for an index already represented as a long.
  @Intrinsic
  @SuppressWarnings("unchecked")
  public static <E> E $get$(PyList<E> list, long index) {
    var position = checkedIndex(index, list.size());
    switch (RT.backingArray(list)) {
      case long[] array -> {
        return (E) (Long) array[position];
      }
      case double[] array -> {
        return (E) (Double) array[position];
      }
      case Object[] array -> {
        return (E) array[position];
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Python `list[index] = value`.
  /// Returns Python None for use by the generic assignment intrinsic.
  @Intrinsic
  public static <E> Object $set$(PyList<E> list, long index, E value) {
    var position = checkedAssignmentIndex(index, list.size());
    switch (RT.backingArray(list)) {
      case long[] array -> {
        switch (value) {
          case Long l -> {
            var lValue = (long) l;
            array[position] = lValue;
            return PyNone.INSTANCE;
          }
          // Any other value promotes the list to an Object[].
          default -> {
            list.set(position, value);
            return PyNone.INSTANCE;
          }
        }
      }
      case double[] array -> {
        switch (value) {
          case Double d -> {
            // A NaN never enters a double[]: the generic path promotes the list while
            // preserving the original reference.
            var dValue = (double) d;
            if (Double.isNaN(dValue)) {
              list.set(position, value);
              return PyNone.INSTANCE;
            }
            array[position] = dValue;
            return PyNone.INSTANCE;
          }
          default -> {
            list.set(position, value);
            return PyNone.INSTANCE;
          }
        }
      }
      case Object[] _ -> {
        list.set(position, value);
        return PyNone.INSTANCE;
      }
      default -> throw new AssertionError("unexpected backing array");
    }

  }

  /// Python `del list[index]`.
  /// Returns Python None for use by the generic deletion intrinsic; the representation-aware
  /// removal (no null write into a primitive array, reset to EMPTY_ARRAY when empty) is done by
  /// PyList.remove.
  @Intrinsic
  public static Object $delete$(PyList<?> list, long index) {
    list.remove(checkedAssignmentIndex(index, list.size()));
    return PyNone.INSTANCE;
  }

  /// Python list.append(value), selecting the backing-array representation from the value.
  ///
  /// This is the reference implementation of the dispatch strategy: the backing array decides
  /// between the long, double and generic storage operations. A Long uses the long fast path, a
  /// finite Double the double fast path, a NaN or any other value the generic path which
  /// promotes the backing array. An EMPTY_ARRAY backing array adopts the representation of the
  /// first appended value; an explicitly allocated backing array keeps the representation
  /// requested by PyList.withCapacity.
  @Intrinsic
  public static <E> void $append$(PyList<E> list, E value) {
    Objects.requireNonNull(value);
    switch (RT.backingArray(list)) {
      case long[] _ -> {
        switch (value) {
          case Long l -> {
            list.append(l);
            return;
          }
          // Any other value promotes the list to an Object[].
          default -> {
            list.append(value);
            return;
          }
        }
      }
      case double[] _ -> {
        switch (value) {
          case Double d -> {
            // A NaN never enters a double[]: the generic path promotes the list while
            // preserving the original reference.
            if (Double.isNaN(d)) {
              list.append(value);
              return;
            }
            list.append(d);
            return;
          }
          default -> {
            list.append(value);
            return;
          }
        }
      }
      case Object[] array -> {
        if (array.length != 0) {
          list.append(value);
          return;
        }
        // EMPTY_ARRAY: the first appended value selects the representation.
        switch (value) {
          case Long l -> {
            list.append(l);
            return;
          }
          case Double d -> {
            if (Double.isNaN(d)) {
              list.append(value);
              return;
            }
            list.append(d);
            return;
          }
          default -> {
            list.append(value);
            return;
          }
        }
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Python list.insert(index, value) for an index already represented as a long, clamped like
  /// Python insert does.
  /// Returns Python None for use by the generic method intrinsic.
  @Intrinsic
  public static <E> Object $insert$(PyList<E> list, long index, E value) {
    Objects.requireNonNull(value);
    var size = list.size();
    var position = index < 0
        ? Math.max(0L, index + size)
        : Math.min(index, size);
    switch (RT.backingArray(list)) {
      case long[] _ -> {
        switch (value) {
          case Long l -> {
            list.insert((int) position, l);
            return PyNone.INSTANCE;
          }
          // Any other value promotes the list to an Object[].
          default -> {
            list.insert((int) position, value);
            return PyNone.INSTANCE;
          }
        }
      }
      case double[] _ -> {
        switch (value) {
          case Double d -> {
            if (Double.isNaN(d)) {
              list.insert((int) position, value);
              return PyNone.INSTANCE;
            }
            list.insert((int) position, d);
            return PyNone.INSTANCE;
          }
          default -> {
            list.insert((int) position, value);
            return PyNone.INSTANCE;
          }
        }
      }
      case Object[] _ -> {
        list.insert((int) position, value);
        return PyNone.INSTANCE;
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Python list + list. The result is always a distinct mutable list.
  @Intrinsic
  public static <E> PyList<E> $concat$(PyList<? extends E> left, PyList<? extends E> right) {
    var totalSize = (long) left.size() + right.size();
    if (totalSize > Integer.MAX_VALUE) {
      throw tooLarge();
    }
    switch (RT.backingArray(left)) {
      case long[] _ -> {
        switch (RT.backingArray(right)) {
          case long[] _ -> {
            return concatWith(long.class, left, right, (int) totalSize);
          }
          default -> { return concatOfObjects(left, right); }
        }
      }
      case double[] _ -> {
        switch (RT.backingArray(right)) {
          case double[] _ -> {
            return concatWith(double.class, left, right, (int) totalSize);
          }
          default -> { return concatOfObjects(left, right); }
        }
      }
      case Object[] _ -> { return concatOfObjects(left, right); }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Python list * count. The result is always a distinct mutable list, including count == 1.
  @Intrinsic
  public static <E> PyList<E> $repeat$(PyList<? extends E> list, long count) {
    if (count <= 0 || list.isEmpty()) {
      return new PyList<>();
    }
    if (count > Integer.MAX_VALUE / (long) list.size()) {
      throw tooLarge();
    }
    var totalSize = (int) (list.size() * count);
    switch (RT.backingArray(list)) {
      case long[] _ -> { return repeatWith(long.class, list, count, totalSize); }
      case double[] _ -> { return repeatWith(double.class, list, count, totalSize); }
      case Object[] _ -> { return repeatWith(Object.class, list, count, totalSize); }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Python list += iterable. The receiver is mutated and returned.
  ///
  /// PyList is handled directly so self-extension takes a finite snapshot and the receiver
  /// keeps a compatible primitive representation (see PyList.appendAll). Other currently
  /// supported iterables use the shared iterator protocol (tuple and str today), appending each
  /// item through the specialized append dispatch.
  @Intrinsic
  public static PyList<Object> $iadd$(PyList<Object> list, Object iterable) {
    switch (iterable) {
      case PyList<?> other -> list.appendAll(other);
      default -> {
        var iterator = IteratorIntrinsics.$iterator$(iterable);
        Object item;
        while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
          $append$(list, item);
        }
      }
    }
    return list;
  }

  /// Python list *= count. The receiver is mutated and returned.
  @Intrinsic
  public static <E> PyList<E> $imul$(PyList<E> list, long count) {
    list.repeatInPlace(count);
    return list;
  }

  @Intrinsic
  public static boolean $in$(PyList<?> list, Object item) {
    var index = 0;
    // Do not snapshot size: the list may grow while membership is being evaluated.
    while (index < list.size()) {
      if (ComparisonIntrinsics.$sameOrEq$(item, list.get(index))) {
        return true;
      }
      index++;
    }
    return false;
  }

  /// Python `list[slice]`; the result preserves the backing representation of the source list.
  @Intrinsic
  @SuppressWarnings("unchecked")
  public static <E> PyList<E> $slice$(PyList<E> list, PySlice slice) {
    var resolved = slice.resolve(list.size());
    switch (RT.backingArray(list)) {
      case long[] array -> {
        var result = PyList.<E>withCapacity(long.class, (int) resolved.count());
        var pos = resolved.start();
        for (var i = 0L; i < resolved.count(); i++, pos += resolved.step()) {
          result.append(array[(int) pos]);
        }
        return result;
      }
      case double[] array -> {
        var result = PyList.<E>withCapacity(double.class, (int) resolved.count());
        var pos = resolved.start();
        for (var i = 0L; i < resolved.count(); i++, pos += resolved.step()) {
          result.append(array[(int) pos]);
        }
        return result;
      }
      case Object[] array -> {
        var result = PyList.<E>withCapacity(Object.class, (int) resolved.count());
        var pos = resolved.start();
        for (var i = 0L; i < resolved.count(); i++, pos += resolved.step()) {
          result.append((E) array[(int) pos]);
        }
        return result;
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Python `list[slice] = iterable`; the primitive representations are preserved when every
  /// assigned element is compatible, otherwise the list is promoted to an {@code Object[]}.
  @Intrinsic
  public static Object $setSlice$(PyList<Object> list, PySlice slice, Object iterable) {
    var items = toItems(iterable);                       // snapshot: l[:] = l is safe
    var resolved = slice.resolve(list.size());
    if (resolved.step() == 1) {
      var from = (int) resolved.start();
      var to = from + (int) resolved.count();
      switch (RT.backingArray(list)) {
        case long[] _ -> {
          var longItems = asLongArray(items);
          if (longItems != null) {
            list.splice(from, to, longItems);
            return PyNone.INSTANCE;
          }
          list.splice(from, to, items);                // promotes to an Object[]
          return PyNone.INSTANCE;
        }
        case double[] _ -> {
          var doubleItems = asDoubleArray(items);
          if (doubleItems != null) {
            list.splice(from, to, doubleItems);
            return PyNone.INSTANCE;
          }
          list.splice(from, to, items);                // promotes to an Object[]
          return PyNone.INSTANCE;
        }
        case Object[] _ -> {
          list.splice(from, to, items);
          return PyNone.INSTANCE;
        }
        default -> throw new AssertionError("unexpected backing array");
      }
    }
    if (items.length != resolved.count()) {
      throw new PyValueError("attempt to assign sequence of size " + items.length
          + " to extended slice of size " + resolved.count());
    }
    var pos = resolved.start();
    for (var i = 0; i < items.length; i++, pos += resolved.step()) {
      $set$(list, pos, items[i]);
    }
    return PyNone.INSTANCE;
  }

  /// Python `del list[slice]`; the primitive representations are preserved.
  @Intrinsic
  @SuppressWarnings("unchecked")
  public static <E> Object $deleteSlice$(PyList<E> list, PySlice slice) {
    var resolved = slice.resolve(list.size());
    if (resolved.count() == 0) {
      return PyNone.INSTANCE;
    }
    if (resolved.step() == 1) {
      list.deleteRange((int) resolved.start(), (int) (resolved.start() + resolved.count()));
      return PyNone.INSTANCE;
    }
    var removed = new boolean[list.size()];
    var pos = resolved.start();
    for (var i = 0L; i < resolved.count(); i++, pos += resolved.step()) {
      removed[(int) pos] = true;
    }
    var size = list.size();
    var keptLength = size - (int) resolved.count();
    switch (RT.backingArray(list)) {
      case long[] array -> {
        var kept = new long[keptLength];
        for (int i = 0, k = 0; i < size; i++) {
          if (!removed[i]) {
            kept[k++] = array[i];
          }
        }
        list.splice(0, size, kept);
        return PyNone.INSTANCE;
      }
      case double[] array -> {
        var kept = new double[keptLength];
        for (int i = 0, k = 0; i < size; i++) {
          if (!removed[i]) {
            kept[k++] = array[i];
          }
        }
        list.splice(0, size, kept);
        return PyNone.INSTANCE;
      }
      case Object[] array -> {
        var kept = new Object[keptLength];
        for (int i = 0, k = 0; i < size; i++) {
          if (!removed[i]) {
            kept[k++] = array[i];
          }
        }
        list.splice(0, size, (E[]) kept);
        return PyNone.INSTANCE;
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(ListIntrinsics.class, PyList.class,
        name, 0,
        EMPTY, parameterNames);
  }

  static PyFunction method(String name, int flags, Object[] defaults, String... parameterNames) {
    return RT.defineMethodFunction(ListIntrinsics.class, PyList.class,
        name, flags,
        defaults, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        Map.entry("append", method("append", "self", "item")),
        Map.entry("clear", method("clear", "self")),
        Map.entry("copy", method("copy", "self")),
        Map.entry("count", method("count", "self", "value")),
        Map.entry("extend", method("extend", "self", "iterable")),
        Map.entry("index", method("index", 0, new Object[] { 0L, PyNone.INSTANCE }, "self", "value", "start", "stop")),
        Map.entry("insert", method("insert", "self", "index", "value")),
        Map.entry("pop", method("pop", 0, new Object[] { -1L }, "self", "index")),
        Map.entry("remove", method("remove", "self", "value")),
        Map.entry("reverse", method("reverse", "self")),
        Map.entry("sort", method("sort", "self"))
    );
  }


  public static <E> Object _append_(PyList<E> list, E item) {
    $append$(list, item);  //FIXME
    return PyNone.INSTANCE;
  }

  public static Object _clear_(PyList<?> list) {
    Objects.requireNonNull(list);
    list.clear();
    return PyNone.INSTANCE;
  }

  public static Object _copy_(PyList<?> list) {
    Objects.requireNonNull(list);
    var newList = new PyList<>();
    newList.appendAll(list);
    return newList;
  }

  public static Object _count_(PyList<?> list, Object value) {
    Objects.requireNonNull(list);
    Objects.requireNonNull(value);
    var count = 0L;
    for (var i = 0; i < list.size(); i++) {
      if (ComparisonIntrinsics.$sameOrEq$(list.get(i), value)) {
        count++;
      }
    }
    return count;
  }

  public static Object _extend_(PyList<Object> list, Object iterable) {
    Objects.requireNonNull(list);
    Objects.requireNonNull(iterable);
    $iadd$(list, iterable);
    return PyNone.INSTANCE;
  }

  public static Object _index_(PyList<?> list, Object value) {
    Objects.requireNonNull(list);
    Objects.requireNonNull(value);
    return index(list, value, 0L, list.size());
  }
  public static Object _index_(PyList<?> list, Object value, Object start) {
    Objects.requireNonNull(list);
    Objects.requireNonNull(value);
    Objects.requireNonNull(start);
    return index(list, value,
        ItemIntrinsics.$toIndex$(start, "list"),
        list.size());
  }
  public static Object _index_(PyList<?> list, Object value, Object start, Object stop) {
    return index(list, value,
        ItemIntrinsics.$toIndex$(start, "list"),
        stop == PyNone.INSTANCE ? list.size() : ItemIntrinsics.$toIndex$(stop, "list"));
  }

  public static Object _insert_(PyList<Object> list, Object indexObject, Object value) {
    //FIXME
    Objects.requireNonNull(list);
    Objects.requireNonNull(indexObject);
    Objects.requireNonNull(value);
    return $insert$(list, ItemIntrinsics.$toIndex$(indexObject, "list"), value);
  }

  public static Object _pop_(PyList<?> list) {
    Objects.requireNonNull(list);
    return pop(list, -1L);
  }
  public static Object _pop_(PyList<?> list, Object indexObject) {
    Objects.requireNonNull(list);
    Objects.requireNonNull(indexObject);
    return pop(list, ItemIntrinsics.$toIndex$(indexObject, "list"));
  }

  public static Object _remove_(PyList<?> list, Object value) {
    Objects.requireNonNull(list);
    Objects.requireNonNull(value);
    for (var i = 0; i < list.size(); i++) {
      if (ComparisonIntrinsics.$sameOrEq$(list.get(i), value)) {
        list.remove(i);
        return PyNone.INSTANCE;
      }
    }
    throw new PyValueError("list.remove(x): " + StringIntrinsics.$repr$(value) + " not in list");
  }

  public static Object _reverse_(PyList<Object> list) {
    //FIXME
    Objects.requireNonNull(list);
    for (int left = 0, right = list.size() - 1; left < right; left++, right--) {
      var a = list.get(left);
      var b = list.get(right);
      $set$(list, left, b);
      $set$(list, right, a);
    }
    return PyNone.INSTANCE;
  }

  public static Object _sort_(PyList<?> list) {
    Objects.requireNonNull(list);
    list.sort((left, right) -> {
      if (ComparisonIntrinsics.$lt$(left, right)) {
        return -1;
      }
      if (ComparisonIntrinsics.$lt$(right, left)) {
        return 1;
      }
      return 0;
    });
    return PyNone.INSTANCE;
  }


  // -- helpers

  /// The items as longs, or null if any item is not a Long.
  private static long[] asLongArray(Object[] items) {
    var longs = new long[items.length];
    for (var i = 0; i < items.length; i++) {
      switch (items[i]) {
        case Long l -> longs[i] = l;
        default -> { return null; }
      }
    }
    return longs;
  }

  /// The items as doubles, or null if any item is not a finite Double (a NaN forces the
  /// generic Object representation).
  private static double[] asDoubleArray(Object[] items) {
    var doubles = new double[items.length];
    for (var i = 0; i < items.length; i++) {
      switch (items[i]) {
        case Double d -> {
          if (Double.isNaN(d)) {
            return null;
          }
          doubles[i] = d;
        }
        default -> { return null; }
      }
    }
    return doubles;
  }

  private static <E> PyList<E> concatWith(Class<?> elementType, PyList<? extends E> left,
                                          PyList<? extends E> right, int totalSize) {
    var result = PyList.<E>withCapacity(elementType, totalSize);
    result.appendAll(left);
    result.appendAll(right);
    return result;
  }

  private static <E> PyList<E> concatOfObjects(PyList<? extends E> left, PyList<? extends E> right) {
    var result = new PyList<E>();
    result.appendAll(left);
    result.appendAll(right);
    return result;
  }

  private static <E> PyList<E> repeatWith(Class<?> elementType, PyList<? extends E> list,
                                          long count, int totalSize) {
    var result = PyList.<E>withCapacity(elementType, totalSize);
    result.appendAll(list);
    result.repeatInPlace(count);
    return result;
  }

  private static Object pop(PyList<?> list, long index) {
    var size = list.size();
    if (size == 0) {
      throw new PyIndexError("pop from empty list");
    }
    var normalized = index < 0 ? index + size : index;
    if (normalized < 0 || normalized >= size) {
      throw new PyIndexError("pop index out of range");
    }
    return list.remove((int) normalized);
  }

  private static Object index(PyList<?> list, Object value, long start, long stop) {
    var size = list.size();
    var from = normalizeBound(start, size);
    var to = normalizeBound(stop, size);
    for (var i = from; i < to; i++) {
      if (ComparisonIntrinsics.$sameOrEq$(list.get(i), value)) {
        return (long) i;
      }
    }
    throw new PyValueError(StringIntrinsics.$repr$(value) + " is not in list");
  }

  private static int normalizeBound(long index, int size) {
    var normalized = index < 0 ? index + size : index;
    return (int) Math.max(0L, Math.min((long) size, normalized));
  }

  private static Object[] toItems(Object iterable) {
    if (iterable instanceof PyList<?> l) {
      return l.toArray();
    }
    var out = new PyList<Object>();
    var it = IteratorIntrinsics.$iterator$(iterable);
    Object item;
    while ((item = IteratorIntrinsics.$next$(it)) != null) {
      out.append(item);
    }
    return out.toArray();
  }


  private static int checkedIndex(long index, int size) {
    // Adding size to a negative long cannot overflow: size is non-negative and at most int-sized.
    var normalized = index < 0 ? index + size : index;
    if (normalized < 0 || normalized >= size) {
      throw new PyIndexError("list index out of range");
    }
    return (int) normalized;
  }

  private static int checkedAssignmentIndex(long index, int size) {
    // Adding size to a negative long cannot overflow: size is non-negative and at most int-sized.
    var normalized = index < 0 ? index + size : index;
    if (normalized < 0 || normalized >= size) {
      throw new PyIndexError("list assignment index out of range");
    }
    return (int) normalized;
  }

  private static UnimplementedFeatureError tooLarge() {
    return new UnimplementedFeatureError("list larger than the maximum Java array size");
  }
}
