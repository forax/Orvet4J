package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PySet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class SetIntrinsicsTest {

  @Test
  public void intrinsicEqualsIsContentBased() {
    var a = PySet.of(1L, 2L, 3L);
    var b = PySet.of(3L, 2L, 1L);
    assertTrue(SetIntrinsics.equals(a, a));
    assertTrue(SetIntrinsics.equals(a, b));
    b.discard(2L);
    assertFalse(SetIntrinsics.equals(a, b));
    b.add(4L);
    assertFalse(SetIntrinsics.equals(a, b));  // same size, different content
  }
}
