package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyTuple.PyTuple1;
import com.github.forax.orvet.rt.PyTuple.PyTuple2;
import com.github.forax.orvet.rt.PyTuple.PyTuple3;
import com.github.forax.orvet.rt.PyTuple.PyTuple4;
import com.github.forax.orvet.rt.PyTuple.PyTupleN;
import com.github.forax.orvet.rt.error.PyValueError;

import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$iterator$;
import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$next$;

/// Sequence unpacking, the runtime side of the assignment targets {@code a, b = value},
/// {@code [a, b] = value} and {@code first, *rest, last = value}.
///
/// The bytecode never materializes the extracted values: every operation below either answers
/// with one element at a time or with the starred result list, and the emitter stores each
/// answer directly in a JVM local. The size and index arguments of the call sites are bootstrap
/// arguments, folded as constants by RT.bsmUnpack, so they never travel on the operand stack.
///
/// Every receiver specialization is guarded by an exact concrete-class test (the inline caches of
/// SpecializationSupport installed for the pattern switches below), so a subclass of a sequence
/// type can never take a native fast path. The generic fallback uses the existing iteration
/// protocol, {@code $iterator$} then {@code $next$}.
public final class UnpackIntrinsics {
  private UnpackIntrinsics() {
    throw new AssertionError();
  }

  // -- fixed-size unpacking: a, b = value

  /// UNPACK: validates the size of a native tuple/list and returns it unchanged, or returns
  /// the iterator of any other iterable. No iterator is created for a native sequence and no
  /// intermediate array is allocated: the elements are read back one by one by UNPACK_GET.
  ///
  /// The small tuples are specialized by their exact class: the class fixes the size, so a
  /// mismatch raises the unpacking error immediately instead of falling back to iteration.
  @Intrinsic
  public static Object $unpack$(Object sequence, int expectedSize) {
    return switch (sequence) {
      case PyTuple1 _ -> {
        if (expectedSize != 1) {
          throw sizeError(1, expectedSize);
        }
        yield sequence;
      }
      case PyTuple2 _ -> {
        if (expectedSize != 2) {
          throw sizeError(2, expectedSize);
        }
        yield sequence;
      }
      case PyTuple3 _ -> {
        if (expectedSize != 3) {
          throw sizeError(3, expectedSize);
        }
        yield sequence;
      }
      case PyTuple4 _ -> {
        if (expectedSize != 4) {
          throw sizeError(4, expectedSize);
        }
        yield sequence;
      }
      case PyTupleN tuple -> {
        var size = tuple.itemCount();
        if (size != expectedSize) {
          throw sizeError(size, expectedSize);
        }
        yield sequence;
      }
      case PyList<?> list -> {
        var size = list.size();
        if (size != expectedSize) {
          throw sizeError(size, expectedSize);
        }
        yield sequence;
      }
      default -> $iterator$(sequence);
    };
  }

  /// UNPACK_GET: extracts the element at {@code index} of the value returned by UNPACK.
  /// For a native sequence the element is read directly from the object; for the small tuples
  /// the record accessors are used so the JIT can inline a plain field read. For an iterator,
  /// one {@code $next$} step produces the element; an exhausted iterator raises the
  /// not-enough-values error, where {@code index} is the number of values obtained so far.
  @Intrinsic
  public static Object $unpackGet$(Object unpacked, int index, int expectedSize) {
    return switch (unpacked) {
      case PyTuple1 tuple -> tuple.item0();
      case PyTuple2 tuple -> index == 0 ? tuple.item0() : tuple.item1();
      case PyTuple3 tuple -> index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : tuple.item2();
      case PyTuple4 tuple -> index == 0 ? tuple.item0()
          : index == 1 ? tuple.item1()
          : index == 2 ? tuple.item2()
          : tuple.item3();
      case PyTupleN tuple -> tuple.itemAt(index);
      case PyList<?> list -> list.get(index);
      default -> {
        var value = $next$(unpacked);
        if (value == null) {
          throw notEnoughValues(expectedSize, index);
        }
        yield value;
      }
    };
  }

  /// UNPACK_POST_CHECK: consumes one extra iterator step to detect too many values; a native
  /// sequence needs no check because UNPACK already validated its exact size.
  @Intrinsic
  public static void $unpackPostCheck$(Object unpacked, int expectedSize) {
    switch (unpacked) {
      case PyTuple _, PyList<?> _ -> { }  // size already checked by $unpack$
      default -> {
        if ($next$(unpacked) != null) {
          throw tooManyValues(expectedSize);
        }
      }
    }
  }

  // -- starred unpacking: first, *rest, last = value

  /// UNPACK_STAR: validates that a native tuple/list has at least {@code before + after}
  /// elements and returns it unchanged, or returns the iterator of any other iterable.
  /// How many elements the starred target receives stays unknown at this point.
  @Intrinsic
  public static Object $unpackStar$(Object sequence, int before, int after) {
    return switch (sequence) {
      case PyTuple1 _ -> {
        checkMinimum(1, before, after);
        yield sequence;
      }
      case PyTuple2 _ -> {
        checkMinimum(2, before, after);
        yield sequence;
      }
      case PyTuple3 _ -> {
        checkMinimum(3, before, after);
        yield sequence;
      }
      case PyTuple4 _ -> {
        checkMinimum(4, before, after);
        yield sequence;
      }
      case PyTupleN tuple -> {
        checkMinimum(tuple.itemCount(), before, after);
        yield sequence;
      }
      case PyList<?> list -> {
        checkMinimum(list.size(), before, after);
        yield sequence;
      }
      default -> $iterator$(sequence);
    };
  }

  /// UNPACK_STAR_GET: extracts one prefix value, directly for a native sequence, or with one
  /// {@code $next$} step for an iterator; an exhausted iterator raises the not-enough-values
  /// error, where {@code index} is the number of values obtained so far.
  @Intrinsic
  public static Object $unpackStarGet$(Object unpacked, int index, int minimum) {
    return switch (unpacked) {
      case PyTuple1 tuple -> tuple.item0();
      case PyTuple2 tuple -> index == 0 ? tuple.item0() : tuple.item1();
      case PyTuple3 tuple -> index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : tuple.item2();
      case PyTuple4 tuple -> index == 0 ? tuple.item0()
          : index == 1 ? tuple.item1()
          : index == 2 ? tuple.item2()
          : tuple.item3();
      case PyTupleN tuple -> tuple.itemAt(index);
      case PyList<?> list -> list.get(index);
      default -> {
        var value = $next$(unpacked);
        if (value == null) {
          throw notEnoughStarValues(minimum, index);
        }
        yield value;
      }
    };
  }

  /// UNPACK_STAR_REST: builds the one fresh result [PyList] of the starred target.
  ///
  /// For a native sequence, the elements between the prefix and the suffix are copied directly
  /// into the result list and the suffix values are read later from the sequence itself, so the
  /// result contains only the starred values. For a generic iterator, the remaining values are
  /// consumed into the result list, which therefore temporarily also holds the suffix values;
  /// consuming the iterator is the only way to know whether enough values exist, and the list
  /// is reused to stage them, so no second collection is needed.
  @Intrinsic
  public static Object $unpackStarRest$(Object unpacked, int before, int after) {
    return switch (unpacked) {
      case PyTuple tuple -> {
        var end = tuple.size() - after;
        var result = new PyList<>(Math.max(0, end - before));
        for (var i = before; i < end; i++) {
          result.append(tuple.get(i));
        }
        yield result;
      }
      case PyList<?> list -> {
        var end = list.size() - after;
        var result = new PyList<Object>(Math.max(0, end - before));
        for (var i = before; i < end; i++) {
          result.append(list.get(i));
        }
        yield result;
      }
      default -> {
        var result = new PyList<>();
        while (true) {
          var value = $next$(unpacked);
          if (value == null) {
            break;
          }
          result.append(value);
        }
        if (result.size() < after) {
          throw notEnoughStarValues(before + after, before + result.size());
        }
        yield result;
      }
    };
  }

  /// UNPACK_STAR_SUFFIX: extracts one suffix value, counted from the end ({@code suffixIndex 0}
  /// is the last value). For a native sequence, the value is read directly from the original
  /// sequence returned by UNPACK_STAR. For a generic iterator, the suffix was staged at the end
  /// of the result list by UNPACK_STAR_REST, so the value is the last element of that list,
  /// removed by an in-place [PyList#removeLast()].
  @Intrinsic
  public static Object $unpackStarSuffix$(Object unpacked, Object rest, int after, int suffixIndex) {
    return switch (unpacked) {
      case PyTuple tuple -> tuple.get(tuple.size() - after + suffixIndex);
      case PyList<?> list -> list.get(list.size() - after + suffixIndex);
      default -> ((PyList<?>) rest).removeLast();
    };
  }

  // -- errors

  /// The size error of a native sequence: its actual size is known, so the error says which
  /// side of the expectation failed.
  private static PyValueError sizeError(int actualSize, int expectedSize) {
    return actualSize < expectedSize ?
        notEnoughValues(expectedSize, actualSize) :
        tooManyValues(expectedSize);
  }

  private static void checkMinimum(int size, int before, int after) {
    var minimum = before + after;
    if (size < minimum) {
      throw notEnoughStarValues(minimum, size);
    }
  }

  private static PyValueError notEnoughValues(int expectedSize, int got) {
    return new PyValueError("not enough values to unpack (expected " + expectedSize + ", got " + got + ")");
  }

  private static PyValueError notEnoughStarValues(int minimum, int got) {
    return new PyValueError("not enough values to unpack (expected at least " + minimum + ", got " + got + ")");
  }

  private static PyValueError tooManyValues(int expectedSize) {
    return new PyValueError("too many values to unpack (expected " + expectedSize + ")");
  }
}
