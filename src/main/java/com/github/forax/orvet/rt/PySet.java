package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.intrinsic.ComparisonIntrinsics;
import com.github.forax.orvet.rt.intrinsic.HashingIntrinsics;

import java.util.Arrays;
import java.util.Objects;

public final class PySet<E> {
  private static final int EMPTY = 0;
  private static final int DELETED = -1;
  private static final int DEFAULT_ENTRY_CAPACITY = 8;
  private static final int DEFAULT_TABLE_CAPACITY = 16; // must be a power of two

  private final Thread owner;  // should be checked before any field access

  private long[] hashes;
  private E[] values;
  private int size;

  // 0 = empty, -1 = deleted, entryIndex + 1 = index in hashes/values
  private int[] table;
  private int usedSlots; // occupied + tombstones, to trigger resize before clustering degrades

  public PySet() {
    this(DEFAULT_ENTRY_CAPACITY, DEFAULT_TABLE_CAPACITY);
  }

  @SuppressWarnings("unchecked")
  private PySet(int entryCapacity, int tableCapacity) {
    this.hashes = new long[entryCapacity];
    this.values = (E[]) new Object[entryCapacity];
    this.table = new int[tableCapacity];
    owner = Thread.currentThread();
    super();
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

  public int size() {
    return size;
  }

  public boolean contains(Object element) {
    Objects.requireNonNull(element);
    checkOwner();
    var hash = HashingIntrinsics.$hash$(element);
    return findEntryIndex(element, hash) >= 0;
  }

  /// Python-style insertion: if already present, leaves existing entry and insertion order intact.
  public boolean add(E element) {
    Objects.requireNonNull(element);
    checkOwner();
    var hash = HashingIntrinsics.$hash$(element);
    var existing = findEntryIndex(element, hash);
    if (existing >= 0) {
      return false;
    }

    ensureEntryCapacity(size + 1);
    // Keep load factor <= 2/3 across live entries and tombstones
    if ((usedSlots + 1) * 3 >= table.length * 2) {
      resizeTable(table.length << 1);
    }

    var entryIndex = size++;
    hashes[entryIndex] = hash;
    values[entryIndex] = element;

    insertIntoTable(hash, entryIndex);
    return true;
  }

  public PySet<E> or(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    var result = new PySet<E>(
        Math.max(DEFAULT_ENTRY_CAPACITY, this.size + other.size),
        tableCapacityFor(this.size + other.size));
    for (var i = 0; i < this.size; i++) {
      result.add(this.values[i]);
    }
    for (var i = 0; i < other.size; i++) {
      result.add(other.values[i]);
    }
    return result;
  }

  public PySet<E> and(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    var result = new PySet<E>();
    if (this.size == 0 || other.size == 0) {
      return result;
    }

    if (this.size <= other.size) {
      for (var i = 0; i < this.size; i++) {
        var candidate = this.values[i];
        var hash = this.hashes[i];
        if (other.findEntryIndex(candidate, hash) >= 0) {
          result.add(candidate);
        }
      }
    } else {
      for (var i = 0; i < other.size; i++) {
        var candidate = other.values[i];
        var hash = other.hashes[i];
        if (this.findEntryIndex(candidate, hash) >= 0) {
          result.add(candidate);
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
        tableCapacityFor(estimated));
    for (var i = 0; i < this.size; i++) {
      var candidate = this.values[i];
      var hash = this.hashes[i];
      if (other.findEntryIndex(candidate, hash) < 0) {
        result.add(candidate);
      }
    }
    for (var i = 0; i < other.size; i++) {
      var candidate = other.values[i];
      var hash = other.hashes[i];
      if (this.findEntryIndex(candidate, hash) < 0) {
        result.add(candidate);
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
        tableCapacityFor(this.size));
    for (var i = 0; i < this.size; i++) {
      var candidate = this.values[i];
      var hash = this.hashes[i];
      if (other.findEntryIndex(candidate, hash) < 0) {
        result.add(candidate);
      }
    }
    return result;
  }

  public boolean remove(Object element) {
    Objects.requireNonNull(element);
    checkOwner();
    var hash = HashingIntrinsics.$hash$(element);
    var entryIndex = findEntryIndex(element, hash);
    if (entryIndex < 0) {
      throw new PyRuntimeError("KeyError: " + element);
    }
    removeAt(entryIndex);
    return true;
  }

  public boolean discard(Object element) {
    Objects.requireNonNull(element);
    checkOwner();
    var hash = HashingIntrinsics.$hash$(element);
    var entryIndex = findEntryIndex(element, hash);
    if (entryIndex < 0) {
      return false;
    }
    removeAt(entryIndex);
    return true;
  }

  public E pop() {
    checkOwner();
    if (size == 0) {
      throw new PyRuntimeError("pop from an empty set");
    }
    var lastIndex = size - 1;
    var removed = values[lastIndex];
    removeAt(lastIndex);
    return removed;
  }

  public void clear() {
    checkOwner();
    Arrays.fill(hashes, 0, size, 0L);
    Arrays.fill(values, 0, size, null);
    Arrays.fill(table, EMPTY);
    size = 0;
    usedSlots = 0;
  }

  public PySet<E> copy() {
    checkOwner();
    var copy = new PySet<E>(
        Math.max(DEFAULT_ENTRY_CAPACITY, values.length),
        table.length);
    System.arraycopy(this.hashes, 0, copy.hashes, 0, this.size);
    System.arraycopy(this.values, 0, copy.values, 0, this.size);
    System.arraycopy(this.table, 0, copy.table, 0, this.table.length);
    copy.size = this.size;
    copy.usedSlots = this.usedSlots;
    return copy;
  }

  public PySet<E> ior(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    for (var i = 0; i < other.size; i++) {
      add(other.values[i]);
    }
    return this;
  }

  public PySet<E> iand(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    if (this == other) {
      return this;
    }
    if (other.size == 0) {
      clear();
      return this;
    }
    var i = 0;
    while (i < size) {
      var candidate = values[i];
      var hash = hashes[i];
      if (other.findEntryIndex(candidate, hash) >= 0) {
        i++;
      } else {
        removeAt(i);
      }
    }
    return this;
  }

  public PySet<E> ixor(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    if (this == other) {
      clear();
      return this;
    }
    // Snapshot initial size in case `other` aliases or shares backing data
    var otherSize = other.size;
    for (var i = 0; i < otherSize; i++) {
      var candidate = other.values[i];
      var hash = other.hashes[i];
      var existing = findEntryIndex(candidate, hash);
      if (existing >= 0) {
        removeAt(existing);
      } else {
        add(candidate);
      }
    }
    return this;
  }

  public PySet<E> isub(PySet<? extends E> other) {
    Objects.requireNonNull(other, "other");
    checkOwner();
    other.checkOwner();
    if (this == other) {
      clear();
      return this;
    }
    for (var i = 0; i < other.size; i++) {
      discard(other.values[i]);
    }
    return this;
  }

  private void removeAt(int entryIndex) {
    var targetEncoded = entryIndex + 1;

    // 1. Mark the slot pointing to entryIndex as DELETED and shift higher indices down by 1
    for (var slot = 0; slot < table.length; slot++) {
      var raw = table[slot];
      if (raw == targetEncoded) {
        table[slot] = DELETED;
      } else if (raw > targetEncoded) {
        table[slot] = raw - 1;
      }
    }

    // 2. Shift packed hashes and values left to preserve insertion order
    var moved = size - entryIndex - 1;
    if (moved > 0) {
      System.arraycopy(hashes, entryIndex + 1, hashes, entryIndex, moved);
      System.arraycopy(values, entryIndex + 1, values, entryIndex, moved);
    }

    size--;
    hashes[size] = 0L;
    values[size] = null;
  }


  /** True when the insertion-order position currently holds a live entry. */
  public boolean isLive(int entryIndex) {
    checkOwner();
    Objects.checkIndex(entryIndex, size);
    return values[entryIndex] != null;
  }

  /// Returns a live value at an insertion-order position, or null for a deleted position.
  public E valueAt(int entryIndex) {
    checkOwner();
    Objects.checkIndex(entryIndex, size);
    return values[entryIndex];
  }


  private int findEntryIndex(Object target, long hash) {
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
          return entryIndex;
        }
      }
      slot = ((int) (slot * 5 + 1 + perturb)) & mask;
      perturb >>>= 5;
    }
  }

  private void insertIntoTable(long hash, int entryIndex) {
    var mask = table.length - 1;
    var slot = ((int) hash) & mask;
    var perturb = hash >>> 5;

    while (true) {
      var raw = table[slot];
      if (raw == EMPTY || raw == DELETED) {
        table[slot] = entryIndex + 1;
        usedSlots++;
        return;
      }
      slot = ((int)(slot * 5 + 1 + perturb)) & mask;
      perturb >>>= 5;
    }
  }

  private void ensureEntryCapacity(int required) {
    if (required <= values.length) {
      return;
    }
    var nextCapacity = values.length << 1;
    hashes = Arrays.copyOf(hashes, nextCapacity);
    values = Arrays.copyOf(values, nextCapacity);
  }

  private void resizeTable(int newCapacity) {
    table = new int[newCapacity];
    usedSlots = 0;
    for (int i = 0; i < size; i++) {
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


  // -- helpers

  private void checkOwner() {
    if (Thread.currentThread() != owner) {
      throw new PyRuntimeError( "PyDict is not owned by the current thread");
    }
  }
}