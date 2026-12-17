package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyDictView;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyFrozenSet;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyIterator;
import com.github.forax.orvet.rt.PyIterator.BigRangeIterator;
import com.github.forax.orvet.rt.PyIterator.DictIterator;
import com.github.forax.orvet.rt.PyIterator.DictViewIterator;
import com.github.forax.orvet.rt.PyIterator.ListIterator;
import com.github.forax.orvet.rt.PyIterator.SetIterator;
import com.github.forax.orvet.rt.PyIterator.SmallRangeIterator;
import com.github.forax.orvet.rt.PyIterator.StringIterator;
import com.github.forax.orvet.rt.PyIterator.TupleIterator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PyTypeError;

import java.util.Map;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

/// The protocol of {@code for}: {@code $iterator$} once, then {@code $next$} until Java null.
public final class IteratorIntrinsics {
  private IteratorIntrinsics() { throw new AssertionError(); }

  @Intrinsic
  public static Object $iterator$(Object iterable) {
    switch (iterable) {
      case PyTuple tuple -> { return new TupleIterator(tuple); }
      case String string -> { return new StringIterator(string); }
      case PyList<?> list -> { return new ListIterator(list); }
      case PyDict<?,?> dict -> { return new DictIterator(dict); }
      case PyDictView view -> { return new DictViewIterator(view.dict(), view.kind()); }
      case PySet<?> set -> { return new SetIterator(set); }
      case PyFrozenSet<?> frozen -> { return new SetIterator(frozen.delegate()); }
      case PyIterator iterator -> { return iterator; }
      case PyRange.PyRangeSmall r -> { return new SmallRangeIterator(r); }
      case PyRange.PyRangeBig r -> { return new BigRangeIterator(r); }
      case PyForeignObject foreign -> { return ForeignIntrinsics.iterator(foreign); }
      default -> throw new PyTypeError("'" + typeName(iterable) + "' object is not iterable");
    }
  }

  /// The iterator of the right-hand side of an unpacking assignment.
  ///
  /// Same protocol as [#$iterator$], except the error message.
  @Intrinsic
  public static Object $unpackIterator$(Object sequence) {
    switch (sequence) {
      case PyTuple tuple -> { return new TupleIterator(tuple); }
      case String string -> { return new StringIterator(string); }
      case PyList<?> list -> { return new ListIterator(list); }
      case PyDict<?,?> dict -> { return new DictIterator(dict); }
      case PyDictView view -> { return new DictViewIterator(view.dict(), view.kind()); }
      case PySet<?> set -> { return new SetIterator(set); }
      case PyFrozenSet<?> frozen -> { return new SetIterator(frozen.delegate()); }
      case PyRange.PyRangeSmall r -> { return new SmallRangeIterator(r); }
      case PyRange.PyRangeBig r -> { return new BigRangeIterator(r); }
      case PyForeignObject foreign -> { return ForeignIntrinsics.iterator(foreign); }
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
      case PyIterator.ForeignIterator it -> { return it.next(); }
      default -> throw new PyTypeError("'" + typeName(iterator) + "' object has no next");
    }
  }


  // -- method table

  private static final Object[] EMPTY = new Object[0];

  static PyFunction method(String name, String... parameterNames) {
    return RT.defineMethodFunction(IteratorIntrinsics.class, PyIterator.class, name, 0, EMPTY, 0, parameterNames);
  }

  public static Map<String, PyFunction> methodMap() {
    return Map.ofEntries(
        Map.entry("__next__", method("__next__", "self"))
    );
  }

  /// Python `iterator.__next__()`.
  public static Object ___next___(PyIterator iterator) {
    return $next$(iterator);
  }
}