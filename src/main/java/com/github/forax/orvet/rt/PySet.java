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

/// Runtime representation of a Python set, mirroring CPython's implementation (Objects/setobject.c).
///
/// The elements live directly in the slots of an open-addressing hash table stored as parallel
/// arrays (hashes/keys): a slot is empty (hash 0 and key null), a dummy left by a removal
/// (hash -1 and key null) or live (key != null, with its hash cached at insertion). The table
/// length is a power of two, at least `PySet_MINSIZE` (8). Since a slot is empty or dummy iff
/// its key is null, a live element may have any hash, including 0..
///
/// A mutable PySet is confined to the thread that created it (`ownerThread != null`).
/// Using it from another thread raises a Python RuntimeError.
/// A frozen set (`ownerThread == null`) is the runtime representation of a Python frozenset.
/// It is immutable and can be read from any thread: every method that produces a fresh storage
/// (a new table for a result, a rebuilt table for a resize) only publishes it at the very end
/// of the method, so a frozen set is never observable half-built.
public final class PySet<E> {
  // constants named after CPython's setobject.c
  private static final int PYSET_MINSIZE = 8;
  private static final int LINEAR_PROBES = 9;
  private static final int PERTURB_SHIFT = 5;
  private static final long DUMMY_HASH = -1L;  // $hash$ never returns -1, so it is free as a sentinel

  private static final int MAX_TABLE_CAPACITY = 1 << 30;  // the biggest power of two that is an int

  private final Thread ownerThread;  // null for a frozen set; should be checked before any field access

  private long[] hashes;  // 0 for an empty slot, -1 for a dummy, the cached hash of a live element
  private E[] keys;       // null for an empty or dummy slot, the element for a live slot
  private int mask;       // the table length - 1; the table length is a power of two >= PYSET_MINSIZE
  private int fill;       // live + dummy slots (CPython so->fill)
  private int used;       // live slots (CPython so->used), the value of size()
  private int finger;     // where the next pop starts scanning (CPython so->finger), in [0, mask + 1]

  private PySet(long[] hashes, E[] keys, int mask, int fill, int used, Thread ownerThread) {
    this.hashes = hashes;
    this.keys = keys;
    this.mask = mask;
    this.fill = fill;
    this.used = used;
    this.ownerThread = ownerThread;  // final write, not enough for the JMM, but enough in practice
    super();
  }

  @SuppressWarnings("unchecked")
  public PySet() {
    this(new long[PYSET_MINSIZE], (E[]) new Object[PYSET_MINSIZE], PYSET_MINSIZE - 1, 0, 0, Thread.currentThread());
  }

  @SafeVarargs
  public static <E> PySet<E> of(E... elements) {
    return of(Thread.currentThread(), elements);
  }

  @SafeVarargs
  public static <E> PySet<E> frozen(E... elements) {
    return of(null, elements);
  }

  /// CPython `make_new_set()` + `set_update_local()`: an empty table of PySet_MINSIZE slots
  /// where every element is inserted with the set_add_entry algorithm.
  @SafeVarargs
  private static <E> PySet<E> of(Thread ownerThread, E... elements) {
    Objects.requireNonNull(elements);
    var builder = new Builder<E>();
    for (var element : elements) {
      Objects.requireNonNull(element);
      builder.addAbsent(element, HashingIntrinsics.$hash$(element));
    }
    return builder.build(ownerThread);
  }

  public int size() {
    checkOwner();
    return used;
  }

  public boolean contains(Object element) {
    Objects.requireNonNull(element);
    checkOwner();
    return lookSlot(this, hashes, keys, mask, element, HashingIntrinsics.$hash$(element)) >= 0;
  }

  /// Python-style insertion: does nothing when the element is already present.
  public boolean add(E element) {
    Objects.requireNonNull(element);
    checkMutable();
    return addEntry(element, HashingIntrinsics.$hash$(element));
  }

  /// CPython `set_add_entry()`: probes for the element; inserts it into an empty slot or reuses
  /// the first dummy of the probe sequence; after an insertion into an empty slot, rebuilds the
  /// table when `fill*5 >= mask*3` (about 60% of the slots are live or dummy).
  private boolean addEntry(E element, long hash) {
    var slot = probeForInsert(this, hashes, keys, mask, element, hash);
    if (slot >= 0) {
      return false;  // found_active: the element is already present, the table is left untouched
    }
    slot = ~slot;
    if (hashes[slot] == 0) {  // inserted into an empty slot
      fill++;
      used++;
      hashes[slot] = hash;
      keys[slot] = element;
      if ((long) fill * 5 >= (long) mask * 3) {
        resize(used > 50_000 ? used * 2L : used * 4L);
      }
    } else {  // reused a dummy: fill does not change, so no rebuild
      used++;
      hashes[slot] = hash;
      keys[slot] = element;
    }
    return true;
  }

  /// Python `isdisjoint()`: true when this set shares no element with `other`
  /// (CPython `set_isdisjoint_impl()`: the smaller set is iterated, the bigger one is probed).
  public boolean isdisjoint(PySet<?> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    if (other == this) {
      return used == 0;
    }
    var probe = (PySet<?>) this;
    var iterate = other;
    if (iterate.used > probe.used) {
      var tmp = probe;
      probe = iterate;
      iterate = tmp;
    }
    for (var slot = 0; slot <= iterate.mask; slot++) {
      var key = iterate.keys[slot];
      if (key != null && lookSlot(probe, probe.hashes, probe.keys, probe.mask, key, iterate.hashes[slot]) >= 0) {
        return false;
      }
    }
    return true;
  }

  /// Python `issubset()`: true when every element of this set is in `other` (this <= other).
  public boolean issubset(PySet<?> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    if (used > other.used) {
      return false;
    }
    for (var slot = 0; slot <= mask; slot++) {
      var key = keys[slot];
      if (key != null && lookSlot(other, other.hashes, other.keys, other.mask, key, hashes[slot]) < 0) {
        return false;
      }
    }
    return true;
  }

  /// Python `issuperset()`: true when every element of `other` is in this set (this >= other).
  public boolean issuperset(PySet<?> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    return other.issubset(this);
  }

  /// Python `remove()`: raises KeyError when the element is missing.
  public void remove(Object element) {
    Objects.requireNonNull(element);
    checkMutable();
    if (!discardEntry(element, HashingIntrinsics.$hash$(element))) {
      throw new PyKeyError(new Object[] { element }, StringIntrinsics.$repr$(element));
    }
  }

  public boolean discard(Object element) {
    Objects.requireNonNull(element);
    checkMutable();
    return discardEntry(element, HashingIntrinsics.$hash$(element));
  }

  /// CPython `set_discard_entry()`: turns the slot of the equal element into a dummy; the fill
  /// does not change and there is no resize. Returns false when the element is absent.
  private boolean discardEntry(Object element, long hash) {
    var slot = lookSlot(this, hashes, keys, mask, element, hash);
    if (slot < 0) {
      return false;
    }
    keys[slot] = null;
    hashes[slot] = DUMMY_HASH;
    used--;
    return true;
  }

  /// Python `pop()`: removes and returns an arbitrary element, raising KeyError on an empty set.
  ///
  /// CPython `set_pop_impl()`: the scan starts at the finger (masked to the table length) and
  /// moves forward, wrapping around the end of the table; the finger then points just after the
  /// popped slot, so draining a set visits each slot at most once.
  public E pop() {
    checkMutable();
    if (used == 0) {
      throw new PyKeyError("'pop from an empty set'");
    }
    var slot = finger & mask;
    while (keys[slot] == null) {  // empty or dummy
      slot++;
      if (slot > mask) {
        slot = 0;
      }
    }
    var removed = keys[slot];
    keys[slot] = null;
    hashes[slot] = DUMMY_HASH;
    used--;
    finger = slot + 1;  // next place to start, not masked (the next pop masks it)
    return removed;
  }

  /// CPython `set_clear_internal()`: back to an empty PySet_MINSIZE table. Like CPython, the
  /// finger is not reset (it is masked before the next pop scans from it).
  @SuppressWarnings("unchecked")
  public void clear() {
    checkMutable();
    hashes = new long[PYSET_MINSIZE];
    keys = (E[]) new Object[PYSET_MINSIZE];
    mask = PYSET_MINSIZE - 1;
    fill = 0;
    used = 0;
  }

  /// CPython `set_copy()`: a fresh table re-inserting the live entries of this set in table
  /// order, dropping the dummies. The set is constructed here, at the end of the method.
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

  /// A frozen copy of this set: a new instance with its own table, leaving this set unchanged.
  /// Freezing an already frozen set produces another independent frozen copy.
  public PySet<E> freeze() {
    checkOwner();
    return copyWithOwner(null);
  }

  /// A copy of this set with maybe a new owner (CPython `set_copy_untracked_lock_held()`:
  /// a fresh set that merges the entries of this one).
  private PySet<E> copyWithOwner(Thread newOwnerThread) {
    var builder = new Builder<E>();
    builder.merge(this);
    return builder.build(newOwnerThread);
  }

  /// Python `set | other`/`frozenset | other` (CPython `set_or()`: a copy of this set updated
  /// with the elements of `other`). The result keeps the frozen/mutable status of this set.
  public PySet<E> or(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    var builder = new Builder<E>();
    builder.merge(this);
    if (other != this) {
      builder.merge(other);
    }
    return builder.build(ownerThread);
  }

  /// Python `set & other`/`frozenset & other` (CPython `set_and()` == `set_intersection()`).
  /// The result keeps the frozen/mutable status of this set.
  public PySet<E> and(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    var builder = new Builder<E>();
    intersectionInto(builder, this, other);
    return builder.build(ownerThread);
  }

  /// Python `set ^ other`/`frozenset ^ other` (CPython `set_xor()` == `set_symmetric_difference()`:
  /// a fresh set filled with the elements of `other`, then every element of this set toggled).
  /// The result keeps the frozen/mutable status of this set.
  public PySet<E> xor(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    var builder = new Builder<E>();
    builder.merge(other);
    for (var slot = 0; slot <= mask; slot++) {
      var key = keys[slot];
      if (key == null) {
        continue;
      }
      var hash = hashes[slot];
      if (!builder.discard(key, hash)) {
        builder.addAbsent(key, hash);
      }
    }
    return builder.build(ownerThread);
  }

  /// Python `set - other`/`frozenset - other` (CPython `set_sub()` == `set_difference_untracked()`).
  /// The result keeps the frozen/mutable status of this set.
  public PySet<E> sub(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    var builder = new Builder<E>();
    if ((used >> 2) > other.used) {
      // when the other set is much smaller, filter a copy of this set instead
      builder.merge(this);
      differenceUpdateInto(builder, other);
    } else {
      for (var slot = 0; slot <= mask; slot++) {
        var key = keys[slot];
        if (key != null && lookSlot(other, other.hashes, other.keys, other.mask, key, hashes[slot]) < 0) {
          builder.addAbsent(key, hashes[slot]);
        }
      }
    }
    return builder.build(ownerThread);
  }

  /// Python `set |= other` (CPython `set_ior()` == `set_update_internal()` ==
  /// `set_merge_lock_held()`: merges `other` in place, with one big presize instead of
  /// incremental resizes).
  public PySet<E> ior(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkMutable();
    other.checkOwner();
    if (other == this || other.used == 0) {
      return this;  // a |= a or a |= set(): nothing to do
    }
    if ((long) (fill + other.used) * 5 >= (long) mask * 3) {
      resize((long) used + other.used * 2L);
    }
    if (fill == 0 && mask == other.mask && other.fill == other.used) {
      // same table length and no dummy in other: the slots can be copied as they are
      hashes = other.hashes.clone();
      keys = other.keys.clone();
      mask = other.mask;
      fill = other.fill;
      used = other.used;
      return this;
    }
    if (fill == 0) {
      // this table is empty, so it has no dummy: CPython uses set_insert_clean()
      for (var slot = 0; slot <= other.mask; slot++) {
        var key = other.keys[slot];
        if (key != null) {
          insertCleanInto(hashes, keys, mask, key, other.hashes[slot]);
        }
      }
      fill = other.used;
      used = other.used;
      return this;
    }
    for (var slot = 0; slot <= other.mask; slot++) {
      var key = other.keys[slot];
      if (key != null) {
        addEntry(key, other.hashes[slot]);
      }
    }
    return this;
  }

  /// Python `set &= other` (CPython `set_iand()` == `set_intersection_update()`: the intersection
  /// is built into a fresh table, then swapped in with `set_swap_bodies()`; the finger is not
  /// part of the body and stays unchanged).
  public PySet<E> iand(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkMutable();
    other.checkOwner();
    var builder = new Builder<E>();
    intersectionInto(builder, this, other);
    swapBody(builder);
    return this;
  }

  /// Python `set ^= other` (CPython `set_ixor()` == `set_symmetric_difference_update()`:
  /// for every element of `other`, discards it from this set when present, adds it when absent).
  public PySet<E> ixor(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkMutable();
    other.checkOwner();
    if (other == this) {
      clear();
      return this;
    }
    for (var slot = 0; slot <= other.mask; slot++) {
      var key = other.keys[slot];
      if (key == null) {
        continue;
      }
      var hash = other.hashes[slot];
      if (!discardEntry(key, hash)) {
        addEntry(key, hash);
      }
    }
    return this;
  }

  /// Python `set -= other` (CPython `set_isub()` == `set_difference_update_internal()`,
  /// which replaces `other` by the intersection when it is much bigger than this set).
  public PySet<E> isub(PySet<? extends E> other) {
    Objects.requireNonNull(other);
    checkMutable();
    other.checkOwner();
    if (other == this) {
      clear();
      return this;
    }
    if ((long) (other.used >> 3) > used) {
      var intersection = new Builder<>();
      intersectionInto(intersection, this, other);
      for (var slot = 0; slot <= intersection.mask; slot++) {
        var key = intersection.keys[slot];
        if (key != null) {
          discardEntry(key, intersection.hashes[slot]);
        }
      }
      return this;
    }
    for (var slot = 0; slot <= other.mask; slot++) {
      var key = other.keys[slot];
      if (key != null) {
        discardEntry(key, other.hashes[slot]);
      }
    }
    return this;
  }

  // -- iteration support for PyIterator.SetIterator and StringIntrinsics (same thread by construction)

  /// The number of slots of the table: the exclusive upper bound of the indexes accepted by
  /// [#valueAt].
  public int slotCount() {
    checkOwner();
    return mask + 1;
  }

  /// The element stored at a table slot, or null when the slot is empty or holds a dummy.
  /// Iterating a set is scanning the slots from 0 to [#slotCount] in order, skipping the nulls.
  public E valueAt(int slot) {
    checkOwner();
    Objects.checkIndex(slot, mask + 1);
    return keys[slot];
  }


  // Java API

  /// CPython `set_richcompare(Py_EQ)`: same size and every element of this set in the other.
  @Override
  public boolean equals(Object obj) {
    checkOwner();
    if (!(obj instanceof PySet<?> set)) {
      return false;
    }
    set.checkOwner();
    if (set.used != used) {
      return false;
    }
    for (var slot = 0; slot <= mask; slot++) {
      var key = keys[slot];
      if (key != null && lookSlot(set, set.hashes, set.keys, set.mask, key, hashes[slot]) < 0) {
        return false;
      }
    }
    return true;
  }

  /// CPython `frozenset_hash_impl()`: the shuffled hashes of all the slots are xor-ed (an empty
  /// slot counts as 0 and a dummy as -1, with parity corrections, so the result only depends on
  /// the live elements), then mixed with the number of live elements. Equal sets have equal
  /// hash codes whatever their table layout.
  @Override
  public int hashCode() {
    checkOwner();
    var hash = 0L;
    for (var slot = 0; slot <= mask; slot++) {
      hash ^= shuffleBits(hashes[slot]);
    }
    if (((mask + 1 - fill) & 1) != 0) {  // an odd number of empty slots
      hash ^= shuffleBits(0);
    }
    if (((fill - used) & 1) != 0) {      // an odd number of dummies
      hash ^= shuffleBits(-1);
    }
    hash ^= (long) (used + 1) * 1927868237L;
    hash ^= (hash >>> 11) ^ (hash >>> 25);
    hash = hash * 69069L + 907133923L;
    if (hash == -1L) {
      hash = 590923713L;
    }
    return Long.hashCode(hash);
  }

  /// CPython `_shuffle_bits()`.
  private static long shuffleBits(long h) {
    return ((h ^ 89869747L) ^ (h << 16)) * 3644798167L;
  }

  @Override
  public String toString() {
    checkOwner();
    var builder = new StringBuilder().append("PySet{");
    var separator = "";
    for (var slot = 0; slot <= mask; slot++) {
      var key = keys[slot];
      if (key == null) {
        continue;
      }
      builder.append(separator).append(key);
      separator = ", ";
    }
    return builder.append('}').toString();
  }

  /// A read-only view of this set, mutating methods throw UnsupportedOperationException.
  public Set<E> asJavaSet() {
    return new AbstractSet<>() {
      @Override
      public int size() {
        checkOwner();
        return used;
      }

      @Override
      public boolean contains(Object o) {
        Objects.requireNonNull(o);
        return PySet.this.contains(o);
      }

      @Override
      public Iterator<E> iterator() {
        checkOwner();
        var expectedUsed = used;
        return new Iterator<>() {
          private int cursor = nextLiveSlot(0);

          /// The first live slot at `cursor` or after, or the table length when there is none.
          private int nextLiveSlot(int cursor) {
            var tableLength = PySet.this.mask + 1;
            while (cursor < tableLength && PySet.this.keys[cursor] == null) {
              cursor++;
            }
            return cursor;
          }

          private void checkConcurrentModification() {
            // like CPython setiter_iternext, only a change of the live count matters
            if (used != expectedUsed) {
              throw new ConcurrentModificationException();
            }
          }

          @Override
          public boolean hasNext() {
            checkOwner();
            return cursor < PySet.this.mask + 1;
          }

          @Override
          public E next() {
            checkOwner();
            checkConcurrentModification();
            if (cursor == PySet.this.mask + 1) {
              throw new NoSuchElementException();
            }
            var element = PySet.this.keys[cursor];
            cursor = nextLiveSlot(cursor + 1);
            return element;
          }
        };
      }
    };
  }


  // -- CPython probing and resizing (see Objects/setobject.c)

  /// CPython `set_do_lookup()`: probes `hashes`/`keys` for `target` (whose hash is `hash`),
  /// starting at `hash & mask` and checking that slot plus up to LINEAR_PROBES following slots
  /// when they fit before the end of the table, then jumping with
  /// `perturb >>= PERTURB_SHIFT; slot = (slot * 5 + 1 + perturb) & mask`.
  /// Returns the live slot holding an element equal to `target`, or -1 when the probe reaches
  /// an empty slot.
  ///
  /// `source` is the set owning the arrays, null for a table being assembled locally: if the
  /// user-defined equality (foreign objects) mutates the set, the probe restarts on the fresh
  /// arrays (CPython `goto restart`).
  private static int lookSlot(PySet<?> source, long[] hashes, Object[] keys, int mask, Object target, long hash) {
    restart: for(;;) {
      var perturb = hash;
      var slot = (int) hash & mask;
      while (true) {
        var base = slot;
        var probes = (base + LINEAR_PROBES <= mask) ? LINEAR_PROBES : 0;
        do {
          var slotKey = keys[base];
          if (slotKey == null) {
            if (hashes[base] == 0) {
              return -1;  // empty slot: the element is not in the table
            }
          } else if (hashes[base] == hash) {
            if (ComparisonIntrinsics.$sameOrEq$(slotKey, target)) {
              return base;
            }
            if (source != null &&
                (source.hashes != hashes || source.keys != keys || source.mask != mask || keys[base] != slotKey)) {
              hashes = source.hashes;
              keys = source.keys;
              mask = source.mask;
              continue restart;
            }
          }
          base++;
        } while (probes-- > 0);
        perturb >>>= PERTURB_SHIFT;
        slot = (int) ((slot * 5L + 1 + perturb) & mask);  // jump from the start of the block
      }
    }
  }

  /// CPython `set_add_entry()` probe loop: like [#lookSlot] but records the first dummy seen
  /// (CPython freeslot) and returns the slot to insert at when the probe ends on an empty slot.
  /// Returns the live slot holding an element equal to `target` (>= 0: nothing to insert) or
  /// `~(insert slot)` -- the freeslot if one was seen, otherwise the empty slot.
  private static int probeForInsert(PySet<?> source, long[] hashes, Object[] keys, int mask, Object target, long hash) {
    restart: for(;;) {
      var perturb = hash;
      var slot = (int) hash & mask;
      var freeSlot = -1;
      while (true) {
        var base = slot;
        var probes = (base + LINEAR_PROBES <= mask) ? LINEAR_PROBES : 0;
        do {
          var slotKey = keys[base];
          if (slotKey == null) {
            if (hashes[base] == 0) {
              // found_unused_or_dummy: reuse the freeslot if the probe saw one
              return freeSlot != -1 ? ~freeSlot : ~base;
            }
            if (freeSlot == -1) {
              freeSlot = base;  // a dummy
            }
          } else if (hashes[base] == hash) {
            if (ComparisonIntrinsics.$sameOrEq$(slotKey, target)) {
              return base;  // found_active
            }
            if (source != null &&
                (source.hashes != hashes || source.keys != keys || source.mask != mask || keys[base] != slotKey)) {
              hashes = source.hashes;
              keys = source.keys;
              mask = source.mask;
              continue restart;
            }
          }
          base++;
        } while (probes-- > 0);
        perturb >>>= PERTURB_SHIFT;
        slot = (int) ((slot * 5L + 1 + perturb) & mask);  // jump from the start of the block
      }
    }
  }

  /// CPython `set_insert_clean()`: inserts an element known to be absent into a table without
  /// dummies; used while rebuilding a table and while filling an empty table from another set.
  private static void insertCleanInto(long[] hashes, Object[] keys, int mask, Object element, long hash) {
    var perturb = hash;
    var slot = (int) hash & mask;
    while (true) {
      if (keys[slot] == null) {
        hashes[slot] = hash;
        keys[slot] = element;
        return;
      }
      if (slot + LINEAR_PROBES <= mask) {
        for (var probe = slot + 1; probe <= slot + LINEAR_PROBES; probe++) {
          if (keys[probe] == null) {
            hashes[probe] = hash;
            keys[probe] = element;
            return;
          }
        }
      }
      perturb >>>= PERTURB_SHIFT;
      slot = (int) ((slot * 5L + 1 + perturb) & mask);
    }
  }

  /// CPython `set_table_resize()`: rebuilds the table to the smallest power of two above
  /// `minused`, re-inserting the live entries in table order and dropping the dummies, so the
  /// new table can be smaller than the old one. The finger is left unchanged (CPython masks it
  /// before the next pop). The new storage is only published once fully built, so a failing
  /// allocation (OutOfMemoryError) leaves the set untouched.
  private void resize(long minused) {
    var newsize = (long) PYSET_MINSIZE;
    while (newsize <= minused) {
      newsize <<= 1;
    }
    if (newsize > MAX_TABLE_CAPACITY) {
      throw new OutOfMemoryError("PySet is too large");
    }
    if (newsize == PYSET_MINSIZE && fill == used) {
      return;  // no dummy to purge: CPython leaves the small table untouched
    }
    var nextMask = (int) newsize - 1;
    var nextHashes = new long[(int) newsize];
    @SuppressWarnings("unchecked")
    var nextKeys = (E[]) new Object[(int) newsize];
    for (var slot = 0; slot <= mask; slot++) {
      var key = keys[slot];
      if (key != null) {
        insertCleanInto(nextHashes, nextKeys, nextMask, key, hashes[slot]);
      }
    }
    fill = used;
    hashes = nextHashes;
    keys = nextKeys;
    mask = nextMask;
  }

  /// CPython `set_swap_bodies()`: the body of `builder` (table, mask, fill and used) becomes
  /// the body of this set. The finger is not part of the body and stays unchanged.
  private void swapBody(Builder<E> builder) {
    hashes = builder.hashes;
    keys = builder.keys;
    mask = builder.mask;
    fill = builder.fill;
    used = builder.used;
  }

  /// CPython `set_intersection()` adds to `builder` every element of the smaller set that the
  /// bigger one contains; when both sets are the same object, this is a copy.
  private static <E> void intersectionInto(Builder<E> builder, PySet<? extends E> so, PySet<? extends E> other) {
    if (so == other) {
      builder.merge(so);  // set_intersection(so, so) == set_copy(so)
      return;
    }
    if (other.used > so.used) {
      var tmp = so;
      so = other;
      other = tmp;
    }
    for (var slot = 0; slot <= other.mask; slot++) {
      var key = other.keys[slot];
      if (key != null && lookSlot(so, so.hashes, so.keys, so.mask, key, other.hashes[slot]) >= 0) {
        builder.addAbsent(key, other.hashes[slot]);
      }
    }
  }

  /// CPython `set_difference_update_internal()` on a table being assembled instead of a set:
  /// discards the elements of `other` from `builder`, replacing `other` by the intersection of
  /// the two when `other` is much bigger than what `builder` holds.
  private static void differenceUpdateInto(Builder<?> builder, PySet<?> other) {
    if ((long) (other.used >> 3) > builder.used) {
      var intersection = new Builder<>();
      intersectionInto(intersection, builder, other);
      for (var slot = 0; slot <= intersection.mask; slot++) {
        var key = intersection.keys[slot];
        if (key != null) {
          builder.discard(key, intersection.hashes[slot]);
        }
      }
      return;
    }
    for (var slot = 0; slot <= other.mask; slot++) {
      var key = other.keys[slot];
      if (key != null) {
        builder.discard(key, other.hashes[slot]);
      }
    }
  }

  /// [#intersectionInto] variant for a probed side that is a table being assembled (a Builder)
  /// instead of a published PySet: the probed arrays are local state, unreachable by user code,
  /// so their probes can not restart.
  private static <E> void intersectionInto(Builder<E> builder, Builder<? extends E> probeTable, PySet<? extends E> other) {
    if (probeTable.used > other.used) {
      // iterate the smaller side (other), probe the bigger one (the table being assembled)
      for (var slot = 0; slot <= other.mask; slot++) {
        var key = other.keys[slot];
        if (key != null && lookSlot(null, probeTable.hashes, probeTable.keys, probeTable.mask, key, other.hashes[slot]) >= 0) {
          builder.addAbsent(key, other.hashes[slot]);
        }
      }
      return;
    }
    for (var slot = 0; slot <= probeTable.mask; slot++) {
      var key = probeTable.keys[slot];
      if (key != null && lookSlot(other, other.hashes, other.keys, other.mask, key, probeTable.hashes[slot]) >= 0) {
        builder.addAbsent(key, probeTable.hashes[slot]);
      }
    }
  }


  // -- thread confinement

  /// A mutable set is confined to its owner thread; a frozen set (ownerThread == null) can be
  /// read from any thread.
  private void checkOwner() {
    if (ownerThread != null && Thread.currentThread() != ownerThread) {
      throw new PyRuntimeError("PySet is not owned by the current thread");
    }
  }

  /// Every mutation requires a mutable set owned by the current thread; a frozen set reports
  /// its immutability regardless of which thread attempts the mutation.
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

  /// A fresh table being assembled for a new set or for an in-place body swap: it is only
  /// reachable from the thread building it, and the PySet (or the body swap) is published at
  /// the very end of the method, so a half-built set is never observable.
  private static final class Builder<E> {
    private long[] hashes;
    private E[] keys;
    private int mask;
    private int fill;
    private int used;

    @SuppressWarnings("unchecked")
    Builder() {
      hashes = new long[PYSET_MINSIZE];
      keys = (E[]) new Object[PYSET_MINSIZE];
      mask = PYSET_MINSIZE - 1;
      super();
    }

    /// CPython `set_add_entry()`, see [PySet#addEntry].
    private void addAbsent(E element, long hash) {
      var slot = probeForInsert(null, hashes, keys, mask, element, hash);
      if (slot >= 0) {
        return;  // already present
      }
      slot = ~slot;
      if (hashes[slot] == 0) {  // inserted into an empty slot
        fill++;
        used++;
        hashes[slot] = hash;
        keys[slot] = element;
        if ((long) fill * 5 >= (long) mask * 3) {
          resize(used > 50_000 ? used * 2L : used * 4L);
        }
      } else {  // reused a dummy: fill does not change, so no rebuild
        used++;
        hashes[slot] = hash;
        keys[slot] = element;
      }
    }

    /// CPython `set_discard_entry()`, see [PySet#discardEntry].
    private boolean discard(Object element, long hash) {
      var slot = lookSlot(null, hashes, keys, mask, element, hash);
      if (slot < 0) {
        return false;
      }
      keys[slot] = null;
      hashes[slot] = DUMMY_HASH;
      used--;
      return true;
    }

    /// CPython `set_table_resize()`, see [PySet#resize].
    private void resize(long minused) {
      var newsize = (long) PYSET_MINSIZE;
      while (newsize <= minused) {
        newsize <<= 1;
      }
      if (newsize > MAX_TABLE_CAPACITY) {
        throw new OutOfMemoryError("PySet is too large");
      }
      if (newsize == PYSET_MINSIZE && fill == used) {
        return;
      }
      var nextMask = (int) newsize - 1;
      var nextHashes = new long[(int) newsize];
      @SuppressWarnings("unchecked")
      var nextKeys = (E[]) new Object[(int) newsize];
      for (var slot = 0; slot <= mask; slot++) {
        var key = keys[slot];
        if (key != null) {
          insertCleanInto(nextHashes, nextKeys, nextMask, key, hashes[slot]);
        }
      }
      fill = used;
      hashes = nextHashes;
      keys = nextKeys;
      mask = nextMask;
    }

    /// CPython `set_merge_lock_held()`: merges the live entries of `other` into this table,
    /// presizing once at the start rather than resizing incrementally. This is the copy path
    /// of CPython (`set_copy`, `set_or`, `set_union`, ...) for a set argument.
    private void merge(PySet<? extends E> other) {
      if (other.used == 0) {
        return;  // nothing to do
      }
      if ((long) (fill + other.used) * 5 >= (long) mask * 3) {
        resize((long) used + other.used * 2L);
      }
      if (fill == 0 && mask == other.mask && other.fill == other.used) {
        // same table length and no dummy in other: the slots can be copied as they are
        hashes = Arrays.copyOf(other.hashes, other.hashes.length);
        keys = Arrays.copyOf(other.keys, other.keys.length);
        mask = other.mask;
        fill = other.fill;
        used = other.used;
        return;
      }
      if (fill == 0) {
        // this table is empty, so it has no dummy: CPython uses set_insert_clean()
        for (var slot = 0; slot <= other.mask; slot++) {
          var key = other.keys[slot];
          if (key != null) {
            insertCleanInto(hashes, keys, mask, key, other.hashes[slot]);
          }
        }
        fill = other.used;
        used = other.used;
        return;
      }
      for (var slot = 0; slot <= other.mask; slot++) {
        var key = other.keys[slot];
        if (key != null) {
          addAbsent(key, other.hashes[slot]);
        }
      }
    }

    /// Builds the set, at the end of the method: all the fields are set by the constructor,
    /// so the frozen result is fully built when it becomes reachable.
    private PySet<E> build(Thread ownerThread) {
      return new PySet<>(hashes, keys, mask, fill, used, ownerThread);
    }
  }
}
