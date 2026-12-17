package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PyTypeError;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;
import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.unsupportedOperands;

/// Python-set operations, shared by the mutable `set` and the frozen `frozenset`: both Python
/// types are represented by the same [PySet] class, distinguished by [PySet#isFrozen()].
///
/// The methods that accept an arbitrary iterable (`union`, `update`, `intersection`, ... or the
/// is* predicates) convert each argument to a temporary PySet first: every element of a set
/// argument is hashable, and iterating an arbitrary iterable twice is not possible anyway.
public final class SetIntrinsics {
  private SetIntrinsics() {
    throw new AssertionError();
  }

  /// Called by the runtime to create a new mutable set.
  @SuppressWarnings("unused")
  public static <E> PySet<E> newSet() {
    return new PySet<>();
  }

  public static boolean equals(PySet<?> left, PySet<?> right) {
    // PySet.equals compares with the stored hashes, so __hash__ is not called again
    return left == right || left.equals(right);
  }

  /// Python `item in set`/`item in frozenset`, called by the generic containment intrinsic.
  @Intrinsic
  public static boolean $in$(PySet<?> set, Object item) {
    Objects.requireNonNull(item);
    return set.contains(item);
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PySet.class, name, 0, EMPTY, 0, parameterNames);
  }

  static PyFunction method(String name, int flags, Object[] defaults, String... parameterNames) {
    return RT.defineMethodFunction(SetIntrinsics.class, PySet.class, name, flags, defaults, 0, parameterNames);
  }


  private static final Map<String, PyFunction> METHOD_MAP;
  private static final Map<String, PyFunction> FROZEN_METHOD_MAP;
  static {
    var methodMap = Map.ofEntries(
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
    METHOD_MAP = methodMap;

    var nonMutatingMethods = Set.of(
        "copy", "difference", "intersection", "isdisjoint", "issubset",
        "issuperset", "symmetric_difference", "union", "__contains__");
    var frozenMap = new HashMap<String, PyFunction>();
    for (var entry : methodMap.entrySet()) {
      var name = entry.getKey();
      if (nonMutatingMethods.contains(name)) {
        frozenMap.put(name, entry.getValue());
      }
    }
    FROZEN_METHOD_MAP = Collections.unmodifiableMap(frozenMap);
  }

  /// The methods of a mutable set.
  public static Map<String, PyFunction> methodMap() {
    return METHOD_MAP;
  }

  // The methods of a frozenset.
  public static Map<String, PyFunction> frozenMethodMap() {
    return FROZEN_METHOD_MAP;
  }


  // -- methods of a set (mutable or frozen)

  public static Object _add_(PySet<Object> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    set.add(value);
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

  public static Object _difference_(PySet<Object> set, Object[] others) {
    Objects.requireNonNull(set);
    var result = set.mutableCopy();
    for (var other : others) {
      discardAll(result, other);
    }
    return set.isFrozen() ? result.freeze() : result;
  }

  public static Object _difference_update_(PySet<Object> set, Object[] others) {
    Objects.requireNonNull(set);
    for (var other : others) {
      discardAll(set, other);
    }
    return PyNone.INSTANCE;
  }

  public static Object _discard_(PySet<Object> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    set.discard(value);
    return PyNone.INSTANCE;
  }

  public static Object _intersection_(PySet<Object> set, Object[] others) {
    Objects.requireNonNull(set);
    var result = set.mutableCopy();
    for (var other : others) {
      result = keepOnly(result, other);
    }
    return set.isFrozen() ? result.freeze() : result;
  }

  public static Object _intersection_update_(PySet<Object> set, Object[] others) {
    Objects.requireNonNull(set);
    for (var other : others) {
      var kept = keepOnly(set, other);
      set.clear();
      set.ior(kept);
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

  public static Object _remove_(PySet<Object> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    set.remove(value);
    return PyNone.INSTANCE;
  }

  public static Object _symmetric_difference_(PySet<Object> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    var result = set.mutableCopy();
    result.ixor(toSet(other));
    return set.isFrozen() ? result.freeze() : result;
  }

  public static Object _symmetric_difference_update_(PySet<Object> set, Object other) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(other);
    set.ixor(toSet(other));
    return PyNone.INSTANCE;
  }

  public static Object _union_(PySet<Object> set, Object[] others) {
    Objects.requireNonNull(set);
    var result = set.mutableCopy();
    for (var other : others) {
      addAll(result, other);
    }
    return set.isFrozen() ? result.freeze() : result;
  }

  public static Object _update_(PySet<Object> set, Object[] others) {
    Objects.requireNonNull(set);
    for (var other : others) {
      addAll(set, other);
    }
    return PyNone.INSTANCE;
  }

  public static Object ___contains___(PySet<?> set, Object value) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(value);
    return set.contains(value);
  }


  // -- operators, called by the arithmetic intrinsics

  /// Python `set | other`/`frozenset | other`: a new set that keeps the frozen/mutable status
  /// of the receiver.
  @SuppressWarnings("unchecked")
  public static Object bitOr(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("|", left, right);
    };
    return ((PySet<Object>) left).or(other);
  }

  /// Python `set & other`/`frozenset & other`: a new set that keeps the frozen/mutable status
  /// of the receiver.
  @SuppressWarnings("unchecked")
  public static Object bitAnd(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("&", left, right);
    };
    return ((PySet<Object>) left).and(other);
  }

  /// Python `set ^ other`/`frozenset ^ other`: a new set that keeps the frozen/mutable status
  /// of the receiver.
  @SuppressWarnings("unchecked")
  public static Object bitXor(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("^", left, right);
    };
    return ((PySet<Object>) left).xor(other);
  }

  /// Python `set - other`/`frozenset - other`: a new set that keeps the frozen/mutable status
  /// of the receiver.
  @SuppressWarnings("unchecked")
  public static Object difference(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("-", left, right);
    };
    return ((PySet<Object>) left).sub(other);
  }

  /// Python `set |= other`: mutates and returns the receiver; on a frozen set, immutable,
  /// falls back to the binary operator like in CPython, producing a new frozen result.
  @SuppressWarnings("unchecked")
  public static Object inPlaceOr(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    if (left.isFrozen()) {
      return bitOr(left, right);
    }
    addAll((PySet<Object>) left, right);
    return left;
  }

  /// Python `set &= other`: mutates and returns the receiver; on a frozen set, immutable,
  /// falls back to the binary operator like in CPython, producing a new frozen result.
  @SuppressWarnings("unchecked")
  public static Object inPlaceAnd(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    if (left.isFrozen()) {
      return bitAnd(left, right);
    }
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("&=", left, right);
    };
    return ((PySet<Object>) left).iand(other);
  }

  /// Python `set ^= other`: mutates and returns the receiver; on a frozen set, immutable,
  /// falls back to the binary operator like in CPython, producing a new frozen result.
  @SuppressWarnings("unchecked")
  public static Object inPlaceXor(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    if (left.isFrozen()) {
      return bitXor(left, right);
    }
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("^=", left, right);
    };
    return ((PySet<Object>) left).ixor(other);
  }

  /// Python `set -= other`: mutates and returns the receiver; on a frozen set, immutable,
  /// falls back to the binary operator like in CPython, producing a new frozen result.
  @SuppressWarnings("unchecked")
  public static Object inPlaceDifference(PySet<?> left, Object right) {
    Objects.requireNonNull(left);
    if (left.isFrozen()) {
      return difference(left, right);
    }
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedOperands("-=", left, right);
    };
    return ((PySet<Object>) left).isub(other);
  }


  // -- subset/superset ordering, called by the comparison intrinsics

  /// Python `set < other`/`frozenset < other` (a proper subset); `other` must be a set or a frozenset.
  public static boolean lessThan(PySet<?> left, Object right) {
    return setOrder("<", left, right, false, true);
  }

  /// Python `set <= other`/`frozenset <= other` (a subset); `other` must be a set or a frozenset.
  public static boolean lessOrEqual(PySet<?> left, Object right) {
    return setOrder("<=", left, right, false, false);
  }

  /// Python `set > other`/`frozenset > other` (a proper superset); `other` must be a set or a frozenset.
  public static boolean greaterThan(PySet<?> left, Object right) {
    return setOrder(">", left, right, true, true);
  }

  /// Python `set >= other`/`frozenset >= other` (a superset); `other` must be a set or a frozenset.
  public static boolean greaterOrEqual(PySet<?> left, Object right) {
    return setOrder(">=", left, right, true, false);
  }

  /// Subset/superset ordering; a superset ordering compares `left >= other`, a subset ordering
  /// `left <= other`, and a proper one also requires the sizes to differ (so the sets differ).
  private static boolean setOrder(String symbol, PySet<?> self, Object right,
                                  boolean superset, boolean proper) {
    var other = switch (right) {
      case PySet<?> set -> set;
      default -> throw unsupportedSymbol(symbol, self, right);
    };
    var ordered = superset ? self.issuperset(other) : self.issubset(other);
    return ordered && (!proper || self.size() != other.size());
  }

  private static PyTypeError unsupportedSymbol(String symbol, Object left, Object right) {
    throw new PyTypeError("'" + symbol + "' not supported between instances of '"
        + typeName(left) + "' and '" + typeName(right) + "'");
  }


  // -- shared iterable helpers

  /// Adds every element of `iterable` (a set or any iterable) into `set`.
  public static void addAll(PySet<Object> set, Object iterable) {
    Objects.requireNonNull(set);
    Objects.requireNonNull(iterable);
    switch (iterable) {
      case PySet<?> other -> set.ior(other);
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
  @SuppressWarnings("unchecked")
  private static PySet<Object> keepOnly(PySet<?> set, Object iterable) {
    return ((PySet<Object>) set).and(toSet(iterable));
  }

  /// The elements of `iterable` as a new set. A PySet argument is returned as is, so the result
  /// must never be mutated; any other iterable is consumed once into a fresh set.
  private static PySet<?> toSet(Object iterable) {
    Objects.requireNonNull(iterable);
    return switch (iterable) {
      case PySet<?> other -> other;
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
}
