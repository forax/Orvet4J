package com.github.forax.orvet.rt;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import static java.lang.invoke.MethodHandles.insertArguments;
import static java.lang.invoke.MethodType.methodType;

/// Implements the `getAttribute` invokedynamic bootstrap for attribute reads.
///
/// A foreign receiver dispatches to Python attribute lookup through [ForeignSupport].
/// Reads on Orvet-native values are not supported yet and report an `AttributeError`.
///
/// First implementation, inline caches will come later.
final class AttributeSupport {
  private AttributeSupport() {
    throw new AssertionError();
  }

  private static final MethodHandle GET_ATTRIBUTE;
  static {
    var lookup = MethodHandles.lookup();
    try {
      GET_ATTRIBUTE = lookup.findStatic(ForeignSupport.class, "getAttribute",
          methodType(Object.class, Object.class, String.class));
    } catch (NoSuchMethodException | IllegalAccessException e) {
      throw new AssertionError(e);
    }
  }

  static CallSite attributeCallSite(String attributeName) {
    var target = insertArguments(GET_ATTRIBUTE, 1, attributeName)
      .asType(MethodType.methodType(Object.class, Object.class));
    return new ConstantCallSite(target);
  }
}
