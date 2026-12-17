package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PySet;

public final class SetIntrinsics {
  private SetIntrinsics() {
    throw new AssertionError();
  }

  public static boolean equals(PySet<?> left, PySet<?> right) {
    // PySet.equals compares with the stored hashes, so __hash__ is not called again
    return left == right || left.equals(right);
  }
}
