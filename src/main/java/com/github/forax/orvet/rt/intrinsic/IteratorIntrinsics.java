package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyDictView;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyIterator;
import com.github.forax.orvet.rt.PyIterator.BigRangeIterator;
import com.github.forax.orvet.rt.PyIterator.DictIterator;
import com.github.forax.orvet.rt.PyIterator.DictViewIterator;
import com.github.forax.orvet.rt.PyIterator.EnumerateIterator;
import com.github.forax.orvet.rt.PyIterator.FilterIterator;
import com.github.forax.orvet.rt.PyIterator.ForeignIterator;
import com.github.forax.orvet.rt.PyIterator.ListIterator;
import com.github.forax.orvet.rt.PyIterator.MapIterator;
import com.github.forax.orvet.rt.PyIterator.ReversedDictIterator;
import com.github.forax.orvet.rt.PyIterator.ReversedDictViewIterator;
import com.github.forax.orvet.rt.PyIterator.ReversedListIterator;
import com.github.forax.orvet.rt.PyIterator.ReversedStringIterator;
import com.github.forax.orvet.rt.PyIterator.ReversedTupleIterator;
import com.github.forax.orvet.rt.PyIterator.SetIterator;
import com.github.forax.orvet.rt.PyIterator.SmallRangeIterator;
import com.github.forax.orvet.rt.PyIterator.StringIterator;
import com.github.forax.orvet.rt.PyIterator.TupleIterator;
import com.github.forax.orvet.rt.PyIterator.ZipIterator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyTypeError;

import java.util.Map;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

/// The protocol of {@code for}: {@code $iterator$} once, then {@code $next$} until Java null.
public final class IteratorIntrinsics {
  private IteratorIntrinsics() { throw new AssertionError(); }

  @Intrinsic
  public static Object $iterator$(Object iterable) {
    switch (iterable) {
      case PyTuple tuple -> { return new TupleIterator(tuple, null); }
      case String string -> { return new StringIterator(string, null); }
      case PyList<?> list -> { return new ListIterator(list, null); }
      case PyDict<?,?> dict -> { return new DictIterator(dict, null); }
      case PyDictView view -> { return new DictViewIterator(view.dict(), view.kind(), null); }
      case PySet<?> set -> { return new SetIterator(set, null); }
      case PyIterator iterator -> { return iterator; }
      case PyRange.PyRangeSmall r -> { return new SmallRangeIterator(r, null); }
      case PyRange.PyRangeBig r -> { return new BigRangeIterator(r, null); }
      case PyForeignObject foreign -> { return ForeignIntrinsics.iterator(foreign, null); }
      default -> throw new PyTypeError("'" + typeName(iterable) + "' object is not iterable");
    }
  }

  @Intrinsic
  public static Object externalIterator(Object iterable) {
    switch (iterable) {
      case PyTuple tuple -> { return new TupleIterator(tuple, Thread.currentThread()); }
      case String string -> { return new StringIterator(string, Thread.currentThread()); }
      case PyList<?> list -> { return new ListIterator(list, Thread.currentThread()); }
      case PyDict<?,?> dict -> { return new DictIterator(dict, Thread.currentThread()); }
      case PyDictView view -> { return new DictViewIterator(view.dict(), view.kind(), Thread.currentThread()); }
      case PySet<?> set -> { return new SetIterator(set, Thread.currentThread()); }
      case PyIterator iterator -> { return iterator; }
      case PyRange.PyRangeSmall r -> { return new SmallRangeIterator(r, Thread.currentThread()); }
      case PyRange.PyRangeBig r -> { return new BigRangeIterator(r, Thread.currentThread()); }
      case PyForeignObject foreign -> { return ForeignIntrinsics.iterator(foreign, Thread.currentThread()); }
      default -> throw new PyTypeError("'" + typeName(iterable) + "' object is not iterable");
    }
  }

  /// The iterator of the right-hand side of an unpacking assignment.
  ///
  /// Same protocol as [#$iterator$], except the error message.
  @Intrinsic
  public static Object $unpackIterator$(Object sequence) {
    switch (sequence) {
      case PyTuple tuple -> { return new TupleIterator(tuple, null); }
      case String string -> { return new StringIterator(string, null); }
      case PyList<?> list -> { return new ListIterator(list, null); }
      case PyDict<?,?> dict -> { return new DictIterator(dict, null); }
      case PyDictView view -> { return new DictViewIterator(view.dict(), view.kind(), null); }
      case PySet<?> set -> { return new SetIterator(set, null); }
      case PyRange.PyRangeSmall r -> { return new SmallRangeIterator(r, null); }
      case PyRange.PyRangeBig r -> { return new BigRangeIterator(r, null); }
      case PyIterator iterator -> { return iterator; }
      case PyForeignObject foreign -> { return ForeignIntrinsics.iterator(foreign, null); }
      default -> throw new PyTypeError("cannot unpack non-iterable " + IntrinsicSupport.typeName(sequence) + " object");
    }
  }

  @Intrinsic
  public static Object $next$(Object iterator) {
    switch (iterator) {
      case StringIterator it -> { return it.next(); }
      case TupleIterator it -> { return it.next(); }
      case ListIterator it -> { return it.next(); }
      case DictIterator it -> { return it.next(); }
      case DictViewIterator it -> { return it.next(); }
      case SetIterator it -> { return it.next(); }
      case SmallRangeIterator it -> { return it.next(); }
      case BigRangeIterator it -> { return it.next(); }
      case ForeignIterator it -> { return it.next(); }
      case EnumerateIterator it -> { return it.next(); }
      case FilterIterator it -> { return it.next(); }
      case MapIterator it -> { return it.next(); }
      case ZipIterator it -> { return it.next(); }
      case ReversedStringIterator it -> { return it.next(); }
      case ReversedTupleIterator it -> { return it.next(); }
      case ReversedListIterator it -> { return it.next(); }
      case ReversedDictIterator it -> { return it.next(); }
      case ReversedDictViewIterator it -> { return it.next(); }
      default -> throw new PyTypeError("'" + typeName(iterator) + "' object has no next");
    }
  }

  /// `reversed(object)`: the reverse iterator of a supported reversible value, owned by
  /// `ownerThread` because the result of `reversed()` always escapes to Python code.
  @Intrinsic
  public static Object $reversedIterator$(Object value) {
    switch (value) {
      case PyTuple tuple -> { return new ReversedTupleIterator(tuple); }
      case PyList<?> list -> { return new ReversedListIterator(list); }
      case String string -> { return new ReversedStringIterator(string); }
      case PyDict<?,?> dict -> { return new ReversedDictIterator(dict); }
      case PyDictView view -> { return new ReversedDictViewIterator(view.dict(), view.kind()); }
      case PyRange.PyRangeSmall range -> { return externalIterator(RangeIntrinsics.reversedRange(range)); }
      case PyRange.PyRangeBig range -> { return externalIterator(RangeIntrinsics.reversedRange(range)); }
      default -> throw new PyTypeError("'" + typeName(value) + "' object is not reversible");
    }
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(IteratorIntrinsics.class, PyIterator.class, name, 0, EMPTY, 0, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        Map.entry("__iter__", method("__iter__", "self")),
        Map.entry("__next__", method("__next__", "self"))
    );
  }

  /// Python `iterator.__iter__()`: an iterator is its own iterator.
  public static Object ___iter___(PyIterator iterator) {
    return iterator;
  }

  /// Python `iterator.__next__()`: the Python-facing boundary of the internal iteration
  /// protocol, which translates the Java null reported at exhaustion into a Python
  /// StopIteration. Internal callers of [#$next$] are not affected and keep receiving null.
  public static Object ___next___(PyIterator iterator) {
    var value = $next$(iterator);
    if (value == null) {
      throw new PyStopIteration();
    }
    return value;
  }
}