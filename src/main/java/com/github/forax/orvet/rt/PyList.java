package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;

import java.lang.reflect.Array;
import java.util.AbstractList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/// Mutable Python-list storage.
///
/// This class deliberately implement java.util.List to offer better interoperability.
/// Python-visible behavior belongs in ListIntrinsics and the other runtime intrinsics.
/// Elements are canonical runtime values: Java null is never stored (use PyNone.INSTANCE).
///
/// The backing array is specialized: it is always a {@code long[]} (only Long values), a
/// {@code double[]} (only Double values, NaN included) or an {@code Object[]} (everything else).
/// Choosing a representation is a specialization decision,
/// so it belongs to the callers of the typed operations (ListIntrinsics): the primitive
/// operations never silently convert an incompatible backing array, while the generic
/// operations promote the storage to an {@code Object[]}. An {@code Object[]} is never
/// specialized back to a primitive array.
public final class PyList<E> {
  private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;
  private static final Object[] EMPTY_ARRAY = new Object[0];

  private final Thread owner;   // should be checked before any field access

  /// The backing array, always a {@code long[]}, a {@code double[]} or an {@code Object[]}
  /// ({@link #EMPTY_ARRAY} while the list is empty). Package-private so the runtime package can
  /// access it; ListIntrinsics goes through {@link RT#backingArray}.
  Object elements;

  private int size;

  /// Creates an empty list backed by {@code EMPTY_ARRAY}.
  public PyList() {
    this.elements = EMPTY_ARRAY;
    this.owner = Thread.currentThread();
    super();
  }

  /// Creates a list backed by the given array (a {@code long[]}, a {@code double[]} or an
  /// {@code Object[]}).
  private PyList(Object elements) {
    this.elements = elements;
    this.owner = Thread.currentThread();
    super();
  }

  static <E> PyList<E> wrap(Object array, int size) {
    var list = new PyList<E>(array);
    list.size = size;
    return list;
  }

  /// Creates a list by copying the supplied elements.
  @SafeVarargs
  public PyList(E... items) {
    Objects.requireNonNull(items);
    if (items.length > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    for (var item : items) {
      Objects.requireNonNull(item);
    }
    this.elements = items.length == 0
        ? EMPTY_ARRAY
        : Arrays.copyOf(items, items.length, Object[].class);
    this.size = items.length;
    this.owner = Thread.currentThread();
    super();
  }

  /// Creates an empty list backed by an array of the requested representation.
  ///
  /// {@code elementType} must be {@code long.class}, {@code double.class} or {@code Object.class}
  /// and the capacity must be non-negative. The requested representation is respected until an
  /// incompatible generic operation promotes the backing array to an {@code Object[]}.
  public static <E> PyList<E> withCapacity(Class<?> elementType, int initialCapacity) {
    Objects.requireNonNull(elementType);
    if (initialCapacity < 0) {
      throw new IllegalArgumentException("negative initial capacity: " + initialCapacity);
    }
    if (initialCapacity > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    if (elementType == long.class) {
      return new PyList<>((Object) new long[initialCapacity]);
    }
    if (elementType == double.class) {
      return new PyList<>((Object) new double[initialCapacity]);
    }
    if (elementType == Object.class) {
      return new PyList<>((Object) new Object[initialCapacity]);
    }
    throw new IllegalArgumentException("unsupported element type: " + elementType);
  }

  public static <E> PyList<E> ofLongs(int initialCapacity) {
    if (initialCapacity < 0) {
      throw new IllegalArgumentException("negative initial capacity: " + initialCapacity);
    }
    if (initialCapacity > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    return new PyList<>(new long[initialCapacity]);
  }

  public static <E> PyList<E> ofDoubles(int initialCapacity) {
    if (initialCapacity < 0) {
      throw new IllegalArgumentException("negative initial capacity: " + initialCapacity);
    }
    if (initialCapacity > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    return new PyList<>(new double[initialCapacity]);
  }

  public static <E> PyList<E> ofObjects(int initialCapacity) {
    if (initialCapacity < 0) {
      throw new IllegalArgumentException("negative initial capacity: " + initialCapacity);
    }
    if (initialCapacity > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    return new PyList<E>(new Object[initialCapacity]);
  }

  /// Current number of elements.
  public int size() {
    checkOwner();
    return size;
  }

  /// Whether this list is empty.
  public boolean isEmpty() {
    checkOwner();
    return size == 0;
  }

  /// Raw zero-based Java access. Python negative-index handling is implemented by ListIntrinsics.
  @SuppressWarnings("unchecked")
  public E get(int index) {
    checkOwner();
    Objects.checkIndex(index, size);
    return (E) boxedElement(index);
  }

  /// Raw zero-based Java update. Python negative-index handling is implemented by ListIntrinsics.
  @SuppressWarnings("unchecked")
  public E set(int index, E value) {
    checkOwner();
    Objects.checkIndex(index, size);
    Objects.requireNonNull(value);
    var oldValue = boxedElement(index);
    promoteToObjects();
    ((Object[]) elements)[index] = value;
    return (E) oldValue;
  }

  /// Raw zero-based Java update of a long. The backing array must already be a {@code long[]}.
  public void setLong(int index, long value) {
    checkOwner();
    Objects.checkIndex(index, size);
    if (!(elements instanceof long[] array)) {
      throw new IllegalStateException("list is not long-backed");
    }
    array[index] = value;
  }

  /// Raw zero-based Java update of a double. The backing array must already be a
  /// {@code double[]}.
  public void setDouble(int index, double value) {
    checkOwner();
    Objects.checkIndex(index, size);
    if (!(elements instanceof double[] array)) {
      throw new IllegalStateException("list is not double-backed");
    }
    array[index] = value;
  }

  /// Appends one canonical runtime value, promoting the storage to an {@code Object[]}.
  public void append(E value) {
    Objects.requireNonNull(value);
    checkOwner();
    promoteToObjects();
    growObjects(size + 1)[size++] = value;
  }

  /// Appends a long, keeping the {@code long} representation.
  ///
  /// The backing array must already be a {@code long[]}, except for {@code EMPTY_ARRAY} which
  /// initializes one.
  public void appendLong(long value) {
    checkOwner();
    if (elements == EMPTY_ARRAY) {
      var elements = new long[4];
      elements[0] = value;
      this.elements = elements;
      this.size = 1;
      return;
    }
    if (!(elements instanceof long[] array)) {
      throw new IllegalStateException("list is not long-backed");
    }
    if (size == array.length) {
      array = growLong(size + 1);
    }
    array[size++] = value;
  }

  /// Appends a double, keeping the {@code double} representation.
  ///
  /// The backing array must already be a {@code double[]}, except for {@code EMPTY_ARRAY} which
  /// initializes one.
  public void appendDouble(double value) {
    checkOwner();
    if (elements == EMPTY_ARRAY) {
      var elements = new double[4];
      elements[0] = value;
      this.elements = elements;
      this.size = 1;
      return;
    }
    if (!(elements instanceof double[] array)) {
      throw new IllegalStateException("list is not double-backed");
    }
    if (size == array.length) {
      array = growDouble(size + 1);
    }
    array[size++] = value;
  }

  /// Appends a snapshot of another list's current contents. Safe when {@code other == this}.
  ///
  /// A primitive representation is preserved when both lists share it (or the receiver is
  /// {@code EMPTY_ARRAY}, which adopts the source representation); otherwise the receiver is
  /// promoted to an {@code Object[]}.
  public void appendAll(PyList<? extends E> other) {
    Objects.requireNonNull(other);
    checkOwner();
    other.checkOwner();
    var count = other.size;
    if (count == 0) {
      return;
    }
    var oldSize = size;
    var newSize = (long) oldSize + count;
    if (newSize > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    switch (elements) {
      case long[] _ -> {
        switch (other.elements) {
          // `other.elements` is read before the receiver may grow, so this also handles
          // self-extension: the source is either another array or the array before the growth.
          case long[] source -> System.arraycopy(source, 0, growLong((int) newSize), oldSize, count);
          default -> copyOtherAsObjects(other, asObjectArray((int) newSize), oldSize, count);
        }
      }
      case double[] _ -> {
        switch (other.elements) {
          case double[] source -> System.arraycopy(source, 0, growDouble((int) newSize), oldSize, count);
          default -> copyOtherAsObjects(other, asObjectArray((int) newSize), oldSize, count);
        }
      }
      case Object[] array -> {
        if (array.length != 0) {
          copyOtherAsObjects(other, growObjects((int) newSize), oldSize, count);
        } else {
          adoptBackingArrayOf(other, (int) newSize, count);
        }
      }
      default -> throw new AssertionError("unexpected backing array");
    }
    size = (int) newSize;
  }

  /// Inserts at a raw Java index in [0, size], promoting the storage to an {@code Object[]}.
  /// Python's clamping rules belong in the method intrinsic.
  public void insert(int index, E value) {
    checkOwner();
    if (index < 0 || index > size) {
      throw new IndexOutOfBoundsException("index: " + index + ", size: " + size);
    }
    Objects.requireNonNull(value);
    var target = asObjectArray(size + 1);
    System.arraycopy(target, index, target, index + 1, size - index);
    target[index] = value;
    size++;
  }

  /// Inserts at a raw Java index in [0, size], keeping the {@code long} representation.
  ///
  /// The backing array must already be a {@code long[]}, except for {@code EMPTY_ARRAY} which
  /// initializes one.
  public void insertLong(int index, long value) {
    checkOwner();
    if (index < 0 || index > size) {
      throw new IndexOutOfBoundsException("index: " + index + ", size: " + size);
    }
    switch (elements) {
      case long[] _ -> {
        var target = growLong(size + 1);
        System.arraycopy(target, index, target, index + 1, size - index);
        target[index] = value;
        size++;
      }
      case Object[] array -> {
        if (array.length != 0) {
          throw new IllegalStateException("list is not long-backed");
        }
        elements = new long[newCapacity(size + 1, array.length)];
        ((long[]) elements)[index] = value;
        size++;
      }
      default -> throw new IllegalStateException("list is not long-backed");
    }
  }

  /// Inserts at a raw Java index in [0, size], keeping the {@code double} representation.
  ///
  /// The backing array must already be a {@code double[]}, except for {@code EMPTY_ARRAY} which
  /// initializes one.
  public void insertDouble(int index, double value) {
    checkOwner();
    if (index < 0 || index > size) {
      throw new IndexOutOfBoundsException("index: " + index + ", size: " + size);
    }
    switch (elements) {
      case double[] _ -> {
        var target = growDouble(size + 1);
        System.arraycopy(target, index, target, index + 1, size - index);
        target[index] = value;
        size++;
      }
      case Object[] array -> {
        if (array.length != 0) {
          throw new IllegalStateException("list is not double-backed");
        }
        elements = new double[newCapacity(size + 1, array.length)];
        ((double[]) elements)[index] = value;
        size++;
      }
      default -> throw new IllegalStateException("list is not double-backed");
    }
  }

  /// Removes and returns an element at a raw zero-based Java index.
  @SuppressWarnings("unchecked")
  public E remove(int index) {
    checkOwner();
    Objects.checkIndex(index, size);
    switch (elements) {
      case long[] array -> {
        var removed = array[index];
        System.arraycopy(array, index + 1, array, index, size - index - 1);
        setSize(size - 1);
        return (E) (Long) removed;
      }
      case double[] array -> {
        var removed = array[index];
        System.arraycopy(array, index + 1, array, index, size - index - 1);
        setSize(size - 1);
        return (E) (Double) removed;
      }
      case Object[] array -> {
        var removed = array[index];
        System.arraycopy(array, index + 1, array, index, size - index - 1);
        var newSize = size - 1;
        array[newSize] = null;
        setSize(newSize);
        return (E) removed;
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Removes and returns the last element in constant time.
  @SuppressWarnings("unchecked")
  public E removeLast() {
    checkOwner();
    Objects.checkIndex(size - 1, size);
    switch (elements) {
      case long[] array -> {
        var removed = array[size - 1];
        setSize(size - 1);
        return (E) (Long) removed;
      }
      case double[] array -> {
        var removed = array[size - 1];
        setSize(size - 1);
        return (E) (Double) removed;
      }
      case Object[] array -> {
        var removed = array[size - 1];
        var newSize = size - 1;
        array[newSize] = null;
        setSize(newSize);
        return (E) removed;
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Removes [from, to), preserving the current representation.
  public void deleteRange(int from, int to) {
    checkOwner();
    Objects.checkFromToIndex(from, to, size);
    var removed = to - from;
    switch (elements) {
      case long[] array -> {
        System.arraycopy(array, to, array, from, size - to);
        setSize(size - removed);
      }
      case double[] array -> {
        System.arraycopy(array, to, array, from, size - to);
        setSize(size - removed);
      }
      case Object[] array -> {
        System.arraycopy(array, to, array, from, size - to);
        var newSize = size - removed;
        Arrays.fill(array, newSize, size, null);
        setSize(newSize);
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Releases the backing array.
  public void clear() {
    checkOwner();
    elements = EMPTY_ARRAY;
    size = 0;
  }

  /// Sorts the elements, preserving the existing Python comparison behavior.
  ///
  /// A primitive array is sorted through a temporary boxed {@code Object[]}; the sorted elements
  /// are then written back into the same representation (sorting only permutes the elements, so
  /// the representation stays compatible).
  @SuppressWarnings("unchecked")
  public void sort(Comparator<? super E> comparator) {
    Objects.requireNonNull(comparator);
    checkOwner();
    var typedComparator = (Comparator<Object>) comparator;
    switch (elements) {
      case Object[] array -> Arrays.sort(array, 0, size, typedComparator);
      case long[] array -> {
        var boxed = boxedCopy(array);
        Arrays.sort(boxed, 0, size, typedComparator);
        for (var i = 0; i < size; i++) {
          array[i] = (Long) boxed[i];
        }
      }
      case double[] array -> {
        var boxed = boxedCopy(array);
        Arrays.sort(boxed, 0, size, typedComparator);
        for (var i = 0; i < size; i++) {
          array[i] = (Double) boxed[i];
        }
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Returns a defensive copy of the live elements.
  public Object[] toArray() {
    checkOwner();
    switch (elements) {
      case Object[] array -> {
        return Arrays.copyOf(array, size);
      }
      case long[] array -> {
        return boxedCopy(array);
      }
      case double[] array -> {
        return boxedCopy(array);
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Repeats this list in place, preserving the current representation.
  public void repeatInPlace(long count) {
    checkOwner();
    if (count <= 0) {
      clear();
      return;
    }
    if (count == 1 || size == 0) {
      return;
    }
    if (count > MAX_ARRAY_SIZE / (long) size) {
      throw tooLarge();
    }
    var originalSize = size;
    var newSize = (int) (originalSize * count);
    switch (elements) {
      case long[] _ -> replicate(growLong(newSize), originalSize, (int) count);
      case double[] _ -> replicate(growDouble(newSize), originalSize, (int) count);
      case Object[] _ -> replicate(growObjects(newSize), originalSize, (int) count);
      default -> throw new AssertionError("unexpected backing array");
    }
    size = newSize;
  }

  /// Replaces [from, to) with the given items (which must not alias this list's storage),
  /// promoting the storage to an {@code Object[]}.
  @SafeVarargs
  public final void splice(int from, int to, E... items) {
    Objects.requireNonNull(items);
    checkOwner();
    Objects.checkFromToIndex(from, to, size);
    for (var item : items) {
      Objects.requireNonNull(item);
    }
    var newSize = (long) size - (to - from) + items.length;
    if (newSize > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    var target = asObjectArray((int) newSize);
    System.arraycopy(target, to, target, from + items.length, size - to);
    System.arraycopy(items, 0, target, from, items.length);
    if (newSize < size) {
      Arrays.fill(target, (int) newSize, size, null);
    }
    setSize((int) newSize);
  }

  /// Replaces [from, to) with the given longs, keeping the {@code long} representation.
  ///
  /// The backing array must already be a {@code long[]}, except for {@code EMPTY_ARRAY} which
  /// adopts the long representation.
  public void splice(int from, int to, long[] items) {
    Objects.requireNonNull(items);
    checkOwner();
    Objects.checkFromToIndex(from, to, size);
    var newSize = (long) size - (to - from) + items.length;
    if (newSize > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    switch (elements) {
      case long[] _ -> {
        var target = growLong((int) newSize);
        System.arraycopy(target, to, target, from + items.length, size - to);
        System.arraycopy(items, 0, target, from, items.length);
        setSize((int) newSize);
      }
      case Object[] array -> {
        if (array.length != 0) {
          throw new IllegalStateException("list is not long-backed");
        }
        var target = new long[newCapacity((int) newSize, array.length)];
        System.arraycopy(items, 0, target, 0, items.length);
        elements = target;
        setSize((int) newSize);
      }
      default -> throw new IllegalStateException("list is not long-backed");
    }
  }

  /// Replaces [from, to) with the given doubles, keeping the {@code double} representation.
  ///
  /// The backing array must already be a {@code double[]}, except for {@code EMPTY_ARRAY} which
  /// adopts the double representation.
  public void splice(int from, int to, double[] items) {
    Objects.requireNonNull(items);
    checkOwner();
    Objects.checkFromToIndex(from, to, size);
    var newSize = (long) size - (to - from) + items.length;
    if (newSize > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    switch (elements) {
      case double[] _ -> {
        var target = growDouble((int) newSize);
        System.arraycopy(target, to, target, from + items.length, size - to);
        System.arraycopy(items, 0, target, from, items.length);
        setSize((int) newSize);
      }
      case Object[] array -> {
        if (array.length != 0) {
          throw new IllegalStateException("list is not double-backed");
        }
        var target = new double[newCapacity((int) newSize, array.length)];
        System.arraycopy(items, 0, target, 0, items.length);
        elements = target;
        setSize((int) newSize);
      }
      default -> throw new IllegalStateException("list is not double-backed");
    }
  }

  /// Returns the backing array (a `long[]`, a `double[]` or an `Object[]`) for
  /// representation dispatch.
  ///
  /// ListIntrinsics reaches the raw storage through {@link RT#backingArray}; the owner check
  /// here keeps the backing array confined to the owner thread.
  Object backingArray() {
    checkOwner();
    return elements;
  }

  // -- Java API

  public List<E> asJavaList() {
    final class JavaList extends AbstractList<E> implements RandomAccess {
      @Override
      public int size() {
        checkOwner();
        return size;
      }

      @Override
      public E get(int index) {
        checkOwner();
        Objects.checkIndex(index, size);
        return PyList.this.get(index);
      }
    }
    return new JavaList();
  }

  @Override
  public boolean equals(Object obj) {
    checkOwner();
    if (!(obj instanceof PyList<?> list) || size != list.size) {
      return false;
    }
    for (var i = 0; i < size; i++) {
      if (!boxedElement(i).equals(list.boxedElement(i))) {
        return false;
      }
    }
    return true;
  }

  @Override
  public int hashCode() {
    checkOwner();
    int result = 1;
    for (var i = 0; i < size; i++) {
      result = 31 * result + boxedElement(i).hashCode();
    }
    return result;
  }

  @Override
  public String toString() {
    checkOwner();
    var builder = new StringBuilder()
        .append("PyList[");
    var separator = "";
    for (var i = 0; i < size; i++) {
      builder.append(separator).append(boxedElement(i));
      separator = ", ";
    }
    return builder.append(']').toString();
  }

  // -- helpers

  private void checkOwner() {
    if (Thread.currentThread() != owner) {
      throw new PyRuntimeError( "PyList is not owned by the current thread");
    }
  }

  /// The element at an already checked index, boxed.
  private Object boxedElement(int index) {
    switch (elements) {
      case long[] array -> {
        return array[index];
      }
      case double[] array -> {
        return array[index];
      }
      case Object[] array -> {
        return array[index];
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  private static int newCapacity(int minimumCapacity, int oldCapacity) {
    if (minimumCapacity > MAX_ARRAY_SIZE) {
      throw tooLarge();
    }
    var grownCapacity = oldCapacity + (oldCapacity >> 1) + 1L;
    return (int) Math.min(MAX_ARRAY_SIZE, Math.max(minimumCapacity, grownCapacity));
  }

  /// Grows the long backing array to fit {@code minimumCapacity} elements and returns it.
  private long[] growLong(int minimumCapacity) {
    var array = (long[]) elements;
    if (minimumCapacity > array.length) {
      array = Arrays.copyOf(array, newCapacity(minimumCapacity, array.length));
      elements = array;
    }
    return array;
  }

  /// Grows the double backing array to fit {@code minimumCapacity} elements and returns it.
  private double[] growDouble(int minimumCapacity) {
    var array = (double[]) elements;
    if (minimumCapacity > array.length) {
      array = Arrays.copyOf(array, newCapacity(minimumCapacity, array.length));
      elements = array;
    }
    return array;
  }

  /// Grows the Object backing array to fit {@code minimumCapacity} elements and returns it.
  private Object[] growObjects(int minimumCapacity) {
    var array = (Object[]) elements;
    if (minimumCapacity > array.length) {
      array = Arrays.copyOf(array, newCapacity(minimumCapacity, array.length));
      elements = array;
    }
    return array;
  }

  /// Promotes the backing array to an {@code Object[]}, boxing the existing elements.
  private void promoteToObjects() {
    switch (elements) {
      case Object[] _ -> { }
      case long[] array -> {
        var boxed = new Object[size];
        for (var i = 0; i < size; i++) {
          boxed[i] = array[i];
        }
        elements = boxed;
      }
      case double[] array -> {
        var boxed = new Object[size];
        for (var i = 0; i < size; i++) {
          boxed[i] = array[i];
        }
        elements = boxed;
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Promotes the backing array to an {@code Object[]}, then grows it to fit
  /// {@code minimumCapacity} elements.
  private Object[] asObjectArray(int minimumCapacity) {
    promoteToObjects();
    return growObjects(minimumCapacity);
  }

  /// Boxes the first {@code size} elements of a primitive array.
  private Object[] boxedCopy(long[] array) {
    var boxed = new Object[size];
    for (var i = 0; i < size; i++) {
      boxed[i] = array[i];
    }
    return boxed;
  }

  private Object[] boxedCopy(double[] array) {
    var boxed = new Object[size];
    for (var i = 0; i < size; i++) {
      boxed[i] = array[i];
    }
    return boxed;
  }

  /// Copies {@code count} elements of {@code other} as boxed values into {@code target}.
  private static void copyOtherAsObjects(PyList<?> other, Object[] target, int at, int count) {
    switch (other.elements) {
      case long[] source -> {
        for (var i = 0; i < count; i++) {
          target[at + i] = source[i];
        }
      }
      case double[] source -> {
        for (var i = 0; i < count; i++) {
          target[at + i] = source[i];
        }
      }
      case Object[] source -> System.arraycopy(source, 0, target, at, count);
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  /// Adopts the representation of another list's backing array (the receiver is
  /// {@code EMPTY_ARRAY}).
  private void adoptBackingArrayOf(PyList<?> other, int newSize, int count) {
    switch (other.elements) {
      case long[] source -> {
        elements = new long[newCapacity(newSize, 0)];
        System.arraycopy(source, 0, (long[]) elements, 0, count);
      }
      case double[] source -> {
        elements = new double[newCapacity(newSize, 0)];
        System.arraycopy(source, 0, (double[]) elements, 0, count);
      }
      case Object[] source -> {
        elements = new Object[newCapacity(newSize, 0)];
        System.arraycopy(source, 0, (Object[]) elements, 0, count);
      }
      default -> throw new AssertionError("unexpected backing array");
    }
  }

  private static void replicate(long[] target, int originalSize, int count) {
    for (var repetition = 1; repetition < count; repetition++) {
      System.arraycopy(target, 0, target, repetition * originalSize, originalSize);
    }
  }

  private static void replicate(double[] target, int originalSize, int count) {
    for (var repetition = 1; repetition < count; repetition++) {
      System.arraycopy(target, 0, target, repetition * originalSize, originalSize);
    }
  }

  private static void replicate(Object[] target, int originalSize, int count) {
    for (var repetition = 1; repetition < count; repetition++) {
      System.arraycopy(target, 0, target, repetition * originalSize, originalSize);
    }
  }

  /// Updates the size, resetting the representation to {@code EMPTY_ARRAY} when the list becomes
  /// empty.
  private void setSize(int newSize) {
    size = newSize;
    if (newSize == 0) {
      elements = EMPTY_ARRAY;
    }
  }

  private static UnimplementedFeatureError tooLarge() {
    // The runtime does not yet translate JVM allocation limits into Python MemoryError.
    return new UnimplementedFeatureError("list larger than the maximum Java array size");
  }
}
