package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyDictView;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyGenerator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyEllipsis;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PySlice;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyType;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyUnconvertibleError;

import java.math.BigInteger;

/// Python-compatible hashing for the runtime's canonical value representations.
///
/// Only the hashes of bool, int and float are specified (they follow the 64-bit CPython algorithm).
/// Hashes of str, tuple, None and functions are implementation details. Equal values must have
/// equal hashes; tests must not assert the unspecified hash values.
public final class HashingIntrinsics {
  private HashingIntrinsics() {
    throw new AssertionError();
  }

  private static final int HASH_BITS = 61;
  private static final long HASH_MODULUS = (1L << HASH_BITS) - 1;
  private static final BigInteger BIG_HASH_MODULUS = BigInteger.valueOf(HASH_MODULUS);
  private static final int HASH_SHIFT = 28;
  private static final long HASH_INF = 314159L;

  // xxHash64 primes, as used by CPython's tuple hash since 3.8.
  private static final long XXPRIME_1 = 0x9E3779B185EBCA87L;
  private static final long XXPRIME_2 = 0xC2B2AE3D27D4EB4FL;
  private static final long XXPRIME_5 = 0x27D4EB2F165667C5L;

  @Intrinsic
  public static long $hash$(Object value) {
    switch (value) {
      case Boolean bool -> { return bool ? 1L : 0L; }
      case Long integer -> { return hashLong(integer); }
      case BigInteger integer -> { return hashBigInteger(integer); }
      case Double floating -> { return hashDouble(floating); }
      case String string -> { return hashString(string); }
      case PyTuple tuple -> { return hashTuple(tuple); }
      case PyList<?> _ -> throw unhashable("list");
      case PyDict<?,?> _ -> throw unhashable("dict");
      case PySet<?> set -> {
        if (!set.isFrozen()) {
          throw unhashable("set");
        }
        return set.hashCode();
      }
      case PyDictView view -> {
        return switch (view.kind()) {
          case KEYS -> throw unhashable("dict_keys");
          case ITEMS -> throw unhashable("dict_items");
          case VALUES -> hashIdentity(view);
        };
      }
      case PyRange range -> { return hashTuple(RangeIntrinsics.canonicalTuple(range)); }
      case PySlice slice -> { return hashTuple(slice.asTuple()); }
      case PyNone _, PyEllipsis _, PyType _, PyFunction _, PyGenerator _ -> { return hashIdentity(value); }
      case PyForeignObject foreign -> { return ForeignIntrinsics.hash(foreign); }
      default -> throw unconvertible(value);
    }
  }

  private static long hashLong(long value) {
    // For Long.MIN_VALUE, -value overflows back to itself; unsigned remainder handles it.
    var magnitude = value < 0 ? -value : value;
    var hash = Long.remainderUnsigned(magnitude, HASH_MODULUS);
    if (value < 0) {
      hash = -hash;
    }
    return hash == -1L ? -2L : hash;
  }

  private static long hashBigInteger(BigInteger value) {
    var hash = value.abs().mod(BIG_HASH_MODULUS).longValue();
    if (value.signum() < 0) {
      hash = -hash;
    }
    return hash == -1L ? -2L : hash;
  }

  /// CPython's _Py_HashDouble. Integral floats have the same hash as equal integers.
  private static long hashDouble(double value) {
    if (Double.isNaN(value)) {
      return Double.doubleToRawLongBits(value);
    }
    if (Double.isInfinite(value)) {
      return value > 0 ? HASH_INF : -HASH_INF;
    }
    if (value == 0.0d) {  // also -0.0
      return 0L;
    }

    var abs = Math.abs(value);
    var exponent = Math.getExponent(abs) + 1;  // frexp exponent
    if (exponent == Double.MIN_EXPONENT) {
      // subnormal: normalize before extracting the frexp mantissa
      exponent = Math.getExponent(Math.scalb(abs, 54)) + 1 - 54;
    }
    var mantissa = Math.scalb(abs, -exponent);  // in [0.5, 1)
    var hash = 0L;
    while (mantissa != 0.0d) {
      hash = rotate61(hash, HASH_SHIFT);
      mantissa *= (1L << HASH_SHIFT);
      var chunk = (long) mantissa;
      mantissa -= chunk;
      hash += chunk;
      if (hash >= HASH_MODULUS) {
        hash -= HASH_MODULUS;
      }
      exponent -= HASH_SHIFT;
    }

    var rotation = exponent >= 0
        ? exponent % HASH_BITS
        : HASH_BITS - 1 - ((-1 - exponent) % HASH_BITS);
    hash = rotate61(hash, rotation);
    if (value < 0.0d) {
      hash = -hash;
    }
    return hash == -1L ? -2L : hash;
  }

  private static long rotate61(long value, int distance) {
    if (distance == 0) {
      return value;
    }
    return ((value << distance) & HASH_MODULUS) | (value >>> (HASH_BITS - distance));
  }

  /// Unspecified value: Java's cached String hash, spread over 64 bits (a plain int to long
  /// widening would leave the high bits as copies of the sign bit, which hurts a table that
  /// uses CPython-style perturbation). Equal strings have equal hashes.
  private static long hashString(String string) {
    var hash = (long) string.hashCode() * 0x9E3779B97F4A7C15L;
    hash ^= hash >>> 32;
    return hash == -1L ? -2L : hash;
  }

  /// Unspecified value: the xxHash-based combiner CPython uses since 3.8.
  /// Equal tuples have equal hashes.
  private static long hashTuple(PyTuple tuple) {
    var size = TupleIntrinsics.$size$(tuple);
    var accumulator = XXPRIME_5;
    for (var i = 0; i < size; i++) {
      var itemHash = $hash$(TupleIntrinsics.$get$(tuple, i));
      accumulator += itemHash * XXPRIME_2;
      accumulator = Long.rotateLeft(accumulator, 31);
      accumulator *= XXPRIME_1;
    }
    accumulator += size ^ (XXPRIME_5 ^ 3527539L);
    return accumulator == -1L ? 1546275796L : accumulator;
  }

  private static long hashIdentity(Object value) {
    return ((long) System.identityHashCode(value.getClass())) << 32L |
        (long) System.identityHashCode(value);
  }

  private static PyTypeError unhashable(String typeName) {
    return new PyTypeError("unhashable type: '" + typeName + "'");
  }

  private static PyUnconvertibleError unconvertible(Object value) {
    return new PyUnconvertibleError("can not hash a non canonical value" + ": " + value.getClass().getName());
  }
}