package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.error.PyTypeError;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$iterator$;
import static com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics.$unpackIterator$;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
