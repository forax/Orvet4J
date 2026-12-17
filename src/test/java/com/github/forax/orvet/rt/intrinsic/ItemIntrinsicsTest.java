package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyFrozenSet;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyTypeError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static com.github.forax.orvet.rt.intrinsic.ItemIntrinsics.*;
import static com.github.forax.orvet.rt.intrinsic.TupleIntrinsics.fromArray;
import static org.junit.jupiter.api.Assertions.*;

public final class ItemIntrinsicsTest {

    @Nested
    public final class GetItem {
        @Test
        public void listWithLongIndex() {
            var list = new PyList<>(10L, 20L);

            assertEquals(10L, $getItem$(list, 0L));
            assertEquals(20L, $getItem$(list, 1L));
        }

        @Test
        public void listWithStringIndexUsesTheCPythonMessage() {
            // CPython mp_subscript: "%.200s indices must be integers or slices, not %.200s"
            var list = new PyList<>(10L, 20L);

            assertEquals("list indices must be integers or slices, not str",
                assertThrows(PyTypeError.class, () -> $getItem$(list, "a")).getMessage());
        }

        @Test
        public void listWithBooleanIndex() {
            var list = new PyList<>(10L, 20L);

            assertEquals(10L, $getItem$(list, false));
            assertEquals(20L, $getItem$(list, true));
        }

        @Test
        public void listWithNegativeIndex() {
            var list = new PyList<>(10L, 20L);

            assertEquals(20L, $getItem$(list, -1L));
        }

        @Test
        public void dictWithKey() {
            var dict = new PyDict<>();
            dict.put("a", 1L);

            assertEquals(1L, $getItem$(dict, "a"));
        }

        @Test
        public void tupleWithLongIndex() {
            PyTuple tuple = fromArray(10L, 20L);

            assertEquals(10L, $getItem$(tuple, 0L));
        }

        @Test
        public void nonSubscriptableRaisesTypeError() {
            assertThrows(PyTypeError.class, () -> $getItem$(1L, 0L));
        }
    }

    @Nested
    public final class SetItem {
        @Test
        public void listUpdate() {
            var list = new PyList<>(10L, 20L);
            var result = $setItem$(list, 0L, 99L);

            assertSame(com.github.forax.orvet.rt.PyNone.INSTANCE, result);
            assertEquals(99L, $getItem$(list, 0L));
        }

        @Test
        public void dictUpdate() {
            var dict = new PyDict<>();
            $setItem$(dict, "a", 1L);

            assertEquals(1L, $getItem$(dict, "a"));
        }

        @Test
        public void tupleRaisesTypeError() {
            PyTuple tuple = fromArray(10L);
            assertThrows(PyTypeError.class, () -> $setItem$(tuple, 0L, 99L));
        }

        @Test
        public void stringRaisesTypeError() {
            assertThrows(PyTypeError.class, () -> $setItem$("abc", 0L, "x"));
        }
    }

    @Nested
    public final class DeleteItem {
        @Test
        public void listDelete() {
            var list = new PyList<>(10L, 20L);
            var result = $deleteItem$(list, 0L);

            assertSame(com.github.forax.orvet.rt.PyNone.INSTANCE, result);
            assertEquals(1L, list.size());
        }

        @Test
        public void dictDelete() {
            var dict = new PyDict<>();
            dict.put("a", 1L);

            $deleteItem$(dict, "a");
            assertFalse(dict.containsKey("a"));
        }

        @Test
        public void tupleRaisesTypeError() {
            PyTuple tuple = fromArray(10L);
            assertThrows(PyTypeError.class, () -> $deleteItem$(tuple, 0L));
        }
    }

    @Nested
    public final class ToIndex {
        @Test
        public void longIsReturnedAsIs() {
            assertEquals(42L, $toIndex$(42L, "list"));
        }

        @Test
        public void booleanIsConverted() {
            assertEquals(1L, $toIndex$(true, "list"));
            assertEquals(0L, $toIndex$(false, "list"));
        }

        @Test
        public void inRangeBigIntegerIsConverted() {
            assertEquals(1L, $toIndex$(BigInteger.ONE, "list"));
            assertEquals(Long.MIN_VALUE, $toIndex$(BigInteger.valueOf(Long.MIN_VALUE), "list"));
            assertEquals(Long.MAX_VALUE, $toIndex$(BigInteger.valueOf(Long.MAX_VALUE), "list"));
        }

        @Test
        public void outOfRangeBigIntegerRaisesOverflowError() {
            var tooLarge = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
            var tooSmall = BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE);

            assertThrows(PyOverflowError.class, () -> $toIndex$(tooLarge, "list"));
            assertThrows(PyOverflowError.class, () -> $toIndex$(tooSmall, "list"));
        }

        @Test
        public void otherTypeRaisesTypeError() {
            assertThrows(PyTypeError.class, () -> $toIndex$("a", "list"));
        }
    }
    @Nested
    public final class SetAndFrozenSet {
        @Test
        public void setAndFrozenSetExposeLength() {
            assertEquals(2L, $len$(PySet.of(1L, 2L)));
            assertEquals(2L, $len$(PyFrozenSet.of(PySet.of(1L, 2L))));
        }

        @Test
        public void setAndFrozenSetAreNotSubscriptable() {
            var setError = assertThrows(PyTypeError.class, () -> $getItem$(PySet.of(1L), 0L));
            var frozenError = assertThrows(
                PyTypeError.class, () -> $getItem$(PyFrozenSet.of(PySet.of(1L)), 0L));

            assertEquals("'set' object is not subscriptable", setError.getMessage());
            assertEquals("'frozenset' object is not subscriptable", frozenError.getMessage());
        }

        @Test
        public void setAndFrozenSetRejectItemAssignment() {
            var setError = assertThrows(PyTypeError.class,
                () -> $setItem$(PySet.of(1L), 0L, 2L));
            var frozenError = assertThrows(PyTypeError.class,
                () -> $setItem$(PyFrozenSet.of(PySet.of(1L)), 0L, 2L));

            assertEquals("'set' does not support item assignment", setError.getMessage());
            assertEquals("'frozenset' does not support item assignment", frozenError.getMessage());
        }

        @Test
        public void setAndFrozenSetRejectItemDeletion() {
            var setError = assertThrows(PyTypeError.class,
                () -> $deleteItem$(PySet.of(1L), 0L));
            var frozenError = assertThrows(PyTypeError.class,
                () -> $deleteItem$(PyFrozenSet.of(PySet.of(1L)), 0L));

            assertEquals("'set' object doesn't support item deletion", setError.getMessage());
            assertEquals("'frozenset' object doesn't support item deletion", frozenError.getMessage());
        }
    }
}