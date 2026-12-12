package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyTuple.PyTuple1;
import com.github.forax.orvet.rt.PyTuple.PyTuple2;
import com.github.forax.orvet.rt.PyTuple.PyTuple3;
import com.github.forax.orvet.rt.PyTuple.PyTuple4;
import com.github.forax.orvet.rt.PyTuple.PyTupleN;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;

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
/// protocol: {@code unpackIterator}, which wraps {@code $iterator$}, then {@code $next$}.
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
    switch (sequence) {
      case PyTuple1 _ -> {
        if (expectedSize != 1) {
          throw sizeError(1, expectedSize);
        }
        return sequence;
      }
      case PyTuple2 _ -> {
        if (expectedSize != 2) {
          throw sizeError(2, expectedSize);
        }
        return sequence;
      }
      case PyTuple3 _ -> {
        if (expectedSize != 3) {
          throw sizeError(3, expectedSize);
        }
        return sequence;
      }
      case PyTuple4 _ -> {
        if (expectedSize != 4) {
          throw sizeError(4, expectedSize);
        }
        return sequence;
      }
      case PyTupleN tuple -> {
        var size = tuple.itemCount();
        if (size != expectedSize) {
          throw sizeError(size, expectedSize);
        }
        return sequence;
      }
      case PyList<?> list -> {
        var size = list.size();
        if (size != expectedSize) {
          throw sizeError(size, expectedSize);
        }
        return sequence;
      }
      default -> { return $unpackIterator$(sequence); }
    }
  }

  /// The iterator of the right-hand side of an unpacking assignment.
  ///
  /// Same protocol as [IteratorIntrinsics#$iterator$], except the error message.
  @Intrinsic
  public static Object $unpackIterator$(Object sequence) {
    switch (sequence) {
      case String s -> { return IteratorIntrinsics.$iterator$(s); }
      case PyTuple tuple -> { return IteratorIntrinsics.$iterator$(tuple); }
      case PyList<?> list -> { return IteratorIntrinsics.$iterator$(list); }
      case PyDict<?, ?> dict -> { return IteratorIntrinsics.$iterator$(dict); }
      case PyRange range -> { return IteratorIntrinsics.$iterator$(range); }
      case PyForeignObject foreign -> { return IteratorIntrinsics.$iterator$(foreign); }
      default -> throw new PyTypeError("cannot unpack non-iterable " + IntrinsicSupport.typeName(sequence) + " object");
    }
  }

  /// UNPACK_GET: extracts the element at {@code index} of the value returned by UNPACK.
  /// For a native sequence the element is read directly from the object; for the small tuples
  /// the record accessors are used so the JIT can inline a plain field read. For an iterator,
  /// one {@code $next$} step produces the element; an exhausted iterator raises the
  /// not-enough-values error, where {@code index} is the number of values obtained so far.
  @Intrinsic
  public static Object $unpackGet$(Object unpacked, int index, int expectedSize) {
    switch (unpacked) {
      case PyTuple1 tuple -> { return tuple.item0(); }
      case PyTuple2 tuple -> { return index == 0 ? tuple.item0() : tuple.item1(); }
      case PyTuple3 tuple -> { return index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : tuple.item2(); }
      case PyTuple4 tuple -> {
        return index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : index == 2 ? tuple.item2() : tuple.item3();
      }
      case PyTupleN tuple -> { return tuple.itemAt(index); }
      case PyList<?> list -> { return list.get(index); }
      default -> {
        var value = IteratorIntrinsics.$next$(unpacked);
        if (value == null) {
          throw notEnoughValues(expectedSize, index);
        }
        return value;
      }
    }
  }

  /// UNPACK_POST_CHECK: consumes one extra iterator step to detect too many values; a native
  /// sequence needs no check because UNPACK already validated its exact size.
  @Intrinsic
  public static void $unpackPostCheck$(Object unpacked, int expectedSize) {
    switch (unpacked) {
      case PyTuple _, PyList<?> _ -> { }  // size already checked by $unpack$
      default -> {
        if (IteratorIntrinsics.$next$(unpacked) != null) {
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
    switch (sequence) {
      case PyTuple1 _ -> {
        var minimum = before + after;
        if (minimum > 1) {
          throw notEnoughStarValues(minimum, 1);
        }
        return sequence;
      }
      case PyTuple2 _ -> {
        var minimum = before + after;
        if (minimum > 2) {
          throw notEnoughStarValues(minimum, 2);
        }
        return sequence;
      }
      case PyTuple3 _ -> {
        var minimum = before + after;
        if (minimum > 3) {
          throw notEnoughStarValues(minimum, 3);
        }
        return sequence;
      }
      case PyTuple4 _ -> {
        var minimum = before + after;
        if (minimum > 4) {
          throw notEnoughStarValues(minimum, 4);
        }
        return sequence;
      }
      case PyTupleN tuple -> {
        int size = tuple.itemCount();
        var minimum = before + after;
        if (minimum > size) {
          throw notEnoughStarValues(minimum, size);
        }
        return sequence;
      }
      case PyList<?> list -> {
        int size = list.size();
        var minimum = before + after;
        if (minimum > size) {
          throw notEnoughStarValues(minimum, size);
        }
        return sequence;
      }
      default -> { return $unpackIterator$(sequence); }
    }
  }

  /// UNPACK_STAR_GET: extracts one prefix value, directly for a native sequence, or with one
  /// {@code $next$} step for an iterator; an exhausted iterator raises the not-enough-values
  /// error, where {@code index} is the number of values obtained so far.
  @Intrinsic
  public static Object $unpackStarGet$(Object unpacked, int index, int minimum) {
    switch (unpacked) {
      case PyTuple1 tuple -> { return tuple.item0();}
      case PyTuple2 tuple -> { return index == 0 ? tuple.item0() : tuple.item1(); }
      case PyTuple3 tuple -> { return index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : tuple.item2(); }
      case PyTuple4 tuple -> {
        return index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : index == 2 ? tuple.item2() : tuple.item3();
      }
      case PyTupleN tuple -> { return tuple.itemAt(index); }
      case PyList<?> list -> { return list.get(index); }
      default -> {
        var value = IteratorIntrinsics.$next$(unpacked);
        if (value == null) {
          throw notEnoughStarValues(minimum, index);
        }
        return value;
      }
    }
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
    switch (unpacked) {
      case PyTuple tuple -> {
        var end = tuple.size() - after;
        var result = new PyList<>(Math.max(0, end - before));
        for (var i = before; i < end; i++) {
          result.append(tuple.get(i));
        }
        return result;
      }
      case PyList<?> list -> {
        var end = list.size() - after;
        var result = new PyList<>(Math.max(0, end - before));
        for (var i = before; i < end; i++) {
          result.append(list.get(i));
        }
        return result;
      }
      default -> {
        var result = new PyList<>();
        while (true) {
          var value = IteratorIntrinsics.$next$(unpacked);
          if (value == null) {
            break;
          }
          result.append(value);
        }
        if (result.size() < after) {
          throw notEnoughStarValues(before + after, before + result.size());
        }
        return result;
      }
    }
  }

  /// UNPACK_STAR_SUFFIX: extracts one suffix value. {@code suffixIndex} is the zero-based
  /// offset from the beginning of the suffix ({@code 0} is its first element).
  ///
  /// For a tuple or a list, the value is read directly from the original sequence returned by
  /// UNPACK_STAR, at {@code tuple.size() - after + suffixIndex} or
  /// {@code list.size() - after + suffixIndex}. For a generic iterator, the remaining
  /// values were staged at the end of {@code rest} by UNPACK_STAR_REST. The bytecode generator
  /// requests the suffix in descending {@code suffixIndex} order, so each call can remove the
  /// last staged value with [PyList#removeLast()].
  @Intrinsic
  public static Object $unpackStarSuffix$(Object unpacked, Object rest, int after, int suffixIndex) {
    switch (unpacked) {
      case PyTuple1 tuple -> { return tuple.item0(); }
      case PyTuple2 tuple -> {
        var index = 2 - after + suffixIndex;
        return index == 0 ? tuple.item0() : tuple.item1();
      }
      case PyTuple3 tuple -> {
        var index = 3 - after + suffixIndex;
        return index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : tuple.item2();
      }
      case PyTuple4 tuple -> {
        var index = 4 - after + suffixIndex;
        return index == 0 ? tuple.item0() : index == 1 ? tuple.item1() : index == 2 ? tuple.item2() : tuple.item3();
      }
      case PyTupleN tuple -> { return tuple.itemAt(tuple.itemCount() - after + suffixIndex); }
      case PyList<?> list -> { return list.get(list.size() - after + suffixIndex); }
      default -> { return ((PyList<?>) rest).removeLast(); }
    }
  }

  // -- errors

  /// The size error of a native sequence: its actual size is known, so the error says which
  /// side of the expectation failed.
  private static PyValueError sizeError(int actualSize, int expectedSize) {
    return actualSize < expectedSize ?
        notEnoughValues(expectedSize, actualSize) :
        tooManyValues(expectedSize);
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
