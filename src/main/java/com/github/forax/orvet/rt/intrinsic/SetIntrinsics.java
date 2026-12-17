package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.RT;

import java.util.Map;

public final class SetIntrinsics {
  private SetIntrinsics() {
    throw new AssertionError();
  }

  public static <E> PySet<E> newSet() {
    return new PySet<>();
  }

  public static boolean equals(PySet<?> left, PySet<?> right) {
    // PySet.equals compares with the stored hashes, so __hash__ is not called again
    return left == right || left.equals(right);
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PySet.class, name, 0, EMPTY, 0, parameterNames);
  }

  static PyFunction method(String name, int flags, Object[] defaults, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PySet.class, name, flags, defaults, 0, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        
    );
  }
}
