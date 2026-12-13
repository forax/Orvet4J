package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.intrinsic.ComparisonIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ContainmentIntrinsics;
import com.github.forax.orvet.rt.intrinsic.DictIntrinsics;
import com.github.forax.orvet.rt.intrinsic.HashingIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ItemIntrinsics;
import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TruthinessIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TypeIntrinsics;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class PyDictViewTest {
  private static PyDict<String, Object> dictOf(String key1, Object value1, String key2, Object value2) {
    var dict = new PyDict<String, Object>();
    dict.put(key1, value1);
    dict.put(key2, value2);
    return dict;
  }

  private static List<Object> collect(Object iterable) {
    var result = new ArrayList<>();
    var iterator = IteratorIntrinsics.$iterator$(iterable);
    Object item;
    while ((item = IteratorIntrinsics.$next$(iterator)) != null) {
      result.add(item);
    }
    return result;
  }


  @Test
  public void viewsAreLive() {
    var dict = dictOf("a", 1L, "b", 2L);
    var keys = DictIntrinsics._keys_(dict);
    var values = DictIntrinsics._values_(dict);
    var items = DictIntrinsics._items_(dict);

    dict.put("c", 3L);

    assertEquals(List.of("a", "b", "c"), collect(keys));
    assertEquals(List.of(1L, 2L, 3L), collect(values));
    assertEquals(3, collect(items).size());
  }

  @Test
  public void valuesAndItemsReadCurrentValues() {
    var dict = dictOf("a", 1L, "b", 2L);
    var values = DictIntrinsics._values_(dict);
    var items = DictIntrinsics._items_(dict);

    dict.put("a", 10L);

    assertEquals(List.of(10L, 2L), collect(values));
    var first = (PyTuple) collect(items).getFirst();
    assertInstanceOf(PyTuple.PyTuple2.class, first);
    assertEquals("a", TupleIntrinsics.$get$(first, 0));
    assertEquals(10L, TupleIntrinsics.$get$(first, 1));
  }

  @Test
  public void iterationFailsWhenTheKeySetChanges() {
    var dict = dictOf("a", 1L, "b", 2L);
    var iterator = IteratorIntrinsics.$iterator$(DictIntrinsics._values_(dict));

    dict.remove("b");
    dict.put("c", 3L);

    var error = assertThrows(PyRuntimeError.class,
        () -> IteratorIntrinsics.$next$(iterator));
    assertEquals("dictionary keys changed during iteration", error.getMessage());
  }

  @Test
  public void viewsSupportBasicProtocols() {
    var dict = dictOf("a", 1L, "b", 2L);
    var keys = DictIntrinsics._keys_(dict);
    var values = DictIntrinsics._values_(dict);
    var items = DictIntrinsics._items_(dict);

    assertEquals(2L, ItemIntrinsics.$len$(keys));
    assertTrue(TruthinessIntrinsics.$truthy$(keys));
    assertTrue(ContainmentIntrinsics.$in$("a", keys));
    assertTrue(ContainmentIntrinsics.$in$(2L, values));
    assertTrue(ContainmentIntrinsics.$in$(TupleIntrinsics.fromArray("a", 1L), items));
    assertFalse(ContainmentIntrinsics.$in$(TupleIntrinsics.fromArray("a", 9L), items));
    assertEquals("dict_keys(['a', 'b'])", StringIntrinsics.$repr$(keys));
    assertEquals(PyType.DICT_KEYS, TypeIntrinsics.$type$(keys));
  }

  @Test
  public void recursiveViewReprUsesEllipsis() {
    var values = new PyDict<String, Object>();
    values.put("x", DictIntrinsics._values_(values));
    assertEquals("{'x': dict_values([...])}", StringIntrinsics.$repr$(values));

    var items = new PyDict<String, Object>();
    items.put("x", DictIntrinsics._items_(items));
    assertEquals("{'x': dict_items([('x', ...)])}", StringIntrinsics.$repr$(items));
  }

  @Test
  public void keysAndItemsAreSetLikeForEquality() {
    var dict = dictOf("a", 1L, "b", 2L);
    var sameKeysOtherOrder = dictOf("b", 20L, "a", 10L);

    // two distinct view objects of the same dict, and the same view object
    var keys = DictIntrinsics._keys_(dict);
    assertTrue(ComparisonIntrinsics.$eq$(keys, DictIntrinsics._keys_(dict)));
    assertTrue(ComparisonIntrinsics.$eq$(keys, keys));
    assertFalse(ComparisonIntrinsics.$ne$(keys, DictIntrinsics._keys_(dict)));

    // order and values are irrelevant for keys
    assertTrue(ComparisonIntrinsics.$eq$(keys, DictIntrinsics._keys_(sameKeysOtherOrder)));
    // different key, different size
    assertFalse(ComparisonIntrinsics.$eq$(keys, DictIntrinsics._keys_(dictOf("a", 1L, "c", 2L))));
    var smaller = new PyDict<String, Object>();
    smaller.put("a", 1L);
    assertFalse(ComparisonIntrinsics.$eq$(keys, DictIntrinsics._keys_(smaller)));

    // items compare keys and values, order is irrelevant
    var items = DictIntrinsics._items_(dict);
    assertTrue(ComparisonIntrinsics.$eq$(items, DictIntrinsics._items_(dictOf("b", 2L, "a", 1L))));
    assertFalse(ComparisonIntrinsics.$eq$(items, DictIntrinsics._items_(sameKeysOtherOrder)));

    // keys and items are never equal here (the keys are not pairs), nor is a view equal to a non-view
    assertFalse(ComparisonIntrinsics.$eq$(keys, items));
    assertFalse(ComparisonIntrinsics.$eq$(keys, "a"));
    assertFalse(ComparisonIntrinsics.$eq$("a", keys));
  }

  @Test
  public void valuesCompareByIdentity() {
    var dict = dictOf("a", 1L, "b", 2L);
    var values = DictIntrinsics._values_(dict);

    assertTrue(ComparisonIntrinsics.$eq$(values, values));
    // dict_values is not set-like: two views of the same dict are different objects
    assertFalse(ComparisonIntrinsics.$eq$(values, DictIntrinsics._values_(dict)));
    assertFalse(ComparisonIntrinsics.$eq$(values, DictIntrinsics._keys_(dict)));
  }

  @Test
  public void keysAndItemsAreUnhashable() {
    var dict = dictOf("a", 1L, "b", 2L);
    var keys = DictIntrinsics._keys_(dict);
    var items = DictIntrinsics._items_(dict);

    var keysError = assertThrows(PyTypeError.class, () -> HashingIntrinsics.$hash$(keys));
    assertEquals("unhashable type: 'dict_keys'", keysError.getMessage());
    var itemsError = assertThrows(PyTypeError.class, () -> HashingIntrinsics.$hash$(items));
    assertEquals("unhashable type: 'dict_items'", itemsError.getMessage());

    // and so a view can not be used as a dictionary key
    var target = new PyDict<>();
    assertThrows(PyTypeError.class, () -> target.put(keys, 1L));
  }

  @Test
  public void valuesHashByIdentity() {
    var dict = dictOf("a", 1L, "b", 2L);
    var values = DictIntrinsics._values_(dict);

    assertEquals(HashingIntrinsics.$hash$(values), HashingIntrinsics.$hash$(values));

    var target = new PyDict<>();
    target.put(values, 1L);
    assertEquals(1L, target.get(values));
    assertNull(target.get(DictIntrinsics._values_(dict)));  // different object, not equal
  }

  @Test
  public void emptyViewsOfDifferentSetLikeKindsAreEqual() {
    var emptyDict = new PyDict<String, Object>();

    // like CPython, two empty set-like views are equal even across kinds
    assertTrue(ComparisonIntrinsics.$eq$(DictIntrinsics._keys_(emptyDict), DictIntrinsics._items_(emptyDict)));
    assertFalse(ComparisonIntrinsics.$eq$(DictIntrinsics._keys_(emptyDict), DictIntrinsics._values_(emptyDict)));
    assertTrue(ComparisonIntrinsics.$ne$(DictIntrinsics._keys_(emptyDict), DictIntrinsics._values_(emptyDict)));
  }

  @Test
  public void equalContentsFromDifferentDictsAreEqual() {
    var dict = dictOf("a", 1L, "b", 2L);
    var sameContents = dictOf("b", 2L, "a", 1L);

    assertTrue(ComparisonIntrinsics.$eq$(DictIntrinsics._items_(dict), DictIntrinsics._items_(sameContents)));
    assertTrue(ComparisonIntrinsics.$eq$(DictIntrinsics._keys_(dict), DictIntrinsics._keys_(sameContents)));
    // the reverse direction, items view on the left
    assertFalse(ComparisonIntrinsics.$eq$(DictIntrinsics._items_(dict), DictIntrinsics._keys_(sameContents)));
    assertTrue(ComparisonIntrinsics.$ne$(DictIntrinsics._items_(dict), DictIntrinsics._keys_(sameContents)));
  }

  @Test
  public void equalityIgnoresDeletedEntries() {
    var dict = new PyDict<String, Object>();
    dict.put("a", 1L);
    dict.put("b", 2L);
    dict.put("c", 3L);
    dict.remove("b");  // leaves a tombstone between two live entries

    assertTrue(ComparisonIntrinsics.$eq$(DictIntrinsics._keys_(dict),
        DictIntrinsics._keys_(dictOf("a", 1L, "c", 3L))));
    assertTrue(ComparisonIntrinsics.$eq$(DictIntrinsics._items_(dict),
        DictIntrinsics._items_(dictOf("c", 3L, "a", 1L))));
    assertFalse(ComparisonIntrinsics.$eq$(DictIntrinsics._keys_(dict),
        DictIntrinsics._keys_(dictOf("a", 1L, "b", 2L))));
  }
}
