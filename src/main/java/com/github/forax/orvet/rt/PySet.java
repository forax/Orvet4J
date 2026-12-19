package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.intrinsic.ComparisonIntrinsics;
import com.github.forax.orvet.rt.intrinsic.HashingIntrinsics;
import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;

import java.util.AbstractSet;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/// Runtime representation of a Python set.
///
/// Elements are stored in insertion order in parallel arrays (hashes/values) indexed by an
/// open-addressing probe table using the same `slot = slot * 5 + 1 + perturb` scheme as CPython.
/// Removals are lazy: the table slot becomes a tombstone and the entry value becomes null, and
/// only a rebuild compacts the arrays, so removal is O(1) on average. A rebuild is triggered when
/// the entry arrays are full or when tombstones crowd the table; it re-sizes both from the live
/// element count, so add/remove churn never grows the memory footprint without bound.
///
/// Python does not specify a set iteration order; Orvet guarantees the insertion order and
/// {@link #pop()} removes the entry stored at the lowest probe-table slot.
///
/// A mutable PySet is confined to the thread that created it (`ownerThread != null`).
/// Using it from another thread raises a Python RuntimeError.
/// A frozen set (`ownerThread == null`) is the runtime representation of a Python frozenset.
/// It is immutable and can be read from any thread.
public final class PySet<E> {
  private static final int EMPTY = 0;
  private static final int DELETED = -1;
  private static final int DEFAULT_ENTRY_CAPACITY = 8;
  private static final int DEFAULT_TABLE_CAPACITY = 16; // must be a power of two

  private final Thread ownerThread;  // null for a frozen set; should be checked before any field access

  private long[] hashes;
  private E[] values;
  private int size;      // number of live entries

  // entries are only appended; a removed entry leaves a null hole that the next rebuild compacts
  private int entryCount; // length of the used prefix of hashes/values (live + deleted)
  private long modVersion; // bumped by every structural change, guards the iterators

  // 0 = empty, -1 = deleted, entryIndex + 1 = index in hashes/values
  private int[] table;
  private int usedSlots; // occupied + tombstones, to trigger resize before clustering degrades

  public PySet() {
    this(DEFAULT_ENTRY_CAPACITY, DEFAULT_TABLE_CAPACITY, Thread.currentThread());
  }

  private PySet(long[] hashes, E[] values, int size, int entryCount, int[] table, int usedSlots, Thread ownerThread) {
    this.hashes = hashes;
    this.values = values;
    this.size = size;
    this.entryCount = entryCount;
    this.table = table;
    this.usedSlots = usedSlots;
    this.ownerThread = ownerThread;  // final write, not enough for the JMM, good enough in practice
    super();
  }

  @SuppressWarnings("unchecked")
  private PySet(int entryCapacity, int tableCapacity, Thread ownerThread) {
    var hashes = new long[entryCapacity];
    var values = (E[]) new Object[entryCapacity];
    var table = new int[tableCapacity];
    this(hashes, values, 0, 0, table, 0, ownerThread);
  }

  @SafeVarargs
  public static <E> PySet<E> of(E... elements) {
    var set = new PySet<E>();
    for (var element : elements) {
      Objects.requireNonNull(element);
      set.add(element);
    }
    return set;
  }

  @SafeVarargs
  public static <E> PySet<E> frozen(E... elements) {
    return of(elements).freeze();
  }

  public int size() {
    checkOwner();
    return size;
  }

  public boolean contains(Object element) {
    Objects.requireNonNull(element);
    checkOwner();
    var hash = HashingIntrinsics.$hash$(element);
    return findSlot(element, hash) >= 0;
  }

  /// Python-style insertion: if already present, leaves existing entry and insertion order intact.
  public boolean add(E element) {
    Objects.requireNonNull(element);
    checkMutable();
    return addHashed(element, HashingIntrinsics.$hash$(element));
  }

  /// Same as [#add] for an element whose hash is already known.
  private boolean addHashed(E element, long hash) {
    if (findSlot(element, hash) >= 0) {
      return false;
    }
    // Rebuild when the entry arrays are full, or to keep the load factor <= 2/3 across live
    // entries and tombstones. The rebuild compacts the holes and sizes everything from `size`.
    if (entryCount == values.length || (usedSlots + 1) * 3 >= table.length * 2) {
      rebuild();
    }
    var entryIndex = entryCount++;
    hashes[entryIndex] = hash;
    values[entryIndex] = element;
    insertIntoTable(hash, entryIndex);
    size++;
    modVersion++;
    return true;
  }

  public PySet<E> or(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    var result = new PySet<E>(
        Math.max(DEFAULT_ENTRY_CAPACITY, this.size + other.size),
        tableCapacityFor(this.size + other.size),
        ownerThread);
    for (var i = 0; i < this.entryCount; i++) {
      var value = this.values[i];
      if (value != null) {
        result.addHashed(value, this.hashes[i]);
      }
    }
    for (var i = 0; i < other.entryCount; i++) {
      var value = other.values[i];
      if (value != null) {
        result.addHashed(value, other.hashes[i]);
      }
    }
    return result;
  }

  public PySet<E> and(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    var result = new PySet<E>(DEFAULT_ENTRY_CAPACITY, DEFAULT_TABLE_CAPACITY, ownerThread);
    if (this.size == 0 || other.size == 0) {
      return result;
    }

    if (this.size <= other.size) {
      for (var i = 0; i < this.entryCount; i++) {
        var candidate = this.values[i];
        if (candidate != null && other.containsValue(candidate, this.hashes[i])) {
          result.addHashed(candidate, this.hashes[i]);
        }
      }
    } else {
      for (var i = 0; i < other.entryCount; i++) {
        var candidate = other.values[i];
        if (candidate != null && this.containsValue(candidate, other.hashes[i])) {
          result.addHashed(candidate, other.hashes[i]);
        }
      }
    }
    return result;
  }

  public PySet<E> xor(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    var estimated = this.size + other.size;
    var result = new PySet<E>(
        Math.max(DEFAULT_ENTRY_CAPACITY, estimated),
        tableCapacityFor(estimated),
        ownerThread);
    for (var i = 0; i < this.entryCount; i++) {
      var candidate = this.values[i];
      if (candidate != null && !other.containsValue(candidate, this.hashes[i])) {
        result.addHashed(candidate, this.hashes[i]);
      }
    }
    for (var i = 0; i < other.entryCount; i++) {
      var candidate = other.values[i];
      if (candidate != null && !this.containsValue(candidate, other.hashes[i])) {
        result.addHashed(candidate, other.hashes[i]);
      }
    }
    return result;
  }

  public PySet<E> sub(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    var result = new PySet<E>(
        Math.max(DEFAULT_ENTRY_CAPACITY, this.size),
        tableCapacityFor(this.size),
        ownerThread);
    for (var i = 0; i < this.entryCount; i++) {
      var candidate = this.values[i];
      if (candidate != null && !other.containsValue(candidate, this.hashes[i])) {
        result.addHashed(candidate, this.hashes[i]);
      }
    }
    return result;
  }

  /// Python `isdisjoint()`: true when this set shares no element with `other`.
  public boolean isdisjoint(PySet<?> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    if (this.size <= other.size) {
      for (var i = 0; i < this.entryCount; i++) {
        if (this.values[i] != null && other.containsValue(this.values[i], this.hashes[i])) {
          return false;
        }
      }
      return true;
    }
    for (var i = 0; i < other.entryCount; i++) {
      if (other.values[i] != null && this.containsValue(other.values[i], other.hashes[i])) {
        return false;
      }
    }
    return true;
  }

  /// Python `issubset()`: true when every element of this set is in `other` (this <= other).
  public boolean issubset(PySet<?> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    if (this.size > other.size) {
      return false;
    }
    for (var i = 0; i < this.entryCount; i++) {
      if (this.values[i] != null && !other.containsValue(this.values[i], this.hashes[i])) {
        return false;
      }
    }
    return true;
  }

  /// Python `issuperset()`: true when every element of `other` is in this set (this >= other).
  public boolean issuperset(PySet<?> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    return other.issubset(this);
  }

  /// Python `remove()`: raises KeyError when the element is missing.
  public boolean remove(Object element) {
    Objects.requireNonNull(element);
    checkMutable();
    var hash = HashingIntrinsics.$hash$(element);
    var slot = findSlot(element, hash);
    if (slot < 0) {
      throw new PyKeyError(StringIntrinsics.$repr$(element));
    }
    unlink(slot);
    return true;
  }

  public boolean discard(Object element) {
    Objects.requireNonNull(element);
    checkMutable();
    var hash = HashingIntrinsics.$hash$(element);
    var slot = findSlot(element, hash);
    if (slot < 0) {
      return false;
    }
    unlink(slot);
    return true;
  }

  /// Python `pop()`: removes and returns the entry stored at the lowest probe-table slot, like
  /// CPython's `set_pop` (an arbitrary element from the Python point of view), raises KeyError
  /// on an empty set.
  public E pop() {
    checkMutable();
    if (size == 0) {
      throw new PyKeyError("'pop from an empty set'");
    }
    var entryIndex = firstLiveEntry();
    var removed = values[entryIndex];
    unlink(findSlotOfEntry(entryIndex));  // the entry is known to be live
    // reclaim the tail when the removed entry was one of the last appended ones
    while (entryCount > 0 && values[entryCount - 1] == null) {
      entryCount--;
    }
    return removed;
  }

  public void clear() {
    checkMutable();
    Arrays.fill(hashes, 0, entryCount, 0L);
    Arrays.fill(values, 0, entryCount, null);
    Arrays.fill(table, EMPTY);
    size = 0;
    entryCount = 0;
    usedSlots = 0;
    modVersion++;
  }

  /// A copy of this set that preserves its frozen/mutable status (a `frozenset.copy()` stays
  /// frozen, a mutable set copy stays mutable and owned by the same thread).
  public PySet<E> copy() {
    checkOwner();
    return copyWithOwner(ownerThread);
  }

  /// A mutable copy owned by the current thread, whatever the frozen/mutable status of this
  /// set; used by the runtime to build a result it still needs to modify.
  public PySet<E> mutableCopy() {
    checkOwner();
    return copyWithOwner(Thread.currentThread());
  }

  /// A frozen copy of this set: a new instance with independent storage arrays and an
  /// independent hash table, leaving this set unchanged. Freezing an already frozen set
  /// produces another independent frozen copy.
  public PySet<E> freeze() {
    checkOwner();
    return copyWithOwner(null);
  }

  private PySet<E> copyWithOwner(Thread newOwnerThread) {
    var entryCapacityy = Math.max(DEFAULT_ENTRY_CAPACITY, values.length);
    var tableCapacity = table.length;
    var hashes = Arrays.copyOf(this.hashes, entryCapacityy);
    var values = Arrays.copyOf(this.values, entryCapacityy);
    var table = Arrays.copyOf(this.table, tableCapacity);
    return new PySet<>(hashes, values, size, entryCount, table, usedSlots, newOwnerThread);
  }

  public PySet<E> ior(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkMutable();
    other.checkOwner();
    for (var i = 0; i < other.entryCount; i++) {
      var value = other.values[i];
      if (value != null) {
        addHashed(value, other.hashes[i]);
      }
    }
    return this;
  }

  public PySet<E> iand(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkMutable();
    other.checkOwner();
    if (this == other) {
      return this;
    }
    if (other.size == 0) {
      clear();
      return this;
    }
    for (var i = 0; i < this.entryCount; i++) {
      var candidate = this.values[i];
      if (candidate == null) {
        continue;
      }
      var hash = this.hashes[i];
      if (!other.containsValue(candidate, hash)) {
        unlink(findSlotOfEntry(i));
      }
    }
    return this;
  }

  public PySet<E> ixor(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkMutable();
    other.checkOwner();
    if (this == other) {
      clear();
      return this;
    }
    for (var i = 0; i < other.entryCount; i++) {
      var candidate = other.values[i];
      if (candidate == null) {
        continue;
      }
      var hash = other.hashes[i];
      var slot = findSlot(candidate, hash);
      if (slot >= 0) {
        unlink(slot);
      } else {
        addHashed(candidate, hash);
      }
    }
    return this;
  }

  public PySet<E> isub(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkMutable();
    other.checkOwner();
    if (this == other) {
      clear();
      return this;
    }
    for (var i = 0; i < other.entryCount; i++) {
      var value = other.values[i];
      if (value != null) {
        var slot = findSlot(value, other.hashes[i]);
        if (slot >= 0) {
          unlink(slot);
        }
      }
    }
    return this;
  }

  // -- iteration support for PyIterator.SetIterator (same thread by construction)

  public int entryCount() {
    checkOwner();
    return entryCount;
  }

  /// True when the entry position currently holds a live entry.
  public boolean isLive(int entryIndex) {
    checkOwner();
    Objects.checkIndex(entryIndex, entryCount);
    return values[entryIndex] != null;
  }

  public long layoutVersion() {
    checkOwner();
    return modVersion;
  }

  /// Returns the value at an entry position, or null for a deleted position.
  public E valueAt(int entryIndex) {
    checkOwner();
    Objects.checkIndex(entryIndex, entryCount);
    return values[entryIndex]; // null for a deleted position
  }


  // Java API

  @Override
  public boolean equals(Object obj) {
    checkOwner();
    if (!(obj instanceof PySet<?> set)) {
      return false;
    }
    set.checkOwner();
    if (set.size != size) {
      return false;
    }
    for (var i = 0; i < entryCount; i++) {
      var value = values[i];
      if (value != null && set.findSlot(value, hashes[i]) < 0) {
        return false;
      }
    }
    return true;
  }

  @Override
  public int hashCode() {
    checkOwner();
    var h = 0;
    for (var i = 0; i < entryCount; i++) {
      var value = values[i];
      if (value != null) {
        h += Long.hashCode(HashingIntrinsics.$hash$(value));
      }
    }
    return h;
  }

  @Override
  public String toString() {
    checkOwner();
    var builder = new StringBuilder().append("PySet{");
    var separator = "";
    for (var i = 0; i < entryCount; i++) {
      var value = values[i];
      if (value == null) {
        continue;
      }
      builder.append(separator);
      builder.append(value);
      separator = ", ";
    }
    builder.append('}');
    return builder.toString();
  }

  public Set<E> asJavaSet() {
    return new AbstractSet<>() {
      @Override
      public int size() {
        checkOwner();
        return size;
      }

      @Override
      public Iterator<E> iterator() {
        checkOwner();
        var expectedVersion = modVersion;
        return new Iterator<>() {
          private int cursor = advance(0);

          private int advance(int cursor) {
            for (;cursor < entryCount; cursor++) {
              var value = values[cursor];
              if (value != null) {
                return cursor;
              }
            }
            return entryCount;
          }

          private void checkConcurrentModification() {
            if (modVersion != expectedVersion) {
              throw new ConcurrentModificationException();
            }
          }

          @Override
          public boolean hasNext() {
            checkOwner();
            return cursor < entryCount;
          }

          @Override
          public E next() {
            checkOwner();
            checkConcurrentModification();
            var cursor = this.cursor;
            if (cursor == entryCount) {
              throw new NoSuchElementException();
            }
            var element = values[cursor];
            this.cursor = advance(cursor + 1);
            return element;
          }
        };
      }
    };
  }



  // -- helpers

  private boolean containsValue(Object candidate, long hash) {
    return findSlot(candidate, hash) >= 0;
  }

  /// Returns the table slot holding `target`, or -1 when absent.
  private int findSlot(Object target, long hash) {
    var mask = table.length - 1;
    var slot = ((int) hash) & mask;
    var perturb = hash >>> 5L;

    while (true) {
      var raw = table[slot];
      if (raw == EMPTY) {
        return -1;
      }
      if (raw != DELETED) {
        int entryIndex = raw - 1;
        if (hashes[entryIndex] == hash && ComparisonIntrinsics.$sameOrEq$(values[entryIndex], target)) {
          return slot;
        }
      }
      slot = ((int) (slot * 5 + 1 + perturb)) & mask;
      perturb >>>= 5;
    }
  }

  /// Returns the live entry stored at the lowest probe-table slot (the one `pop()` removes),
  /// or -1 when the set is empty.
  private int firstLiveEntry() {
    for (var slot = 0; slot < table.length; slot++) {
      var raw = table[slot];
      if (raw != EMPTY && raw != DELETED) {
        return raw - 1;
      }
    }
    return -1;
  }

  /// Returns the table slot that points at the live entry `entryIndex`. Only compares entry
  /// indices, so it never calls the user-defined `__hash__`/`__eq__` (the hash is in `hashes`).
  private int findSlotOfEntry(int entryIndex) {
    var target = entryIndex + 1;
    var hash = hashes[entryIndex];
    var mask = table.length - 1;
    var slot = ((int) hash) & mask;
    var perturb = hash >>> 5L;
    while (table[slot] != target) {
      slot = ((int) (slot * 5 + 1 + perturb)) & mask;
      perturb >>>= 5;
    }
    return slot;
  }

  /// Marks the entry held by `slot` as deleted; the entry position becomes a null hole
  /// compacted away by the next table resize.
  private void unlink(int slot) {
    var entryIndex = table[slot] - 1;
    table[slot] = DELETED;
    hashes[entryIndex] = 0L;
    values[entryIndex] = null;
    size--;
    modVersion++;
  }

  private void insertIntoTable(long hash, int entryIndex) {
    var mask = table.length - 1;
    var slot = ((int) hash) & mask;
    var perturb = hash >>> 5;
    while (true) {
      var raw = table[slot];
      if (raw == EMPTY || raw == DELETED) {
        if (raw == EMPTY) {
          usedSlots++;  // reusing a tombstone keeps the used slot count unchanged
        }
        table[slot] = entryIndex + 1;
        return;
      }
      slot = ((int)(slot * 5 + 1 + perturb)) & mask;
      perturb >>>= 5;
    }
  }

  /// Rebuilds the parallel arrays and the probe table from the live entries.
  ///
  /// Deleted positions are compacted away, the entry capacity becomes twice the live count (at
  /// least `DEFAULT_ENTRY_CAPACITY`) and the table is sized for that capacity. Both depend on
  /// `size` only, so repeated add/remove cycles cannot make them grow without bound, and
  /// there is always room for at least one more entry afterwards.
  private void rebuild() {
    var entryCapacity = Math.max(DEFAULT_ENTRY_CAPACITY, size << 1);
    var nextHashes = new long[entryCapacity];
    @SuppressWarnings("unchecked")
    var nextValues = (E[]) new Object[entryCapacity];
    var count = 0;
    for (var i = 0; i < entryCount; i++) {
      if (values[i] != null) {
        nextHashes[count] = hashes[i];
        nextValues[count] = values[i];
        count++;
      }
    }
    hashes = nextHashes;
    values = nextValues;
    entryCount = count;  // equals size
    table = new int[tableCapacityFor(entryCapacity)];
    usedSlots = 0;
    for (var i = 0; i < entryCount; i++) {
      insertIntoTable(hashes[i], i);
    }
  }

  private static int tableCapacityFor(int expectedElements) {
    // Target <= 2/3 load factor, power-of-two capacity
    var minSlots = Math.max(DEFAULT_TABLE_CAPACITY, (expectedElements * 3 + 1) / 2);
    var cap = 1;
    while (cap < minSlots) {
      cap <<= 1;
    }
    return cap;
  }

  /// A mutable set is confined to its owner thread; a frozen set (ownerThread == null) can be
  /// read from any thread.
  private void checkOwner() {
    if (ownerThread != null && Thread.currentThread() != ownerThread) {
      throw new PyRuntimeError("PySet is not owned by the current thread");
    }
  }

  /// Every mutation requires a mutable set owned by the current thread; the ownership
  /// check is repeated here so a frozen set reports its immutability only to the owner thread.
  private void checkMutable() {
    if (Thread.currentThread() != ownerThread) {
      if (ownerThread == null) {
        throw new PyRuntimeError("frozenset is immutable");
      }
      throw new PyRuntimeError("PySet is not owned by the current thread");
    }
  }

  /// True for the runtime representation of a Python frozenset.
  public boolean isFrozen() {
    return ownerThread == null;
  }
}
