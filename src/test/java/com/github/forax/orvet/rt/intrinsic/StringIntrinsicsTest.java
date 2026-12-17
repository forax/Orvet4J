package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyFrozenSet;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PySlice;
import com.github.forax.orvet.rt.PyTuple.PyTuple1;
import com.github.forax.orvet.rt.PyTuple.PyTuple2;
import com.github.forax.orvet.rt.PyTuple.PyTupleN;
import com.github.forax.orvet.rt.PyType;
import com.github.forax.orvet.rt.error.PyIndexError;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyUnconvertibleError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Random;

import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics.$getItem$;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics.$repr$;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics.$slice$;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics.$str$;

import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._capitalize_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._casefold_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._count_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._endswith_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._find_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._format_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._index_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isalnum_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isalpha_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isascii_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isdecimal_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isdigit_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._islower_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isspace_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._isupper_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._join_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._lower_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._lstrip_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._partition_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._removeprefix_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._removesuffix_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._replace_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._rfind_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._rindex_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._rpartition_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._rsplit_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._rstrip_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._split_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._splitlines_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._startswith_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._strip_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._swapcase_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._title_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._upper_;
import static com.github.forax.orvet.rt.intrinsic.StringIntrinsics._zfill_;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class StringIntrinsicsTest {

  private ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static String repr(Object value) {
    return $repr$(value);
  }

  /// The string made of the single code point `codePoint`.
  private static String cp(int codePoint) {
    return new String(Character.toChars(codePoint));
  }

  private static <T extends Throwable> void assertThrowsWithMessage(
      Class<T> type, String message, Executable executable) {
    var ex = assertThrows(type, executable);
    assertEquals(message, ex.getMessage());
  }

  private static final String SLICE_INDEX_MESSAGE =
      "slice indices must be integers or None or have an __index__ method";


  @Nested
  public final class Str {

    @Test
    public void strString() {
      // `str(str)` is the identity: no quoting, no escaping.
      assertEquals("", $str$(""));
      assertEquals("hello", $str$("hello"));
      assertEquals("it's", $str$("it's"));
      assertEquals("say \"hi\"", $str$("say \"hi\""));
      assertEquals("a\\b", $str$("a\\b"));
      assertEquals("line1\nline2", $str$("line1\nline2"));
    }

    @Test
    public void strBoolean() {
      assertEquals("True", $str$(true));
      assertEquals("False", $str$(false));
    }

    @Test
    public void strLong() {
      assertEquals("0", $str$(0L));
      assertEquals("42", $str$(42L));
      assertEquals("-42", $str$(-42L));
      assertEquals(Long.toString(Long.MAX_VALUE), $str$(Long.MAX_VALUE));
      assertEquals(Long.toString(Long.MIN_VALUE), $str$(Long.MIN_VALUE));
    }

    @Test
    public void strBigInteger() {
      assertEquals("1267650600228229401496703205376", $str$(BigInteger.TWO.pow(100)));
      assertEquals("-1267650600228229401496703205376",
          $str$(BigInteger.TWO.pow(100).negate()));
      assertEquals("9223372036854775808",
          $str$(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)));
      assertEquals("-9223372036854775809",
          $str$(BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE)));
    }

    @Test
    public void strNone() {
      assertEquals("None", $str$(PyNone.INSTANCE));
    }

    @Test
    public void strTupleUsesRepr() {
      // `str(tuple)` == `repr(tuple)`, and elements use repr.
      assertEquals("()", $str$(new PyTupleN(new Object[0])));
      assertEquals("(1,)", $str$(new PyTuple1(1L)));
      assertEquals("(1, 2)", $str$(new PyTuple2(1L, 2L)));
      assertEquals("('hi',)", $str$(new PyTuple1("hi")));
      var inner = new PyTuple1("a");
      var outer = new PyTuple2(inner, 1L);
      assertEquals("(('a',), 1)", $str$(outer));
      assertEquals("(1, 'two', True, None)", $str$(
          new PyTupleN(new Object[] {1L, "two", true, PyNone.INSTANCE})));
    }

    @Test
    public void strTupleWithFloat() {
      assertEquals("(1.5,)", $str$(new PyTuple1(1.5)));
      assertEquals("(0.1, 1.0)", $str$(new PyTuple2(0.1, 1.0)));
      assertEquals("(-0.0,)", $str$(new PyTuple1(-0.0)));
      assertEquals("(inf,)", $str$(new PyTuple1(Double.POSITIVE_INFINITY)));
      assertEquals("(nan,)", $str$(new PyTuple1(Double.NaN)));
    }

    @Test
    public void strTupleWithBigInteger() {
      assertEquals("(42,)", $str$(new PyTuple1(BigInteger.valueOf(42L))));
      assertEquals("(-42,)", $str$(new PyTuple1(BigInteger.valueOf(-42L))));
    }

    @Test
    public void strTupleNestedEmpty() {
      var empty = new PyTupleN(new Object[0]);
      assertEquals("((),)", $str$(new PyTuple1(empty)));
      assertEquals("('', '')",
          $str$(new PyTuple2("", "")));
    }

    @Test
    public void strListAndDictUseReprForElements() {
      assertEquals("['a', 1]", $str$(new PyList<>("a", 1L)));
      var dict = new PyDict<>();
      dict.put("k", "v");
      assertEquals("{'k': 'v'}", $str$(dict));
    }

    @Test
    public void strSet() {
      assertEquals("set()", StringIntrinsics.$str$(new PySet<>()));
      assertEquals("{1, 2}", StringIntrinsics.$str$(PySet.of(1L, 2L)));
    }

    @Test
    public void strOfStringsInsideContainersIsQuoted() {
      assertEquals("(\"it's\",)", $str$(new PyTuple1("it's")));
      assertEquals("['a\\nb']", $str$(new PyList<>("a\nb")));
    }

    @Test
    public void strAndReprAreIdenticalForEverythingButStrings() {
      var values = new Object[] {
          true, false, 0L, -7L, BigInteger.TWO.pow(70), 1.5, PyNone.INSTANCE,
          new PyTuple1(1L), new PyList<>(1L, "a"), PyRange.of(0L, 10L, 1L), PyRange.of(10L, 0L, -2L)
      };
      for (var value : values) {
        assertEquals($repr$(value), $str$(value),
            "str and repr differ for " + $repr$(value));
      }
    }

    @Test
    public void strObjectNonCanonical() {
      var ex = assertThrows(PyUnconvertibleError.class,
          () -> $str$(new Object()));
      assertEquals("str of a non canonical value: java.lang.Object", ex.getMessage());
    }

    @Test
    public void strCharacterNonCanonical() {
      var ex = assertThrows(PyUnconvertibleError.class,
          () -> $str$('a'));
      assertEquals("str of a non canonical value: java.lang.Character", ex.getMessage());
    }

    @Test
    public void userDefinedFunction() {
      var foo = (PyFunction) run("""
          def foo():
              pass
          """).getGlobal("foo");

      var expected = "<function foo at 0x"
          + Integer.toHexString(System.identityHashCode(foo)) + ">";
      assertEquals(expected, $str$(foo));
    }

    @Test
    public void builtinFunction() {
      // The type constructors are native (builtin) functions.
      assertEquals("<built-in function int>", $str$(PyType.INT.function()));
      assertEquals("<built-in function str>", $str$(PyType.STR.function()));
    }

    @Test
    public void sliceWithIntegers() {
      var slice = PySlice.of(1L, 5L, 2L);
      assertEquals("slice(1, 5, 2)", $str$(slice));
    }

    @Test
    public void sliceWithNone() {
      assertEquals("slice(None, None, None)",
          $str$(PySlice.of(PyNone.INSTANCE, PyNone.INSTANCE, PyNone.INSTANCE)));
    }

    @Test
    public void typeObjects() {
      assertEquals("<class 'int'>", $str$(PyType.INT));
      assertEquals("<class 'str'>", $str$(PyType.STR));
      assertEquals("<class 'function'>", $str$(PyType.FUNCTION));
    }

    @Test
    public void everyTypeUsesItsToString() {
      for (var type : PyType.ALL) {
        assertEquals(type.toString(), $str$(type));
      }
    }
  }


  @Nested
  public final class Repr {

    @Test
    public void reprString() {
      assertEquals("'hello'", $repr$("hello"));
      assertEquals("''", $repr$(""));
    }

    @Test
    public void reprBoolean() {
      assertEquals("True", $repr$(true));
      assertEquals("False", $repr$(false));
    }

    @Test
    public void reprLong() {
      assertEquals("0", $repr$(0L));
      assertEquals("42", $repr$(42L));
      assertEquals("-42", $repr$(-42L));
    }

    @Test
    public void reprBigInteger() {
      assertEquals("9223372036854775808",
          $repr$(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)));
      assertEquals("-9223372036854775809",
          $repr$(BigInteger.valueOf(Long.MIN_VALUE).subtract(BigInteger.ONE)));
    }

    @Test
    public void reprNone() {
      assertEquals("None", $repr$(PyNone.INSTANCE));
    }

    @Test
    public void reprTuple() {
      assertEquals("()", $repr$(new PyTupleN(new Object[0])));
      assertEquals("(1,)", $repr$(new PyTuple1(1L)));
      assertEquals("(1, 2)", $repr$(new PyTuple2(1L, 2L)));
      assertEquals("('a', 'b')", $repr$(new PyTuple2("a", "b")));
      assertEquals("(1, 'two', True)",
          $repr$(new PyTupleN(new Object[] {1L, "two", true})));
    }

    @Test
    public void reprTupleWithFloat() {
      assertEquals("(1.5,)", $repr$(new PyTuple1(1.5)));
      assertEquals("(0.1, 1.0)", $repr$(new PyTuple2(0.1, 1.0)));
      assertEquals("(-0.0,)", $repr$(new PyTuple1(-0.0)));
    }

    @Test
    public void reprTupleUsesQuoteRulesForStrings() {
      assertEquals("(\"it's\",)", $repr$(new PyTuple1("it's")));
      assertEquals("('say \"hi\"', 'a\\\\b')",
          $repr$(new PyTuple2("say \"hi\"", "a\\b")));
    }

    @Test
    public void reprList() {
      assertEquals("[]", $repr$(new PyList<>()));
      assertEquals("[1]", $repr$(new PyList<>(1L)));
      assertEquals("[1, 'a', None, True, 1.5]",
          $repr$(new PyList<>(1L, "a", PyNone.INSTANCE, true, 1.5)));
      assertEquals("[[1], [], (2,)]",
          $repr$(new PyList<>(new PyList<>(1L), new PyList<>(), new PyTuple1(2L))));
      assertEquals("[100000000000000000000]",
          $repr$(new PyList<>(BigInteger.TEN.pow(20))));
    }

    @Test
    public void reprDict() {
      var empty = new PyDict<>();
      assertEquals("{}", $repr$(empty));

      var dict = new PyDict<>();
      dict.put("a", 1L);
      dict.put(2L, "b");
      dict.put("it's", new PyList<>(2L, 3L));
      assertEquals("{'a': 1, 2: 'b', \"it's\": [2, 3]}", $repr$(dict));
    }

    @Test
    public void reprDictNested() {
      var inner = new PyDict<>();
      inner.put("x", new PyTuple1(1L));
      var outer = new PyDict<>();
      outer.put("inner", inner);
      assertEquals("{'inner': {'x': (1,)}}", $repr$(outer));
    }

    @Test
    public void strSet() {
      assertEquals("set()", StringIntrinsics.$repr$(new PySet<>()));
      assertEquals("{1, 2}", StringIntrinsics.$repr$(PySet.of(1L, 2L)));
    }

    @Test
    public void reprRange() {
      assertEquals("range(0, 10)", $repr$(PyRange.of(0L, 10L, 1L)));
      assertEquals("range(0, 10, 3)", $repr$(PyRange.of(0L, 10L, 3L)));
    }

    @Test
    public void reprRangeVariants() {
      assertEquals("range(5, 5)", $repr$(PyRange.of(5L, 5L, 1L)));
      assertEquals("range(-3, 3)", $repr$(PyRange.of(-3L, 3L, 1L)));
      assertEquals("range(10, 0, -2)", $repr$(PyRange.of(10L, 0L, -2L)));
      assertEquals("range(3, 0, -1)", $repr$(PyRange.of(3L, 0L, -1L)));
    }

    @Test
    public void nonCanonicalStrMessages() {
      assertEquals("str of a non canonical value: java.lang.Object",
          assertThrows(PyUnconvertibleError.class,
              () -> $str$(new Object())).getMessage());
      assertEquals("str of a non canonical value: java.lang.Character",
          assertThrows(PyUnconvertibleError.class,
              () -> $str$('c')).getMessage());
    }

    @Test
    public void nonCanonicalReprMessages() {
      assertEquals("repr of a non canonical value: java.lang.Object",
          assertThrows(PyUnconvertibleError.class,
              () -> $repr$(new Object())).getMessage());
      assertEquals("repr of a non canonical value: java.lang.Character",
          assertThrows(PyUnconvertibleError.class,
              () -> $repr$('c')).getMessage());
    }

    @Test
    public void nonCanonicalInsideContainers() {
      assertThrows(PyUnconvertibleError.class,
          () -> $repr$(new PyList<>(1L, new Object())));
      assertThrows(PyUnconvertibleError.class,
          () -> $repr$(new PyTuple1(new Object())));
      var dict = new PyDict<>();
      dict.put("k", new Object());
      assertThrows(PyUnconvertibleError.class, () -> $repr$(dict));
    }

    @Test
    public void userDefinedFunction() {
      var foo = (PyFunction) run("""
          def foo():
              pass
          """).getGlobal("foo");

      var expected = "<function foo at 0x"
          + Integer.toHexString(System.identityHashCode(foo)) + ">";
      assertEquals(expected, $repr$(foo));
    }

    @Test
    public void builtinFunction() {
      // The type constructors are native (builtin) functions.
      assertEquals("<built-in function int>", $repr$(PyType.INT.function()));
      assertEquals("<built-in function str>", $repr$(PyType.STR.function()));
    }

    @Test
    public void functionInsideAContainer() {
      var foo = (PyFunction) run("""
          def foo():
              pass
          """).getGlobal("foo");
      var expected = "[<function foo at 0x"
          + Integer.toHexString(System.identityHashCode(foo)) + ">]";
      assertEquals(expected, repr(new PyList<>(foo)));
    }

    @Test
    public void sliceWithIntegers() {
      var slice = PySlice.of(1L, 5L, 2L);
      assertEquals("slice(1, 5, 2)", $repr$(slice));
    }

    @Test
    public void sliceWithNone() {
      assertEquals("slice(1, None, 2)",
          $repr$(PySlice.of(1L, PyNone.INSTANCE, 2L)));
    }

    @Test
    public void sliceComponentsUseRepr() {
      assertEquals("slice('a', 'b', 1)",
          $repr$(PySlice.of("a", "b", 1L)));
    }

    @Test
    public void typeObjects() {
      assertEquals("<class 'int'>", $repr$(PyType.INT));
      assertEquals("<class 'NoneType'>", $repr$(PyType.NONE_TYPE));
    }

    @Test
    public void everyTypeUsesItsToString() {
      for (var type : PyType.ALL) {
        assertEquals(type.toString(), $repr$(type));
      }
    }

    @Test
    public void dictDeletedMiddleEntryIsSkipped() {
      var dict = new PyDict<>();
      dict.put("a", 1L);
      dict.put("b", 2L);
      dict.put("c", 3L);
      dict.remove("b");

      assertEquals(3, dict.entryCount());   // the tombstone is still there
      assertEquals(2, dict.size());
      assertEquals("{'a': 1, 'c': 3}", repr(dict));
    }

    @Test
    public void dictDeletedFirstEntryDoesNotLeaveALeadingComma() {
      var dict = new PyDict<>();
      dict.put("a", 1L);
      dict.put("b", 2L);
      dict.put("c", 3L);
      dict.remove("a");

      assertEquals("{'b': 2, 'c': 3}", repr(dict));
    }

    @Test
    public void dictDeletedLastEntry() {
      var dict = new PyDict<>();
      dict.put("a", 1L);
      dict.put("b", 2L);
      dict.remove("b");

      assertEquals("{'a': 1}", repr(dict));
    }

    @Test
    public void dictAllEntriesDeleted() {
      var dict = new PyDict<>();
      dict.put("a", 1L);
      dict.put("b", 2L);
      dict.remove("a");
      dict.remove("b");

      assertEquals("{}", repr(dict));
    }

    @Test
    public void dictReinsertedKeyMovesToTheEnd() {
      var dict = new PyDict<>();
      dict.put("a", 1L);
      dict.put("b", 2L);
      dict.remove("a");
      dict.put("a", 9L);

      assertEquals("{'b': 2, 'a': 9}", repr(dict));
    }
  }


  @Nested
  public final class RecursiveRepr {
    @Test
    public void selfReferentialList() {
      var list = new PyList<>();
      list.append(list);

      assertEquals("[[...]]", $repr$(list));
    }

    @Test
    public void selfReferentialDict() {
      var dict = new PyDict<>();
      dict.put("self", dict);

      assertEquals("{'self': {...}}", $repr$(dict));
    }

    @Test
    public void cycleAcrossTupleAndList() {
      var list = new PyList<>();
      var tuple = new PyTuple1(list);
      list.append(tuple);

      assertEquals("([(...)],)", $repr$(tuple));
    }

    @Test
    public void cycleAcrossTupleAndListStartingFromTheList() {
      var list = new PyList<>();
      var tuple = new PyTuple1(list);
      list.append(tuple);

      assertEquals("[([...],)]", $repr$(list));
    }

    @Test
    public void cycleAcrossDictAndList() {
      var dict = new PyDict<>();
      var list = new PyList<>();
      dict.put("k", list);
      list.append(dict);

      assertEquals("{'k': [{...}]}", $repr$(dict));
      assertEquals("[{'k': [...]}]", $repr$(list));
    }

    @Test
    public void cycleBetweenTwoLists() {
      var a = new PyList<>();
      var b = new PyList<>(a);
      a.append(b);

      assertEquals("[[[...]]]", $repr$(a));
      assertEquals("[[[...]]]", $repr$(b));
    }

    @Test
    public void selfReferentialListNextToOtherElements() {
      var list = new PyList<>();
      list.appendLong(1L);
      list.append(list);
      list.append("x");

      assertEquals("[1, [...], 'x']", $repr$(list));
    }

      @Test
    public void strOfSelfReferentialContainers() {
      var list = new PyList<>();
      list.append(list);
      assertEquals("[[...]]", $str$(list));
      var dict = new PyDict<>();
      dict.put("self", dict);
      assertEquals("{'self': {...}}", $str$(dict));
    }

    @Test
    public void repeatedReferenceIsNotACycle() {  // CHANGED: typo in the name
      var child = new PyList<>(1L);
      var list = new PyList<>(child, child);

      assertEquals("[[1], [1]]", $repr$(list));
    }

    @Test
    public void repeatedReferenceInDictIsNotACycle() {
      var child = new PyList<>(1L);
      var dict = new PyDict<>();
      dict.put("a", child);
      dict.put("b", child);

      assertEquals("{'a': [1], 'b': [1]}", $repr$(dict));
    }

    @Test
    public void reprStateIsCleanedUpAfterAnException() {
      var list = new PyList<>();
      list.append(list);
      list.append(new Object());  // Not a canonical Python value

      assertThrows(PyUnconvertibleError.class, () -> $repr$(list));

      Object value = 42L;
      list.set(1, value);

      assertEquals("[[...], 42]", $repr$(list));
    }

    @Test
    public void reprStateIsCleanedUpAfterAnExceptionInADict() {
      var dict = new PyDict<>();
      dict.put("self", dict);
      dict.put("bad", new Object());

      assertThrows(PyUnconvertibleError.class, () -> $repr$(dict));

      dict.put("bad", 1L);

      assertEquals("{'self': {...}, 'bad': 1}", $repr$(dict));
    }

    @Test
    public void reprStateIsCleanedUpAfterAnIntLimitError() {
      var list = new PyList<>();
      list.append(list);
      list.append(BigInteger.TEN.pow(4_300));

      assertThrows(PyValueError.class, () -> $repr$(list));

      Object one = 1L;
      list.set(1, one);

      assertEquals("[[...], 1]", $repr$(list));
    }
  }


  @Nested
  public final class FloatFormatting {   // CHANGED: was `Float`, which shadowed java.lang.Float

    private void assertFloat(String expected, double value) {
      assertEquals(expected, $str$(value), "str of " + value);
      assertEquals(expected, $repr$(value), "repr of " + value);
    }

    @Test
    public void floatSpecialValues() {
      assertEquals("nan", $str$(Double.NaN));
      assertEquals("inf", $str$(Double.POSITIVE_INFINITY));
      assertEquals("-inf", $str$(Double.NEGATIVE_INFINITY));
      assertEquals("nan", $repr$(Double.NaN));
      assertEquals("inf", $repr$(Double.POSITIVE_INFINITY));
      assertEquals("-inf", $repr$(Double.NEGATIVE_INFINITY));
    }

    @Test
    public void negativeNaNIsStillNaN() {
      assertFloat("nan", Double.longBitsToDouble(0xFFF8_0000_0000_0000L));
      assertFloat("nan", Double.longBitsToDouble(0x7FF0_0000_0000_0001L));
    }

    @Test
    public void floatSignedZero() {
      assertEquals("0.0", $str$(0.0));
      assertEquals("-0.0", $str$(-0.0));
      assertEquals("0.0", $repr$(0.0));
      assertEquals("-0.0", $repr$(-0.0));
    }

    @Test
    public void floatIntegralValuesKeepDotZero() {
      assertEquals("1.0", $str$(1.0));
      assertEquals("2.0", $str$(2.0));
      assertEquals("-3.0", $str$(-3.0));
      assertEquals("100.0", $str$(100.0));
      assertEquals("-100.0", $str$(-100.0));
    }

    @Test
    public void floatSmallDecimals() {
      assertEquals("0.1", $str$(0.1));
      assertEquals("0.5", $str$(0.5));
      assertEquals("1.5", $str$(1.5));
      assertEquals("-1.5", $str$(-1.5));
      assertEquals("3.14", $str$(3.14));
    }

    @Test
    public void floatClassicRoundingCases() {
      assertFloat("0.30000000000000004", 0.1 + 0.2);
      assertFloat("0.3333333333333333", 1.0 / 3.0);
      assertFloat("0.6666666666666666", 2.0 / 3.0);
      assertFloat("33.333333333333336", 100.0 / 3.0);
      assertFloat("4.35", 4.35);
      assertFloat("0.3", 0.3);
      assertFloat("123456789.0", 123456789.0);
      assertFloat("123456789012345.6", 123456789012345.6);
    }

    @Test
    public void floatScientificThresholds() {
      assertEquals("0.0001", $str$(1e-4));
      assertEquals("1000000000000000.0", $str$(1e15));
      assertEquals("1e-05", $str$(1e-5));
      assertEquals("1e+16", $str$(1e16));
    }

    @Test
    public void floatScientificThresholdsWithMantissa() {
      // decpt == -3 → plain
      assertEquals("0.00015", $str$(1.5e-4));
      // decpt == -4 → scientific
      assertEquals("1.5e-05", $str$(1.5e-5));
      // decpt == 16 → plain
      assertEquals("1500000000000000.0", $str$(1.5e15));
      // decpt == 17 → scientific
      assertEquals("1.5e+16", $str$(1.5e16));
    }

    @Test
    public void floatAroundTheScientificThresholds() {
      assertFloat("0.0001234", 0.0001234);
      assertFloat("1.234e-05", 0.00001234);
      assertFloat("9999999999999998.0", 9999999999999998.0);
      assertFloat("1234567890123456.0", 1234567890123456.0);
      assertFloat("1000000000000000.5", 1000000000000000.5);
      assertFloat("1.2345678901234568e+16", 12345678901234567.0);
      assertFloat("9007199254740992.0", 9007199254740992.0);        // 2**53
      assertFloat("9.223372036854776e+18", 9223372036854775808.0);  // 2**63
    }

    @Test
    public void floatScientificExponentFormat() {
      assertEquals("1e+16", $str$(1e16));
      assertEquals("1e-16", $str$(1e-16));
      assertEquals("1e+100", $str$(1e100));
      assertEquals("1e-100", $str$(1e-100));
    }

    @Test
    public void floatExponentHasAtLeastTwoDigits() {
      assertFloat("1e-07", 1e-7);
      assertFloat("1e-10", 1e-10);
      assertFloat("2.5e-05", 2.5e-5);
      assertFloat("1e+21", 1e21);
      assertFloat("1e+22", 1e22);
      assertFloat("1e+23", 1e23);
      assertFloat("1.5e+300", 1.5e300);
      assertFloat("-1e+16", -1e16);
      assertFloat("-2.5e-05", -2.5e-5);
    }

    @Test
    public void floatExtremes() {
      assertEquals("1.7976931348623157e+308",
          $str$(Double.MAX_VALUE));
      assertEquals("-1.7976931348623157e+308",
          $str$(-Double.MAX_VALUE));
      assertEquals("5e-324", $str$(Double.MIN_VALUE));
      assertEquals("-5e-324", $str$(-Double.MIN_VALUE));
    }

    @Test
    public void floatSubnormalsAndPowersOfTwo() {
      assertFloat("2.2250738585072014e-308", Double.MIN_NORMAL);
      assertFloat("1e-323", 2 * Double.MIN_VALUE);
      assertFloat("1.5e-323", 3 * Double.MIN_VALUE);
      assertFloat("9.5367431640625e-07", Math.scalb(1.0, -20));
    }

    @Test
    public void floatStrAndReprAreIdentical() {
      var values = new double[] {
          0.0, -0.0, 1.0, -1.0, 0.1, 1.0 / 3.0, Math.PI, Math.E,
          1e-4, 1e-5, 1e15, 1e16, 1e100, 1e-100,
          Double.MIN_VALUE, Double.MIN_NORMAL, Double.MAX_VALUE,
          -Double.MAX_VALUE
      };
      for (var v : values) {
        assertEquals($repr$(v), $str$(v),
            "str and repr differ for " + v);
      }
    }

    @Test
    public void floatRoundTrip() {
      var values = new double[] {
          0.1, 1.0 / 3.0, Math.PI, Math.E, 1.1, 2.2, 3.3,
          Double.MIN_NORMAL, Double.MIN_VALUE, Double.MAX_VALUE,
          -1.0 / 7.0, 1e-300, 1e300
      };
      for (var v : values) {
        var s = $str$(v);
        // CHANGED: compare the doubles directly
        assertEquals(v, Double.parseDouble(s),
            "round-trip failed for " + v + " (\"str\" gave \"" + s + "\")");
      }
    }

    @Test
    public void sampledPowersOfTwoRoundTripAndAreShortest() {
      for (var exponent = Double.MIN_EXPONENT - 52;
           exponent <= Double.MAX_EXPONENT;
           exponent += 16) {
        assertRoundTripAndShortest(Math.scalb(1.0, exponent));
      }
    }

    @Test
    public void boundaryPowersOfTwoRoundTripAndAreShortest() {
      for (var exponent : new int[] {
          Double.MIN_EXPONENT - 52,  // smallest subnormal
          Double.MIN_EXPONENT - 1,   // subnormal
          Double.MIN_EXPONENT,       // smallest normal
          Double.MAX_EXPONENT        // largest power of two
      }) {
        assertRoundTripAndShortest(Math.scalb(1.0, exponent));
      }
    }

    @Test
    public void randomDoublesRoundTripAndAreShortest() {
      var random = new Random(42);
      for (var i = 0; i < 1000; i++) {
        var v = Double.longBitsToDouble(random.nextLong());
        if (Double.isNaN(v) || Double.isInfinite(v) || v == 0.0) {
          continue;
        }
        assertRoundTripAndShortest(v);
      }
    }

    @Test
    public void randomDoublesInTheCommonRangeRoundTripAndAreShortest() {
      var random = new Random(7);
      for (var exponent = -20; exponent < 20; exponent++) {
        var scale = Math.pow(10, exponent);
        for (var sample = 0; sample < 32; sample++) {
          var v = (random.nextDouble() - 0.5) * scale;
          if (v != 0.0) {
            assertRoundTripAndShortest(v);
          }
        }
      }
    }

    /// Checks that `str(v)` parses back to `v`, and, when it has at least 2 digits, that it is the
    /// same decimal as the JDK's Double.toString (shortest repr since JDK 19, but with a minimum of
    /// 2 digits, which is why 1-digit results are not compared).
    private void assertRoundTripAndShortest(double v) {
      var s = $str$(v);
      assertEquals(v, Double.parseDouble(s), () -> "round-trip failed for " + v + ": " + s);
      var ours = new BigDecimal(s).stripTrailingZeros();
      if (ours.precision() >= 2) {
        var jdk = new BigDecimal(Double.toString(v)).stripTrailingZeros();
        assertEquals(0, ours.compareTo(jdk), () -> "not the shortest repr for " + v + ": " + s
            + " (JDK: " + v + ")");
      }
    }
  }


  @Nested
  public final class Quote {

    @Test
    public void emptyString() {
      assertEquals("''", $repr$(""));
    }

    @Test
    public void simpleString() {
      assertEquals("'hello'", $repr$("hello"));
      assertEquals("'abc'", $repr$("abc"));
    }

    @Test
    public void spaceIsPrintable() {
      assertEquals("' '", $repr$(" "));
      assertEquals("'a b'", $repr$("a b"));
    }

    @Test
    public void quoteSelection() {
      assertEquals("\"it's\"", $repr$("it's"));
      assertEquals("'say \"hi\"'", $repr$("say \"hi\""));
      assertEquals("'a\\'b\"c'", $repr$("a'b\"c"));
    }

    @Test
    public void singleQuoteCharacters() {
      assertEquals("\"'\"", $repr$("'"));
      assertEquals("'\"'", $repr$("\""));
      assertEquals("\"''\"", $repr$("''"));
      assertEquals("'\\'\"'", $repr$("'\""));
    }

    @Test
    public void quoteSelectionWithEscapesInTheSameString() {
      assertEquals("\"'\\n\"", $repr$("'\n"));
      assertEquals("\"it's a\\\\b\"", $repr$("it's a\\b"));
      assertEquals("'\\'\\\"\\t'".replace("\\\"", "\""), $repr$("'\"\t"));
    }

    @Test
    public void tripleQuotesAreNotSpecial() {
      assertEquals("\"'''\"", $repr$("'''"));
      assertEquals("'\"\"\"'", $repr$("\"\"\""));
    }

    @Test
    public void combinedQuoteAndBackslash() {
      assertEquals("'a\\'b\"c\\\\d'", $repr$("a'b\"c\\d"));
    }

    @Test
    public void backslashAndWhitespace() {
      assertEquals("'\\\\'", $repr$("\\"));
      assertEquals("'\\t'", $repr$("\t"));
      assertEquals("'\\n'", $repr$("\n"));
      assertEquals("'\\r'", $repr$("\r"));
      assertEquals("'a\\tb\\nc'", $repr$("a\tb\nc"));
    }

    @Test
    public void controlCharacters() {
      assertEquals("'\\x00'", $repr$("\u0000"));
      assertEquals("'\\x1f'", $repr$("\u001f"));
      assertEquals("'\\x7f'", $repr$("\u007f"));
    }

    @Test
    public void otherAsciiControlCharacters() {
      assertEquals("'\\x0b'", $repr$("\u000b"));  // vertical tab
      assertEquals("'\\x0c'", $repr$("\f"));
      assertEquals("'\\x1b'", $repr$("\u001b"));
      assertEquals("'\\x08'", $repr$("\b"));
      assertEquals("'a\\x00b'", $repr$("a\u0000b"));
    }

    @Test
    public void latin1ControlCharacters() {
      assertEquals("'\\x80'", $repr$("\u0080"));
      assertEquals("'\\x85'", $repr$("\u0085")); // NEL
      assertEquals("'\\x9f'", $repr$("\u009f"));
    }

    @Test
    public void nonPrintableUnicodeUsesEscapes() {
      assertEquals("'\\xa0'", $repr$("\u00a0"));
      assertEquals("'\\u200b'", $repr$("\u200b"));
      assertEquals("'\\ue000'", $repr$("\ue000"));
      assertEquals("'\\u2028'", $repr$("\u2028"));
      assertEquals("'\\u2029'", $repr$("\u2029"));
    }

    @Test
    public void moreNonPrintableCategories() {
      assertEquals("'\\xad'", $repr$("\u00ad"));      // Cf: soft hyphen
      assertEquals("'\\u3000'", $repr$("\u3000"));    // Zs: ideographic space
      assertEquals("'\\u2003'", $repr$("\u2003"));    // Zs: em space
      assertEquals("'\\u202f'", $repr$("\u202f"));    // Zs: narrow no-break space
      assertEquals("'\\ufeff'", $repr$("\ufeff"));    // Cf: BOM
      assertEquals("'\\u0378'", $repr$("\u0378"));    // Cn: unassigned
      assertEquals("'\\ufffe'", $repr$("\ufffe"));    // Cn: noncharacter
      assertEquals("'\\uffff'", $repr$("\uffff"));    // Cn: noncharacter
      assertEquals("'\uD83D\uDC68\\u200d\uD83D\uDC69'",
          $repr$("\uD83D\uDC68\u200d\uD83D\uDC69"));  // man ZWJ woman
    }

    @Test
    public void loneHighSurrogate() {
      assertEquals("'\\ud800'", $repr$("\uD800"));
    }

    @Test
    public void loneLowSurrogate() {
      assertEquals("'\\udc00'", $repr$("\uDC00"));
      assertEquals("'\\udfff'", $repr$("\uDFFF"));
    }

    @Test
    public void reversedSurrogatesAreTwoLoneSurrogates() {
      assertEquals("'\\ude00\\ud83d'", $repr$("\uDE00\uD83D"));
    }

    @Test
    public void loneSurrogatesNextToOtherCharacters() {
      assertEquals("'a\\ud83dxb'", $repr$("a\uD83Dxb"));
      assertEquals("'a\\ude00'", $repr$("a\uDE00"));
    }

    @Test
    public void printableUnicodeIsNotEscaped() {
      assertEquals("'\u0100'", $repr$("\u0100"));
      assertEquals("'\u0300'", $repr$("\u0300"));
    }

    @Test
    public void printableNonAsciiLettersAreNotEscaped() {
      assertEquals("'\u00e9'", $repr$("\u00e9"));
      assertEquals("'\u65e5\u672c\u8a9e'", $repr$("\u65e5\u672c\u8a9e"));
      assertEquals("'\u03a9'", $repr$("\u03a9"));
      assertEquals("'caf\u00e9 \u2603'", $repr$("caf\u00e9 \u2603"));
    }

    @Test
    public void supplementaryCharacters() {
      assertEquals("'\uD801\uDC00'",
          $repr$("\uD801\uDC00"));
      assertEquals("'😀'", $repr$("😀"));
      assertEquals("'\\U000f0000'",
          $repr$("\uDB80\uDC00")); // U+F0000
    }

    @Test
    public void supplementaryPrivateUseAreaB() {
      assertEquals("'\\U00100000'",
          $repr$("\uDBC0\uDC00")); // U+100000
    }

    @Test
    public void supplementaryNonPrintable() {
      assertEquals("'\\U000e0001'", $repr$(cp(0xE0001)));   // Cf: language tag
      assertEquals("'\\U0002ffff'", $repr$(cp(0x2FFFF)));   // Cn: noncharacter
      assertEquals("'\\U0010ffff'", $repr$(cp(0x10FFFF)));  // Cn: noncharacter
    }

    @Test
    public void supplementaryPrintableMixedWithEscapes() {
      assertEquals("'a😀\\x00😀b'", $repr$("a😀\u0000😀b"));
    }
  }


  @Nested
  public final class IntLimit {

    // Mirrors StringIntrinsics.MAX_INT_STR_DIGITS (CPython 3.14 default).
    private static final int LIMIT = 4_300;

    @Test
    public void exactlyAtLimitIsAccepted() {
      var atLimit = BigInteger.TEN.pow(LIMIT - 1);
      assertEquals(atLimit.toString(), $str$(atLimit));
      assertEquals(atLimit.toString(), $repr$(atLimit));
      assertEquals(atLimit.negate().toString(), $str$(atLimit.negate()));
    }

    @Test
    public void oneBeyondLimitIsRejected() {
      var beyond = BigInteger.TEN.pow(LIMIT);
      assertThrows(PyValueError.class, () -> $str$(beyond));
      assertThrows(PyValueError.class, () -> $str$(beyond.negate()));
      assertThrows(PyValueError.class, () -> $repr$(beyond));
    }

    @Test
    public void minusSignIsNotCountedAsADigit() {
      // 4300 digits, negative: accepted. 4301 digits, negative: rejected.
      var atLimit = BigInteger.TEN.pow(LIMIT - 1).negate();
      assertEquals(LIMIT + 1, ($repr$(atLimit)).length());
      assertThrows(PyValueError.class,
          () -> $repr$(BigInteger.TEN.pow(LIMIT).negate()));
    }

    @Test
    public void farBeyondLimitIsRejected() {
      assertThrows(PyValueError.class,
          () -> $str$(BigInteger.TEN.pow(LIMIT * 10)));
    }

    @Test
    public void largestNumberWithLimitDigitsIsAccepted() {
      var atLimit = BigInteger.TEN.pow(LIMIT).subtract(BigInteger.ONE);  // 4300 nines
      assertEquals(LIMIT, ($str$(atLimit)).length());
    }

    @Test
    public void limitAppliesInsideTuple() {
      var atLimit = BigInteger.TEN.pow(LIMIT - 1);
      assertEquals("(" + atLimit + ",)", $str$(new PyTuple1(atLimit)));
      var beyond = BigInteger.TEN.pow(LIMIT);
      assertThrows(PyValueError.class,
          () -> $str$(new PyTuple1(beyond)));
      assertThrows(PyValueError.class,
          () -> $repr$(new PyTuple1(beyond)));
    }

    @Test
    public void limitAppliesInsideListAndDict() {
      var beyond = BigInteger.TEN.pow(LIMIT);
      assertThrows(PyValueError.class, () -> $repr$(new PyList<>(beyond)));
      var dict = new PyDict<>();
      dict.put("k", beyond);
      assertThrows(PyValueError.class, () -> $repr$(dict));
    }

    @Test
    public void limitDoesNotApplyToLong() {
      assertEquals("9223372036854775807", $str$(Long.MAX_VALUE));
    }

    @Test
    public void errorMessageMatchesCpython() {
      var beyond = BigInteger.TEN.pow(LIMIT);
      var ex = assertThrows(PyValueError.class,
          () -> $str$(beyond));
      assertEquals(
          "Exceeds the limit (4300 digits) for integer string conversion; "
              + "use sys.set_int_max_str_digits() to increase the limit",
          ex.getMessage());
    }
  }


  @Nested
  public final class GetItem {

    @Test
    public void positiveAndNegativeIndexes() {
      assertEquals("h", $getItem$("hello", 0L));
      assertEquals("e", $getItem$("hello", 1L));
      assertEquals("o", $getItem$("hello", 4L));
      assertEquals("o", $getItem$("hello", -1L));
      assertEquals("h", $getItem$("hello", -5L));
    }

    @Test
    public void singleCharacterString() {
      assertEquals("x", $getItem$("x", 0L));
      assertEquals("x", $getItem$("x", -1L));
    }

    @Test
    public void outOfRange() {
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("hello", 5L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("hello", -6L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("hello", 1_000_000L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("hello", Long.MIN_VALUE));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("hello", Long.MAX_VALUE));
    }

    @Test
    public void emptyString() {
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("", 0L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("", -1L));
    }

    @Test
    public void indexesAreCodePoints() {
      var s = "a😀b";
      assertEquals("a", $getItem$(s, 0L));
      assertEquals("😀", $getItem$(s, 1L));
      assertEquals("b", $getItem$(s, 2L));
      assertEquals("b", $getItem$(s, -1L));
      assertEquals("😀", $getItem$(s, -2L));
      assertEquals("a", $getItem$(s, -3L));
    }

    @Test
    public void loneSurrogatesAreSingleItems() {
      assertEquals("\uD83D", $getItem$("\uD83Dx", 0L));
      assertEquals("x", $getItem$("\uD83Dx", 1L));
      assertEquals("\uDE00", $getItem$("x\uDE00", 1L));
    }

    @Test
    public void indexEqualToTheCodePointCountIsOutOfRange() {
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("😀", 1L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("a😀", 2L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("😀a", 2L));
    }

    @Test
    public void negativeIndexBeforeTheStartWithSupplementaryCharacters() {
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("😀", -2L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("a😀", -3L));
    }

    @Test
    public void positiveIndexInsideTheCharLengthButPastTheLastCodePoint() {
      // "😀😀": 2 code points but 4 chars. Index 3 passes the `i >= s.length()` guard
      // (3 < 4) but offsetByCodePoints(0, 3) throws -> the catch branch.
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("😀😀", 3L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("a😀b😀", 5L));
    }

    @Test
    public void negativeIndexPastTheFirstCodePoint() {
      // -3 is >= -s.length() (-4) but there are only 2 code points before the end.
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("😀😀", -3L));
      assertThrowsWithMessage(PyIndexError.class, "string index out of range",
          () -> $getItem$("a😀b😀", -5L));
    }

    @Test
    public void validIndicesAroundThePairsStillWork() {
      assertEquals("😀", $getItem$("😀😀", 0L));
      assertEquals("😀", $getItem$("😀😀", 1L));
      assertEquals("😀", $getItem$("😀😀", -1L));
      assertEquals("😀", $getItem$("😀😀", -2L));
      assertEquals("b", $getItem$("a😀b😀", 2L));
    }
  }

  @Nested
  public final class Slice {

    private final Object NONE = PyNone.INSTANCE;  //FIXME, rename INSTANCE to NONE

    @Test
    public void simpleSlices() {
      var s = "abcdef";

      assertEquals("abc", $slice$(s, PySlice.of(0L, 3L, NONE)));
      assertEquals("bcd", $slice$(s, PySlice.of(1L, 4L, NONE)));
      assertEquals("def", $slice$(s, PySlice.of(-3L, NONE, NONE)));
      assertEquals("", $slice$(s, PySlice.of(2L, 2L, NONE)));
    }

    @Test
    public void reverse() {
      var s = "abcdef";

      assertEquals("fedcba", $slice$(s, PySlice.of(NONE, NONE, -1L)));
      assertEquals("fdb", $slice$(s, PySlice.of(NONE, 0L, -2L)));
    }

    @Test
    public void positiveStep() {
      var s = "abcdef";

      assertEquals("ace", $slice$(s, PySlice.of(NONE, NONE, 2L)));
    }

    @Test
    public void unicodeCodePoints() {
      var s = "a😀bc";

      assertEquals("😀b", $slice$(s, PySlice.of(1L, 3L, NONE)));
      assertEquals("ab", $slice$(s, PySlice.of(NONE, NONE, 2L)));
      assertEquals("cb😀a", $slice$(s, PySlice.of(NONE, NONE, -1L)));
    }

    @Test
    public void zeroStep() {
      var s = "abcdef";

      assertThrows(PyValueError.class,
          () -> $slice$(s, PySlice.of(NONE, NONE, 0L)));
    }

    @Test
    public void fullSlice() {
      var s = "hello";

      assertSame(s, $slice$(s, PySlice.of(NONE, NONE, NONE)));
    }
  }


  @Nested
  public final class Lower {

    @Test
    public void ascii() {
      assertEquals("hello world 123", _lower_("Hello WORLD 123"));
      assertEquals("", _lower_(""));
    }

    @Test
    public void nonLettersAreUnchanged() {
      assertEquals("123 !?\t\n", _lower_("123 !?\t\n"));
    }

    @Test
    public void nonAscii() {
      assertEquals("\u00e9\u00e0\u00fc", _lower_("\u00c9\u00c0\u00dc"));
      assertEquals("\u03b1\u03b2\u03b3", _lower_("\u0391\u0392\u0393"));
      assertEquals("\u0436", _lower_("\u0416"));
    }

    @Test
    public void dottedCapitalIExpandsToTwoCodePoints() {
      assertEquals("i\u0307", _lower_("\u0130"));
      assertEquals("ai\u0307b", _lower_("A\u0130B"));
    }

    @Test
    public void titlecaseDigraphsLowerToLowercaseDigraph() {
      assertEquals("\u01c6", _lower_("\u01c5"));  // ǅ -> ǆ
      assertEquals("\u01c6", _lower_("\u01c4"));  // Ǆ -> ǆ
    }

    @Test
    public void alreadyLowercaseSpecialCharactersAreUnchanged() {
      assertEquals("\u00df", _lower_("\u00df"));  // ß
      assertEquals("\u03c2", _lower_("\u03c2"));  // ς
    }

    @Test
    public void supplementary() {
      assertEquals("\uD801\uDC28", _lower_("\uD801\uDC00"));  // 𐐀 -> 𐐨
      assertEquals("a😀b", _lower_("A😀B"));
    }

    @Test
    public void loneSurrogatesAreUnchanged() {
      assertEquals("a\uD83Db", _lower_("A\uD83DB"));
      assertEquals("\uDE00", _lower_("\uDE00"));
    }

    // Exercises the JDK's Final_Sigma implementation against CPython's rule.
    @Test
    public void finalSigma() {
      assertEquals("\u03bf\u03b4\u03bf\u03c2", _lower_("\u039f\u0394\u039f\u03a3"));  // ΟΔΟΣ -> οδος
      assertEquals("\u03b1\u03c2", _lower_("\u0391\u03a3"));                           // ΑΣ -> ας
      assertEquals("\u03bf\u03b4\u03bf\u03c2 \u03bf\u03b4\u03bf\u03c2",
          _lower_("\u039f\u0394\u039f\u03a3 \u039f\u0394\u039f\u03a3"));

      assertEquals("\u03B1_\u03C3", _lower_("\u0391_\u03A3"));

      // a case-ignorable character is looked through in both directions, ...
      assertEquals("a:\u03C2", _lower_("A:\u03A3"));
      assertEquals("\u02B0\u03C3", _lower_("\u02B0\u03A3"));      // modifier letter: case-ignorable
      assertEquals("\u03B1\u00B7\u03C2", _lower_("\u0391\u00B7\u03A3"));    // middle dot: case-ignorable

      // ... while any other uncased character stops the scan
      assertEquals("a1\u03C3", _lower_("A1\u03A3"));    // no cased character right before -> σ


      // Java's cased predicates cover Other_Uppercase/Other_Lowercase like CPython
      assertEquals("\u2170\u03C2", _lower_("\u2160\u03A3"));      // Roman numeral: cased
      assertEquals("\u24D0\u03C2", _lower_("\u24B6\u03A3"));      // circled letter: cased
      assertEquals("\u02B0\u03C3\u02B0", _lower_("\u02B0\u03A3\u02B0"));

      // astral: Deseret 𐐀 is cased (Lu), Old Italic 𐌀 is not (Lo)
      assertEquals("\uD801\uDC28\u03c2", _lower_("\uD801\uDC00\u03a3"));  // 𐐀Σ -> 𐐨ς
      assertEquals("\uD800\uDF00\u03c3", _lower_("\uD800\uDF00\u03a3"));  // 𐌀Σ -> 𐌀σ

      // real words
      assertEquals("\u03B9\u03B5\u03C3\u03C5\u03C2 \u03C7\u03C1\u03B9\u03C3\u03C4\u03BF\u03C2",
          _lower_("\u0399\u0395\u03A3\u03A5\u03A3 \u03A7\u03A1\u0399\u03A3\u03A4\u039F\u03A3"));
    }

    @Test
    public void sigmaIsNotFinal() {
      assertEquals("\u03c3", _lower_("\u03a3"));                      // lone Σ -> σ
      assertEquals("\u03c3\u03b1", _lower_("\u03a3\u0391"));          // ΣΑ -> σα
      assertEquals("\u03b1\u03c3\u03b2", _lower_("\u0391\u03a3\u0392")); // ΑΣΒ -> ασβ
      assertEquals("\u03B1\u03C2_\u03B1", _lower_("\u0391\u03A3_\u0391"));
      assertEquals("a\u03C3:b", _lower_("A\u03A3:B"));
      assertEquals("\u03C30\u03B1", _lower_("\u03A30\u0391"));
      assertEquals("a\u03C21b", _lower_("A\u03A31B"));  // no cased character right after -> ς
      assertEquals("\u03c3\uD801\uDC28", _lower_("\u03a3\uD801\uDC00"));  // Σ𐐀 -> σ𐐨
      assertEquals("1\u03c3", _lower_("1\u03a3"));
    }

    @Test
    public void finalSigmaAfterCaseIgnorableCharacters() {
      assertEquals("\u03b1'\u03c2", _lower_("\u0391'\u03a3"));        // Α'Σ -> α'ς
      assertEquals("\u03b1'\u03c3\u03b2", _lower_("\u0391'\u03a3\u0392"));
    }

    // CPython treats Sk (modifier symbols such as ^) as case-ignorable, so Σ is final here.
    // The JDK implementation is based on word boundaries and probably does not agree.
    @Test
    public void finalSigmaAfterCaseIgnorableSymbol() {
      assertEquals("\u03b1^\u03c2", _lower_("\u0391^\u03a3"));        // Α^Σ -> α^ς
    }
  }


  @Nested
  public final class Upper {

    @Test
    public void ascii() {
      assertEquals("HELLO WORLD 123", _upper_("Hello world 123"));
      assertEquals("", _upper_(""));
    }

    @Test
    public void nonLettersAreUnchanged() {
      assertEquals("123 !?\t\n", _upper_("123 !?\t\n"));
    }

    @Test
    public void nonAscii() {
      assertEquals("\u00c9\u00c0\u00dc", _upper_("\u00e9\u00e0\u00fc"));
      assertEquals("\u0391\u0392\u0393", _upper_("\u03b1\u03b2\u03b3"));
    }

    @Test
    public void sharpSAndLigaturesExpand() {
      assertEquals("SS", _upper_("\u00df"));                     // ß
      assertEquals("STRASSE", _upper_("Stra\u00dfe"));
      assertEquals("FFI", _upper_("\uFB03"));                    // ﬃ
      assertEquals("FFL", _upper_("\uFB04"));                    // ﬄ
      assertEquals("ST", _upper_("\uFB05"));                     // ﬅ
      assertEquals("\u02bcN", _upper_("\u0149"));                // ŉ -> ʼN
      assertEquals("\u0399\u0308\u0301", _upper_("\u0390"));     // ΐ
    }

    @Test
    public void finalSigmaLowercaseMapsToCapitalSigma() {
      assertEquals("\u03a3", _upper_("\u03c2"));                 // ς -> Σ
      assertEquals("\u03a3", _upper_("\u03c3"));                 // σ -> Σ
    }

    @Test
    public void digraphsMapToUppercaseDigraph() {
      assertEquals("\u01c4", _upper_("\u01c6"));                 // ǆ -> Ǆ
      assertEquals("\u01c4", _upper_("\u01c5"));                 // ǅ -> Ǆ
    }

    @Test
    public void dottedAndDotlessI() {
      assertEquals("\u0130", _upper_("\u0130"));                 // İ stays İ
      assertEquals("I", _upper_("\u0131"));                      // ı -> I
    }

    @Test
    public void supplementary() {
      assertEquals("\uD801\uDC00", _upper_("\uD801\uDC28"));     // 𐐨 -> 𐐀
      assertEquals("A😀B", _upper_("a😀b"));
    }

    @Test
    public void loneSurrogatesAreUnchanged() {
      assertEquals("A\uD83DB", _upper_("a\uD83Db"));
    }
  }


  @Nested
  public final class Swapcase {

    @Test
    public void titlecaseCharactersAreUnchanged() {
      assertEquals("\u01C5", _swapcase_("\u01C5")); // ǅ stays ǅ
      assertEquals("\u01C5\u01C8\u01CB\u01F2",
          _swapcase_("\u01C5\u01C8\u01CB\u01F2"));  // ǅǈǋǲ
      assertEquals("\u1F88\u1FCC\u1FFC",
          _swapcase_("\u1F88\u1FCC\u1FFC"));        // ᾈῌῼ
      assertEquals("\u01C5a", _swapcase_("\u01C5A"));
    }

    @Test
    public void lowercaseDigraphMapsToUppercaseNotTitlecase() {
      assertEquals("\u01F1", _swapcase_("\u01F3")); // ǳ -> Ǳ (not ǲ)
    }

    @Test
    public void finalSigmaUsesOriginalContext() {
      assertEquals("\u03BF\u03B4\u03BF\u03C2",
          _swapcase_("\u039F\u0394\u039F\u03A3"));  // ΟΔΟΣ -> οδος (final ς)
      assertEquals("\u03C3\u03C2",
          _swapcase_("\u03A3\u03A3"));              // ΣΣ -> σς
      assertEquals("\u03B1'\u03C2",
          _swapcase_("\u0391'\u03A3"));             // Α'Σ -> α'ς (case-ignorable ')
    }

    @Test
    public void sigmaIsNotFinalWhenFollowedByCased() {
      assertEquals("\u03C3a", _swapcase_("\u03A3A"));       // ΣA -> σa
      assertEquals("\u03B1'\u03C3\u03B2",
          _swapcase_("\u0391'\u03A3\u0392"));               // Α'ΣΒ -> α'σβ
    }

    @Test
    public void fullUppercaseExpansions() {
      assertEquals("SS", _swapcase_("ß"));
      assertEquals("FFL", _swapcase_("ﬄ"));
      assertEquals("SSi\u0307FFL", _swapcase_("ßİﬄ"));
    }

    @Test
    public void otherUppercaseAndSupplementary() {
      assertEquals("\u2170\u24D0", _swapcase_("\u2160\u24B6")); // ⅠⒶ -> ⅰⓐ
      assertEquals("\uD801\uDC28\uD801\uDC00",
          _swapcase_("\uD801\uDC00\uD801\uDC28"));              // 𐐀𐐨 -> 𐐨𐐀
      assertEquals("123 !?", _swapcase_("123 !?"));
      assertEquals("", _swapcase_(""));
    }

    @Test
    public void asciiMixedCase() {
      assertEquals("AbC", _swapcase_("aBc"));
      assertEquals("A1b2", _swapcase_("a1B2"));
      assertEquals("hELLO wORLD", _swapcase_("Hello World"));
    }

    @Test
    public void swapcaseIsAnInvolutionOnPlainAscii() {
      var s = "The Quick Brown Fox 42!";
      assertEquals(s, _swapcase_((String) _swapcase_(s)));
    }

    @Test
    public void lowercaseWithFullUppercaseMapping() {
      assertEquals("\u02BCN", _swapcase_("\u0149"));  // ŉ -> ʼN
      assertEquals("\u03A3", _swapcase_("\u03C2"));   // ς -> Σ
      assertEquals("\u03A3", _swapcase_("\u03C3"));   // σ -> Σ
      assertEquals("\u01C4", _swapcase_("\u01C6"));   // ǆ -> Ǆ
    }

    @Test
    public void loneSigmaIsNotFinal() {
      assertEquals("\u03C3", _swapcase_("\u03A3"));
      assertEquals("1\u03C3", _swapcase_("1\u03A3"));
    }

    @Test
    public void expansionDoesNotDesynchronizeTheLoweredIndex() {
      // İ lowers to two UTF-16 chars; the characters after it must still be taken from the right offset.
      assertEquals("i\u0307aBc", _swapcase_("\u0130AbC"));
      assertEquals("i\u0307i\u0307\u03C2", _swapcase_("\u0130\u0130\u03A3"));
    }

    @Test
    public void supplementaryMixedWithExpansions() {
      assertEquals("\uD801\uDC28SS\uD801\uDC00",
          _swapcase_("\uD801\uDC00\u00DF\uD801\uDC28"));
    }

    @Test
    public void loneSurrogatesAreUnchanged() {
      assertEquals("A\uD83Db", _swapcase_("a\uD83DB"));
    }
  }

  @Nested
  public final class Capitalize {

    @Test
    public void fullTitleMappingExpansions() {
      assertEquals("Ssabc", _capitalize_("ßabc"));
      assertEquals("Fflabc", _capitalize_("ﬄabc"));
      assertEquals("Ffi", _capitalize_("ﬃ"));
      assertEquals("St", _capitalize_("ﬅ"));
      assertEquals("\u02BCNabc", _capitalize_("ŉabc")); // ʼNabc (N stays upper)
      assertEquals("J\u030Cx", _capitalize_("ǰx"));
      assertEquals("\u0399\u0308\u0301x", _capitalize_("ΐx"));
      assertEquals("\u03A5\u0308\u0301x", _capitalize_("ΰx"));
      assertEquals("\u0544\u0576", _capitalize_("ﬓ"));  // Մն (rest lowercase)
      assertEquals("\u054E\u0576", _capitalize_("ﬖ"));
      assertEquals("\u0535\u0582", _capitalize_("և"));
      assertEquals("H\u0331", _capitalize_("ẖ"));
      assertEquals("A\u02BE", _capitalize_("ẚ"));
      assertEquals("\u1FBA\u0345", _capitalize_("ᾲ"));
      assertEquals("\u03A9\u0342", _capitalize_("ῶ"));
      assertEquals("\u03A1\u0313", _capitalize_("ῤ"));
      assertEquals("Ss", _capitalize_("ß"));
    }

    @Test
    public void everyFullTitleMappingExpandsAndTheRestIsLowercased() {
      // Each of these starts with a character whose full titlecase mapping has several code points.
      var firsts = new int[] {
          0x00DF, 0x0149, 0x01F0, 0x0390, 0x03B0, 0x0587, 0x1E96, 0x1E97, 0x1E98, 0x1E99, 0x1E9A,
          0x1F50, 0x1F52, 0x1F54, 0x1F56, 0x1FB2, 0x1FB4, 0x1FB6, 0x1FB7, 0x1FC2, 0x1FC4, 0x1FC6,
          0x1FC7, 0x1FD2, 0x1FD3, 0x1FD6, 0x1FD7, 0x1FE2, 0x1FE3, 0x1FE4, 0x1FE6, 0x1FE7, 0x1FF2,
          0x1FF4, 0x1FF6, 0x1FF7, 0xFB00, 0xFB01, 0xFB02, 0xFB03, 0xFB04, 0xFB05, 0xFB06,
          0xFB13, 0xFB14, 0xFB15, 0xFB16, 0xFB17
      };
      for (var first : firsts) {
        var s = cp(first) + "ABC";
        var result = (String) _capitalize_(s);
        assertEquals("abc", result.substring(result.length() - 3),
            "the rest must be lowercased for U+" + Integer.toHexString(first));
        assertTrue(result.length() > 4 || first == 0x1FB4 && result.length() >= 4,
            "the first character must expand for U+" + Integer.toHexString(first));
      }
    }

    @Test
    public void simpleTitleMappingStillUsed() {
      assertEquals("\u01F2abc", _capitalize_("\u01F3abc")); // ǳabc -> ǲabc
      assertEquals("\u01C5", _capitalize_("\u01C6"));       // ǆ -> ǅ
    }

    @Test
    public void restLowercaseKeepsOriginalSigmaContext() {
      assertEquals("\u03A3\u03C2", _capitalize_("\u03A3\u03A3")); // ΣΣ -> Σς
      assertEquals("A\u03C2", _capitalize_("A\u03A3"));           // AΣ -> Aς
      assertEquals("A'\u03C2", _capitalize_("A'\u03A3"));         // A'Σ -> A'ς
      assertEquals("\u039F\u03B4\u03BF\u03C2",
          _capitalize_("\u039F\u0394\u039F\u03A3"));              // ΟΔΟΣ -> Οδος
    }

    @Test
    public void restLowercaseWithoutPrecedingCased() {
      assertEquals("1\u03C3", _capitalize_("1\u03A3")); // 1Σ -> 1σ (regular sigma)
    }

    @Test
    public void restLowercaseExpandsDottedCapitalI() {
      assertEquals("Ai\u0307b", _capitalize_("AİB"));
    }

    @Test
    public void emptyAndAlreadyCapitalized() {
      assertEquals("", _capitalize_(""));
      assertEquals("Abc", _capitalize_("Abc"));
    }

    @Test
    public void ascii() {
      assertEquals("Hello", _capitalize_("hELLO"));
      assertEquals("Hello world", _capitalize_("HELLO WORLD"));
      assertEquals("A", _capitalize_("a"));
      assertEquals("1abc", _capitalize_("1ABC"));
      assertEquals(" abc", _capitalize_(" ABC"));
    }

    @Test
    public void dottedCapitalIAsFirstCharacter() {
      assertEquals("\u0130", _capitalize_("\u0130"));
      assertEquals("\u0130i\u0307", _capitalize_("\u0130\u0130"));
    }

    @Test
    public void supplementaryFirstCharacter() {
      assertEquals("\uD801\uDC00abc", _capitalize_("\uD801\uDC28abc"));  // 𐐨abc -> 𐐀abc
      assertEquals("\uD801\uDC00\uD801\uDC28", _capitalize_("\uD801\uDC28\uD801\uDC00"));
      assertEquals("😀abc", _capitalize_("😀ABC"));
    }

    @Test
    public void titlecaseCharacterInTheRestIsLowercased() {
      assertEquals("A\u01C6", _capitalize_("a\u01C5"));  // aǅ -> Aǆ
      assertEquals("\u01C5\u01C6", _capitalize_("\u01C5\u01C5"));
    }

    @Test
    public void titlecaseCharacterAsFirstCharacterStaysTitlecase() {
      assertEquals("\u01C5abc", _capitalize_("\u01C5ABC"));
    }

    @Test
    public void loneSurrogates() {
      assertEquals("\uD83Dabc", _capitalize_("\uD83DABC"));
      assertEquals("A\uDE00", _capitalize_("a\uDE00"));
    }
  }

  @Nested
  public final class Find {

    @Test
    public void emptySubWithStartBeyondLength() {
      assertEquals(-1L, _find_("abc", "", 4L));
      assertEquals(-1L, _find_("abc", "", 10L));
      assertEquals(-1L, _rfind_("abc", "", 4L));
      assertEquals(-1L, _find_("", "", 1L));
    }

    @Test
    public void emptySubAtLengthAndStartAfterEnd() {
      assertEquals(3L, _find_("abc", "", 3L));
      assertEquals(-1L, _find_("abc", "", 2L, 1L));
      assertEquals(2L, _rfind_("abc", "", 1L, 2L));
      assertEquals(3L, _rfind_("abc", ""));
    }

    @Test
    public void emptySubEverywhere() {
      assertEquals(0L, _find_("abc", ""));
      assertEquals(1L, _find_("abc", "", 1L));
      assertEquals(0L, _find_("abc", "", 0L, 0L));
      assertEquals(1L, _rfind_("abc", "", 0L, 1L));
      assertEquals(0L, _find_("", ""));
      assertEquals(0L, _rfind_("", ""));
      assertEquals(-1L, _find_("", "a"));
    }

    @Test
    public void emptySubWithNegativeBounds() {
      assertEquals(2L, _find_("abc", "", -1L));
      assertEquals(3L, _rfind_("abc", "", -1L));
      assertEquals(0L, _find_("abc", "", -10L));
      assertEquals(0L, _find_("abc", "", 0L, -10L));
      assertEquals(-1L, _find_("abc", "", 1L, -10L));
    }

    @Test
    public void emptySubWithSupplementaryCharacters() {
      assertEquals(1L, _find_("😀😀", "", 1L));
      assertEquals(2L, _rfind_("😀😀", ""));
      assertEquals(2L, _find_("😀😀", "", 2L));
      assertEquals(-1L, _find_("😀😀", "", 3L));
    }

    @Test
    public void hugeIntegerBoundsAreClampedNotOverflow() {
      var huge = BigInteger.TEN.pow(100);
      assertEquals(-1L, _find_("abc", "a", huge));
      assertEquals(0L, _find_("abc", "a", huge.negate()));
      assertEquals(0L, _rfind_("abc", "a", 0L, huge));
    }

    @Test
    public void longExtremeBounds() {
      assertEquals(-1L, _find_("abc", "", Long.MAX_VALUE));
      assertEquals(0L, _find_("abc", "", Long.MIN_VALUE));
      assertEquals(-1L, _find_("abc", "a", Long.MAX_VALUE));
    }

    @Test
    public void longExtremeEndBounds() {
      assertEquals(0L, _find_("abc", "a", 0L, Long.MAX_VALUE));
      assertEquals(-1L, _find_("abc", "a", 0L, Long.MIN_VALUE));
      assertEquals(0L, _rfind_("abc", "a", Long.MIN_VALUE, Long.MAX_VALUE));
    }

    @Test
    public void noneBoundsUseDefaults() {
      assertEquals(0L, _find_("abc", "a", PyNone.INSTANCE));
      assertEquals(2L, _find_("abc", "c", PyNone.INSTANCE, PyNone.INSTANCE));
      assertEquals(3L, _rfind_("abc", "", PyNone.INSTANCE, PyNone.INSTANCE));
    }

    @Test
    public void booleanBounds() {
      assertEquals(2L, _find_("aba", "a", true)); // True == 1
    }

    @Test
    public void booleanEndBound() {
      assertEquals(-1L, _find_("aba", "b", 0L, false));  // end == 0
      assertEquals(0L, _find_("aba", "a", 0L, true));    // end == 1
    }

    @Test
    public void indexRaisesValueErrorOnHugeBound() {
      var ex = assertThrows(PyValueError.class,
          () -> _index_("abc", "a", BigInteger.TEN.pow(100)));
      assertEquals("substring not found", ex.getMessage());
    }

    @Test
    public void wrongTypeBoundMessage() {
      var ex = assertThrows(PyTypeError.class,
          () -> _find_("abc", "a", 1.0));
      assertEquals(SLICE_INDEX_MESSAGE, ex.getMessage());
    }

    @Test
    public void wrongTypeBoundMessages() {
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _find_("abc", "a", 0L, 1.0));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _find_("abc", "a", "0"));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _rfind_("abc", "a", 1.0));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _index_("abc", "a", 1.0));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _rindex_("abc", "a", 0L, 1.0));
    }

    @Test
    public void wrongTypeSubMessages() {
      assertThrowsWithMessage(PyTypeError.class, "find() argument 1 must be str, not int",
          () -> _find_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "rfind() argument 1 must be str, not int",
          () -> _rfind_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "index() argument 1 must be str, not int",
          () -> _index_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "rindex() argument 1 must be str, not int",
          () -> _rindex_("abc", 1L));
    }

    @Test
    public void wrongTypeSubOtherTypes() {
      assertThrowsWithMessage(PyTypeError.class, "find() argument 1 must be str, not NoneType",
          () -> _find_("abc", PyNone.INSTANCE));
      assertThrowsWithMessage(PyTypeError.class, "find() argument 1 must be str, not float",
          () -> _find_("abc", 1.0));
      assertThrowsWithMessage(PyTypeError.class, "find() argument 1 must be str, not bool",
          () -> _find_("abc", true));
    }

    @Test
    public void subIsCheckedBeforeBounds() {
      assertThrowsWithMessage(PyTypeError.class, "find() argument 1 must be str, not int",
          () -> _find_("abc", 1L, 1.0));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _find_("abc", "a", 1.0, 2.0));
    }

    @Test
    public void normalSearchStillWorks() {
      assertEquals(2L, _find_("hello", "l"));
      assertEquals(3L, _rfind_("hello", "l"));
      assertEquals(2L, _find_("a\uD835\uDD52b", "b")); // a𝕒b -> code-point index 2
      assertEquals(0L, _find_("abc", "a", -10L));
    }

    @Test
    public void notFound() {
      assertEquals(-1L, _find_("hello", "z"));
      assertEquals(-1L, _rfind_("hello", "z"));
      assertEquals(-1L, _find_("hello", "hello!"));
      assertEquals(-1L, _rfind_("hello", "hello!"));
      assertEquals(-1L, _find_("", "a"));
    }

    @Test
    public void wholeStringAndPrefixAndSuffix() {
      assertEquals(0L, _find_("abcabc", "abcabc"));
      assertEquals(0L, _find_("abcabc", "abc"));
      assertEquals(3L, _rfind_("abcabc", "abc"));
      assertEquals(3L, _find_("abcabc", "abc", 1L));
      assertEquals(-1L, _find_("abcabc", "abcabcd"));
    }

    @Test
    public void overlappingMatches() {
      assertEquals(0L, _find_("aaa", "aa"));
      assertEquals(1L, _rfind_("aaa", "aa"));
      assertEquals(1L, _rfind_("aaaa", "aa", 0L, 3L));
    }

    @Test
    public void rfindWithStartEnd() {
      assertEquals(1L, _rfind_("abcabc", "b", 0L, 4L));
      assertEquals(4L, _rfind_("abcabc", "b", 2L));
    }

    @Test
    public void rfindMatchMustEndBeforeEnd() {
      assertEquals(1L, _rfind_("abcabc", "bc", 0L, 5L));   // bc at 4 ends at 6 > 5
      assertEquals(4L, _rfind_("abcabc", "bc", 0L, 6L));
    }

    @Test
    public void startAndEndWindows() {
      assertEquals(4L, _find_("abcabc", "b", 2L));
      assertEquals(-1L, _find_("abcabc", "b", 2L, 4L));
      assertEquals(1L, _find_("abcabc", "b", 1L, 2L));
      assertEquals(2L, _find_("abcabc", "c", 0L, 3L));
      assertEquals(-1L, _find_("abcabc", "c", 0L, 2L));
      assertEquals(2L, _find_("abcabc", "c", 0L, 100L));
      assertEquals(-1L, _find_("abcabc", "a", 3L, 1L));
    }

    @Test
    public void negativeBounds() {
      assertEquals(4L, _find_("abcabc", "b", -4L));
      assertEquals(4L, _find_("abcabc", "b", -2L));
      assertEquals(-1L, _find_("abcabc", "a", -2L));
      assertEquals(1L, _find_("abcabc", "b", 0L, -2L));
      assertEquals(1L, _rfind_("abcabc", "b", 0L, -2L));
      assertEquals(4L, _rfind_("abcabc", "b", -3L));
      assertEquals(-1L, _find_("abcabc", "b", -100L, -100L));
    }

    @Test
    public void supplementaryCharactersAreCountedAsOne() {
      var s = "a😀b😀c";   // code points: a=0 😀=1 b=2 😀=3 c=4
      assertEquals(2L, _find_(s, "b"));
      assertEquals(4L, _find_(s, "c"));
      assertEquals(1L, _find_(s, "😀"));
      assertEquals(3L, _rfind_(s, "😀"));
      assertEquals(3L, _find_(s, "😀", 2L));
      assertEquals(1L, _find_(s, "😀b"));
      assertEquals(4L, _find_(s, "c", -1L));
      assertEquals(3L, _find_(s, "😀", -3L));
      assertEquals(-1L, _find_(s, "b", 0L, 2L));
      assertEquals(2L, _find_(s, "b", 0L, 3L));
      assertEquals(1L, _rfind_(s, "😀", 0L, 3L));
      assertEquals(0L, _rfind_(s, "a", 0L, 2L));
      assertEquals(5L, _find_(s, "", 5L));
      assertEquals(-1L, _find_(s, "", 6L));
      assertEquals(5L, _rfind_(s, ""));
    }

    @Test
    public void rfindWithEndInsideSupplementaryString() {
      assertEquals(1L, _rfind_("😀a😀", "a", 0L, 2L));
      assertEquals(1L, _rfind_("😀😀", "😀"));
      assertEquals(0L, _rfind_("😀😀", "😀", 0L, 1L));
    }

    @Test
    public void loneSurrogateSubDoesNotMatchInsideAPair() {
      assertEquals(-1L, _find_("😀", "\uD83D"));
      assertEquals(-1L, _find_("😀", "\uDE00"));
      assertEquals(-1L, _rfind_("😀", "\uD83D"));
      assertEquals(-1L, _rfind_("😀", "\uDE00"));
      assertEquals(-1L, _find_("a😀", "a\uD83D"));
      assertEquals(-1L, _find_("😀b", "\uDE00b"));
    }


    @Test
    public void loneSurrogateSubMatchesALoneSurrogate() {
      assertEquals(0L, _find_("\uD83D", "\uD83D"));
      assertEquals(1L, _find_("x\uDE00", "\uDE00"));
      assertEquals(0L, _find_("\uD83Dx😀", "\uD83D"));
      assertEquals(0L, _rfind_("\uD83Dx😀", "\uD83D"));
      assertEquals(1L, _find_("\uDE00\uD83D", "\uD83D"));   // reversed order: two lone surrogates
    }


    @Test
    public void indexAndRindexSuccess() {
      assertEquals(2L, _index_("abc", "c"));
      assertEquals(5L, _rindex_("abcabc", "c"));
      assertEquals(0L, _index_("abc", ""));
      assertEquals(3L, _rindex_("abc", ""));
      assertEquals(2L, _index_("a😀b", "b"));
    }

    @Test
    public void indexAndRindexNotFound() {
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _index_("abc", "z"));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abc", "z"));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _index_("abc", "", 4L));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abcabc", "c", 0L, 2L));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _index_("😀", "\uD83D"));
    }

    @Test
    public void indexWithStart() {
      assertEquals(4L, _index_("abcabc", "b", 2L));
      assertEquals(1L, _index_("abcabc", "b", 0L, 4L));
    }

    @Test
    public void rindexWithStartEnd() {
      assertEquals(1L, _rindex_("abcabc", "b", 0L, 4L));
    }

    @Test
    public void indexNotFound() {
      var ex = assertThrows(PyValueError.class, () -> _index_("abc", "z"));
      assertEquals("substring not found", ex.getMessage());
    }
  }


  @Nested
  public final class Rindex {

    @Test
    public void rindexFindsTheLastOccurrence() {
      assertEquals(7L, _rindex_("hello world", "o"));
      assertEquals(3L, _rindex_("abcabc", "abc"));
      assertEquals(2L, _rindex_("aaaa", "aa"));
    }

    @Test
    public void emptySubstring() {
      assertEquals(3L, _rindex_("abc", ""));
      assertEquals(0L, _rindex_("", ""));
    }

    @Test
    public void notFoundRaisesValueError() {
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abc", "z"));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("", "a"));
    }

    @Test
    public void withStart() {
      assertEquals(4L, _rindex_("abcabc", "b", 2L));
      assertEquals(4L, _rindex_("abcabc", "b", 4L));
      assertEquals(3L, _rindex_("abcabc", "a", -3L));
      assertEquals(3L, _rindex_("abcabc", "a", -100L));
      assertEquals(3L, _rindex_("abc", "", 2L));
      assertEquals(3L, _rindex_("abc", "", -1L));
      assertEquals(0L, _rindex_("", "", 0L));
    }

    @Test
    public void withStartOutOfRange() {
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abcabc", "b", 5L));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abcabc", "c", 100L));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abc", "", 100L));
    }

    @Test
    public void withStartAndEnd() {
      assertEquals(3L, _rindex_("abcabc", "abc", 0L, 6L));
      assertEquals(0L, _rindex_("abcabc", "abc", 0L, 5L));
      assertEquals(1L, _rindex_("abcabc", "b", 0L, 4L));
      assertEquals(2L, _rindex_("hello", "l", 0L, 3L));
      assertEquals(3L, _rindex_("hello", "l", 0L, -1L));
      assertEquals(4L, _rindex_("hello", "o", 0L, 100L));
      assertEquals(2L, _rindex_("hello", "", 2L, 2L));
    }

    @Test
    public void withStartAndEndNotFound() {
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("hello", "l", 3L, 3L));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("hello", "", 4L, 2L));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("hello", "h", 0L, -100L));
    }

    @Test
    public void noneBoundsUseTheDefaults() {
      assertEquals(4L, _rindex_("abcabc", "b", PyNone.INSTANCE));
      assertEquals(0L, _rindex_("hello", "hello", PyNone.INSTANCE, PyNone.INSTANCE));
    }

    @Test
    public void supplementaryCharacters() {
      assertEquals(3L, _rindex_("a😀b😀c", "😀"));
      assertEquals(3L, _rindex_("a😀b😀c", "😀", 2L));
      assertEquals(1L, _rindex_("a😀b😀c", "😀", 0L, 3L));
      assertEquals(2L, _rindex_("a😀b😀c", "b", 0L, 3L));
    }

    @Test
    public void loneSurrogateDoesNotMatchInsideAPair() {
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("😀", "\uDE00"));
    }

    @Test
    public void wrongSubstringType() {
      assertThrowsWithMessage(PyTypeError.class, "rindex() argument 1 must be str, not int",
          () -> _rindex_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "rindex() argument 1 must be str, not NoneType",
          () -> _rindex_("abc", PyNone.INSTANCE));
    }

    @Test
    public void bigIntegerThatFitsInALong() {
      // bitLength() <= 63 -> b.longValue() (the branch under test).
      assertEquals(4L, _rindex_("abcabc", "b", BigInteger.valueOf(2L)));
      assertEquals(3L, _rindex_("abcabc", "abc", BigInteger.valueOf(-4L)));
      assertEquals(1L, _rindex_("abcabc", "b", 0L, BigInteger.valueOf(4L)));
    }

    @Test
    public void bigIntegerAtTheLongBoundaries() {
      // bitLength() == 63 on both sides: still the longValue() branch.
      assertEquals(5L, _rindex_("abcabc", "c", BigInteger.valueOf(Long.MIN_VALUE)));
      assertEquals(4L, _rindex_("abcabc", "b", 0L, BigInteger.valueOf(Long.MAX_VALUE)));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abcabc", "c", BigInteger.valueOf(Long.MAX_VALUE)));
    }

    @Test
    public void bigIntegerTooLargeIsClamped() {
      var huge = BigInteger.TWO.pow(64);          // bitLength() == 64
      assertEquals(4L, _rindex_("abcabc", "b", huge.negate()));   // -> Long.MIN_VALUE -> 0
      assertEquals(4L, _rindex_("abcabc", "b", 0L, huge));        // -> Long.MAX_VALUE -> length
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abcabc", "b", huge));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("abcabc", "b", 0L, huge.negate()));
    }

    @Test
    public void booleanBounds() {
      assertEquals(0L, _rindex_("ab", "a", false));
      assertThrowsWithMessage(PyValueError.class, "substring not found",
          () -> _rindex_("ab", "a", true));
    }

    @Test
    public void wrongBoundType() {
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _rindex_("abc", "b", "x"));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _rindex_("abc", "b", 1.5));
      assertThrowsWithMessage(PyTypeError.class, SLICE_INDEX_MESSAGE,
          () -> _rindex_("abc", "b", 0L, "x"));
    }
  }


  @Nested
  public final class Partition {

    @Test
    public void partitionBasic() {
      assertEquals("('a', '-', 'b-c')", repr(_partition_("a-b-c", "-")));
      assertEquals("('', '-', 'abc')", repr(_partition_("-abc", "-")));
      assertEquals("('abc', '-', '')", repr(_partition_("abc-", "-")));
      assertEquals("('', 'abc', '')", repr(_partition_("abc", "abc")));
      assertEquals("('x', '::', 'y::z')", repr(_partition_("x::y::z", "::")));
    }

    @Test
    public void rpartitionBasic() {
      assertEquals("('a-b', '-', 'c')", repr(_rpartition_("a-b-c", "-")));
      assertEquals("('', '-', 'abc')", repr(_rpartition_("-abc", "-")));
      assertEquals("('abc', '-', '')", repr(_rpartition_("abc-", "-")));
      assertEquals("('', 'abc', '')", repr(_rpartition_("abc", "abc")));
      assertEquals("('x::y', '::', 'z')", repr(_rpartition_("x::y::z", "::")));
    }

    @Test
    public void notFound() {
      assertEquals("('abc', '', '')", repr(_partition_("abc", "x")));
      assertEquals("('', '', 'abc')", repr(_rpartition_("abc", "x")));
      assertEquals("('', '', '')", repr(_partition_("", "x")));
      assertEquals("('', '', '')", repr(_rpartition_("", "x")));
      assertEquals("('abc', '', '')", repr(_partition_("abc", "abcd")));
      assertEquals("('', '', 'abc')", repr(_rpartition_("abc", "abcd")));
    }

    @Test
    public void overlappingSeparators() {
      assertEquals("('', 'aa', 'a')", repr(_partition_("aaa", "aa")));
      assertEquals("('a', 'aa', '')", repr(_rpartition_("aaa", "aa")));
    }

    @Test
    public void separatorEqualToTheWholeString() {
      assertEquals("('', 'a', '')", repr(_partition_("a", "a")));
      assertEquals("('', 'a', '')", repr(_rpartition_("a", "a")));
    }

    @Test
    public void emptySeparator() {
      assertThrowsWithMessage(PyValueError.class, "empty separator",
          () -> _partition_("abc", ""));
      assertThrowsWithMessage(PyValueError.class, "empty separator",
          () -> _rpartition_("abc", ""));
      assertThrowsWithMessage(PyValueError.class, "empty separator",
          () -> _partition_("", ""));
    }

    @Test
    public void wrongType() {
      assertThrowsWithMessage(PyTypeError.class, "must be str, not int",
          () -> _partition_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "must be str, not int",
          () -> _rpartition_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "must be str, not NoneType",
          () -> _partition_("abc", PyNone.INSTANCE));
    }

    @Test
    public void supplementaryCharacters() {
      assertEquals("('a', '😀', 'b😀c')", repr(_partition_("a😀b😀c", "😀")));
      assertEquals("('a😀b', '😀', 'c')", repr(_rpartition_("a😀b😀c", "😀")));
      assertEquals("('', '😀', '😀')", repr(_partition_("😀😀", "😀")));
      assertEquals("('😀', '😀', '')", repr(_rpartition_("😀😀", "😀")));
    }

    @Test
    public void loneSurrogateSeparatorDoesNotSplitAPair() {
      assertEquals("('😀', '', '')", repr(_partition_("😀", "\uD83D")));
      assertEquals("('😀', '', '')", repr(_partition_("😀", "\uDE00")));
      assertEquals("('', '', '😀')", repr(_rpartition_("😀", "\uD83D")));
      assertEquals("('', '', 'a😀')", repr(_rpartition_("a😀", "\uDE00")));
    }

    @Test
    public void loneSurrogateSeparatorMatchesALoneSurrogate() {
      assertEquals("('', '\\ud83d', 'x😀')", repr(_partition_("\uD83Dx😀", "\uD83D")));
      assertEquals("('', '\\ud83d', 'x😀')", repr(_rpartition_("\uD83Dx😀", "\uD83D")));
    }

    @Test
    public void partitionKeepsTheOriginalPartsWhenSeparatorAppearsSeveralTimes() {
      assertEquals("('', ',', ',a,')", repr(_partition_(",,a,", ",")));
      assertEquals("(',,a', ',', '')", repr(_rpartition_(",,a,", ",")));
    }
  }


  @Nested
  public final class RemovePrefixSuffix {

    @Test
    public void removeprefix() {
      assertEquals("x", _removeprefix_("prefix-x", "prefix-"));
      assertEquals("abc", _removeprefix_("abc", "x"));
      assertEquals("abc", _removeprefix_("abc", ""));
      assertEquals("", _removeprefix_("abc", "abc"));
      assertEquals("abc", _removeprefix_("abc", "abcd"));
      assertEquals("", _removeprefix_("", ""));
      assertEquals("", _removeprefix_("", "a"));
    }

    @Test
    public void removeprefixOnlyOnce() {
      assertEquals("a", _removeprefix_("aaa", "aa"));
      assertEquals("aa", _removeprefix_("aaa", "a"));
      assertEquals("abab", _removeprefix_("ababab", "ab"));
    }

    @Test
    public void removeprefixIsCaseSensitive() {
      assertEquals("ABC", _removeprefix_("ABC", "a"));
    }

    @Test
    public void removesuffix() {
      assertEquals("x", _removesuffix_("x-suffix", "-suffix"));
      assertEquals("abc", _removesuffix_("abc", "x"));
      assertEquals("abc", _removesuffix_("abc", ""));
      assertEquals("", _removesuffix_("abc", "abc"));
      assertEquals("abc", _removesuffix_("abc", "xabc"));
      assertEquals("", _removesuffix_("", ""));
      assertEquals("", _removesuffix_("", "a"));
    }

    @Test
    public void removesuffixOnlyOnce() {
      assertEquals("a", _removesuffix_("aaa", "aa"));
      assertEquals("aa", _removesuffix_("aaa", "a"));
      assertEquals("abab", _removesuffix_("ababab", "ab"));
    }

    @Test
    public void wrongType() {
      assertThrowsWithMessage(PyTypeError.class, "removeprefix() argument must be str, not int",
          () -> _removeprefix_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "removesuffix() argument must be str, not int",
          () -> _removesuffix_("abc", 1L));
      assertThrowsWithMessage(PyTypeError.class, "removeprefix() argument must be str, not NoneType",
          () -> _removeprefix_("abc", PyNone.INSTANCE));
      assertThrowsWithMessage(PyTypeError.class, "removesuffix() argument must be str, not NoneType",
          () -> _removesuffix_("abc", PyNone.INSTANCE));
    }

    @Test
    public void supplementaryCharacters() {
      assertEquals("a", _removeprefix_("😀a", "😀"));
      assertEquals("a", _removesuffix_("a😀", "😀"));
      assertEquals("😀", _removeprefix_("😀😀", "😀"));
      assertEquals("😀", _removesuffix_("😀😀", "😀"));
    }

    @Test
    public void loneSurrogatePrefixDoesNotSplitAPair() {
      assertEquals("😀", _removeprefix_("😀", "\uD83D"));
      assertEquals("😀a", _removeprefix_("😀a", "\uD83D"));
    }

    @Test
    public void loneSurrogateSuffixDoesNotSplitAPair() {
      assertEquals("😀", _removesuffix_("😀", "\uDE00"));
      assertEquals("a😀", _removesuffix_("a😀", "\uDE00"));
    }

    @Test
    public void loneSurrogatesAreRemovedWhenTheyAreLone() {
      assertEquals("x", _removeprefix_("\uD83Dx", "\uD83D"));
      assertEquals("x", _removesuffix_("x\uDE00", "\uDE00"));
    }
  }


  @Nested
  public final class Join {

    @Test
    public void joinList() {
      assertEquals("a,b,c", _join_(",", new PyList<>("a", "b", "c")));
      assertEquals("a", _join_(",", new PyList<>("a")));
      assertEquals("", _join_(",", new PyList<>()));
    }

    @Test
    public void joinTuple() {
      assertEquals("a-b", _join_("-", new PyTuple2("a", "b")));
      assertEquals("a", _join_("-", new PyTuple1("a")));
      assertEquals("", _join_("-", new PyTupleN(new Object[0])));
    }

    @Test
    public void separators() {
      assertEquals("abc", _join_("", new PyList<>("a", "b", "c")));
      assertEquals("a, b, c", _join_(", ", new PyList<>("a", "b", "c")));
      assertEquals("a😀b😀c", _join_("😀", new PyList<>("a", "b", "c")));
    }

    @Test
    public void emptyItems() {
      assertEquals(",,", _join_(",", new PyList<>("", "", "")));
      assertEquals("", _join_(",", new PyList<>("")));
      assertEquals("a,", _join_(",", new PyList<>("a", "")));
    }

    @Test
    public void supplementaryItems() {
      assertEquals("😀,😀", _join_(",", new PyList<>("😀", "😀")));
    }

    @Test
    public void itemsAreNotQuoted() {
      assertEquals("it's|a\\b", _join_("|", new PyList<>("it's", "a\\b")));
    }

    @Test
    public void nonStringItemMessage() {
      assertThrowsWithMessage(PyTypeError.class, "sequence item 1: expected str instance, int found",
          () -> _join_(",", new PyList<>("a", 1L, "c")));
      assertThrowsWithMessage(PyTypeError.class, "sequence item 0: expected str instance, int found",
          () -> _join_(",", new PyList<>(1L)));
      assertThrowsWithMessage(PyTypeError.class, "sequence item 2: expected str instance, NoneType found",
          () -> _join_(",", new PyList<>("a", "b", PyNone.INSTANCE)));
      assertThrowsWithMessage(PyTypeError.class, "sequence item 1: expected str instance, float found",
          () -> _join_(",", new PyTuple2("a", 1.5)));
      assertThrowsWithMessage(PyTypeError.class, "sequence item 0: expected str instance, bool found",
          () -> _join_(",", new PyList<>(true)));
    }

    @Test
    public void firstBadItemIsReported() {
      assertThrowsWithMessage(PyTypeError.class, "sequence item 1: expected str instance, int found",
          () -> _join_(",", new PyList<>("a", 1L, 2.0)));
    }

    @Test
    public void nonIterable() {
      assertThrowsWithMessage(PyTypeError.class, "can only join an iterable",
          () -> _join_(",", 1L));
      assertThrowsWithMessage(PyTypeError.class, "can only join an iterable",
          () -> _join_(",", PyNone.INSTANCE));
      assertThrowsWithMessage(PyTypeError.class, "can only join an iterable",
          () -> _join_(",", 1.5));
    }

    // These two depend on what IteratorIntrinsics.$iterator$ supports.
    @Test
    public void joinRangeOfIntsReportsTheItemError() {
      assertThrowsWithMessage(PyTypeError.class, "sequence item 0: expected str instance, int found",
          () -> _join_(",", PyRange.of(0L, 3L, 1L)));
    }

    @Test
    public void joinOfAString() {
      assertEquals("a,b,c", _join_(",", "abc"));
      assertEquals("a,😀,b", _join_(",", "a😀b"));
      assertEquals("", _join_(",", ""));
    }

    @Test
    public void joinDoesNotModifyTheList() {
      var list = new PyList<>("a", "b");
      _join_(",", list);
      assertEquals("['a', 'b']", repr(list));
    }
  }


  @Nested
  public final class Zfill {

    @Test
    public void zfillStillRejectsHugeWidth() {   // Guard: asIndex must stay strict (OverflowError)
      var ex = assertThrows(PyOverflowError.class,
          () -> _zfill_("a", BigInteger.TEN.pow(100)));
      assertEquals("Python int too large to convert to C ssize_t", ex.getMessage());
    }

    @Test
    public void basic() {
      assertEquals("00042", _zfill_("42", 5L));
      assertEquals("42", _zfill_("42", 2L));
      assertEquals("42", _zfill_("42", 1L));
      assertEquals("000", _zfill_("", 3L));
      assertEquals("", _zfill_("", 0L));
    }

    @Test
    public void signsAreKeptInFront() {
      assertEquals("-0042", _zfill_("-42", 5L));
      assertEquals("+0042", _zfill_("+42", 5L));
      assertEquals("-00", _zfill_("-", 3L));
      assertEquals("+00", _zfill_("+", 3L));
      assertEquals("-42", _zfill_("-42", 3L));
    }

    @Test
    public void onlyTheFirstSignIsSpecial() {
      assertEquals("+0042", _zfill_("+42", 5L));
      assertEquals("-0-42", _zfill_("--42", 5L));
      assertEquals("0004-2", _zfill_("4-2", 6L));
    }

    @Test
    public void zeroAndNegativeWidth() {
      assertEquals("42", _zfill_("42", 0L));
      assertEquals("42", _zfill_("42", -1L));
      assertEquals("42", _zfill_("42", Long.MIN_VALUE));
    }

    @Test
    public void widthIsCountedInCodePoints() {
      assertEquals("00😀", _zfill_("😀", 3L));
      assertEquals("-00😀", _zfill_("-😀", 4L));
      assertEquals("😀😀", _zfill_("😀😀", 2L));
      assertEquals("0😀😀", _zfill_("😀😀", 3L));
    }

    @Test
    public void nonDigitStringsArePaddedToo() {
      assertEquals("000abc", _zfill_("abc", 6L));
      assertEquals("00 a", _zfill_(" a", 4L));
    }

    @Test
    public void booleanAndBigIntegerWidths() {
      assertEquals("a", _zfill_("a", true));
      assertEquals("a", _zfill_("a", false));
      assertEquals("00a", _zfill_("a", BigInteger.valueOf(3L)));
      assertEquals("a", _zfill_("a", BigInteger.valueOf(-3L)));
    }

    @Test
    public void wrongWidthType() {
      assertThrowsWithMessage(PyTypeError.class, "'float' object cannot be interpreted as an integer",
          () -> _zfill_("a", 3.0));
      assertThrowsWithMessage(PyTypeError.class, "'NoneType' object cannot be interpreted as an integer",
          () -> _zfill_("a", PyNone.INSTANCE));
      assertThrowsWithMessage(PyTypeError.class, "'str' object cannot be interpreted as an integer",
          () -> _zfill_("a", "3"));
    }

    @Test
    public void overflowBoundary() {
      // 2**63 does not fit in a C ssize_t, 2**63 - 1 does (but is too big to allocate).
      var ex = assertThrows(PyOverflowError.class,
          () -> _zfill_("a", BigInteger.TWO.pow(63)));
      assertEquals("Python int too large to convert to C ssize_t", ex.getMessage());
      assertThrows(PyOverflowError.class,
          () -> _zfill_("a", BigInteger.TWO.pow(63).negate().subtract(BigInteger.ONE)));
    }

    @Test
    public void tooLargeToAllocateIsAMemoryError() {
      assertThrows(UnimplementedFeatureError.class, () -> _zfill_("a", Long.MAX_VALUE));
      assertThrows(UnimplementedFeatureError.class, () -> _zfill_("a", 1L << 62));
      assertThrows(UnimplementedFeatureError.class, () -> _zfill_("a", (long) Integer.MAX_VALUE + 1));
      assertThrows(UnimplementedFeatureError.class, () -> _zfill_("-a", Long.MAX_VALUE));
    }

    @Test
    public void zfillHugeWidthIsRejectedBeforeAllocating() {
      var s = "x".repeat(100);
      var width = (long) Integer.MAX_VALUE + 42;
      assertThrows(UnimplementedFeatureError.class, () -> _zfill_(s, width));
    }
  }


  @Nested
  public final class IsAscii {

    @Test
    public void ascii() {
      assertEquals(true, _isascii_(""));
      assertEquals(true, _isascii_("abc XYZ 123 !~"));
      assertEquals(true, _isascii_("\u0000"));
      assertEquals(true, _isascii_("\u007f"));
    }

    @Test
    public void nonAscii() {
      assertEquals(false, _isascii_("\u0080"));
      assertEquals(false, _isascii_("\u00e9"));
      assertEquals(false, _isascii_("abc\u00e9"));
      assertEquals(false, _isascii_("😀"));
      assertEquals(false, _isascii_("\uD83D"));
    }
  }


  @Nested
  public final class IsAlpha {

    @Test
    public void letters() {
      assertEquals(true, _isalpha_("abc"));
      assertEquals(true, _isalpha_("ABC"));
      assertEquals(true, _isalpha_("\u00e9\u00e0"));            // Ll
      assertEquals(true, _isalpha_("\u01C5"));                  // Lt
      assertEquals(true, _isalpha_("\u02b0"));                  // Lm
      assertEquals(true, _isalpha_("\u65e5\u672c\u8a9e"));      // Lo
      assertEquals(true, _isalpha_("\u05d0"));                  // Lo: Hebrew alef
      assertEquals(true, _isalpha_("\u00aa"));                  // Lo: feminine ordinal
    }

    @Test
    public void supplementaryLetters() {
      assertEquals(true, _isalpha_("\uD801\uDC00"));            // 𐐀 Lu
      assertEquals(true, _isalpha_("a\uD801\uDC28"));
    }

    @Test
    public void emptyIsFalse() {
      assertEquals(false, _isalpha_(""));
    }

    @Test
    public void nonLetters() {
      assertEquals(false, _isalpha_("abc1"));
      assertEquals(false, _isalpha_("a b"));
      assertEquals(false, _isalpha_("1"));
      assertEquals(false, _isalpha_("\u00b2"));                 // No
      assertEquals(false, _isalpha_("\u0663"));                 // Nd
      assertEquals(false, _isalpha_("_"));
      assertEquals(false, _isalpha_("\u0300"));                 // Mn: combining mark
      assertEquals(false, _isalpha_("a\u0300"));                // letter + combining mark
      assertEquals(false, _isalpha_("\u2160"));                 // Nl: roman numeral
      assertEquals(false, _isalpha_("😀"));
    }

    @Test
    public void loneSurrogate() {
      assertEquals(false, _isalpha_("\uD83D"));
      assertEquals(false, _isalpha_("a\uDE00"));
    }
  }


  @Nested
  public final class IsDecimal {

    @Test
    public void decimals() {
      assertEquals(true, _isdecimal_("0123456789"));
      assertEquals(true, _isdecimal_("\u0663"));                // ٣ Arabic-Indic
      assertEquals(true, _isdecimal_("\u0661\u0662\u0663"));
      assertEquals(true, _isdecimal_("\u0967"));                // Devanagari one
      assertEquals(true, _isdecimal_("\uFF11\uFF12"));          // fullwidth digits
      assertEquals(true, _isdecimal_("\uD835\uDFD8"));          // 𝟘 mathematical double-struck zero
      assertEquals(true, _isdecimal_("1\u06622"));
    }

    @Test
    public void emptyIsFalse() {
      assertEquals(false, _isdecimal_(""));
    }

    @Test
    public void notDecimals() {
      assertEquals(false, _isdecimal_("\u00b2"));               // ² No
      assertEquals(false, _isdecimal_("\u00bd"));               // ½ No
      assertEquals(false, _isdecimal_("\u2460"));               // ① No
      assertEquals(false, _isdecimal_("\u2167"));               // Ⅷ Nl
      assertEquals(false, _isdecimal_("1.5"));
      assertEquals(false, _isdecimal_("-1"));
      assertEquals(false, _isdecimal_("1 2"));
      assertEquals(false, _isdecimal_("a"));
      assertEquals(false, _isdecimal_("12a"));
      assertEquals(false, _isdecimal_("\uD83D"));
    }
  }


  @Nested
  public final class DifferentialFindOverloads {

    private static final String[] ALPHABET = {"a", "b", "\uD83D", "\uDE00", "\uD83D\uDE00"};

    private static String randomString(Random random, int maxLength) {
      var builder = new StringBuilder();
      var length = random.nextInt(maxLength + 1);
      for (var i = 0; i < length; i++) {
        builder.append(ALPHABET[random.nextInt(ALPHABET.length)]);
      }
      return builder.toString();
    }

    /// Either None or a small integer, so that most bounds are in, around or out of the string.
    private static Object randomBound(Random random) {
      if (random.nextInt(6) == 0) {
        return PyNone.INSTANCE;
      }
      return (long) random.nextInt(21) - 10;
    }

    private static boolean matchesAt(int[] s, int[] sub, long at) {
      for (var i = 0; i < sub.length; i++) {
        if (s[(int) at + i] != sub[i]) {
          return false;
        }
      }
      return true;
    }

    /// Python's find/rfind on code points.
    private static long modelFind(int[] s, int[] sub, Object startObject, Object endObject, boolean reverse) {
      long length = s.length;
      long start = startObject instanceof Long startValue ? startValue : 0L;
      long end = endObject instanceof Long endValue ? endValue : Long.MAX_VALUE;
      if (end > length) {
        end = length;
      } else if (end < 0) {
        end = Math.max(0L, end + length);
      }
      if (start < 0) {
        start = Math.max(0L, start + length);
      }
      if (end - start < sub.length) {
        return -1;
      }
      if (reverse) {
        for (var i = end - sub.length; i >= start; i--) {
          if (matchesAt(s, sub, i)) {
            return i;
          }
        }
      } else {
        for (var i = start; i <= end - sub.length; i++) {
          if (matchesAt(s, sub, i)) {
            return i;
          }
        }
      }
      return -1;
    }

    @Test
    public void findOverloadsWithFewerArgumentsMatchTheModel() {
      var random = new Random(1234);
      for (var iteration = 0; iteration < 5_000; iteration++) {
        var s = randomString(random, 8);
        var sub = randomString(random, 3);
        var start = randomBound(random);
        var cps = s.codePoints().toArray();
        var subCps = sub.codePoints().toArray();
        var description = "s=" + repr(s) + " sub=" + repr(sub) + " start=" + start;

        assertEquals(modelFind(cps, subCps, PyNone.INSTANCE, PyNone.INSTANCE, false),
            _find_(s, sub), () -> "find " + description);
        assertEquals(modelFind(cps, subCps, PyNone.INSTANCE, PyNone.INSTANCE, true),
            _rfind_(s, sub), () -> "rfind " + description);
        assertEquals(modelFind(cps, subCps, start, PyNone.INSTANCE, false),
            _find_(s, sub, start), () -> "find " + description);
        assertEquals(modelFind(cps, subCps, start, PyNone.INSTANCE, true),
            _rfind_(s, sub, start), () -> "rfind " + description);
      }
    }
  }


  @Nested
  final class Split {

    @Test
    public void whitespaceSplitting() {
      assertEquals("['alpha', 'beta']",
          repr(_split_("  alpha   beta  ")));
      assertEquals("['a', 'b', 'c', 'd']",
          repr(_split_("a\tb\nc\r\nd")));
      assertEquals("[]",
          repr(_split_("")));
      assertEquals("[]",
          repr(_split_("   \t\n ")));
    }

    @Test
    public void unicodeWhitespace() {
      // Python treats these as whitespace, Character.isWhitespace() does not for NBSP/U+0085
      assertEquals("['a', 'b']",
          repr(_split_("a\u00a0b")));
      assertEquals("['a', 'b']",
          repr(_split_("a\u2003b")));
      assertEquals("['a', 'b']",
          repr(_split_("a\u0085b")));
      assertEquals("['a', 'b']",
          repr(_split_("a\u001cb")));
    }

    @Test
    public void whitespaceSplittingWithMaxsplit() {
      assertEquals("['a b  ']",
          repr(_split_("  a b  ", PyNone.INSTANCE, 0L)));
      assertEquals("['a', 'b  c ']",
          repr(_split_("a b  c ", PyNone.INSTANCE, 1L)));
      assertEquals("['a', 'b', 'c d']",
          repr(_split_("a b c d", PyNone.INSTANCE, 2L)));
      assertEquals("['a', 'b', 'c']",
          repr(_split_("a b c", PyNone.INSTANCE, -1L)));
      assertEquals("['a', 'b  c  ']",
          repr(_split_("  a  b  c  ", PyNone.INSTANCE, 1L)));
    }

    @Test
    public void explicitSeparator() {
      assertEquals("['a', '', 'b', '']",
          repr(_split_("a,,b,", ",")));
      assertEquals("['', 'a']",
          repr(_split_(",a", ",")));
      assertEquals("['abc']",
          repr(_split_("abc", ",")));
      assertEquals("['']",
          repr(_split_("", ",")));
      assertEquals("['', '']",
          repr(_split_("abc", "abc")));
    }

    @Test
    public void multiCharSeparator() {
      assertEquals("['a', 'b', 'c']",
          repr(_split_("a,,b,,c", ",,")));
      // non-overlapping, scanned left to right
      assertEquals("['', 'a']",
          repr(_split_("aaa", "aa")));
    }

    @Test
    public void maxsplit() {
      assertEquals("['a', 'b,c']",
          repr(_split_("a,b,c", ",", 1L)));
      assertEquals("['a,b,c']",
          repr(_split_("a,b,c", ",", 0L)));
      assertEquals("['a', 'b', 'c,d']",
          repr(_split_("a,b,c,d", ",", 2L)));
      assertEquals("['a', 'b', 'c']",
          repr(_split_("a,b,c", ",", -1L)));
      assertEquals("['a', 'b', 'c']",
          repr(_split_("a,b,c", ",", 10L)));
    }

    @Test
    public void nonBmpSeparator() {
      assertEquals("['a', 'b']",
          repr(_split_("a😀b", "😀")));
    }

    @Test
    public void emptySeparatorIsAnError() {
      // Python raises ValueError("empty separator"); adapt to your exception type
      assertThrows(RuntimeException.class,
          () -> _split_("abc", ""));
    }
  }

  @Nested
  final class Rsplit {

    @Test
    public void whitespaceSplitting() {
      assertEquals("['alpha', 'beta']",
          repr(_rsplit_("  alpha   beta  ")));
      assertEquals("[]",
          repr(_rsplit_("")));
      assertEquals("[]",
          repr(_rsplit_("   ")));
      assertEquals("['a', 'b']",
          repr(_rsplit_("a\u00a0b")));
    }

    @Test
    public void whitespaceSplittingWithMaxsplit() {
      // unlike split(), trailing whitespace is stripped and leading whitespace is kept
      assertEquals("['  a b']",
          repr(_rsplit_("  a b  ", PyNone.INSTANCE, 0L)));
      assertEquals("['  a b', 'c']",
          repr(_rsplit_("  a b c  ", PyNone.INSTANCE, 1L)));
      assertEquals("['a', 'b', 'c']",
          repr(_rsplit_("a b c", PyNone.INSTANCE, -1L)));
    }

    @Test
    public void explicitSeparator() {
      assertEquals("['a', 'b,c']".replace("b,c", "b,c"), // sanity: left-to-right result for split
          "['a', 'b,c']");
      assertEquals("['a', 'b', 'c']",
          repr(_rsplit_("a,b,c", ",")));
      assertEquals("['a', '', 'b', '']",
          repr(_rsplit_("a,,b,", ",")));
      assertEquals("['']",
          repr(_rsplit_("", ",")));
    }

    @Test
    public void maxsplit() {
      assertEquals("['a,b', 'c']",
          repr(_rsplit_("a,b,c", ",", 1L)));
      assertEquals("['a,b,c']",
          repr(_rsplit_("a,b,c", ",", 0L)));
      assertEquals("['a,b', 'c', 'd']",
          repr(_rsplit_("a,b,c,d", ",", 2L)));
      assertEquals("['a', 'b', 'c']",
          repr(_rsplit_("a,b,c", ",", -1L)));
      assertEquals("['a', 'b', 'c']",
          repr(_rsplit_("a,b,c", ",", 10L)));
    }

    @Test
    public void overlappingSeparatorIsScannedFromTheRight() {
      // contrast with "aaa".split("aa") -> ['', 'a']
      assertEquals("['a', '']",
          repr(_rsplit_("aaa", "aa")));
    }

    @Test
    public void emptySeparatorIsAnError() {
      assertThrows(RuntimeException.class,
          () -> _rsplit_("abc", ""));
    }
  }

  @Nested
  final class Strip {

    @Test
    public void defaultWhitespace() {
      assertEquals("hello", _strip_("  hello  "));
      assertEquals("hello", _strip_("hello"));
      assertEquals("hello", _strip_("\t\n hello \r\n"));
      assertEquals("a  b", _strip_("  a  b  "));
      assertEquals("", _strip_(""));
      assertEquals("", _strip_("   \t\n"));
    }

    @Test
    public void unicodeWhitespace() {
      assertEquals("hello", _strip_("\u00a0hello\u00a0"));
      assertEquals("hello", _strip_("\u2003hello\u2003"));
      assertEquals("hello", _strip_("\u0085hello\u0085"));
      assertEquals("hello", _strip_("\u001chello\u001f"));
      assertEquals("hello", _strip_("\u3000hello\u3000"));
    }

    @Test
    public void zeroWidthSpaceIsNotWhitespace() {
      assertEquals("\u200bhello\u200b", _strip_("\u200bhello\u200b"));
    }

    @Test
    public void withNone() {
      assertEquals("hello", _strip_("  hello  ", PyNone.INSTANCE));
      assertEquals("", _strip_("   ", PyNone.INSTANCE));
    }

    @Test
    public void withChars() {
      assertEquals("hello", _strip_("---hello---", "-"));
      assertEquals("hello", _strip_("-_hello_-", "-_"));
      // the argument is a set of characters, not a prefix/suffix
      assertEquals("hello", _strip_("-_hello_-", "_-"));
      assertEquals("c", _strip_("abcba", "ab"));
      assertEquals("", _strip_("aaa", "a"));
      assertEquals(" b ", _strip_("a b a", "a"));
      assertEquals("hello", _strip_("hello", "xyz"));
    }

    @Test
    public void emptyCharsStripsNothing() {
      assertEquals("  hello  ", _strip_("  hello  ", ""));
      assertEquals("", _strip_("", "abc"));
    }

    @Test
    public void whitespaceIsNotStrippedWhenCharsAreGiven() {
      assertEquals(" hello ", _strip_("--- hello ---", "-"));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals("hello", _strip_("😀hello😀", "😀"));
      // 😀 and 😁 share the same high surrogate: stripping must work on code points
      assertEquals("😁hello", _strip_("😀😁hello", "😀"));
      assertEquals("hello😀", _strip_("😁hello😀", "😁"));
    }
  }

  @Nested
  final class Lstrip {

    @Test
    public void defaultWhitespace() {
      assertEquals("hello  ", _lstrip_("  hello  "));
      assertEquals("hello", _lstrip_("hello"));
      assertEquals("", _lstrip_(""));
      assertEquals("", _lstrip_("   "));
      assertEquals("a b ", _lstrip_("\t\n a b "));
    }

    @Test
    public void unicodeWhitespace() {
      assertEquals("hello\u00a0", _lstrip_("\u00a0hello\u00a0"));
      assertEquals("hello", _lstrip_("\u0085\u2003hello"));
    }

    @Test
    public void withNone() {
      assertEquals("hello  ", _lstrip_("  hello  ", PyNone.INSTANCE));
    }

    @Test
    public void withChars() {
      assertEquals("hello---", _lstrip_("---hello---", "-"));
      assertEquals("hello_-", _lstrip_("-_hello_-", "_-"));
      assertEquals("", _lstrip_("aaa", "a"));
      assertEquals("cba", _lstrip_("abcba", "ab"));
      assertEquals("  hello", _lstrip_("  hello", ""));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals("😁hello", _lstrip_("😀😁hello", "😀"));
    }
  }

  @Nested
  final class Rstrip {

    @Test
    public void defaultWhitespace() {
      assertEquals("  hello", _rstrip_("  hello  "));
      assertEquals("hello", _rstrip_("hello"));
      assertEquals("", _rstrip_(""));
      assertEquals("", _rstrip_("   "));
      assertEquals(" a b", _rstrip_(" a b \t\n"));
    }

    @Test
    public void unicodeWhitespace() {
      assertEquals("\u00a0hello", _rstrip_("\u00a0hello\u00a0"));
      assertEquals("hello", _rstrip_("hello\u2003\u0085"));
    }

    @Test
    public void withNone() {
      assertEquals("  hello", _rstrip_("  hello  ", PyNone.INSTANCE));
    }

    @Test
    public void withChars() {
      assertEquals("---hello", _rstrip_("---hello---", "-"));
      assertEquals("-_hello", _rstrip_("-_hello_-", "_-"));
      assertEquals("", _rstrip_("aaa", "a"));
      assertEquals("abc", _rstrip_("abcba", "ab"));
      assertEquals("hello  ", _rstrip_("hello  ", ""));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals("hello😁", _rstrip_("hello😁😀", "😀"));
    }
  }

  @Nested
  final class Replace {

    @Test
    public void basicReplacement() {
      assertEquals("hello Orvet",
          _replace_("hello world", "world", "Orvet"));
      assertEquals("hello",
          _replace_("hello", "x", "y"));
      assertEquals("",
          _replace_("", "a", "b"));
      assertEquals("xyz",
          _replace_("abc", "abc", "xyz"));
    }

    @Test
    public void emptyReplacement() {
      assertEquals("ac",
          _replace_("abc", "b", ""));
      assertEquals("",
          _replace_("aaa", "a", ""));
    }

    @Test
    public void overlappingMatchesAreNotReused() {
      assertEquals("bb",
          _replace_("aaaa", "aa", "b"));
      assertEquals("ba",
          _replace_("aaa", "aa", "b"));
    }

    @Test
    public void replacementIsNotRescanned() {
      assertEquals("aaaa",
          _replace_("aa", "a", "aa"));
      assertEquals("aXXbXXc",
          _replace_("aXbXc", "X", "XX"));
    }

    @Test
    public void count() {
      assertEquals("bba",
          _replace_("aaa", "a", "b", 2L));
      assertEquals("hello",
          _replace_("hello", "h", "x", 0L));
      assertEquals("xxx",
          _replace_("aaa", "a", "x", -1L));
      assertEquals("xxx",
          _replace_("aaa", "a", "x", -5L));
      assertEquals("xxx",
          _replace_("aaa", "a", "x", 100L));
      assertEquals("heLlo",
          _replace_("hello", "l", "L", 1L));
    }

    @Test
    public void emptyPattern() {
      assertEquals("-a-b-c-",
          _replace_("abc", "", "-"));
      assertEquals("x",
          _replace_("", "", "x"));
      assertEquals("-a-bc",
          _replace_("abc", "", "-", 2L));
      assertEquals("abc",
          _replace_("abc", "", "-", 0L));
      assertEquals("-abc",
          _replace_("abc", "", "-", 1L));
      assertEquals("-a-b-c-",
          _replace_("abc", "", "-", 10L));
      assertEquals("-a-b-c-",
          _replace_("abc", "", "-", -1L));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals("a!b",
          _replace_("a😀b", "😀", "!"));
      // the empty pattern matches between code points, never between surrogates
      assertEquals("-a-😀-",
          _replace_("a😀", "", "-"));
    }
  }

  @Nested
  final class Startswith {

    @Test
    public void basic() {
      assertEquals(true,
          _startswith_("hello world", "hello"));
      assertEquals(true,
          _startswith_("hello", "hello"));
      assertEquals(false,
          _startswith_("hello", "world"));
      assertEquals(false,
          _startswith_("hello", "hello world"));
    }

    @Test
    public void emptyStrings() {
      assertEquals(true, _startswith_("hello", ""));
      assertEquals(true, _startswith_("", ""));
      assertEquals(false, _startswith_("", "a"));
    }

    @Test
    public void start() {
      assertEquals(true,
          _startswith_("hello world", "world", 6L));
      assertEquals(false,
          _startswith_("hello", "he", 2L));
      assertEquals(true,
          _startswith_("hello", "he", -5L));
      assertEquals(true,
          _startswith_("hello", "lo", -2L));
      assertEquals(true,
          _startswith_("hello", "h", -100L));
      assertEquals(false,
          _startswith_("hello", "h", 10L));
    }

    @Test
    public void startAtOrPastTheEnd() {
      assertEquals(true,
          _startswith_("hello", "", 5L));
      assertEquals(false,
          _startswith_("hello", "", 6L));
    }

    @Test
    public void startAndEnd() {
      assertEquals(true,
          _startswith_("hello", "e", 1L, 2L));
      assertEquals(false,
          _startswith_("hello", "el", 1L, 2L));
      assertEquals(false,
          _startswith_("hello", "hello", 0L, 3L));
      assertEquals(false,
          _startswith_("hello", "h", 0L, 0L));
      assertEquals(true,
          _startswith_("hello", "", 0L, 0L));
      assertEquals(false,
          _startswith_("hello", "", 3L, 2L));
    }

    @Test
    public void tuple() {
      assertEquals(true,
          _startswith_("hello", new PyTuple2("x", "he")));
      assertEquals(false,
          _startswith_("hello", new PyTuple2("x", "y")));
      assertEquals(true,
          _startswith_("hello world", new PyTuple2("x", "world"), 6L));
      assertEquals(true,
          _startswith_("hello", new PyTuple2("", "x")));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals(true,
          _startswith_("😀a", "😀"));
      // indexes are expressed in code points
      assertEquals(true,
          _startswith_("😀a", "a", 1L));
    }

    @Test
    public void startswithTupleShortCircuit() {
      assertEquals(true,
          _startswith_("foo", TupleIntrinsics.fromArray("f", 1L)));
      assertEquals(true,
          _startswith_("foo", TupleIntrinsics.fromArray("x", "f")));
    }

    @Test
    public void startswithTupleInvalidElement() {
      assertThrows(PyTypeError.class,
          () -> _startswith_("foo", TupleIntrinsics.fromArray("x", 1L)));
    }


    @Test
    public void emptyPrefixOrSuffixTuple() {
      assertEquals(false,
          _startswith_("foo", TupleIntrinsics.empty()));
    }
  }

  @Nested
  final class Endswith {

    @Test
    public void basic() {
      assertEquals(true,
          _endswith_("hello world", "world"));
      assertEquals(true,
          _endswith_("hello", "hello"));
      assertEquals(false,
          _endswith_("hello", "world"));
      assertEquals(false,
          _endswith_("hello", "xhello"));
    }

    @Test
    public void emptyStrings() {
      assertEquals(true, _endswith_("hello", ""));
      assertEquals(true, _endswith_("", ""));
      assertEquals(false, _endswith_("", "a"));
    }

    @Test
    public void start() {
      assertEquals(true,
          _endswith_("hello", "lo", -2L));
      assertEquals(false,
          _endswith_("hello", "o", 100L));
      assertEquals(true,
          _endswith_("hello", "", 5L));
      assertEquals(false,
          _endswith_("hello", "", 6L));
    }

    @Test
    public void startAndEnd() {
      assertEquals(true,
          _endswith_("hello world", "hello", 0L, 5L));
      assertEquals(false,
          _endswith_("hello", "lo", 0L, 3L));
      assertEquals(true,
          _endswith_("hello", "el", 0L, 3L));
      assertEquals(true,
          _endswith_("hello", "o", 0L, 100L));
      assertEquals(true,
          _endswith_("hello", "h", 0L, 1L));
    }

    @Test
    public void negativeEnd() {
      assertEquals(false,
          _endswith_("hello", "lo", 0L, -1L));
      assertEquals(true,
          _endswith_("hello", "ll", 0L, -1L));
    }

    @Test
    public void tuple() {
      assertEquals(true,
          _endswith_("hello", new PyTuple2("x", "lo")));
      assertEquals(false,
          _endswith_("hello", new PyTuple2("x", "y")));
      assertEquals(true,
          _endswith_("hello", new PyTuple2("x", "hell"), 0L, 4L));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals(true,
          _endswith_("a😀", "😀"));
      // indexes are expressed in code points
      assertEquals(true,
          _endswith_("a😀b", "😀", 0L, 2L));
    }

    @Test
    public void endswithTupleShortCircuit() {
      assertEquals(true,
          _endswith_("foo",
              TupleIntrinsics.fromArray("o", 1L)));

      assertEquals(true,
          _endswith_("foo", TupleIntrinsics.fromArray("x", "o")));
    }

    @Test
    public void endswithTupleInvalidElement() {
      assertThrows(PyTypeError.class,
          () -> _endswith_("foo", TupleIntrinsics.fromArray("x", 1L)));
    }

    @Test
    public void emptyPrefixOrSuffixTuple() {
      assertEquals(false,
          _endswith_("foo", TupleIntrinsics.empty()));
    }
  }

  @Nested
  final class Count {

    @Test
    public void basic() {
      assertEquals(1L, _count_("banana", "ana"));
      assertEquals(3L, _count_("banana", "a"));
      assertEquals(0L, _count_("banana", "xyz"));
      assertEquals(0L, _count_("abc", "abcd"));
      assertEquals(0L, _count_("", "a"));
    }

    @Test
    public void matchesDoNotOverlap() {
      assertEquals(2L, _count_("aaaa", "aa"));
      assertEquals(1L, _count_("aaa", "aa"));
    }

    @Test
    public void emptyPattern() {
      assertEquals(4L, _count_("abc", ""));
      assertEquals(1L, _count_("", ""));
      assertEquals(3L, _count_("abc", "", 1L));
      assertEquals(1L, _count_("abc", "", 3L));
      assertEquals(0L, _count_("abc", "", 4L));
      assertEquals(1L, _count_("abc", "", 0L, 0L));
      assertEquals(0L, _count_("abc", "", 2L, 1L));
    }

    @Test
    public void startAndEnd() {
      assertEquals(2L, _count_("banana", "a", 2L, 6L));
      assertEquals(0L, _count_("banana", "a", 5L, 2L));
      assertEquals(1L, _count_("banana", "an", 1L, 4L));
      assertEquals(1L, _count_("abcabc", "abc", 1L));
    }

    @Test
    public void negativeAndOutOfRangeIndexes() {
      assertEquals(1L, _count_("banana", "a", -2L));
      assertEquals(2L, _count_("banana", "a", 0L, -1L));
      assertEquals(3L, _count_("aaa", "a", -100L, 100L));
      assertEquals(0L, _count_("aaa", "a", 10L));
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals(2L, _count_("a😀😀", "😀"));
      // empty pattern counts code points + 1, not UTF-16 chars + 1
      assertEquals(2L, _count_("😀", ""));
    }
  }

  @Nested
  final class Isdigit {

    @Test
    public void asciiDigits() {
      assertEquals(true, _isdigit_("0"));
      assertEquals(true, _isdigit_("12345"));
    }

    @Test
    public void unicodeDigits() {
      assertEquals(true, _isdigit_("²"));
      assertEquals(true, _isdigit_("٣"));
      assertEquals(true, _isdigit_("\u00b2\u00b3"));
      assertEquals(true, _isdigit_("\u0660\u0661\u0662"));
      assertEquals(true, _isdigit_("\uff11\uff12\uff13")); // full-width
      assertEquals(true, _isdigit_("\u2460"));             // circled digit one
    }

    @Test
    public void nonBmpDigit() {
      assertEquals(true, _isdigit_("\uD835\uDFCE")); // MATHEMATICAL BOLD DIGIT ZERO
    }

    @Test
    public void numericButNotDigit() {
      assertEquals(false, _isdigit_("½"));
      assertEquals(false, _isdigit_("\u2167")); // Roman numeral eight
      assertEquals(false, _isdigit_("\u4e00")); // CJK ideograph "one"
    }

    @Test
    public void notDigits() {
      assertEquals(false, _isdigit_(""));
      assertEquals(false, _isdigit_("12a"));
      assertEquals(false, _isdigit_(" 12"));
      assertEquals(false, _isdigit_("12\n"));
      assertEquals(false, _isdigit_("1.5"));
      assertEquals(false, _isdigit_("-1"));
      assertEquals(false, _isdigit_("1_000"));
      assertEquals(false, _isdigit_("😀"));
    }

    @Test
    public void decimalDigits() {
      assertEquals(true, _isdigit_("0123456789"));
      assertEquals(true, _isdigit_("١٢٣"));
      assertEquals(true, _isdigit_("१२३"));
    }

    @Test
    public void nonDecimalDigits() {
      assertEquals(true, _isdigit_("²"));
      assertEquals(true, _isdigit_("³"));
      assertEquals(true, _isdigit_("⁹"));
      assertEquals(true, _isdigit_("\u1369"));
      assertEquals(true, _isdigit_("\u2085"));
    }

    @Test
    public void numericCharactersAreNotNecessarilyDigits() {
      assertEquals(false, _isdigit_("½"));
      assertEquals(false, _isdigit_("⅕"));
      assertEquals(false, _isdigit_("\u17f1"));
    }

    @Test
    public void emptyStringIsNotDigit() {
      assertEquals(false, _isdigit_(""));
    }

    @Test
    public void mixedStringIsNotDigit() {
      assertEquals(false, _isdigit_("12a"));
      assertEquals(false, _isdigit_("²a"));
    }
  }

  @Nested
  final class Isalnum {

    @Test
    public void lettersAndDigits() {
      assertEquals(true, _isalnum_("abc123"));
      assertEquals(true, _isalnum_("hello"));
      assertEquals(true, _isalnum_("123"));
      assertEquals(true, _isalnum_("a"));
      assertEquals(true, _isalnum_("1"));
    }

    @Test
    public void unicodeLettersAndNumbers() {
      assertEquals(true, _isalnum_("café"));
      assertEquals(true, _isalnum_("ß"));
      assertEquals(true, _isalnum_("\u4e00"));  // CJK ideograph
      assertEquals(true, _isalnum_("٣"));
      assertEquals(true, _isalnum_("²"));
      assertEquals(true, _isalnum_("½"));       // numeric, not a digit
      assertEquals(true, _isalnum_("\u2167"));  // Roman numeral eight
    }

    @Test
    public void notAlphanumeric() {
      assertEquals(false, _isalnum_(""));
      assertEquals(false, _isalnum_("hello world"));
      assertEquals(false, _isalnum_("abc "));
      assertEquals(false, _isalnum_("a\n"));
      assertEquals(false, _isalnum_("a_1"));
      assertEquals(false, _isalnum_("_"));
      assertEquals(false, _isalnum_("😀"));
      assertEquals(false, _isalnum_("a😀"));
    }
  }

  @Nested
  final class Isspace {

    @Test
    public void asciiWhitespace() {
      assertEquals(true, _isspace_(" "));
      assertEquals(true, _isspace_(" \t\n"));
      assertEquals(true, _isspace_("\r\u000b\u000c"));
    }

    @Test
    public void unicodeWhitespace() {
      assertEquals(true, _isspace_("\u0085"));
      assertEquals(true, _isspace_("\u001c"));
      assertEquals(true, _isspace_("\u001d\u001e\u001f"));
      assertEquals(true, _isspace_("\u00a0"));
      assertEquals(true, _isspace_("\u2003"));
      assertEquals(true, _isspace_("\u2007")); // figure space
      assertEquals(true, _isspace_("\u202f")); // narrow no-break space
      assertEquals(true, _isspace_("\u2028\u2029"));
      assertEquals(true, _isspace_("\u3000"));
    }

    @Test
    public void notWhitespace() {
      assertEquals(false, _isspace_(""));
      assertEquals(false, _isspace_(" a "));
      assertEquals(false, _isspace_("a"));
      assertEquals(false, _isspace_("\u200b")); // zero width space
      assertEquals(false, _isspace_("\ufeff")); // BOM / zero width no-break space
      assertEquals(false, _isspace_(" \u200b "));
    }
  }

  @Nested
  final class Islower {

    @Test
    public void lowercase() {
      assertEquals(true, _islower_("hello"));
      assertEquals(true, _islower_("a"));
      assertEquals(true, _islower_("hello 123!"));
      assertEquals(true, _islower_("éà"));
      assertEquals(true, _islower_("ß"));
      assertEquals(true, _islower_("hello\n"));
      assertEquals(true, _islower_("_a_"));
      assertEquals(true, _islower_("a😀"));
    }

    @Test
    public void notLowercase() {
      assertEquals(false, _islower_(""));
      assertEquals(false, _islower_("Hello"));
      assertEquals(false, _islower_("HELLO"));
      assertEquals(false, _islower_("aB"));
      assertEquals(false, _islower_("abc DEF"));
      assertEquals(false, _islower_("123 !"));
      assertEquals(false, _islower_("1"));
      assertEquals(false, _islower_(" "));
      assertEquals(false, _islower_("😀"));
    }

    @Test
    public void titlecaseLetterIsNeitherLowerNorUpper() {
      assertEquals(false, _islower_("\u01c5")); // LATIN CAPITAL LETTER D WITH SMALL LETTER Z WITH CARON
      assertEquals(false, _islower_("a\u01c5"));
    }
  }

  @Nested
  final class Isupper {

    @Test
    public void uppercase() {
      assertEquals(true, _isupper_("HELLO"));
      assertEquals(true, _isupper_("A"));
      assertEquals(true, _isupper_("HELLO 123!"));
      assertEquals(true, _isupper_("ÉÀ"));
      assertEquals(true, _isupper_("AB CD"));
      assertEquals(true, _isupper_("A\n"));
      assertEquals(true, _isupper_("\u0130"));  // LATIN CAPITAL LETTER I WITH DOT ABOVE
      assertEquals(true, _isupper_("\u1e9e"));  // LATIN CAPITAL LETTER SHARP S
    }

    @Test
    public void notUppercase() {
      assertEquals(false, _isupper_(""));
      assertEquals(false, _isupper_("Hello"));
      assertEquals(false, _isupper_("hello"));
      assertEquals(false, _isupper_("Ab"));
      assertEquals(false, _isupper_("123 !"));
      assertEquals(false, _isupper_("1"));
      assertEquals(false, _isupper_(" "));
      assertEquals(false, _isupper_("ß"));
      assertEquals(false, _isupper_("😀"));
    }

    @Test
    public void titlecaseLetterIsNeitherLowerNorUpper() {
      assertEquals(false, _isupper_("\u01c5"));
      assertEquals(false, _isupper_("A\u01c5"));
    }
  }

  @Nested
  final class Title {

    @Test
    public void basic() {
      assertEquals("Hello World", _title_("hello world"));
      assertEquals("Hello", _title_("HELLO"));
      assertEquals("Hello World", _title_("HELLO WORLD"));
      assertEquals("Hello World", _title_("hELLO wORLD"));
      assertEquals("", _title_(""));
      assertEquals("A", _title_("a"));
    }

    @Test
    public void wordBoundaries() {
      // any uncased character starts a new word
      assertEquals("They'Re Here", _title_("they're HERE"));
      assertEquals("O'Neil", _title_("o'neil"));
      assertEquals("Hello-World", _title_("hello-world"));
      assertEquals("Hello_World", _title_("hello_world"));
      assertEquals("Hello   World", _title_("hello   world"));
      assertEquals(" Leading", _title_(" leading"));
      assertEquals("\tTab", _title_("\ttab"));
    }

    @Test
    public void digits() {
      assertEquals("123Abc", _title_("123abc"));
      assertEquals("Abc123Def", _title_("abc123def"));
      assertEquals("1St", _title_("1st"));
      assertEquals("123", _title_("123"));
    }

    @Test
    public void specialCaseMappings() {
      assertEquals("Straße", _title_("straße"));
      assertEquals("Ss", _title_("ß"));          // titlecase of ß is "Ss"
      assertEquals("\u01c5", _title_("\u01c6")); // dž -> Dž (titlecase digraph)
      assertEquals("Fish", _title_("\ufb01sh")); // ﬁ ligature -> "Fi"
    }

    @Test
    public void finalSigma() {
      assertEquals("\u0391\u03c2", _title_("\u0391\u03a3")); // ΑΣ -> Ας
    }

    @Test
    public void nonBmpCharacters() {
      // Deseret: U+10428 (small) -> U+10400 (capital) for the first letter only
      assertEquals("\uD801\uDC00\uD801\uDC28",
          _title_("\uD801\uDC28\uD801\uDC28"));
    }
  }

  @Nested
  final class Casefold {

    @Test
    public void ascii() {
      assertEquals("hello", _casefold_("HELLO"));
      assertEquals("hello world", _casefold_("Hello WORLD"));
      assertEquals("", _casefold_(""));
      assertEquals("123 !", _casefold_("123 !"));
    }

    @Test
    public void multiCharacterExpansions() {
      assertEquals("strasse", _casefold_("Straße"));
      assertEquals("ss", _casefold_("\u1e9e"));            // capital sharp s
      assertEquals("ffi", _casefold_("ﬃ"));
      assertEquals("st", _casefold_("\ufb06"));            // ﬆ ligature
      assertEquals("\u02bcn", _casefold_("\u0149"));       // ŉ
      assertEquals("j\u030c", _casefold_("\u01f0"));       // ǰ
    }

    @Test
    public void greekSigma() {
      assertEquals("οσ", _casefold_("ΟΣ"));
      assertEquals("\u03c3", _casefold_("\u03c2"));        // final sigma -> sigma
      assertEquals("\u03c3", _casefold_("\u03a3"));
    }

    @Test
    public void turkishDottedAndDotlessI() {
      assertEquals("i\u0307", _casefold_("\u0130"));
      assertEquals("\u0131", _casefold_("\u0131"));
    }

    @Test
    public void compatibilityCharacters() {
      assertEquals("k", _casefold_("\u212a"));             // Kelvin sign
      assertEquals("\u00e5", _casefold_("\u212b"));        // Angstrom sign
      assertEquals("\u03bc", _casefold_("\u00b5"));        // micro sign
      assertEquals("s", _casefold_("\u017f"));             // long s
      assertEquals("\u01c6", _casefold_("\u01c5"));        // titlecase dž
    }

    @Test
    public void nonBmpCharacters() {
      assertEquals("\uD801\uDC28", _casefold_("\uD801\uDC00")); // Deseret
      assertEquals("😀", _casefold_("😀"));
    }
  }

  @Nested
  final class Splitlines {

    @Test
    public void basic() {
      assertEquals("['first', 'second', 'third']",
          repr(_splitlines_("first\nsecond\r\nthird")));
      assertEquals("['first']",
          repr(_splitlines_("first\n")));
      assertEquals("[]",
          repr(_splitlines_("")));
      assertEquals("['abc']",
          repr(_splitlines_("abc")));
    }

    @Test
    public void emptyLines() {
      assertEquals("['']",
          repr(_splitlines_("\n")));
      assertEquals("['', '']",
          repr(_splitlines_("\n\n")));
      assertEquals("['a', '', 'b']",
          repr(_splitlines_("a\n\nb")));
      assertEquals("['a', 'b', '']",
          repr(_splitlines_("a\nb\n\n")));
      assertEquals("['', '']",
          repr(_splitlines_("\r\n\r\n")));
      assertEquals("['a', '', 'b']",
          repr(_splitlines_("a\r\n\r\nb")));
    }

    @Test
    public void carriageReturnHandling() {
      assertEquals("['a', 'b']",
          repr(_splitlines_("a\rb")));
      assertEquals("['a']",
          repr(_splitlines_("a\r\n")));
      // "\n\r" is two line breaks, "\r\n" is only one
      assertEquals("['a', '']",
          repr(_splitlines_("a\n\r")));
      assertEquals("['a', '', 'b']",
          repr(_splitlines_("a\r\r\nb")));
    }

    @Test
    public void otherLineBoundaries() {
      assertEquals("['first', 'second']",
          repr(_splitlines_("first\u2028second")));
      assertEquals("['a', 'b']",
          repr(_splitlines_("a\u2029b")));
      assertEquals("['a', 'b']",
          repr(_splitlines_("a\u0085b")));
      assertEquals("['a', 'b', 'c']",
          repr(_splitlines_("a\u000bb\u000cc")));
      assertEquals("['a', 'b', 'c', 'd']",
          repr(_splitlines_("a\u001cb\u001dc\u001ed")));
    }

    @Test
    public void otherWhitespaceIsNotALineBoundary() {
      assertEquals(new PyList<>("a\u00a0b"), _splitlines_("a\u00a0b"));
      assertEquals(new PyList<>("a b c"), _splitlines_("a b c"));
    }

    @Test
    public void keepends() {
      assertEquals("['first\\n', 'second']",
          repr(_splitlines_("first\nsecond", true)));
      assertEquals("['first\\r\\n', 'second']",
          repr(_splitlines_("first\r\nsecond", true)));
      assertEquals("['a\\r', 'b']",
          repr(_splitlines_("a\rb", true)));
      assertEquals("['a\\n']",
          repr(_splitlines_("a\n", true)));
      assertEquals("['\\n', '\\n']",
          repr(_splitlines_("\n\n", true)));
      assertEquals("[]",
          repr(_splitlines_("", true)));
      assertEquals("['abc']",
          repr(_splitlines_("abc", true)));
    }

    @Test
    public void keependsFalseIsTheDefault() {
      assertEquals("['first', 'second']",
          repr(_splitlines_("first\nsecond", false)));
    }
  }


  /// Checks that the method table is reachable from Python source, with every overload.
  @Nested
  public final class ThroughMethodCalls {
    @Test
    public void everyMethodIsReachableFromPythonSource() {
      var context = run("""
          text = "hello world"
          upper = text.upper()
          lower = "HELLO".lower()
          swapped = "Hello".swapcase()
          capitalized = "hello WORLD".capitalize()
          found = text.find("o")
          found_from = text.find("o", 5)
          found_range = text.find("o", 5, 8)
          last = text.rfind("o")
          last_from = text.rfind("o", 5)
          last_range = text.rfind("o", 0, 5)
          idx = text.index("world")
          idx_from = text.index("o", 5)
          idx_range = text.index("o", 5, 8)
          ridx = text.rindex("o")
          ridx_from = text.rindex("o", 0, 5)
          ridx_range = text.rindex("l", 0, 5)
          parts = "a,b,c".partition(",")
          rparts = "a,b,c".rpartition(",")
          joined = "-".join(["a", "b", "c"])
          unprefixed = "unhappy".removeprefix("un")
          unsuffixed = "happy!!".removesuffix("!!")
          padded = "42".zfill(5)
          is_ascii = "abc".isascii()
          is_alpha = "abc".isalpha()
          is_decimal = "123".isdecimal()
          """);

      assertEquals("HELLO WORLD", context.getGlobal("upper"));
      assertEquals("hello", context.getGlobal("lower"));
      assertEquals("hELLO", context.getGlobal("swapped"));
      assertEquals("Hello world", context.getGlobal("capitalized"));
      assertEquals(4L, context.getGlobal("found"));
      assertEquals(7L, context.getGlobal("found_from"));
      assertEquals(7L, context.getGlobal("found_range"));
      assertEquals(7L, context.getGlobal("last"));
      assertEquals(7L, context.getGlobal("last_from"));
      assertEquals(4L, context.getGlobal("last_range"));
      assertEquals(6L, context.getGlobal("idx"));
      assertEquals(7L, context.getGlobal("idx_from"));
      assertEquals(7L, context.getGlobal("idx_range"));
      assertEquals(7L, context.getGlobal("ridx"));
      assertEquals(4L, context.getGlobal("ridx_from"));
      assertEquals(3L, context.getGlobal("ridx_range"));
      assertEquals("('a', ',', 'b,c')", repr(context.getGlobal("parts")));
      assertEquals("('a,b', ',', 'c')", repr(context.getGlobal("rparts")));
      assertEquals("a-b-c", context.getGlobal("joined"));
      assertEquals("happy", context.getGlobal("unprefixed"));
      assertEquals("happy", context.getGlobal("unsuffixed"));
      assertEquals("00042", context.getGlobal("padded"));
      assertEquals(true, context.getGlobal("is_ascii"));
      assertEquals(true, context.getGlobal("is_alpha"));
      assertEquals(true, context.getGlobal("is_decimal"));
    }

    @Test
    public void errorsPropagateToTheCaller() {
      assertThrows(PyValueError.class, () -> run("'abc'.index('z')"));
      assertThrows(PyValueError.class, () -> run("'abc'.rindex('z')"));
      assertThrows(PyTypeError.class, () -> run("'abc'.find(1)"));
      assertThrows(PyValueError.class, () -> run("'a,b'.partition('')"));
    }
  }

  @Nested
  public final class Format {

    private static String format(String template, Object... args) {
      return (String) _format_(template, args);
    }

    private static Throwable failure(Executable executable) {
      return assertThrows(Throwable.class, executable);
    }

    @Test
    public void positionalFieldsAndEscapes() {
      assertEquals("x", format("x"));
      assertEquals("1 a", format("{} {}", 1L, "a"));
      assertEquals("x-y", format("{0}-{1}", "x", "y"));
      assertEquals("abab", format("{0}{0}", "ab"));
      assertEquals("1", format("{}", 1L, 2L));
      assertEquals("plain", format("plain", 1L));
      assertEquals("a{b1c}d", format("a{{b{0}c}}d", 1L));
      assertEquals("{}", format("{{}}"));
      assertEquals("{", format("{{"));
      assertEquals("}", format("}}"));
    }

    @Test
    public void integerSpecs() {
      assertEquals("   42", format("{:5}", 42L));
      assertEquals("42   ", format("{:<5}", 42L));
      assertEquals(" 42  ", format("{:^5}", 42L));
      assertEquals("00042", format("{:05}", 42L));
      assertEquals("-0042", format("{:05}", -42L));
      assertEquals("+0042", format("{:+05}", 42L));
      assertEquals("-**42", format("{:*=5}", -42L));
      assertEquals("-  42", format("{:=5}", -42L));
      assertEquals("+42", format("{:+d}", 42L));
      assertEquals(" 42", format("{: d}", 42L));
      assertEquals("3.000000", format("{:f}", 3L));  // float presentation types format an int
      assertEquals("000000ff", format("{:08x}", 255L));
    }

    @Test
    public void integerAlternateFormsAndRadixes() {
      assertEquals("0xff", format("{:#x}", 255L));
      assertEquals("0XFF", format("{:#X}", 255L));
      assertEquals("0o10", format("{:#o}", 8L));
      assertEquals("0b101", format("{:#b}", 5L));
      assertEquals("0x0000ff", format("{:#08x}", 255L));
      assertEquals("42", format("{:#d}", 42L));
      assertEquals("A", format("{:c}", 65L));
      assertEquals("\u0001", format("{:c}", true));
      assertEquals("4000000000000000", format("{:x}", BigInteger.TWO.pow(62)));
    }

    @Test
    public void integerGrouping() {
      assertEquals("1,234,567", format("{:,}", 1234567L));
      assertEquals("1_234_567", format("{:_}", 1234567L));
      assertEquals("00,001,234", format("{:010,}", 1234L));
      assertEquals("-0,001,234", format("{:010,}", -1234L));
      assertEquals("-1,234,567", format("{:,}", -1234567L));
      assertEquals("100,000,000,000,000,000,000", format("{:,}", BigInteger.TEN.pow(20)));
    }

    @Test
    public void booleanFields() {
      assertEquals("True", format("{}", true));
      assertEquals("    1", format("{:5}", true));   // non-empty spec formats a bool as an int
      assertEquals("1", format("{:d}", true));
      assertEquals("True", format("True", true));
    }

    @Test
    public void floatSpecs() {
      assertEquals("1.5", format("{}", 1.5));
      assertEquals("0.30000000000000004", format("{}", 0.1 + 0.2));
      assertEquals("0.30000000000000004", format("{:}", 0.1 + 0.2));  // no type/precision: repr
      assertEquals("0.3", format("{:.10}", 0.1 + 0.2));               // precision only: 'g'
      assertEquals("       1.5", format("{:10}", 1.5));
      assertEquals("3.141590", format("{:f}", 3.14159));
      assertEquals("3.14", format("{:.2f}", 3.14159));
      assertEquals("    3.14", format("{:8.2f}", 3.14159));
      assertEquals("-0003.14", format("{:08.2f}", -3.14159));
      assertEquals("3.", format("{:#.0f}", 3.0));
      assertEquals("1.234568e+04", format("{:e}", 12345.6789));
      assertEquals("1.235e+04", format("{:.3e}", 12345.6789));
      assertEquals("1.23457e+08", format("{:g}", 123456789.0));
      assertEquals("1E+20", format("{:G}", 1e20));
      assertEquals("25.000000%", format("{:%}", 0.25));
      assertEquals("25.0%", format("{:.1%}", 0.25));
      assertEquals("100000000000000000000.000000", format("{:f}", BigInteger.TEN.pow(20)));
    }

    @Test
    public void floatSpecialValuesAndZeroCoercion() {
      assertEquals("nan", format("{:f}", Double.NaN));
      assertEquals("NAN", format("{:F}", Double.NaN));
      assertEquals("+nan", format("{:+f}", Double.NaN));
      assertEquals("inf", format("{:f}", Double.POSITIVE_INFINITY));
      assertEquals("-inf", format("{:f}", Double.NEGATIVE_INFINITY));
      assertEquals("0000000nan", format("{:010f}", Double.NaN));
      assertEquals("-0.0", format("{}", -0.0));
      assertEquals("0.0", format("{:z}", -0.0));
      assertEquals("+0.0", format("{:+z}", -0.0));
      assertEquals("0.000000", format("{:zf}", -0.0));
      assertEquals("0.0", format("{:z}", 0.0));
    }

    @Test
    public void floatGrouping() {
      assertEquals("1,234,567.89", format("{:,.2f}", 1234567.891));
      assertEquals("1.23457e+06", format("{:,g}", 1234567.0));  // exponent form is not grouped
      assertEquals("1.234500e+03", format("{:,e}", 1234.5));
      assertEquals("001,234.50", format("{:010,.2f}", 1234.5));
      assertEquals("01,234,567.5", format("{:012,.1f}", 1234567.5));
    }

    @Test
    public void stringSpecs() {
      assertEquals("**ab***", format("{:*^7}", "ab"));
      assertEquals("a    ", format("{:<5}", "a"));
      assertEquals("    a", format("{:>5}", "a"));
      assertEquals("ab    ", format("{:6.2}", "abcdef"));
      assertEquals("ab", format("{:.2}", "abc"));
      assertEquals("x", format("{:s}", "x"));
      assertEquals("a0000", format("{:05}", "a"));   // '0' only defaults the fill for strings
      assertEquals("00a00", format("{:0^5}", "a"));
      assertEquals("☆☆☆☆a", format("{:☆>5}", "a"));
    }

    @Test
    public void conversions() {
      assertEquals("'x'", format("{!r}", "x"));
      assertEquals("x", format("{!s}", "x"));
      assertEquals("'\\xe9'", format("{!a}", "é"));
      assertEquals("     'x'", format("{!r:>8}", "x"));
      assertEquals("   1", format("{!s:>4}", 1L));
    }

    @Test
    public void itemAccessInFieldNames() {
      assertEquals("20", format("{0[1]}", new PyList<>(10L, 20L)));
      assertEquals("b", format("{0[1]}", "abc"));
      var dict = new PyDict<String, Object>();
      dict.put("name", "x");
      assertEquals("x", format("{0[name]}", dict));
      var intDict = new PyDict<Object, Object>();
      intDict.put(1L, "x");
      assertEquals("x", format("{0[1]}", intDict));
      assertEquals("b", format("{0[1][0]}", new PyList<>("a", new PyList<>("b"))));
    }

    @Test
    public void nestedSpecFields() {
      assertEquals("    42", format("{0:{1}}", 42L, "6d"));
      assertEquals("a    ", format("{:{}}", "a", 5L));
      assertEquals("    42", format("{0:{1}}", 42L, 6L));
      assertEquals("ab  ", format("{}{:{}}", "a", "b", 3L));  // one shared auto-numbering cursor
      assertEquals("a    ", format("{0!s:{1}}", "a", 5L));
      assertEquals("    2", format("{0[1]:>{1}}", new PyList<>(1L, 2L), 5L));
      // the trailing f is outside the field here: the spec is just ".{}"
      assertEquals("2.72f", format("{:.{}}f", 2.71828, 3L));
      assertEquals("2.718", format("{:.{}f}", 2.71828, 3L));
    }

    @Test
    public void argumentResolutionErrors() {
      assertEquals("Replacement index 0 out of range for positional args tuple",
          failure(() -> format("{}")).getMessage());
      assertEquals("Replacement index 1 out of range for positional args tuple",
          failure(() -> format("{}{}", 1L)).getMessage());
      assertEquals("Replacement index 2 out of range for positional args tuple",
          failure(() -> format("{2}", 1L)).getMessage());
      assertEquals("Too many decimal digits in format string",
          failure(() -> format("{99999999999999999999}")).getMessage());
      assertEquals("'name'", assertThrows(PyKeyError.class, () -> format("{name}")).getMessage());
      assertEquals("'a b'", assertThrows(PyKeyError.class, () -> format("{a b}")).getMessage());
    }

    @Test
    public void numberingModesCannotBeMixed() {
      assertEquals("cannot switch from automatic field numbering to manual field specification",
          failure(() -> format("{}{0}", 1L)).getMessage());
      assertEquals("cannot switch from manual field specification to automatic field numbering",
          failure(() -> format("{0}{}", 1L)).getMessage());
      assertEquals("cannot switch from automatic field numbering to manual field specification",
          failure(() -> format("{:.{1}f}", 3.14159, 2L)).getMessage());
      assertEquals("cannot switch from manual field specification to automatic field numbering",
          failure(() -> format("{0:{}}", 1L, 2L)).getMessage());
    }

    @Test
    public void malformedTemplateErrors() {
      assertEquals("Single '{' encountered in format string", failure(() -> format("{")).getMessage());
      assertEquals("Single '}' encountered in format string", failure(() -> format("}")).getMessage());
      assertEquals("expected '}' before end of string", failure(() -> format("{0")).getMessage());
      assertEquals("expected '}' before end of string", failure(() -> format("{x")).getMessage());
      assertEquals("unmatched '{' in format spec", failure(() -> format("{0:s")).getMessage());
      assertEquals("unexpected '{' in field name", failure(() -> format("{a{b}")).getMessage());
      assertEquals("end of string while looking for conversion specifier",
          failure(() -> format("{0!")).getMessage());
      assertEquals("Unknown conversion specifier x", failure(() -> format("{!x}", 1L)).getMessage());
      assertEquals("expected ':' after conversion specifier",
          failure(() -> format("{!s!r}", 1L)).getMessage());
      assertEquals("unmatched '{' in format spec", failure(() -> format("{0!}", 1L)).getMessage());
      assertEquals("'a'", failure(() -> format("{a.}", 1L)).getMessage());
      assertEquals("expected '}' before end of string", failure(() -> format("{a[x}")).getMessage());
      assertEquals("Only '.' or '[' may follow ']' in format field specifier",
          failure(() -> format("{0[1]s}", new PyList<>(10L, 20L))).getMessage());
      assertEquals("Empty attribute in format string", failure(() -> format("{0[]}", new PyList<>(1L))).getMessage());
    }

    @Test
    public void specErrors() {
      assertEquals("Invalid format specifier 'dd' for object of type 'int'",
          failure(() -> format("{:dd}", 1L)).getMessage());
      assertEquals("Invalid format specifier 'd5' for object of type 'int'",
          failure(() -> format("{:d5}", 1L)).getMessage());
      assertEquals("Format specifier missing precision", failure(() -> format("{:.}", 1L)).getMessage());
      assertEquals("unmatched '{' in format spec", failure(() -> format("{0:")).getMessage());
      assertEquals("Too many decimal digits in format string",
          failure(() -> format("{:99999999999999999999d}", 1L)).getMessage());
      assertEquals("Max string recursion exceeded",
          failure(() -> format("{0:{1:{2}}}", 42L, "5", "d")).getMessage());
    }

    @Test
    public void perTypeSpecErrors() {
      assertEquals("'=' alignment not allowed in string format specifier",
          failure(() -> format("{:=5}", "a")).getMessage());
      assertEquals("Sign not allowed in string format specifier",
          failure(() -> format("{:+}", "a")).getMessage());
      assertEquals("Alternate form (#) not allowed in string format specifier",
          failure(() -> format("{:#}", "a")).getMessage());
      assertEquals("Negative zero coercion (z) not allowed in string format specifier",
          failure(() -> format("{:z}", "a")).getMessage());
      assertEquals("Cannot specify ',' with 's'.", failure(() -> format("{:,}", "a")).getMessage());
      assertEquals("Unknown format code 'd' for object of type 'str'",
          failure(() -> format("{:d}", "a")).getMessage());
      assertEquals("Invalid format specifier 's5' for object of type 'str'",
          failure(() -> format("{:s5}", "ab")).getMessage());
      assertEquals("Negative zero coercion (z) not allowed in integer format specifier",
          failure(() -> format("{:z}", 42L)).getMessage());
      assertEquals("Precision not allowed in integer format specifier",
          failure(() -> format("{:.2d}", 1L)).getMessage());
      assertEquals("Cannot specify ',' with 'x'.", failure(() -> format("{:,x}", 255L)).getMessage());
      assertEquals("Cannot specify both ',' and '_'.", failure(() -> format("{:,_}", 1234L)).getMessage());
      assertEquals("Sign not allowed with integer format specifier 'c'",
          failure(() -> format("{:+c}", 65L)).getMessage());
      assertEquals("Alternate form (#) not allowed with integer format specifier 'c'",
          failure(() -> format("{:#c}", 65L)).getMessage());
      assertEquals("%c arg not in range(0x110000)",
          assertThrows(PyOverflowError.class, () -> format("{:c}", -1L)).getMessage());
      assertEquals("Unknown format code 's' for object of type 'int'",
          failure(() -> format("{:s}", 3L)).getMessage());
      assertEquals("Unknown format code 's' for object of type 'bool'",
          failure(() -> format("{:s}", true)).getMessage());
      assertEquals("Unknown format code 'd' for object of type 'float'",
          failure(() -> format("{:d}", 3.5)).getMessage());
      assertEquals("Invalid format specifier 'fq' for object of type 'float'",
          failure(() -> format("{:fq}", 1.0)).getMessage());
      assertEquals("Cannot specify ',' with 'n'.", failure(() -> format("{:,n}", 1234.5)).getMessage());
    }

    @Test
    public void unsupportedTypesAndAttributeAccess() {
      assertEquals("unsupported format string passed to NoneType.__format__",
          failure(() -> format("{:10}", PyNone.INSTANCE)).getMessage());
      assertEquals("unsupported format string passed to list.__format__",
          failure(() -> format("{:10}", new PyList<>(1L))).getMessage());
      assertEquals("attribute access in format fields is not supported yet",
          assertThrows(UnimplementedFeatureError.class, () -> format("{0.real}", 1L)).getMessage());
    }
  }

  @Test
  public void frozenSetStringAndRepr() {
    var empty = PyFrozenSet.of();
    var frozen = PyFrozenSet.of(PySet.of(1L, 2L));

    assertEquals("frozenset()", $str$(empty));
    assertEquals("frozenset({1, 2})", $str$(frozen));
    assertEquals("frozenset()", $repr$(empty));
    assertEquals("frozenset({1, 2})", $repr$(frozen));
  }
}