package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.Map;

final class UnpackSupport {
  private UnpackSupport() {
    throw new AssertionError();
  }

  /// The unpacking call sites of [UnpackIntrinsics]: the sizes and the indexes are bootstrap
  /// arguments, so they are folded as constants into the specialized intrinsic and never
  /// travel on the operand stack of the compiled code.
  private static final Map<String, String> UNPACK_INTRINSICS = Map.of(
      "UNPACK", "$unpack$",
      "UNPACK_GET", "$unpackGet$",
      "UNPACK_POST_CHECK", "$unpackPostCheck$",
      "UNPACK_STAR", "$unpackStar$",
      "UNPACK_STAR_GET", "$unpackStarGet$",
      "UNPACK_STAR_REST", "$unpackStarRest$",
      "UNPACK_STAR_SUFFIX", "$unpackStarSuffix$");

  public static CallSite unpack(String name, MethodType type, int... constants) {
    var intrinsicName = UNPACK_INTRINSICS.get(name);
    if (intrinsicName == null) {
      throw new BootstrapMethodError("unknown unpacking operation " + name);
    }
    var extraTypes = new Class<?>[constants.length];
    Arrays.fill(extraTypes, int.class);
    var intrinsicType = type.appendParameterTypes(extraTypes);
    var target = SpecializationSupport.specialize(intrinsicName, intrinsicType, UnpackIntrinsics.class);
    var values = new Object[constants.length];
    for (var i = 0; i < constants.length; i++) {
      values[i] = constants[i];
    }
    return new ConstantCallSite(MethodHandles.insertArguments(target, type.parameterCount(), values));
  }
}
