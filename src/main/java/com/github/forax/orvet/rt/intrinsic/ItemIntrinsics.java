package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyDictView;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyFrozenSet;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PySlice;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyTypeError;

import java.math.BigInteger;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

public final class ItemIntrinsics {
  private ItemIntrinsics() {
    throw new AssertionError();
  }

  @Intrinsic
  public static long $len$(Object value) {
    switch (value) {
      case String string -> { return string.codePointCount(0, string.length()); }
      case PyTuple tuple -> { return TupleIntrinsics.$size$(tuple); }
      case PyList<?> list -> { return list.size(); }
      case PyDict<?,?> dictionary -> { return DictIntrinsics.$size$(dictionary); }
      case PyDictView view -> { return view.size(); }
      case PySet<?> set -> { return set.size(); }
      case PyFrozenSet<?> frozen -> { return frozen.size(); }
      case PyRange range -> { return RangeIntrinsics.$size$(range); }
      case PyForeignObject foreign -> { return ForeignIntrinsics.length(foreign); }
      default -> throw typeError("object of type '" + typeName(value) + "' has no len()");
    }
  }

  @Intrinsic
  public static Object $getItem$(Object container, Object index) {
    switch (container) {
      case PyList<?> list -> {
        switch (index) {
          case Long longIndex -> { return ListIntrinsics.$get$(list, longIndex); }
          case PySlice slice -> { return ListIntrinsics.$slice$(list, slice); }
          default -> { return ListIntrinsics.$get$(list, $toIndex$(index, "list")); }
        }
      }
      case PyDict<?, ?> dict -> { return DictIntrinsics.$get$(dict, index); }
      case PyTuple tuple -> {
        switch (index) {
          case Long longIndex -> { return TupleIntrinsics.$get$(tuple, longIndex); }
          case PySlice slice -> { return TupleIntrinsics.$slice$(tuple, slice); }
          default -> { return TupleIntrinsics.$get$(tuple, $toIndex$(index, "tuple")); }
        }
      }
      case PyRange range -> { return RangeIntrinsics.$getItem$(range, index); }
      case String string -> { return StringIntrinsics.$getItem$(string, index); }
      default -> { return getItemGeneric(container, index); }
    }
  }

  /// The slow path of item access: a foreign container delegates to `operator.getitem`.
  private static Object getItemGeneric(Object container, Object index) {
    if (container instanceof PyForeignObject foreign) {
      return ForeignIntrinsics.getItem(foreign, index);
    }
    throw new PyTypeError("'" + typeName(container) + "' object is not subscriptable");
  }

  @Intrinsic
  @SuppressWarnings("unchecked")
  public static Object $setItem$(Object container, Object index, Object value) {
    switch (container) {
      case PyList<?> list  -> {
        switch (index) {
          case Long longIndex -> { return ListIntrinsics.$set$((PyList<Object>) list, longIndex, value); }
          case PySlice slice -> { return ListIntrinsics.$setSlice$((PyList<Object>) list, slice, value); }
          default -> { return ListIntrinsics.$set$((PyList<Object>) list, $toIndex$(index, "list"), value); }
        }
      }
      case PyDict<?,?> dict -> { return DictIntrinsics.$set$((PyDict<Object, Object>) dict, index, value); }
      default -> { return setItemGeneric(container, index, value); }
    }
  }

  /// The slow path of item assignment: a foreign container delegates to `operator.setitem`.
  private static Object setItemGeneric(Object container, Object index, Object value) {
    if (container instanceof PyForeignObject foreign) {
      return ForeignIntrinsics.setItem(foreign, index, value);
    }
    throw typeError("'" + typeName(container) + "' does not support item assignment");
  }

  @Intrinsic
  @SuppressWarnings("unchecked")
  public static Object $deleteItem$(Object container, Object index) {
    switch (container) {
      case PyList<?> list  -> {
        switch (index) {
          case PySlice slice -> { return ListIntrinsics.$deleteSlice$((PyList<Object>) list, slice); }
          default -> { return ListIntrinsics.$delete$((PyList<Object>) list, $toIndex$(index, "list")); }
        }
      }
      case PyDict<?,?> dict -> { return DictIntrinsics.$delete$((PyDict<Object, ?>) dict, index); }
      default -> { return deleteItemGeneric(container, index); }
    }
  }

  /// The slow path of item deletion: a foreign container delegates to `operator.delitem`.
  private static Object deleteItemGeneric(Object container, Object index) {
    if (container instanceof PyForeignObject foreign) {
      return ForeignIntrinsics.deleteItem(foreign, index);
    }
    throw typeError("'" + typeName(container) + "' object doesn't support item deletion");
  }

  /// Converts Long, Boolean and an in-range BigInteger to long.
  /// An out-of-range BigInteger raises OverflowError. Anything else raises TypeError.
  @Intrinsic
  public static long $toIndex$(Object index, String name) {
    return switch (index) {
      case Long l -> l;
      case Boolean b -> b ? 1L : 0L;
      case BigInteger b -> {
        try {
          yield b.longValueExact();
        } catch (ArithmeticException e) {
          throw new PyOverflowError("cannot fit 'int' into an index-sized integer", e);
        }
      }
      default -> throw typeError(name + " indices must be integers or slices, not " + typeName(index));
    };
  }

  /// Converts the slice-like `start`/`stop` bounds of the `index()` methods.
  @Intrinsic
  public static long $toSliceIndex$(Object index) {
    return switch (index) {
      case Long l -> l;
      case Boolean b -> b ? 1L : 0L;
      case BigInteger b -> {
        try {
          yield b.longValueExact();
        } catch (ArithmeticException e) {
          yield b.signum() > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
      }
      default -> throw new PyTypeError("slice indices must be integers or have an __index__ method");
    };
  }

  private static PyTypeError typeError(String message) {
    return new PyTypeError(message);
  }
}