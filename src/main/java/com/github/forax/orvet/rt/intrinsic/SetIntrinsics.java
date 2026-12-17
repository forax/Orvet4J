package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFrozenSet;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PyTypeError;

import java.util.Map;
import java.util.Objects;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;
import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.unsupportedOperands;

/// Python-set operations. Storage mechanics live in [PySet]; a [PyFrozenSet] reuses the same
/// implementations on its (immutable) delegate set, wrapping the results into new frozensets.
///
/// The methods that accept an arbitrary iterable (`union`, `update`, `intersection`, ... or the
/// is* predicates) convert each argument to a temporary PySet first: every element of a set
/// argument is hashable, and iterating an arbitrary iterable twice is not possible anyway.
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

  /// Python `item in set`, called by the generic containment intrinsic.
  @Intrinsic
  public static boolean $in$(PySet<?> set, Object item) {
    Objects.requireNonNull(item);
    return set.contains(item);
  }

  /// Python `item in frozenset`, called by the generic containment intrinsic.
  @Intrinsic
  public static boolean $in$(PyFrozenSet<?> frozen, Object item) {
    Objects.requireNonNull(item);
    return frozen.contains(item);
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PySet.class, name, 0, EMPTY, 0, parameterNames);
  }

  static PyFunction method(String name, int flags, Object[] defaults, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PySet.class, name, flags, defaults, 0, parameterNames);
  }

  static PyFunction frozenMethod(String name, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PyFrozenSet.class, name, 0, EMPTY, 0, parameterNames);
  }

  static PyFunction frozenMethod(String name, int flags, Object[] defaults, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PyFrozenSet.class, name, flags, defaults, 0, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        Map.entry("add", method("add", "self", "value")),
        Map.entry("clear", method("clear", "self")),
        Map.entry("copy", method("copy", "self")),
        Map.entry("difference", method("difference", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("difference_update", method("difference_update", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("discard", method("discard", "self", "value")),
        Map.entry("intersection", method("intersection", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("intersection_update", method("intersection_update", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("isdisjoint", method("isdisjoint", "self", "other")),
        Map.entry("issubset", method("issubset", "self", "other")),
        Map.entry("issuperset", method("issuperset", "self", "other")),
        Map.entry("pop", method("pop", "self")),
        Map.entry("remove", method("remove", "self", "value")),
        Map.entry("symmetric_difference", method("symmetric_difference", "self", "other")),
        Map.entry("symmetric_difference_update", method("symmetric_difference_update", "self", "other")),
        Map.entry("union", method("union", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("update", method("update", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("__contains__", method("__contains__", "self", "value"))
    );
  }

  /// The methods of a frozenset: the non-mutating methods only, a mutating call raises
  /// an AttributeError like in CPython.
  public static Map<String, PyFunction> frozenMethodMap() {
    return Map.ofEntries(
        Map.entry("copy", frozenMethod("copy", "self")),
        Map.entry("difference", frozenMethod("difference", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("intersection", frozenMethod("intersection", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("isdisjoint", frozenMethod("isdisjoint", "self", "other")),
        Map.entry("issubset", frozenMethod("issubset", "self", "other")),
        Map.entry("issuperset", frozenMethod("issuperset", "self", "other")),
        Map.entry("symmetric_difference", frozenMethod("symmetric_difference", "self", "other")),
        Map.entry("union", frozenMethod("union", PyFunction.VARARGS, EMPTY, "self")),
        Map.entry("__contains__", frozenMethod("__contains__", "self", "value"))
    );
  }


  // -- methods of a mutable set

  public static Object _add_(PySet<?> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    setOf(set).add(value);
    return PyNone.INSTANCE;
  }

  public static Object _clear_(PySet<?> set) {
    Objects.requireNonNull(set);
    set.clear();
    return PyNone.INSTANCE;
  }

  public static Object _copy_(PySet<?> set) {
    Objects.requireNonNull(set);
    return set.copy();
  }

  public static Object _difference_(PySet<?> set, Object[] others) {
    Objects.requireNonNull(set);
    var result = setOf(set).copy();
    for (var other : others) {
      discardAll(result, other);
    }
    return result;
  }

  public static Object _difference_update_(PySet<?> set, Object[] others) {
    Objects.requireNonNull(set);
    for (var other : others) {
      discardAll(setOf(set), other);
    }
    return PyNone.INSTANCE;
  }

  public static Object _discard_(PySet<?> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    setOf(set).discard(value);
    return PyNone.INSTANCE;
  }

  public static Object _intersection_(PySet<?> set, Object[] others) {
    Objects.requireNonNull(set);
    var result = setOf(set).copy();
    for (var other : others) {
      result = keepOnly(result, other);
    }
    return result;
  }

  public static Object _intersection_update_(PySet<?> set, Object[] others) {
    Objects.requireNonNull(set);
    var self = setOf(set);
    for (var other : others) {
      var kept = keepOnly(self, other);
      self.clear();
      self.ior(kept);
    }
    return PyNone.INSTANCE;
  }

  public static Object _isdisjoint_(PySet<?> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    return set.isdisjoint(toSet(other));
  }

  public static Object _issubset_(PySet<?> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    return set.issubset(toSet(other));
  }

  public static Object _issuperset_(PySet<?> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    return set.issuperset(toSet(other));
  }

  public static Object _pop_(PySet<?> set) {
    Objects.requireNonNull(set);
    return set.pop();
  }

  public static Object _remove_(PySet<?> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    setOf(set).remove(value);
    return PyNone.INSTANCE;
  }

  public static Object _symmetric_difference_(PySet<?> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    var result = setOf(set).copy();
    result.ixor(toSet(other));
    return result;
  }

  public static Object _symmetric_difference_update_(PySet<?> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    setOf(set).ixor(toSet(other));
    return PyNone.INSTANCE;
  }

  public static Object _union_(PySet<?> set, Object[] others) {
    Objects.requireNonNull(set);
    var result = setOf(set).copy();
    for (var other : others) {
      addAll(result, other);
    }
    return result;
  }

  public static Object _update_(PySet<?> set, Object[] others) {
    Objects.requireNonNull(set);
    for (var other : others) {
      addAll(setOf(set), other);
    }
    return PyNone.INSTANCE;
  }

  public static Object ___contains___(PySet<?> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    return set.contains(value);
  }


  // -- methods of a frozenset (the same semantics, wrapped into frozensets)

  public static Object _copy_(PyFrozenSet<?> frozen) {
    Objects.requireNonNull(frozen);
    return PyFrozenSet.of(frozen.delegate().copy());
  }

  public static Object _difference_(PyFrozenSet<?> frozen, Object[] others) {
    Objects.requireNonNull(frozen);
    var result = setOf(frozen.delegate()).copy();
    for (var other : others) {
      discardAll(result, other);
    }
    return PyFrozenSet.of(result);
  }

  public static Object _intersection_(PyFrozenSet<?> frozen, Object[] others) {
    Objects.requireNonNull(frozen);
    var result = setOf(frozen.delegate()).copy();
    for (var other : others) {
      result = keepOnly(result, other);
    }
    return PyFrozenSet.of(result);
  }

  public static Object _isdisjoint_(PyFrozenSet<?> frozen, Object other) {
    Objects.requireNonNull(frozen);
    Objects.requireNonNull(other);
    return frozen.delegate().isdisjoint(toSet(other));
  }

  public static Object _issubset_(PyFrozenSet<?> frozen, Object other) {
    Objects.requireNonNull(frozen);
    Objects.requireNonNull(other);
    return frozen.delegate().issubset(toSet(other));
  }

  public static Object _issuperset_(PyFrozenSet<?> frozen, Object other) {
    Objects.requireNonNull(frozen);
    Objects.requireNonNull(other);
    return frozen.delegate().issuperset(toSet(other));
  }

  public static Object _symmetric_difference_(PyFrozenSet<?> frozen, Object other) {
    Objects.requireNonNull(frozen);
    Objects.requireNonNull(other);
    var result = setOf(frozen.delegate()).copy();
    result.ixor(toSet(other));
    return PyFrozenSet.of(result);
  }

  public static Object _union_(PyFrozenSet<?> frozen, Object[] others) {
    Objects.requireNonNull(frozen);
    var result = setOf(frozen.delegate()).copy();
    for (var other : others) {
      addAll(result, other);
    }
    return PyFrozenSet.of(result);
  }

  public static Object ___contains___(PyFrozenSet<?> frozen, Object value) {
    Objects.requireNonNull(frozen);
    Objects.requireNonNull(value);
    return frozen.contains(value);
  }


  // -- operators, called by the arithmetic intrinsics

  /// Python `set | other`, the result is a new mutable set.
  public static Object bitOr(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("|", left, right);
    }
    return setOf(left).or(other);
  }

  /// Python `frozenset | other`, the result is a new frozenset.
  public static Object bitOr(PyFrozenSet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("|", left, right);
    }
    return PyFrozenSet.of(setOf(left.delegate()).or(other));
  }

  /// Python `set & other`, the result is a new mutable set.
  public static Object bitAnd(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("&", left, right);
    }
    return setOf(left).and(other);
  }

  /// Python `frozenset & other`, the result is a new frozenset.
  public static Object bitAnd(PyFrozenSet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("&", left, right);
    }
    return PyFrozenSet.of(setOf(left.delegate()).and(other));
  }

  /// Python `set ^ other`, the result is a new mutable set.
  public static Object bitXor(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("^", left, right);
    }
    return setOf(left).xor(other);
  }

  /// Python `frozenset ^ other`, the result is a new frozenset.
  public static Object bitXor(PyFrozenSet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("^", left, right);
    }
    return PyFrozenSet.of(setOf(left.delegate()).xor(other));
  }

  /// Python `set - other`, the result is a new mutable set.
  public static Object difference(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("-", left, right);
    }
    return setOf(left).sub(other);
  }

  /// Python `frozenset - other`, the result is a new frozenset.
  public static Object difference(PyFrozenSet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("-", left, right);
    }
    return PyFrozenSet.of(setOf(left.delegate()).sub(other));
  }

  /// Python `set |= other`: mutates and returns the receiver.
  public static Object inPlaceOr(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    addAll(setOf(left), right);
    return left;
  }

  /// Python `frozenset |= other`: immutable, falls back to the binary operator like in CPython.
  public static Object inPlaceOr(PyFrozenSet<?> left, Object right) {
    return bitOr(left, right);
  }

  /// Python `set &= other`: mutates and returns the receiver.
  public static Object inPlaceAnd(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("&=", left, right);
    }
    return setOf(left).iand(other);
  }

  /// Python `frozenset &= other`: immutable, falls back to the binary operator like in CPython.
  public static Object inPlaceAnd(PyFrozenSet<?> left, Object right) {
    return bitAnd(left, right);
  }

  /// Python `set ^= other`: mutates and returns the receiver.
  public static Object inPlaceXor(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("^=", left, right);
    }
    return setOf(left).ixor(other);
  }

  /// Python `frozenset ^= other`: immutable, falls back to the binary operator like in CPython.
  public static Object inPlaceXor(PyFrozenSet<?> left, Object right) {
    return bitXor(left, right);
  }

  /// Python `set -= other`: mutates and returns the receiver.
  public static Object inPlaceDifference(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = asSetOrNull(right);
    if (other == null) {
      throw unsupportedOperands("-=", left, right);
    }
    return setOf(left).isub(other);
  }

  /// Python `frozenset -= other`: immutable, falls back to the binary operator like in CPython.
  public static Object inPlaceDifference(PyFrozenSet<?> left, Object right) {
    return difference(left, right);
  }


  // -- subset/superset ordering, called by the comparison intrinsics

  /// Python `set < other` (a proper subset); `other` must be a set or a frozenset.
  public static boolean lessThan(PySet<?> left, Object right) {
    return setOrder("<", left, right, false, true);
  }

  /// Python `frozenset < other` (a proper subset); `other` must be a set or a frozenset.
  public static boolean lessThan(PyFrozenSet<?> left, Object right) {
    return setOrder("<", left, right, false, true);
  }

  /// Python `set <= other` (a subset); `other` must be a set or a frozenset.
  public static boolean lessOrEqual(PySet<?> left, Object right) {
    return setOrder("<=", left, right, false, false);
  }

  /// Python `frozenset <= other` (a subset); `other` must be a set or a frozenset.
  public static boolean lessOrEqual(PyFrozenSet<?> left, Object right) {
    return setOrder("<=", left, right, false, false);
  }

  /// Python `set > other` (a proper superset); `other` must be a set or a frozenset.
  public static boolean greaterThan(PySet<?> left, Object right) {
    return setOrder(">", left, right, true, true);
  }

  /// Python `frozenset > other` (a proper superset); `other` must be a set or a frozenset.
  public static boolean greaterThan(PyFrozenSet<?> left, Object right) {
    return setOrder(">", left, right, true, true);
  }

  /// Python `set >= other` (a superset); `other` must be a set or a frozenset.
  public static boolean greaterOrEqual(PySet<?> left, Object right) {
    return setOrder(">=", left, right, true, false);
  }

  /// Python `frozenset >= other` (a superset); `other` must be a set or a frozenset.
  public static boolean greaterOrEqual(PyFrozenSet<?> left, Object right) {
    return setOrder(">=", left, right, true, false);
  }

  /// Python `set == frozenset`: two sets with the same members are equal, whatever their types.
  public static boolean equals(PyFrozenSet<?> left, PySet<?> right) {
    return left.delegate().equals(right);
  }

  /// Subset/superset ordering; a superset ordering compares `left >= other`, a subset ordering
  /// `left <= other`, and a proper one also requires the sizes to differ (so the sets differ).
  private static boolean setOrder(String symbol, Object left, Object right,
                                  boolean superset, boolean proper) {
    var self = asSetOrNull(left);
    var other = asSetOrNull(right);
    if (self == null || other == null) {
      throw new PyTypeError("'" + symbol + "' not supported between instances of '"
          + typeName(left) + "' and '" + typeName(right) + "'");
    }
    var ordered = superset ? self.issuperset(other) : self.issubset(other);
    return ordered && (!proper || self.size() != other.size());
  }


  // -- shared iterable helpers

  /// Adds every element of `iterable` (a set, a frozenset or any iterable) into `set`.
  public static void addAll(PySet<Object> set, Object iterable) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(iterable);
    switch (iterable) {
      case PySet<?> other -> set.ior(other);
      case PyFrozenSet<?> frozen -> set.ior(frozen.delegate());
      default -> {
        var iterator = IteratorIntrinsics.$iterator$(iterable);
        Object item;
        while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
          set.add(item);
        }
      }
    }
  }

  /// Removes every element of `iterable` from `set` (an element absent from `set` is ignored).
  private static void discardAll(PySet<Object> set, Object iterable) {
    switch (iterable) {
      case PySet<?> other -> set.isub(other);
      case PyFrozenSet<?> frozen -> set.isub(frozen.delegate());
      default -> {
        var iterator = IteratorIntrinsics.$iterator$(iterable);
        Object item;
        while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
          set.discard(item);
        }
      }
    }
  }

  /// The elements of `set` that are also in `iterable`, as a new set (the order of `set`).
  private static PySet<Object> keepOnly(PySet<?> set, Object iterable) {
    return setOf(set).and(toSet(iterable));
  }

  /// The elements of `iterable` as a new set. A PySet/PyFrozenSet argument is returned as is
  /// (or as its delegate), so the result must never be mutated; any other iterable is consumed
  /// once into a fresh set.
  private static PySet<Object> toSet(Object iterable) {
    Objects.requireNonNull(iterable);
    return switch (iterable) {
      case PySet<?> other -> setOf(other);
      case PyFrozenSet<?> frozen -> setOf(frozen.delegate());
      default -> {
        var result = new PySet<>();
        var iterator = IteratorIntrinsics.$iterator$(iterable);
        Object item;
        while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
          result.add(item);
        }
        yield result;
      }
    };
  }

  private static PySet<Object> asSetOrNull(Object value) {
    return switch (value) {
      case PySet<?> set -> setOf(set);
      case PyFrozenSet<?> frozen -> setOf(frozen.delegate());
      default -> null;
    };
  }

  @SuppressWarnings("unchecked")
  private static PySet<Object> setOf(PySet<?> set) {
    return (PySet<Object>) set;
  }
}
