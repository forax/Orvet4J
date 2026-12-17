package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PySet;

public final class SetIntrinsics {
  private SetIntrinsics() {
    throw new AssertionError();
  }

  public static boolean equals(PySet<?> left, PySet<?> right) {
    if (left == right) {
      return true;
    }
    if (left.size() != right.size()) {
      return false;
    }
    for (var i = 0; i < left.entryCount(); i++) {
      var value = left.valueAt(i);
      if (value != null && !right.contains(value)) {
        return false;
      }
    }
    return true;
  }
}
