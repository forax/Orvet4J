package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TruthinessIntrinsics;

import java.math.BigInteger;

/// Internal iterators used by {@code for}; they are never visible to Python code.
public sealed interface PyIterator {

  final class TupleIterator implements PyIterator {
    private final PyTuple tuple;
    private final long size;
    private long index;

    public TupleIterator(PyTuple tuple) {
      this.tuple = tuple;
      this.size = TupleIntrinsics.$size$(tuple);
    }

    public Object next() {
      return index < size ? TupleIntrinsics.$get$(tuple, index++) : null;
    }
  }

  /// Index-based iterator: reads the list's current size on every next() call.
  final class ListIterator implements PyIterator {
    private final PyList<?> list;
    private int index;

    public ListIterator(PyList<?> list) {
      this.list = list;
      super();
    }

    public Object next() {
      if (index >= list.size()) {  // may change at runtime
        return null;
      }
      return list.get(index++);
    }
  }

  /// Set iteration: skips deleted positions in insertion order and raises a Python
  /// RuntimeError when the set changes size during iteration, mirroring CPython's
  /// "Set changed size during iteration".
  final class SetIterator implements PyIterator {
    private final PySet<?> set;
    private final long version;
    private int index;

    public SetIterator(PySet<?> set) {
      this.set = set;
      this.version = set.layoutVersion();  // do owner check
      super();
    }

    public Object next() {
      if (version != set.layoutVersion()) {
        throw new PyRuntimeError("Set changed size during iteration");
      }
      while (index < set.entryCount()) {
        var value = set.valueAt(index++);
        if (value != null) {
          return value;
        }
      }
      return null;
    }
  }

  final class StringIterator implements PyIterator {
    private final String string;
    private int index;

    public StringIterator(String string) {
      this.string = string;
      super();
    }

    public Object next() {
      if (index >= string.length()) {
        return null;
      }
      var end = index + Character.charCount(string.codePointAt(index));
      var item = string.substring(index, end);
      index = end;
      return item;
    }
  }

  /// Key iterator. Value replacement is allowed; size changes and detected key-set changes fail.
  /// This is the same code as [DictViewIterator] but it has to be a separate class
  /// for [com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics#$unpackPostCheck$] .
  final class DictIterator implements PyIterator {
    private final PyDict<?,?> dict;
    private final int expectedSize;
    private final long expectedLayoutVersion;
    private int position;
    private int remaining;
    private String failure;
    private boolean exhausted;

    public DictIterator(PyDict<?,?> dict) {
      var expectedSize = dict.size();
      this.dict = dict;
      this.expectedLayoutVersion = dict.layoutVersion();
      this.expectedSize = expectedSize;
      this.remaining = expectedSize;
      super();
    }

    public Object next() {
      if (failure != null) {
        throw new PyRuntimeError(failure);
      }
      if (exhausted) {
        return null;
      }
      if (dict.size() != expectedSize) {
        return fail("dictionary changed size during iteration");
      }
      if (dict.layoutVersion() != expectedLayoutVersion) {
        return fail("dictionary keys changed during iteration");
      }

      while (position < dict.entryCount()) {
        var key = dict.keyAt(position++);
        if (key == null) {
          continue;
        }
        if (remaining == 0) {
          return fail("dictionary keys changed during iteration");
        }
        remaining--;
        return key;
      }

      exhausted = true;
      return null;
    }

    private Object fail(String message) {
      failure = message;
      throw new PyRuntimeError(message);
    }
  }

  /// Iterator over dictionary keys, values or items. Value replacement is allowed; key-set changes fail.
  final class DictViewIterator implements PyIterator {
    private final PyDict<?,?> dict;
    private final PyDictView.Kind kind;
    private final int expectedSize;
    private final long expectedLayoutVersion;
    private int position;
    private int remaining;
    private String failure;
    private boolean exhausted;

    public DictViewIterator(PyDict<?,?> dict, PyDictView.Kind kind) {
      this.dict = dict;
      this.kind = kind;
      this.expectedLayoutVersion = dict.layoutVersion();
      var expectedSize = dict.size();
      this.expectedSize = expectedSize;
      this.remaining = expectedSize;
      super();
    }

    public Object next() {
      if (failure != null) {
        throw new PyRuntimeError(failure);
      }
      if (exhausted) {
        return null;
      }
      if (dict.size() != expectedSize) {
        return fail("dictionary changed size during iteration");
      }
      if (dict.layoutVersion() != expectedLayoutVersion) {
        return fail("dictionary keys changed during iteration");
      }

      while (position < dict.entryCount()) {
        var entry = position++;
        var key = dict.keyAt(entry);
        if (key == null) {
          continue;
        }
        if (remaining == 0) {
          return fail("dictionary keys changed during iteration");
        }
        remaining--;
        return switch (kind) {
          case KEYS -> key;
          case VALUES -> dict.valueAt(entry);
          case ITEMS -> new PyTuple.PyTuple2(key, dict.valueAt(entry));
        };
      }

      exhausted = true;
      return null;
    }

    private Object fail(String message) {
      failure = message;
      throw new PyRuntimeError(message);
    }
  }

  final class SmallRangeIterator implements PyIterator {
    private final long step;
    private long current;
    private long remaining;

    public SmallRangeIterator(PyRange.PyRangeSmall range) {
      this.step = range.step();
      this.current = range.start();
      this.remaining = range.length();
      super();
    }

    public Object next() {
      if (remaining == 0) {
        return null;
      }
      var value = current;
      if (--remaining != 0) {
        current += step;            // only computed when the next element exists: no overflow
      }
      return value;
    }
  }

  final class BigRangeIterator implements PyIterator {
    private final BigInteger step;
    private BigInteger current;
    private BigInteger remaining;

    public BigRangeIterator(PyRange.PyRangeBig range) {
      this.step = range.step();
      this.current = range.start();
      this.remaining = range.length();
      super();
    }

    public Object next() {
      if (remaining.signum() == 0) {
        return null;
      }
      var value = current;
      remaining = remaining.subtract(BigInteger.ONE);
      current = current.add(step);
      return IntrinsicSupport.normalize(value);
    }
  }

  final class EnumerateIterator implements PyIterator {
    private final PyIterator iterator;
    private Object counter;  // the next index to emit

    public EnumerateIterator(PyIterator iterator, Object start) {
      this.iterator = iterator;
      this.counter = start;
      super();
    }

    public Object next() {
      var value = IteratorIntrinsics.$next$(iterator);
      if (value == null) {
        return null;
      }
      var index = counter;
      counter = increment(index);
      return new PyTuple.PyTuple2(index, value);
    }

    private static Object increment(Object counter) {
      if (counter instanceof Long l) {
        if (l != Long.MAX_VALUE) {
          return l + 1;
        }
        return BigInteger.valueOf(l).add(BigInteger.ONE);  // promotes to the big representation
      }
      return IntrinsicSupport.normalize(((BigInteger) counter).add(BigInteger.ONE));
    }
  }

  final class FilterIterator implements PyIterator {
    private final PyIterator iterator;
    private final Object predicate;
    private PyFunction function;         // converted on the first step

    public FilterIterator(PyIterator iterator, Object predicate) {
      this.iterator = iterator;
      this.predicate = predicate;
      super();
    }

    public Object next() {
      for(;;) {
        var value = IteratorIntrinsics.$next$(iterator);
        if (value == null) {
          return null;
        }
        var keep = predicate == PyNone.INSTANCE ?
            TruthinessIntrinsics.$truthy$(value) :
            TruthinessIntrinsics.$truthy$(predicate().call(value));
        if (keep) {
          return value;
        }
      }
    }

    private PyFunction predicate() {
      var function = this.function;
      if (function != null) {
        return function;
      }
      if (predicate instanceof PyFunction pyFunction) {
        return this.function = pyFunction;
      }
      return this.function = FunctionSupport.asFunction(predicate);
    }
  }

  final class MapIterator implements PyIterator {
    private final PyIterator[] iterators;
    private final Object mapper;
    private final boolean strict;
    private PyFunction function;  // the function, converted on the first step

    public MapIterator(Object mapper, PyIterator[] iterators, boolean strict) {
      this.mapper = mapper;
      this.iterators = iterators;
      this.strict = strict;
      super();
    }

    public Object next() {
      if (iterators.length == 0) {
        return null;
      }
      var values = new Object[iterators.length];
      for (var i = 0; i < iterators.length; i++) {
        var value = IteratorIntrinsics.$next$(iterators[i]);
        if (value == null) {
          if (strict) {
            checkStrict(i);
          }
          return null;
        }
        values[i] = value;
      }
      return mapper().call(values);
    }

    /// An earlier iterator is exhausted
    private void checkStrict(int exhausted) {
      if (exhausted != 0) {
        throw strictError(exhausted, "shorter");
      }
      for (var i = 1; i < iterators.length; i++) {
        if (IteratorIntrinsics.$next$(iterators[i]) != null) {
          throw strictError(i, "longer");
        }
      }
    }

    private static PyValueError strictError(int argument, String direction) {
      return new PyValueError("map() argument " + (argument + 1) + " is " + direction + " than argument"
          + (argument == 1 ? " " : "s 1-") + argument);
    }

    private PyFunction mapper() {
      var function = this.function;
      if (function != null) {
        return function;
      }
      if (mapper instanceof PyFunction pyFunction) {
        return this.function = pyFunction;
      }
      return this.function = FunctionSupport.asFunction(mapper);
    }
  }


  final class ZipIterator implements PyIterator {
    private final PyIterator[] iterators;
    private final boolean strict;

    public ZipIterator(PyIterator[] iterators, boolean strict) {
      this.iterators = iterators;
      this.strict = strict;
    }

    public Object next() {
      if (iterators.length == 0) {
        return null;
      }
      var values = new Object[iterators.length];
      for (var i = 0; i < iterators.length; i++) {
        var value = IteratorIntrinsics.$next$(iterators[i]);
        if (value == null) {
          if (strict) {
            checkStrict(i);
          }
          return null;
        }
        values[i] = value;
      }
      return TupleIntrinsics.fromArray(values);
    }

    /// An earlier iterator is exhausted
    private void checkStrict(int exhausted) {
      if (exhausted != 0) {
        throw strictError(exhausted, "shorter");
      }
      for (var i = 1; i < iterators.length; i++) {
        if (IteratorIntrinsics.$next$(iterators[i]) != null) {
          throw strictError(i, "longer");
        }
      }
    }

    private static PyValueError strictError(int argument, String direction) {
      return new PyValueError("zip() argument " + (argument + 1) + " is " + direction + " than argument"
          + (argument == 1 ? " " : "s 1-") + argument);
    }
  }

  /// Reads tuple elements from the last index to the first.
  final class ReversedTupleIterator implements PyIterator {
    private final PyTuple tuple;
    private long index;  // the next index to read

    public ReversedTupleIterator(PyTuple tuple) {
      this.tuple = tuple;
      this.index = TupleIntrinsics.$size$(tuple) - 1;
      super();
    }

    public Object next() {
      return index >= 0 ? TupleIntrinsics.$get$(tuple, index--) : null;
    }
  }


  final class ReversedListIterator implements PyIterator {
    private final PyList<?> list;
    private int index;  // the next index to read

    public ReversedListIterator(PyList<?> list) {
      this.list = list;
      this.index = list.size() - 1;  // capture the initial size
      super();
    }

    public Object next() {
      if (index < 0 || index >= list.size()) {  // may change at runtime
        return null;
      }
      return list.get(index--);
    }
  }

  /// Emits Unicode code points in reverse order, stepping backward by code point, not by
  /// UTF-16 code unit, so surrogate pairs stay one element.
  final class ReversedStringIterator implements PyIterator {
    private final String string;
    private int index;  // the UTF-16 offset just after the next code point to emit

    public ReversedStringIterator(String string) {
      this.string = string;
      this.index = string.length();
    }

    public Object next() {
      var index = this.index;
      if (index <= 0) {
        return null;
      }
      var codePoint = string.codePointBefore(index);
      var start = index - Character.charCount(codePoint);
      this.index = start;
      return string.substring(start, start + Character.charCount(codePoint));
    }
  }

  /// Key iterator,  value replacement is allowed; size changes and detected key-set changes fail.
  final class ReversedDictIterator implements PyIterator {
    private final PyDict<?,?> dict;
    private final int expectedSize;
    private final long expectedLayoutVersion;
    private int position;  // the next entry position to read, from the end of the table
    private int remaining;
    private String failure;
    private boolean exhausted;

    public ReversedDictIterator(PyDict<?,?> dict) {
      var expectedSize = dict.size();
      this.dict = dict;
      this.expectedLayoutVersion = dict.layoutVersion();
      this.expectedSize = expectedSize;
      this.remaining = expectedSize;
      this.position = dict.entryCount() - 1;
      super();
    }

    public Object next() {
      if (failure != null) {
        throw new PyRuntimeError(failure);
      }
      if (exhausted) {
        return null;
      }
      if (dict.size() != expectedSize) {
        return fail("dictionary changed size during iteration");
      }
      if (dict.layoutVersion() != expectedLayoutVersion) {
        return fail("dictionary keys changed during iteration");
      }

      while (position >= 0) {
        var key = dict.keyAt(position--);
        if (key == null) {
          continue;  // skip deleted entries
        }
        if (remaining == 0) {
          return fail("dictionary keys changed during iteration");
        }
        remaining--;
        return key;
      }

      exhausted = true;
      return null;
    }

    private Object fail(String message) {
      failure = message;
      throw new PyRuntimeError(message);
    }
  }

  /// Keys, values or items in reverse insertion order.
  /// Value replacement is allowed; key-set changes fail, like its forward counterpart.
  final class ReversedDictViewIterator implements PyIterator {
    private final PyDict<?,?> dict;
    private final PyDictView.Kind kind;
    private final int expectedSize;
    private final long expectedLayoutVersion;
    private int position;  // the next entry position to read, from the end of the table
    private int remaining;
    private String failure;
    private boolean exhausted;

    public ReversedDictViewIterator(PyDict<?,?> dict, PyDictView.Kind kind) {
      this.dict = dict;
      this.kind = kind;
      this.expectedLayoutVersion = dict.layoutVersion();
      var expectedSize = dict.size();
      this.expectedSize = expectedSize;
      this.remaining = expectedSize;
      this.position = dict.entryCount() - 1;
      super();
    }

    public Object next() {
      if (failure != null) {
        throw new PyRuntimeError(failure);
      }
      if (exhausted) {
        return null;
      }
      if (dict.size() != expectedSize) {
        return fail("dictionary changed size during iteration");
      }
      if (dict.layoutVersion() != expectedLayoutVersion) {
        return fail("dictionary keys changed during iteration");
      }

      while (position >= 0) {
        var entry = position--;
        var key = dict.keyAt(entry);
        if (key == null) {
          continue;  // skip deleted entries
        }
        if (remaining == 0) {
          return fail("dictionary keys changed during iteration");
        }
        remaining--;
        return switch (kind) {
          case KEYS -> key;
          case VALUES -> dict.valueAt(entry);
          case ITEMS -> new PyTuple.PyTuple2(key, dict.valueAt(entry));
        };
      }

      exhausted = true;
      return null;
    }

    private Object fail(String message) {
      failure = message;
      throw new PyRuntimeError(message);
    }
  }

  /// Iterates a foreign Python iterator: each step runs the prelude helper `_orvet_next`
  /// in the owning runtime, which returns a private stop sentinel when the Python iterator
  /// is exhausted. The runtime translates the sentinel into the Java null of the Orvet
  /// iteration protocol, while a Python `None` keeps arriving as [PyNone#INSTANCE]: the
  /// two remain distinguishable.
  final class ForeignIterator implements PyIterator {
    private final PyForeignObject iterator;  // the Python iterator object

    ForeignIterator(PyForeignObject iterator) {
      this.iterator = iterator;
      super();
    }

    /// The foreign object of the Python iterator; the owner of every step.
    PyForeignObject foreign() {
      return iterator;
    }

    public Object next() {
      return ForeignIntrinsics.next(this);
    }
  }
}
