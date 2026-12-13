package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.intrinsic.ContainmentIntrinsics;
import com.github.forax.orvet.rt.intrinsic.DictIntrinsics;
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
}
