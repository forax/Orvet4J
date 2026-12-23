package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyDictView;
import com.github.forax.orvet.rt.PyEllipsis;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyIterator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PySlice;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyType;
import com.github.forax.orvet.rt.error.PyUnconvertibleError;

import java.math.BigInteger;

/// Python truthiness.
public final class TruthinessIntrinsics {
  private TruthinessIntrinsics() { throw new AssertionError(); }

  @Intrinsic
  public static boolean $truthy$(Object value) {
    switch (value) {
      case Boolean b -> { return b; }
      case Long l -> { return l != 0L; }
      case Double d -> { return d != 0.0; }  // NaN is truthy.
      case String s -> { return !s.isEmpty(); }
      case PyNone _ -> { return false; }
      case BigInteger b -> { return b.signum() != 0; }
      case PyTuple tuple -> { return TupleIntrinsics.$size$(tuple) != 0L; }
      case PyList<?> list -> { return !list.isEmpty(); }
      case PyDict<?,?> dict -> { return !dict.isEmpty(); }
      case PyDictView view -> { return !view.isEmpty(); }
      case PySet<?> set -> { return set.size() != 0; }
      case PyRange range -> { return !RangeIntrinsics.$isEmpty$(range); }
      case PySlice _, PyEllipsis _, PyFunction _, PyType _, PyIterator _ -> { return true; }
      case PyForeignObject foreign -> { return ForeignIntrinsics.truthy(foreign, foreign); }
      default -> throw unconvertible(value);
    }
  }

  @Intrinsic
  public static boolean $not$(Object value) {
    return !$truthy$(value);
  }

  private static PyUnconvertibleError unconvertible(Object value) {
    return new PyUnconvertibleError("not a non canonical value" + ": " + value.getClass().getName());
  }
}