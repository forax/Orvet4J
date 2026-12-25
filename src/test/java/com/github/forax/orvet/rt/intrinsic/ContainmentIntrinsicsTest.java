package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyGenerator;
import com.github.forax.orvet.rt.PyGeneratorTest;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.error.PyTypeError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class ContainmentIntrinsicsTest {

  @Nested
  public final class StringContainer {
    @Test
    public void containsSubstring() {
      assertTrue(ContainmentIntrinsics.$in$("bc", "abcd"));
      assertFalse(ContainmentIntrinsics.$in$("xy", "abcd"));
    }

    @Test
    public void nonStringItemRaisesTypeError() {
      assertThrows(PyTypeError.class, () -> ContainmentIntrinsics.$in$(1L, "abcd"));
    }
  }

  @Nested
  public final class TupleContainer {
    @Test
    public void containsExistingElement() {
      var tuple = TupleIntrinsics.fromArray(1L, "a", 2.5, true);
      assertTrue(ContainmentIntrinsics.$in$(1L, tuple));
      assertTrue(ContainmentIntrinsics.$in$("a", tuple));
      assertTrue(ContainmentIntrinsics.$in$(2.5, tuple));
      assertTrue(ContainmentIntrinsics.$in$(true, tuple));
    }

    @Test
    public void doesNotContainMissingElement() {
      var tuple = TupleIntrinsics.fromArray(1L, "a", 2.5, true);
      assertFalse(ContainmentIntrinsics.$in$(42L, tuple));
      assertFalse(ContainmentIntrinsics.$in$("z", tuple));
    }

    @Test
    public void containsSameNaN() {
      var nan = (Object) Double.NaN;
      var tuple = TupleIntrinsics.fromArray(1L, nan);
      assertTrue(ContainmentIntrinsics.$in$(nan, tuple));
    }
  }

  @Nested
  public final class ListContainer {
    @Test
    public void containsExistingElement() {
      var list = new PyList<>(1L, "a", 2.5, true);
      assertTrue(ContainmentIntrinsics.$in$(1L, list));
      assertTrue(ContainmentIntrinsics.$in$("a", list));
      assertTrue(ContainmentIntrinsics.$in$(2.5, list));
      assertTrue(ContainmentIntrinsics.$in$(true, list));
    }

    @Test
    public void doesNotContainMissingElement() {
      var list = new PyList<>(1L, "a", 2.5, true);
      assertFalse(ContainmentIntrinsics.$in$(42L, list));
    }

    @Test
    public void containsSameNaN() {
      var nan = (Object) Double.NaN;
      var list = new PyList<>(1L, nan);
      assertTrue(ContainmentIntrinsics.$in$(nan, list));
    }
  }

  @Nested
  public final class DictContainer {
    @Test
    public void containsExistingKey() {
      var dict = new PyDict<>();
      dict.put(1L, "one");
      dict.put("a", 2L);

      assertTrue(ContainmentIntrinsics.$in$(1L, dict));
      assertTrue(ContainmentIntrinsics.$in$("a", dict));
    }

    @Test
    public void doesNotContainMissingKey() {
      var dict = new PyDict<>();
      dict.put(1L, "one");
      dict.put("a", 2L);

      assertFalse(ContainmentIntrinsics.$in$(42L, dict));
    }

    @Test
    public void containsSameNaN() {
      var nan = (Object) Double.NaN;
      var dict = new PyDict<>();
      dict.put(1L, 1L);
      dict.put(nan, 2L);
      assertTrue(ContainmentIntrinsics.$in$(nan, dict));
    }
  }

  @Test
  public void nonIterableContainerRaisesTypeError() {
    assertThrows(PyTypeError.class, () -> ContainmentIntrinsics.$in$(1L, 1L));
  }

  @Nested
  public final class SetContainer {

    @Test
    public void containsExistingSetElementsAndEquivalentNumericValues() {
      var set = PySet.of(1L, "alpha");

      assertTrue(ContainmentIntrinsics.$in$(1L, set));
      assertTrue(ContainmentIntrinsics.$in$(1.0d, set));
      assertTrue(ContainmentIntrinsics.$in$("alpha", set));
      assertFalse(ContainmentIntrinsics.$in$("missing", set));
    }

    @Test
    public void containsExistingFrozenSetElements() {
      var frozen = PySet.frozen(1L, 2L);

      assertTrue(ContainmentIntrinsics.$in$(1L, frozen));
      assertTrue(ContainmentIntrinsics.$in$(1.0d, frozen));
      assertFalse(ContainmentIntrinsics.$in$(3L, frozen));
    }

    @Test
    public void unhashableMembershipOperandRaisesTypeError() {
      var set = PySet.of(1L, 2L);
      var thrown = assertThrows(PyTypeError.class,
          () -> ContainmentIntrinsics.$in$(PySet.of(1L), set));
      assertEquals("unhashable type: 'set'", thrown.getMessage());
    }
  }


  @Nested
  public final class Generator {

    @Test
    public void aGeneratorIsOnlyEqualToItself() throws Throwable {
      var first = PyGeneratorTest.generator(() -> PyGenerator.yieldValue(1L));
      var second = PyGeneratorTest.generator(() -> PyGenerator.yieldValue(1L));
      assertTrue(ComparisonIntrinsics.$eq$(first, first));
      assertFalse(ComparisonIntrinsics.$eq$(first, second));
      assertFalse(ComparisonIntrinsics.$eq$(first, PyNone.INSTANCE));
      assertFalse(ComparisonIntrinsics.$ne$(first, first));
      assertTrue(ComparisonIntrinsics.$ne$(first, second));
    }

    @Test
    public void containmentIteratesAGenerator() throws Throwable {
      var resumed = new int[1];
      var generator = PyGeneratorTest.generator(() -> {
        resumed[0]++;
        PyGenerator.yieldValue("a");
        resumed[0]++;
        PyGenerator.yieldValue("b");
      });
      assertTrue(ContainmentIntrinsics.$in$("b", generator));
      assertEquals(2, resumed[0]);  // the scan stopped as soon as the value matched
      assertFalse(ContainmentIntrinsics.$in$("z", generator));
      assertEquals(2, resumed[0]);  // the generator was exhausted, no value was consumed
      assertNull(generator.next());
    }
  }
}