package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;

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
