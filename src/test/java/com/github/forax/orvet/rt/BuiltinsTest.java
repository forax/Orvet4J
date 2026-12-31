package com.github.forax.orvet.rt;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.error.PyEOFError;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public final class BuiltinsTest {

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static String runCaptureOutput(String source) throws IOException {
    try (var out = new ByteArrayOutputStream();
         var printStream = new PrintStream(out)) {
      var originalOut = System.out;
      System.setOut(printStream);
      try {
        run(source);
      } finally {
        System.setOut(originalOut);
      }
      return out.toString();
    }
  }

  private static String stripTrailingNewline(String s) {
    return s.endsWith("\n") ? s.substring(0, s.length() - 1) : s;
  }

  /// Evaluate {@code expression} and return its repr (without the trailing newline)
  private static String reprOf(String expression) throws IOException {
    return stripTrailingNewline(runCaptureOutput("print(repr(" + expression + "))"));
  }

  /// Evaluate {@code expression} and return its str (as printed by {@code print})
  private static String strOf(String expression) throws IOException {
    return stripTrailingNewline(runCaptureOutput("print(" + expression + ")"));
  }

  private static void assertRaises(Class<? extends Throwable> expected, String source) {
    assertThrows(expected, () -> run(source));
  }


  @Nested
  public final class AsValues {
    private static final String FIVE_PYTHON_CALLEES = """
      def apply(fn, v):
          return fn(v)
      def a(x): return x
      def b(x): return x
      def c(x): return x
      def d(x): return x
      def e(x): return x
      apply(a, 1)
      apply(b, 1)
      apply(c, 1)
      apply(d, 1)
      apply(e, 1)
      """;

    @Test
    public void printAtAMegamorphicSite() throws IOException {
      assertEquals("hello\n", runCaptureOutput(FIVE_PYTHON_CALLEES + "apply(print, 'hello')\n"));
    }

    @Test
    public void fixedAndVariadicNativesAtAMegamorphicSite() throws IOException {
      assertEquals("3\n1 2\n", runCaptureOutput(FIVE_PYTHON_CALLEES + """
        print(apply(abs, -3))
        def apply2(fn, a, b):
            return fn(a, b)
        apply2(print, 1, 2)
        """));
    }

    @Test
    public void printAtAMonomorphicAndPolymorphicSite() throws IOException {
      assertEquals("1\n2 3\n", runCaptureOutput("""
        def apply(fn, v):
            return fn(v)
        apply(print, 1)
        def apply2(fn, a, b):
            return fn(a, b)
        apply2(print, 2, 3)
        """));
    }
  }


  @Nested
  public final class Input {
    /// Runs `source` with `System.in` reading `input` (UTF-8) and the output captured;
    /// both process-global streams are restored in `finally` so a failure does not leak them.
    private static String runWithInput(String input, String source) throws IOException {
      var originalIn = System.in;
      var originalOut = System.out;
      try (var in = new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8));
           var out = new ByteArrayOutputStream()) {
        System.setIn(in);
        System.setOut(new PrintStream(out, false, StandardCharsets.UTF_8));
        try {
          run(source);
        } finally {
          System.setIn(originalIn);
          System.setOut(originalOut);
        }
        return out.toString();
      }
    }

    @Test
    public void promptIsWrittenAndTheLineIsReturnedWithoutItsTerminator() throws IOException {
      assertEquals("What is your name? Hello Bob!\n",
          runWithInput("Bob\n", """
              name = input("What is your name? ")
              print("Hello", name + "!")
              """));
    }

    @Test
    public void promptIsOptional() throws IOException {
      assertEquals("x\n", runWithInput("x\n", "print(input())"));
    }

    @Test
    public void consecutiveCallsDoNotLoseBufferedInput() throws IOException {
      assertEquals("a\nb\nc\n",
          runWithInput("a\nb\nc\n", """
              print(input())
              print(input())
              print(input())
              """));
    }

    @Test
    public void lastLineWithoutTrailingNewline() throws IOException {
      assertEquals("a\nb\n",
          runWithInput("a\nb", """
              print(input())
              print(input())
              """));
    }

    @Test
    public void endOfStreamRaisesEOFError() {
      assertThrows(PyEOFError.class, () -> runWithInput("", "input()"));
      assertThrows(PyEOFError.class, () -> runWithInput("", "input()\ninput()"));
    }

    @Test
    public void nonAsciiInput() throws IOException {
      assertEquals("héllo wörld\n",
          runWithInput("héllo wörld\n", "print(input())"));
    }

    @Test
    public void promptIsPositionalOnly() {
      var exception = assertThrows(PyTypeError.class, () -> run("input(prompt='x')"));
      assertEquals("input() takes no keyword arguments", exception.getMessage());
    }

    @Test
    public void moreThanOneArgumentIsRejected() {
      assertThrows(PyTypeError.class, () -> run("input('a', 'b')"));
    }
  }


  @Nested
  public final class Abs {
    @Test
    public void booleansAndIntegers() throws IOException {
      assertEquals("1", strOf("abs(True)"));
      assertEquals("0", strOf("abs(False)"));
      assertEquals("5", strOf("abs(-5)"));
      assertEquals("5", strOf("abs(5)"));
      assertEquals("10", strOf("abs(-10)"));
    }

    @Test
    public void longMinValuePromotesToBigInteger() throws IOException {
      // abs(Long.MIN_VALUE) overflows if the result is kept as a long.
      assertEquals("9223372036854775808", reprOf("abs(-(2**63))"));
      assertEquals("100000000000000000000", reprOf("abs(-(10**20))"));
    }

    @Test
    public void floats() throws IOException {
      assertEquals("0.0", strOf("abs(-0.0)"));
      assertEquals("3.14", strOf("abs(-3.14)"));
    }

    @Test
    public void rejectsNonNumbers() {
      assertRaises(PyTypeError.class, "abs('x')");
      assertRaises(PyTypeError.class, "abs(None)");
    }

    @Test
    public void keywordsAreRejected() {
      var expection = Assertions.assertThrows(PyTypeError.class, () -> run("abs(x=1)\n"));
      assertEquals("abs() takes no keyword arguments", expection.getMessage());
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("abs()"), "abs()");
      assertEquals("abs() takes exactly one argument (0 given)", exception.getMessage(), "abs()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("abs(1, 2)"), "abs(1, 2)");
      assertEquals("abs() takes exactly one argument (2 given)", exception2.getMessage(), "abs(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("abs(x=1)"), "abs(x=1)");
      assertEquals("abs() takes no keyword arguments", exception3.getMessage(), "abs(x=1)");
    }
  }

  @Nested
  public final class AllAny {
    @Test
    public void emptyIterables() throws IOException {
      assertEquals("True", strOf("all([])"));
      assertEquals("True", strOf("all(())"));
      assertEquals("False", strOf("any([])"));
      assertEquals("False", strOf("any(())"));
    }

    @Test
    public void truthinessOfElements() throws IOException {
      assertEquals("True", strOf("all([1, 2, 3])"));
      assertEquals("False", strOf("all([1, 0, 3])"));
      assertEquals("True", strOf("any([0, '', 3])"));
      assertEquals("False", strOf("any([0, '', None])"));
    }

    @Test
    public void supportsStringsAndDictionaries() throws IOException {
      assertEquals("True", strOf("all('abc')"));
      assertEquals("False", strOf("any('')"));
      assertEquals("True", strOf("all({'a': 1, 'b': 2})"));
    }

    @Test
    public void rejectsNonIterables() {
      assertRaises(PyTypeError.class, "all(42)");
      assertRaises(PyTypeError.class, "any(None)");
    }

    @Test
    public void clinicArgumentErrors() {
      var exception1 = assertThrows(PyTypeError.class,
          () -> run("all()"), "all()");
      assertEquals("all() takes exactly one argument (0 given)", exception1.getMessage(), "all()");
      var exception4 = assertThrows(PyTypeError.class,
          () -> run("all(1, 2)"), "all(1, 2)");
      assertEquals("all() takes exactly one argument (2 given)", exception4.getMessage(), "all(1, 2)");
      var exception5 = assertThrows(PyTypeError.class,
          () -> run("all(iterable=[])"), "all(iterable=[])");
      assertEquals("all() takes no keyword arguments", exception5.getMessage(), "all(iterable=[])");
      var exception = assertThrows(PyTypeError.class,
          () -> run("any()"), "any()");
      assertEquals("any() takes exactly one argument (0 given)", exception.getMessage(), "any()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("any(1, 2)"), "any(1, 2)");
      assertEquals("any() takes exactly one argument (2 given)", exception2.getMessage(), "any(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("any(iterable=[])"), "any(iterable=[])");
      assertEquals("any() takes no keyword arguments", exception3.getMessage(), "any(iterable=[])");
    }
  }

  @Nested
  public final class Ascii {
    @Test
    public void escapesUnicodeAtDifferentWidths() throws IOException {
      assertEquals("'\\xe9'", strOf("ascii('é')"));
      assertEquals("'\\u03bb'", strOf("ascii('λ')"));
      assertEquals("'\\U0001f600'", strOf("ascii('😀')"));
    }

    @Test
    public void handlesNestedValues() throws IOException {
      assertEquals("[1, '\\xe9']", strOf("ascii([1, 'é'])"));
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("ascii()"), "ascii()");
      assertEquals("ascii() takes exactly one argument (0 given)", exception.getMessage(), "ascii()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("ascii(1, 2)"), "ascii(1, 2)");
      assertEquals("ascii() takes exactly one argument (2 given)", exception2.getMessage(), "ascii(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("ascii(object='x')"), "ascii(object='x')");
      assertEquals("ascii() takes no keyword arguments", exception3.getMessage());
    }
  }


  @Nested
  public final class Bool {
    @Test
    public void falsyValues() throws IOException {
      assertEquals("False", strOf("bool()"));
      assertEquals("False", strOf("bool(False)"));
      assertEquals("False", strOf("bool(0)"));
      assertEquals("False", strOf("bool(0.0)"));
      assertEquals("False", strOf("bool(-0.0)"));
      assertEquals("False", strOf("bool('')"));
      assertEquals("False", strOf("bool(None)"));
      assertEquals("False", strOf("bool([])"));
      assertEquals("False", strOf("bool({})"));
      assertEquals("False", strOf("bool(())"));
    }

    @Test
    public void truthyValues() throws IOException {
      assertEquals("True", strOf("bool(True)"));
      assertEquals("True", strOf("bool(1)"));
      assertEquals("True", strOf("bool(-1)"));
      assertEquals("True", strOf("bool(0.5)"));
      assertEquals("True", strOf("bool('x')"));
      assertEquals("True", strOf("bool([1])"));
      assertEquals("True", strOf("bool({'a': 1})"));
      assertEquals("True", strOf("bool((1,))"));
    }

    @Test
    public void rejectsMoreThanOneArgument() {
      assertRaises(PyTypeError.class, "bool(1, 2)");
    }
  }


  @Nested
  public final class CallableKind {
    @Test
    public void recognizesBuiltinsAndTypes() throws IOException {
      assertEquals("True", strOf("callable(abs)"));
      assertEquals("True", strOf("callable(int)"));
      assertEquals("True", strOf("callable(type(1))"));
    }

    @Test
    public void recognizesPythonFunctions() throws IOException {
      assertEquals("True", strOf("""
        callable(abs)
        """));

      assertEquals("True\nFalse\n", runCaptureOutput("""
        def identity(x):
            return x
        print(callable(identity))
        print(callable(42))
        """));
    }

    @Test
    public void ordinaryValuesAreNotCallable() throws IOException {
      assertEquals("False", strOf("callable(42)"));
      assertEquals("False", strOf("callable(None)"));
      assertEquals("False", strOf("callable([])"));
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("callable()"), "callable()");
      assertEquals("callable() takes exactly one argument (0 given)", exception.getMessage(), "callable()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("callable(1, 2)"), "callable(1, 2)");
      assertEquals("callable() takes exactly one argument (2 given)", exception2.getMessage(), "callable(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("callable(object=1)"), "callable(object=1)");
      assertEquals("callable() takes no keyword arguments", exception3.getMessage());
    }
  }


  @Nested
  public final class Chr {
    @Test
    public void convertsCodePoints() throws IOException {
      assertEquals("A", strOf("chr(65)"));
      assertEquals("é", strOf("chr(233)"));
      assertEquals("😀", strOf("chr(128512)"));
      assertEquals("'\\x00'", reprOf("chr(0)"));
      assertEquals("'\\U0010ffff'", reprOf("chr(1114111)"));
    }

    @Test
    public void rejectsOutOfRangeValues() {
      assertRaises(PyValueError.class, "chr(-1)");
      assertRaises(PyValueError.class, "chr(1114112)");
    }

    @Test
    public void rejectsNonIntegers() {
      assertRaises(PyTypeError.class, "chr(1.0)");
      assertRaises(PyTypeError.class, "chr('65')");
    }

    @Test
    public void noArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("chr()\n"));
      assertEquals("chr() takes exactly one argument (0 given)", exception.getMessage());
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("chr()"), "chr()");
      assertEquals("chr() takes exactly one argument (0 given)", exception.getMessage());
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("chr(1, 2)"), "chr(1, 2)");
      assertEquals("chr() takes exactly one argument (2 given)", exception2.getMessage());
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("chr(i=65)"), "chr(i=65)");
      assertEquals("chr() takes no keyword arguments", exception3.getMessage());
    }
  }


  @Nested
  public final class Dict {
    @Test
    public void empty() throws IOException {
      assertEquals("0", strOf("len(dict())"));
    }

    @Test
    public void copyConstructor() throws IOException {
      assertEquals("1\n2\n", runCaptureOutput("""
          d = {'a': 1, 'b': 2}
          c = dict(d)
          print(c['a'])
          print(c['b'])
          """));
    }

    @Test
    public void fromPairs() throws IOException {
      assertEquals("1\n2\n", runCaptureOutput("""
          d = dict([('a', 1), ('b', 2)])
          print(d['a'])
          print(d['b'])
          """));
    }

    @Test
    public void duplicateKeyLastWins() throws IOException {
      assertEquals("2", strOf("dict([('a', 1), ('a', 2)])['a']"));
    }

    @Test
    public void stringPairsAreSequences() throws IOException {
      assertEquals("b\nd\n", runCaptureOutput("""
          d = dict(['ab', 'cd'])
          print(d['a'])
          print(d['c'])
          """));
    }

    @Test
    public void pairLengthMustBeTwo() {
      //assertRaises(PyValueError.class, "dict([('a',)])");  // FIXME Not Yet supported
      // assertRaises(PyValueError.class, "dict([()])");     // FIXME Not Yet supported
      assertRaises(PyValueError.class, "dict(['abc'])");
    }

    @Test
    public void pairMustBeSequence() {
      assertRaises(PyTypeError.class, "dict([42])");
    }

    @Test
    public void tooManyArguments() {
      assertRaises(PyTypeError.class, "dict([], [])");
    }
  }


  @Nested
  public final class DivMod {
    @Test
    public void integerSignCombinations() throws IOException {
      assertEquals("(2, 1)", reprOf("divmod(7, 3)"));
      assertEquals("(-3, 2)", reprOf("divmod(-7, 3)"));
      assertEquals("(-3, -2)", reprOf("divmod(7, -3)"));
      assertEquals("(2, -1)", reprOf("divmod(-7, -3)"));
    }

    @Test
    public void booleans() throws IOException {
      assertEquals("(1, 0)", reprOf("divmod(True, True)"));
      assertEquals("(0, 0)", reprOf("divmod(False, True)"));
    }

    @Test
    public void bigIntegers() throws IOException {
      assertEquals("(33333333333333333333, 1)",
          reprOf("divmod(10**20, 3)"));
      assertEquals(
          "(9223372036854775808, 0)",
          reprOf("divmod(-(2**63), -1)"));
    }

    @Test
    public void floats() throws IOException {
      assertEquals("(3.0, 1.5)", reprOf("divmod(7.5, 2.0)"));
      assertEquals("(-4.0, 0.5)", reprOf("divmod(-7.5, 2.0)"));
      assertEquals("(-4.0, -0.5)", reprOf("divmod(7.5, -2.0)"));
      assertEquals("(3.0, -1.5)", reprOf("divmod(-7.5, -2.0)"));
    }

    @Test
    public void zeroIntegerDivisor() {
      var error = assertThrows(PyZeroDivisionError.class,
          () -> run("divmod(1, 0)"));
      assertEquals("integer division or modulo by zero",
          error.getMessage());
    }

    @Test
    public void zeroFloatDivisor() {
      var error = assertThrows(PyZeroDivisionError.class,
          () -> run("divmod(1.0, 0.0)"));
      assertEquals("float divmod()", error.getMessage());

      error = assertThrows(PyZeroDivisionError.class,
          () -> run("divmod(1, 0.0)"));
      assertEquals("float divmod()", error.getMessage());
    }

    @Test
    public void rejectsNonNumericOperands() {
      assertRaises(PyTypeError.class, "divmod('a', 1)");
      assertRaises(PyTypeError.class, "divmod(1, None)");
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("divmod(1)"), "divmod(1)");
      assertEquals("divmod expected 2 arguments, got 1", exception.getMessage(), "divmod(1)");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("divmod(1, 2, 3)"), "divmod(1, 2, 3)");
      assertEquals("divmod expected 2 arguments, got 3", exception2.getMessage(), "divmod(1, 2, 3)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("divmod(a=1, b=2)"), "divmod(a=1, b=2)");
      assertEquals("divmod() takes no keyword arguments", exception3.getMessage(), "divmod(a=1, b=2)");
    }
  }


  @Nested
  public final class Hash {
    @Test
    public void isStableForTheSameObject() throws IOException {
      assertEquals("True\n", runCaptureOutput("""
        value = "hello"
        print(hash(value) == hash(value))
        """));
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("hash()"), "hash()");
      assertEquals("hash() takes exactly one argument (0 given)", exception.getMessage());
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("hash(1, 2)"), "hash(1, 2)");
      assertEquals("hash() takes exactly one argument (2 given)", exception2.getMessage());
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("hash(object=1)"), "hash(object=1)");
      assertEquals("hash() takes no keyword arguments", exception3.getMessage());
    }
  }

  @Nested
  public final class Id {
    @Test
    public void isStableForTheSameObject() throws IOException {
      assertEquals("True\n", runCaptureOutput("""
        value = []
        print(id(value) == id(value))
        """));
    }

    @Test
    public void returnsAnInteger() throws IOException {
      assertEquals("<class 'int'>", strOf("type(id(None))"));
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("id()"), "id()");
      assertEquals("id() takes exactly one argument (0 given)", exception.getMessage());
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("id(1, 2)"), "id(1, 2)");
      assertEquals("id() takes exactly one argument (2 given)", exception2.getMessage());
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("id(object=1)"), "id(object=1)");
      assertEquals("id() takes no keyword arguments", exception3.getMessage());
    }
  }


  @Nested
  public final class Int {
    @Test
    public void noArguments() throws IOException {
      assertEquals("0", strOf("int()"));
    }

    @Test
    public void fromIntegersAndBooleans() throws IOException {
      assertEquals("1", strOf("int(True)"));
      assertEquals("0", strOf("int(False)"));
      assertEquals("42", strOf("int(42)"));
      assertEquals("100000000000000000000", strOf("int(10**20)"));
    }

    @Test
    public void floatsTruncateTowardZero() throws IOException {
      assertEquals("3", strOf("int(3.9)"));
      assertEquals("-3", strOf("int(-3.9)"));
      assertEquals("0", strOf("int(-0.0)"));
    }

    @Test
    public void nonFiniteFloats() {
      assertRaises(PyOverflowError.class, "int(1e309)");
      assertRaises(PyOverflowError.class, "int(-1e309)");
      assertRaises(PyValueError.class, "int(1e309 - 1e309)");
    }

    @Test
    public void stringsWithWhitespaceAndSigns() throws IOException {
      assertEquals("42", strOf("int(' 42 ')"));
      assertEquals("42", strOf("int('+42')"));
      assertEquals("-42", strOf("int('-42')"));
      assertEquals("31", strOf("int('  +0x1f  ', 0)"));
      assertEquals("-16", strOf("int('-0x10', 0)"));
    }

    @Test
    public void prefixedStringsWithBaseZero() throws IOException {
      assertEquals("10", strOf("int('0b1010', 0)"));
      assertEquals("15", strOf("int('0o17', 0)"));
      assertEquals("31", strOf("int('0x1f', 0)"));
    }

    @Test
    public void explicitBases() throws IOException {
      assertEquals("255", strOf("int('ff', 16)"));
      assertEquals("255", strOf("int('FF', 16)"));
      assertEquals("255", strOf("int('0xff', 16)"));
      assertEquals("5", strOf("int('101', 2)"));
      assertEquals("5", strOf("int('0b101', 2)"));
      assertEquals("35", strOf("int('z', 36)"));
    }

    @Test
    public void underscores() throws IOException {
      assertEquals("1000", strOf("int('1_000')"));
      assertEquals("255", strOf("int('0x_FF', 0)"));
      assertEquals("5", strOf("int('0b_101', 0)"));
    }

    @Test
    public void unicodeDecimalDigits() throws IOException {
      assertEquals("12", strOf("int('١٢')"));
    }

    @Test
    public void invalidStrings() {
      for (var value : new String[]{
          "", "+", "-", "1__0", "_1", "1_",
          "0x", "0b2", "12.3", "0xGG"}) {
        assertRaises(PyValueError.class, "int('" + value + "')");
      }
      // Leading zero not allowed when base 0 is requested.
      assertRaises(PyValueError.class, "int('010', 0)");
    }

    @Test
    public void invalidBases() {
      assertRaises(PyValueError.class, "int('10', -1)");
      assertRaises(PyValueError.class, "int('10', 1)");
      assertRaises(PyValueError.class, "int('10', 37)");
    }

    @Test
    public void twoArgumentsRequireString() {
      assertRaises(PyTypeError.class, "int(10, 2)");
    }

    @Test
    public void rejectsUnsupportedTypes() {
      assertRaises(PyTypeError.class, "int(None)");
    }

    @Test
    public void tooManyArguments() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("int(1, 2, 3)"), "int(1, 2, 3)");
      assertEquals("int() takes at most 2 arguments (3 given)", exception.getMessage(), "int(1, 2, 3)");
    }

    @Test
    public void clinicKeywordBindingErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("int(number=42)"), "int(number=42)");
      assertEquals("int() got an unexpected keyword argument 'number'", exception.getMessage(), "int(number=42)");

      var exception2 = assertThrows(PyTypeError.class,
          () -> run("int(1, number=2)"), "int(1, number=2)");
      assertEquals("int() got an unexpected keyword argument 'number'", exception2.getMessage(), "int(1, number=2)");

      var exception3 = assertThrows(PyTypeError.class,
          () -> run("int(base=16)"), "int(base=16)");
      assertEquals("int() missing string argument", exception3.getMessage(), "int(base=16)");
    }
  }


  @Nested
  public final class IsInstance {
    @Test
    public void expectedArgumentsTooFew() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("isinstance(1)\n"));
      assertEquals("isinstance expected 2 arguments, got 1", exception.getMessage());
    }

    @Test
    public void expectedArgumentsTooMany() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("isinstance(1, 2, 3)\n"));
      assertEquals("isinstance expected 2 arguments, got 3", exception.getMessage());
    }

    @Test
    public void isinstanceRejectsKeywords() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("isinstance(obj=1, classinfo=int)"), "isinstance(obj=1, classinfo=int)");
      assertEquals("isinstance() takes no keyword arguments", exception.getMessage(), "isinstance(obj=1, classinfo=int)");
    }
  }


  @Nested
  public final class IsSubclass {
    @Test
    public void issubclassArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("issubclass(1)"), "issubclass(1)");
      assertEquals("issubclass expected 2 arguments, got 1", exception.getMessage(), "issubclass(1)");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("issubclass(1, 2, 3)"), "issubclass(1, 2, 3)");
      assertEquals("issubclass expected 2 arguments, got 3", exception2.getMessage(), "issubclass(1, 2, 3)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("issubclass(cls=int, classinfo=int)"), "issubclass(cls=int, classinfo=int)");
      assertEquals("issubclass() takes no keyword arguments", exception3.getMessage(), "issubclass(cls=int, classinfo=int)");
    }
  }


  @Nested
  public final class Float {
    @Test
    public void noArguments() throws IOException {
      assertEquals("0.0", strOf("float()"));
    }

    @Test
    public void convertsNumbersAndStrings() throws IOException {
      assertEquals("1.0", strOf("float(True)"));
      assertEquals("0.0", strOf("float(False)"));
      assertEquals("42.0", strOf("float(42)"));
      assertEquals("-3.5", strOf("float('-3.5')"));
      assertEquals("1e+20", strOf("float(10**20)"));
    }

    @Test
    public void specialValuesAndAdditionalFormats() throws IOException {
      assertEquals("inf", strOf("float('Infinity')"));
      assertEquals("-inf", strOf("float('-inf')"));
      assertEquals("nan", strOf("float('NaN')"));
      assertEquals("1000.5", strOf("float('1_000.5')"));
      assertEquals("12.5", strOf("float('١٢.٥')"));
    }

    @Test
    public void largeIntegerOverflows() {
      assertRaises(PyOverflowError.class, "float(10**400)");
    }

    @Test
    public void invalidArguments() {
      assertRaises(PyValueError.class, "float('not a number')");
      assertRaises(PyValueError.class, "float('1__2')");
      assertRaises(PyTypeError.class, "float(None)");
      assertRaises(PyTypeError.class, "float(1, 2)");
    }
  }


  @Nested
  public final class Len {
    @Test
    public void stringsCountCodePoints() throws IOException {
      assertEquals("0", strOf("len('')"));
      assertEquals("5", strOf("len('hello')"));
      assertEquals("1", strOf("len('😀')"));
      assertEquals("3", strOf("len('a😀b')"));
    }

    @Test
    public void tuplesAndLists() throws IOException {
      assertEquals("0", strOf("len(())"));
      assertEquals("1", strOf("len((1,))"));
      assertEquals("2", strOf("len((1, 2))"));
      assertEquals("0", strOf("len([])"));
      assertEquals("2", strOf("len([1, 2])"));
    }

    @Test
    public void dicts() throws IOException {
      assertEquals("0", strOf("len({})"));
      assertEquals("1", strOf("len({'a': 1})"));
      assertEquals("2", strOf("len({'a': 1, 'b': 2})"));
    }

    @Test
    public void unsupportedTypes() {
      assertRaises(PyTypeError.class, "len(1)");
      assertRaises(PyTypeError.class, "len(None)");
    }

    @Test
    public void keywordsAreRejectedBeforeTheArityCheck() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("len(x=1, y=2)\n"));
      assertEquals("len() takes no keyword arguments", exception.getMessage());
    }

    @Test
    public void exactlyOneArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("len(1, 2)\n"));
      assertEquals("len() takes exactly one argument (2 given)", exception.getMessage());
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("len()"), "len()");
      assertEquals("len() takes exactly one argument (0 given)", exception.getMessage(), "len()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("len(1, 2)"), "len(1, 2)");
      assertEquals("len() takes exactly one argument (2 given)", exception2.getMessage(), "len(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("len(object=[])"), "len(object=[])");
      assertEquals("len() takes no keyword arguments", exception3.getMessage(), "len(object=[])");
    }
  }


  @Nested
  public final class ListConstructor {
    @Test
    public void emptyAndIterableConversions() throws IOException {
      assertEquals("[]", reprOf("list()"));
      assertEquals("[1, 2]", reprOf("list((1, 2))"));
      assertEquals("['a', '😀']", reprOf("list('a😀')"));
    }

    @Test
    public void rejectsNonIterables() {
      assertRaises(PyTypeError.class, "list(42)");
    }
  }


  @Nested
  public final class Max {
    @Test
    public void acceptsMultipleArguments() throws IOException {
      assertEquals("3", strOf("max(3, 1, 2)"));
    }

    @Test
    public void acceptsAnIterable() throws IOException {
      assertEquals("3", strOf("max((1, 2, 3))"));
      assertEquals("c", strOf("max('cab')"));
    }

    @Test
    public void rejectsEmptyIterables() {
      assertRaises(PyValueError.class, "max(())");
    }

    @Test
    public void rejectsMissingArguments() {
      assertRaises(PyTypeError.class, "max()");
    }

    @Test
    public void rejectsNonIterables() {
      assertRaises(PyTypeError.class, "max(None)");
    }
  }

  @Nested
  public final class Min {
    @Test
    public void acceptsMultipleArguments() throws IOException {
      assertEquals("1", strOf("min(3, 1, 2)"));
    }

    @Test
    public void acceptsAnIterable() throws IOException {
      assertEquals("1", strOf("min([3, 1, 2])"));
      assertEquals("a", strOf("min('cab')"));
    }

    @Test
    public void rejectsEmptyIterables() {
      assertRaises(PyValueError.class, "min([])");
    }

    @Test
    public void rejectsMissingArguments() {
      assertRaises(PyTypeError.class, "min()");
    }

    @Test
    public void rejectsNonIterables() {
      assertRaises(PyTypeError.class, "min(42)");
    }
  }

  @Nested
  public final class Sum {
    @Test
    public void sumsIntegersAndFloats() throws IOException {
      assertEquals("0", strOf("sum([])"));
      assertEquals("6", strOf("sum([1, 2, 3])"));
      assertEquals("3.5", strOf("sum([1.5, 2.0])"));
      assertEquals("3", strOf("sum([True, 2])"));
    }

    @Test
    public void supportsStartingValue() throws IOException {
      assertEquals("16", strOf("sum([1, 2, 3], 10)"));
      assertEquals("3.5", strOf("sum([], 3.5)"));
    }

    @Test
    public void promotesIntegerOverflow() throws IOException {
      assertEquals("9223372036854775809",
          strOf("sum([2**63, 1])"));
    }

    @Test
    public void compensatesFloatSummation() throws IOException {
      // Neumaier compensated summation (CPython 3.12+); the naive loop gives 0.9999999999999999
      assertEquals("1.0", strOf("sum([0.1] * 10)"));
      // the compensation survives catastrophic cancellation
      assertEquals("1.0", strOf("sum([1e16, 1.0, -1e16])"));
      assertEquals("20.0", strOf("sum([1.0, 1e100, 1.0, -1e100] * 10)"));
    }

    @Test
    public void convertsIntsToDoublesInFloatPhase() throws IOException {
      assertEquals("6.5", strOf("sum([1.5, 2, 3])"));
      assertEquals("6.5", strOf("sum([1, 2, 0.5, 3])"));
      assertEquals("3.0", strOf("sum([True, 2.0])"));
    }

    @Test
    public void rejectsIntTooLargeForFloatPhase() {
      assertRaises(PyOverflowError.class, "sum([1.0, 10**400])");
    }

    @Test
    public void concatenatesSequenceStarts() throws IOException {
      assertEquals("[1, 2]", strOf("sum([[1], [2]], [])"));
      assertEquals("[0, 1, 2]", strOf("sum([[1], [2]], [0])"));
      assertEquals("(9, 1, 2, 3)", strOf("sum([(1, 2), (3,)], (9,))"));
    }

    @Test
    public void rejectsStringLikeStarts() {
      var e = assertThrows(PyTypeError.class, () -> run("sum(['a', 'b'], '')"));
      assertEquals("sum() can't sum strings [use ''.join(seq) instead]", e.getMessage());
    }

    @Test
    public void rejectsNonNumericItemInFloatPhase() {
      var e = assertThrows(PyTypeError.class, () -> run("sum([1.0, 'x'])"));
      assertEquals("unsupported operand type(s) for +: 'float' and 'str'", e.getMessage());
    }

    @Test
    public void rejectsIncompatibleSequenceItem() {
      // a list start can only concatenate lists
      assertRaises(PyTypeError.class, "sum([42], [])");
    }

    @Test
    public void rejectsUnsupportedValues() {
      assertRaises(PyTypeError.class, "sum([1, 'x'])");
      assertRaises(PyTypeError.class, "sum([1], '0')");
      assertRaises(PyTypeError.class, "sum(42)");
    }

    @Test
    public void argumentCount() {
      assertRaises(PyTypeError.class, "sum()");
      assertRaises(PyTypeError.class, "sum([], 0, 1)");
    }

    @Test
    public void fastPathSelectionDependsOnInitialStart() throws IOException {
      assertEquals("1.0", strOf("sum([0.1] * 10, 0)"));
      assertEquals("2.000000000000001",
          strOf("sum([0.1] * 10, True)"));
    }

    @Test
    public void integerFastPathFallsBackOnOverflow() throws IOException {
      assertEquals(
          "9223372036854775808",
          strOf("sum([1], 9223372036854775807)"));
    }

    @Test
    public void floatFastPathFallsBackOnNonNumericItem() {
      assertRaises(PyTypeError.class, "sum([1.0, 'x'])");
    }

    @Test
    public void iteratorErrorPrecedesStartError() {
      var error = assertThrows(PyTypeError.class,
          () -> run("sum(42, '')"));
      assertEquals("'int' object is not iterable", error.getMessage());
    }

    @Test
    public void integerFastPathFallbackContinuesIteration() throws IOException {
      assertEquals(
          "9223372036854775810",
          strOf("sum([1, 2], 9223372036854775807)"));
    }

    @Test
    public void noArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum()\n"));
      assertEquals("sum() takes at least 1 positional argument (0 given)", exception.getMessage());
    }

    @Test
    public void tooManyPositionalArguments() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum([], 1, 2)\n"));
      assertEquals("sum() takes at most 2 arguments (3 given)", exception.getMessage());
    }

    @Test
    public void tooManyArgumentsWithAKeyword() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum([1], 5, start=2)\n"));
      assertEquals("sum() takes at most 2 arguments (3 given)", exception.getMessage());
    }

    @Test
    public void missingArgumentWhenOnlyKeywordsAreGiven() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum(start=0)\n"));
      assertEquals("sum() takes at least 1 positional argument (0 given)", exception.getMessage());
    }

    @Test
    public void positionalOnlyParameterPassedByKeyword() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum(iterable=[])\n"));
      assertEquals("sum() takes at least 1 positional argument (0 given)", exception.getMessage());
    }

    @Test
    public void positionalOnlyParameterPassedByKeywordAfterAnArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum([1], iterable=[2])\n"));
      assertEquals("sum() got an unexpected keyword argument 'iterable'", exception.getMessage());
    }

    @Test
    public void unexpectedKeywordArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum([], foo=1)\n"));
      assertEquals("sum() got an unexpected keyword argument 'foo'", exception.getMessage());
    }

    @Test
    public void unexpectedKeywordArgumentWithSuggestion() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum([], strt=0)\n"));
      assertEquals("sum() got an unexpected keyword argument 'strt'. Did you mean 'start'?", exception.getMessage());
    }

    @Test
    public void nonIterableFirstArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum(1)\n"));
      assertEquals("'int' object is not iterable", exception.getMessage());
    }

    @Test
    public void stringStart() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("sum([1, 2], 'x')\n"));
      assertEquals("sum() can't sum strings [use ''.join(seq) instead]", exception.getMessage());
    }

    @Test
    public void keywordStartIsStillAccepted() {
      var module = run("r = sum([1, 2, 3], start=10)\n");
      assertEquals(16L, module.getGlobal("r"), "r");
    }

    @Test
    public void clinicErrorPrecedence() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("round(ndigits=2, unknown=3)"), "round(ndigits=2, unknown=3)");
      assertEquals("round() missing required argument 'number' (pos 1)", exception.getMessage(), "round(ndigits=2, unknown=3)");

      var exception2 = assertThrows(PyTypeError.class,
          () -> run("round(1, 2, unknown=3)"), "round(1, 2, unknown=3)");
      assertEquals("round() takes at most 2 arguments (3 given)", exception2.getMessage(), "round(1, 2, unknown=3)");

      var exception3 = assertThrows(PyTypeError.class,
          () -> run("round(1, unknown=2)"), "round(1, unknown=2)");
      assertEquals("round() got an unexpected keyword argument 'unknown'", exception3.getMessage(), "round(1, unknown=2)");
    }
  }


  @Nested
  public final class Ord {
    @Test
    public void singleCodePoints() throws IOException {
      assertEquals("65", strOf("ord('A')"));
      assertEquals("233", strOf("ord('é')"));
      assertEquals("128512", strOf("ord('😀')"));
    }

    @Test
    public void rejectsWrongLength() {
      assertRaises(PyTypeError.class, "ord('')");
      assertRaises(PyTypeError.class, "ord('ab')");
    }

    @Test
    public void rejectsNonStrings() {
      assertRaises(PyTypeError.class, "ord(65)");
      assertRaises(PyTypeError.class, "ord(None)");
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("ord()"), "ord()");
      assertEquals("ord() takes exactly one argument (0 given)", exception.getMessage(), "ord()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("ord(1, 2)"), "ord(1, 2)");
      assertEquals("ord() takes exactly one argument (2 given)", exception2.getMessage(), "ord(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("ord(c='a')"), "ord(c='a')");
      assertEquals("ord() takes no keyword arguments", exception3.getMessage(), "ord(c='a')");
    }
  }


  @Nested
  public final class Pow {
    @Test
    public void twoArgumentIntegers() throws IOException {
      assertEquals("1024", strOf("pow(2, 10)"));
      assertEquals("1", strOf("pow(0, 0)"));
      assertEquals("0", strOf("pow(0, 1)"));
      assertEquals("-8", strOf("pow(-2, 3)"));
      assertEquals("4", strOf("pow(-2, 2)"));
      assertEquals("0.5", strOf("pow(2, -1)"));
    }

    @Test
    public void integerOverflowProducesBigInteger() throws IOException {
      assertEquals("100000000000000000000", strOf("pow(10, 20)"));
      assertEquals("9223372036854775808", reprOf("pow(2, 63)"));
      assertEquals(
          "85070591730234615847396907784232501249",
          strOf("pow(Long, 2)".replace("Long", "9223372036854775807")));
    }

    @Test
    public void booleans() throws IOException {
      assertEquals("1", strOf("pow(True, 5)"));
      assertEquals("1", strOf("pow(False, 0)"));
      assertEquals("0", strOf("pow(False, 5)"));
    }

    @Test
    public void threeArgumentModularPow() throws IOException {
      assertEquals("24", strOf("pow(2, 10, 1000)"));
      assertEquals("4", strOf("pow(3, -1, 11)"));
      assertEquals("-2", strOf("pow(2, 3, -5)"));
    }

    @Test
    public void modularPowCornerCases() {
      assertRaises(PyValueError.class, "pow(2, 3, 0)");
      assertRaises(PyValueError.class, "pow(2, -1, 4)");
      assertRaises(PyTypeError.class, "pow(2.0, 3, 5)");
      assertRaises(PyTypeError.class, "pow(2, 3, 5.0)");
    }

    @Test
    public void floatPow() throws IOException {
      assertEquals("8.0", strOf("pow(2.0, 3.0)"));
      assertEquals("0.5", strOf("pow(2.0, -1.0)"));
      assertEquals("1.0", strOf("pow(2.0, 0.0)"));
    }

    @Test
    public void zeroToNegativePower() {
      assertRaises(PyZeroDivisionError.class, "pow(0.0, -1.0)");
    }

    @Test
    public void negativeFloatToNonIntegerPowerIsUnsupported() {
      assertRaises(UnimplementedFeatureError.class, "pow(-2.0, 0.5)");
    }

    @Test
    public void argumentCount() {
      assertRaises(PyTypeError.class, "pow(1)");
      assertRaises(PyTypeError.class, "pow(1, 2, 3, 4)");
    }

    @Test
    public void missingRequiredArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("pow(1)\n"));
      assertEquals("pow() missing required argument 'exp' (pos 2)", exception.getMessage());
    }

    @Test
    public void missingRequiredArgumentWithALeftoverKeyword() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("pow(1, base=2)\n"));
      assertEquals("pow() missing required argument 'exp' (pos 2)", exception.getMessage());
    }

    @Test
    public void argumentGivenByNameAndPosition() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("pow(1, 2, base=3)\n"));
      assertEquals("argument for pow() given by name ('base') and position (1)", exception.getMessage());
    }

    @Test
    public void keywordsAreStillAccepted() {
      var module = run("r = pow(2, 10)\n");
      assertEquals(1024L, module.getGlobal("r"), "r");
    }

    @Test
    public void clinicErrorPrecedence() {
      // Missing required argument takes precedence over an unknown keyword.
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("pow(1, unknown=2)"), "pow(1, unknown=2)");
      assertEquals("pow() missing required argument 'exp' (pos 2)", exception2.getMessage(), "pow(1, unknown=2)");

      // Excess arguments take precedence over unknown keywords.
      var exception1 = assertThrows(PyTypeError.class,
          () -> run("pow(1, 2, 3, unknown=4)"), "pow(1, 2, 3, unknown=4)");
      assertEquals("pow() takes at most 3 arguments (4 given)", exception1.getMessage(), "pow(1, 2, 3, unknown=4)");

      // Unknown keyword is reported once required arguments are supplied.
      var exception = assertThrows(PyTypeError.class,
          () -> run("pow(1, 2, unknown=3)"), "pow(1, 2, unknown=3)");
      assertEquals("pow() got an unexpected keyword argument 'unknown'", exception.getMessage(), "pow(1, 2, unknown=3)");
    }
  }


  @Nested
  public final class Print {
    @Test
    public void printOneArgument() throws IOException {
      assertEquals("hello, world!\n", runCaptureOutput("""
          print("hello, world!")
          """));
    }

    @Test
    public void printTwoArguments() throws IOException {
      assertEquals("one two\n", runCaptureOutput("""
          print("one", "two")
          """));
    }

    @Test
    public void printScalarValues() throws IOException {
      assertEquals("12 3.4 True hello None 12345678901234567890\n",
          runCaptureOutput("""
              print(12, 3.4, True, "hello", None, 12345678901234567890)
              """));
    }

    @Test
    public void printNoArguments() throws IOException {
      assertEquals("\n", runCaptureOutput("print()"));
    }

    @Test
    public void printSeparatorAndEnd() throws IOException {
      assertEquals("one-two!", runCaptureOutput("""
          print("one", "two", sep="-", end="!")
          """));
    }

    @Test
    public void printNoneSeparatorAndEnd() throws IOException {
      assertEquals("one two\n", runCaptureOutput("""
          print("one", "two", sep=None, end=None)
          """));
    }

    @Test
    public void printThroughFunctionValueWithKeywords() throws IOException {
      assertEquals("one:two!", runCaptureOutput("""
          def apply(fn):
              return fn("one", "two", sep=":", end="!")
          apply(print)
          """));
    }

    @Test
    public void fileNoneIsTheDefaultOutputStream() throws IOException {
      assertEquals("1 2\n", runCaptureOutput("print(1, 2, file=None)"));
    }

    @Test
    public void unsuitableFileObjectIsRejected() {
      assertThrows(PyTypeError.class, () -> run("print('x', file=42)"));
      assertThrows(PyTypeError.class, () -> run("print('x', file=[1])"));
    }
  }


  @Nested
  public final class Range {
    private static String runLoop(String range) throws IOException {
      return runCaptureOutput("""
          for i in %s:
              print(i)
          """.formatted(range));
    }

    @Test
    public void oneArgument() throws IOException {
      assertEquals("0\n1\n2\n3\n4\n", runLoop("range(5)"));
      assertEquals("", runLoop("range(0)"));
      assertEquals("0\n", runLoop("range(True)"));
      assertEquals("", runLoop("range(False)"));
    }

    @Test
    public void twoArguments() throws IOException {
      assertEquals("2\n3\n4\n", runLoop("range(2, 5)"));
      assertEquals("", runLoop("range(5, 2)"));
    }

    @Test
    public void threeArguments() throws IOException {
      assertEquals("1\n4\n7\n", runLoop("range(1, 10, 3)"));
      assertEquals("10\n7\n4\n1\n", runLoop("range(10, 0, -3)"));
      assertEquals("1\n3\n", runLoop("range(1, 4, 2)"));
      assertEquals("5\n3\n1\n", runLoop("range(5, -1, -2)"));
      assertEquals("0\n", runLoop("range(0, 10, 10)"));
    }

    @Test
    public void emptyRanges() throws IOException {
      assertEquals("", runLoop("range(0, 3, -1)"));
      assertEquals("", runLoop("range(3, 0, 1)"));
      assertEquals("", runLoop("range(0, 0, 1)"));
      assertEquals("", runLoop("range(0, 0, -1)"));
    }

    @Test
    public void zeroStep() {
      assertRaises(PyValueError.class, "range(0, 10, 0)");
    }

    @Test
    public void nonIntegerArguments() {
      assertRaises(PyTypeError.class, "range(1.0)");
      assertRaises(PyTypeError.class, "range(0, 1.0)");
      assertRaises(PyTypeError.class, "range(0, 10, 1.0)");
    }

    @Test
    public void argumentCount() {
      assertRaises(PyTypeError.class, "range()");
      assertRaises(PyTypeError.class, "range(1, 2, 3, 4)");
    }

    @Test
    public void hugeRangesAreLazy() throws IOException {
      // A huge range is represented lazily (PyRangeSmall/PyRangeBig): constructing one never
      // fails, only an operation that needs a Py_ssize_t, a slice or a materialized value can.
      assertEquals("2147483640", strOf("len(range(2_147_483_640))"));
      assertEquals("100", strOf("range(2_147_483_640)[100]"));
      assertEquals("2147483640", strOf("range(2_147_483_640, 0, -1)[0]"));
      assertEquals("-9223372036854775808", strOf("range(-2**63, 2**63 - 1)[0]"));
      assertEquals("9223372036854775806", strOf("range(-2**63, 2**63 - 1)[-1]"));
      assertRaises(PyOverflowError.class, "len(range(-2**63, 2**63 - 1))");
      assertRaises(UnimplementedFeatureError.class, "range(-2**63, 2**63 - 1)[:9]");
    }

    @Test
    public void bigRangeIteration() throws IOException {
      assertEquals(
          """
              -9223372036854775808
              -1
              9223372036854775806
              """,
          runLoop(
              "range(-9223372036854775808, 9223372036854775807, 9223372036854775807)"));
    }
  }

  @Nested
  public final class PrintIntegerBases {
    @Test
    public void bin() throws IOException {
      assertEquals("0b0", strOf("bin(0)"));
      assertEquals("0b101", strOf("bin(5)"));
      assertEquals("-0b101", strOf("bin(-5)"));
      assertEquals("0b1", strOf("bin(True)"));
      assertEquals("0b0", strOf("bin(False)"));
    }

    @Test
    public void binOfBigInteger() throws IOException {
      assertEquals("0b1" + "0".repeat(100), strOf("bin(2**100)"));
    }

    @Test
    public void hex() throws IOException {
      assertEquals("0x0", strOf("hex(0)"));
      assertEquals("0xff", strOf("hex(255)"));
      assertEquals("-0xff", strOf("hex(-255)"));
      assertEquals("0x1", strOf("hex(True)"));
      assertEquals("0x" + "1" + "0".repeat(25), strOf("hex(2**100)"));
    }

    @Test
    public void oct() throws IOException {
      assertEquals("0o0", strOf("oct(0)"));
      assertEquals("0o10", strOf("oct(8)"));
      assertEquals("-0o10", strOf("oct(-8)"));
      assertEquals("0o1", strOf("oct(True)"));
      assertEquals("0o777", strOf("oct(511)"));
    }

    @Test
    public void rejectNonIntegers() {
      assertRaises(PyTypeError.class, "bin(1.0)");
      assertRaises(PyTypeError.class, "hex('10')");
      assertRaises(PyTypeError.class, "oct(None)");
    }

    @Test
    public void clinicArgumentErrors() {
      var exception6 = assertThrows(PyTypeError.class,
          () -> run("bin()"), "bin()");
      assertEquals("bin() takes exactly one argument (0 given)", exception6.getMessage(), "bin()");
      var exception7 = assertThrows(PyTypeError.class,
          () -> run("bin(1, 2)"), "bin(1, 2)");
      assertEquals("bin() takes exactly one argument (2 given)", exception7.getMessage(), "bin(1, 2)");
      var exception8 = assertThrows(PyTypeError.class,
          () -> run("bin(x=1)"), "bin(x=1)");
      assertEquals("bin() takes no keyword arguments", exception8.getMessage(), "bin(x=1)");
      var exception1 = assertThrows(PyTypeError.class,
          () -> run("hex()"), "hex()");
      assertEquals("hex() takes exactly one argument (0 given)", exception1.getMessage(), "hex()");
      var exception4 = assertThrows(PyTypeError.class,
          () -> run("hex(1, 2)"), "hex(1, 2)");
      assertEquals("hex() takes exactly one argument (2 given)", exception4.getMessage(), "hex(1, 2)");
      var exception5 = assertThrows(PyTypeError.class,
          () -> run("hex(x=1)"), "hex(x=1)");
      assertEquals("hex() takes no keyword arguments", exception5.getMessage(), "hex(x=1)");
      var exception = assertThrows(PyTypeError.class,
          () -> run("oct()"), "oct()");
      assertEquals("oct() takes exactly one argument (0 given)", exception.getMessage(), "oct()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("oct(1, 2)"), "oct(1, 2)");
      assertEquals("oct() takes exactly one argument (2 given)", exception2.getMessage(), "oct(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("oct(x=1)"), "oct(x=1)");
      assertEquals("oct() takes no keyword arguments", exception3.getMessage(), "oct(x=1)");
    }
  }


  @Nested
  public final class Repr {
    @Test
    public void strings() throws IOException {
      assertEquals("'hello'", reprOf("'hello'"));
      assertEquals("\"a'b\"", reprOf("\"a'b\""));
      assertEquals("'a\"b'", reprOf("'a\"b'"));
      assertEquals("'a\\nb'", reprOf("'a\\nb'"));
      assertEquals("'a\\\\b'", reprOf("'a\\\\b'"));
    }

    @Test
    public void scalars() throws IOException {
      assertEquals("42", reprOf("42"));
      assertEquals("True", reprOf("True"));
      assertEquals("None", reprOf("None"));
      assertEquals("1.0", reprOf("1.0"));
      assertEquals("-0.0", reprOf("-0.0"));
      assertEquals("100000000000000000000", reprOf("10**20"));
    }

    @Test
    public void tuples() throws IOException {
      assertEquals("()", reprOf("()"));
      assertEquals("(1,)", reprOf("(1,)"));
      assertEquals("(1, 'x')", reprOf("(1, 'x')"));
    }

    @Test
    public void lists() throws IOException {
      assertEquals("[]", reprOf("[]"));
      assertEquals("[1, 'x']", reprOf("[1, 'x']"));
    }

    @Test
    public void dicts() throws IOException {
      assertEquals("{}", reprOf("{}"));
      assertEquals("{'a': 1, 'b': 2}",
          reprOf("{'a': 1, 'b': 2}"));
    }

    @Test
    public void clinicArgumentErrors() {
      var exception = assertThrows(PyTypeError.class,
          () -> run("repr()"), "repr()");
      assertEquals("repr() takes exactly one argument (0 given)", exception.getMessage(), "repr()");
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("repr(1, 2)"), "repr(1, 2)");
      assertEquals("repr() takes exactly one argument (2 given)", exception2.getMessage(), "repr(1, 2)");
      var exception3 = assertThrows(PyTypeError.class,
          () -> run("repr(object=1)"), "repr(object=1)");
      assertEquals("repr() takes no keyword arguments", exception3.getMessage(), "repr(object=1)");
    }
  }


  @Nested
  public final class Round {
    @Test
    public void noNdigitsFloats() throws IOException {
      assertEquals("2", strOf("round(2.5)"));
      assertEquals("4", strOf("round(3.5)"));
      assertEquals("-2", strOf("round(-2.5)"));
      assertEquals("3", strOf("round(2.6)"));
      assertEquals("-3", strOf("round(-2.6)"));
    }

    @Test
    public void noNdigitsIntegersAndBooleans() throws IOException {
      assertEquals("42", strOf("round(42)"));
      assertEquals("1", strOf("round(True)"));
      assertEquals("0", strOf("round(False)"));
      assertEquals("10", strOf("round(10)"));
    }

    @Test
    public void noNdigitsNonFiniteFloats() {
      assertRaises(PyOverflowError.class, "round(1e309)");
      assertRaises(PyOverflowError.class, "round(-1e309)");
      assertRaises(PyOverflowError.class, "round(1e309 - 1e309)");
    }

    @Test
    public void noNdigitsUnsupportedType() {
      assertRaises(PyTypeError.class, "round('1')");
    }

    @Test
    public void integerNegativeNdigits() throws IOException {
      assertEquals("1200", strOf("round(1234, -2)"));
      assertEquals("1400", strOf("round(1350, -2)"));
      assertEquals("-1200", strOf("round(-1250, -2)"));
      assertEquals("-1400", strOf("round(-1350, -2)"));
      assertEquals("0", strOf("round(5, -2)"));
      assertEquals("0", strOf("round(-5, -2)"));
    }

    @Test
    public void exactMultiplesAreNotRoundedUp() throws IOException {
      // CPython: round(10, -1) == 10 and round(100, -2) == 100.
      assertEquals("10", strOf("round(10, -1)"));
      assertEquals("100", strOf("round(100, -2)"));
    }

    @Test
    public void bankerRoundingOnNegativeNdigits() throws IOException {
      assertEquals("20", strOf("round(15, -1)"));
      assertEquals("0", strOf("round(5, -1)"));
      assertEquals("20", strOf("round(25, -1)"));
      assertEquals("40", strOf("round(35, -1)"));
    }

    @Test
    public void nonNegativeNdigitsOnIntegers() throws IOException {
      assertEquals("1234", strOf("round(1234, 2)"));
      assertEquals("1234", strOf("round(1234, 0)"));
    }

    @Test
    public void floatNdigits() throws IOException {
      assertEquals("2.67", strOf("round(2.675, 2)"));
      assertEquals("1.2", strOf("round(1.25, 1)"));
      assertEquals("1.4", strOf("round(1.35, 1)"));
      assertEquals("1200.0", strOf("round(1234.5678, -2)"));
      assertEquals("2.0", strOf("round(2.5, 0)"));
      assertEquals("4.0", strOf("round(3.5, 0)"));
      assertEquals("-2.0", strOf("round(-2.5, 0)"));
    }

    @Test
    public void extremeNdigits() throws IOException {
      assertEquals("1.0", strOf("round(1.0, 400)"));
      assertEquals("0.0", strOf("round(1.0, -400)"));
    }

    @Test
    public void ndigitsNoneMeansNoNdigits() throws IOException {
      assertEquals("2", strOf("round(2.5, None)"));
    }

    @Test
    public void invalidNdigits() {
      assertRaises(PyTypeError.class, "round(1, 2.5)");
      assertRaises(PyTypeError.class, "round(1, '2')");
    }

    @Test
    public void argumentCount() {
      assertRaises(PyTypeError.class, "round()");
      assertRaises(PyTypeError.class, "round(1, 2, 3)");
    }

    @Test
    public void missingRequiredArgument() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("round()\n"));
      assertEquals("round() missing required argument 'number' (pos 1)", exception.getMessage());
    }

    @Test
    public void tooManyArguments() {
      var exception = Assertions.assertThrows(PyTypeError.class, () -> run("round(1, 2, 3)\n"));
      assertEquals("round() takes at most 2 arguments (3 given)", exception.getMessage());
    }

    @Test
    public void keywordsAreStillAccepted() {
      var module = run("r = round(2.567, 2)\n");
      assertEquals(2.57, module.getGlobal("r"), "r");
    }

    @Test
    public void clinicErrorPrecedence() {
      var exception2 = assertThrows(PyTypeError.class,
          () -> run("round(ndigits=2, unknown=3)"), "round(ndigits=2, unknown=3)");
      assertEquals("round() missing required argument 'number' (pos 1)", exception2.getMessage(), "round(ndigits=2, unknown=3)");

      var exception1 = assertThrows(PyTypeError.class,
          () -> run("round(1, 2, unknown=3)"), "round(1, 2, unknown=3)");
      assertEquals("round() takes at most 2 arguments (3 given)", exception1.getMessage(), "round(1, 2, unknown=3)");

      var exception = assertThrows(PyTypeError.class,
          () -> run("round(1, unknown=2)"), "round(1, unknown=2)");
      assertEquals("round() got an unexpected keyword argument 'unknown'", exception.getMessage(), "round(1, unknown=2)");
    }
  }


  @Nested
  public final class Slice {
    @Test
    public void constructorArgumentForms() throws IOException {
      assertEquals("slice(None, 5, None)", strOf("slice(5)"));
      assertEquals("slice(1, 5, None)", strOf("slice(1, 5)"));
      assertEquals("slice(1, 5, 2)", strOf("slice(1, 5, 2)"));
    }

    @Test
    public void worksAsAListIndex() throws IOException {
      assertEquals("[3, 2, 1, 0]",
          reprOf("[0, 1, 2, 3][slice(None, None, -1)]"));
    }

    @Test
    public void zeroStepIsRejectedWhenSliceIsUsed() {
      assertRaises(PyValueError.class,
          "[0, 1, 2][slice(None, None, 0)]");
    }

    @Test
    public void argumentCount() {
      assertRaises(PyTypeError.class, "slice()");
      assertRaises(PyTypeError.class, "slice(1, 2, 3, 4)");
    }
  }


  @Nested
  public final class TupleConstructor {
    @Test
    public void emptyAndIterableConversions() throws IOException {
      assertEquals("()", reprOf("tuple()"));
      assertEquals("(1, 2)", reprOf("tuple([1, 2])"));
      assertEquals("('a', '😀')", reprOf("tuple('a😀')"));
    }

    @Test
    public void rejectsNonIterables() {
      assertRaises(PyTypeError.class, "tuple(None)");
    }
  }


  @Nested
  public final class Str {
    @Test

    public void noArguments() throws IOException {
      assertEquals("", strOf("str()"));
    }
  }


  @Nested
  public final class Type {
    @Test
    public void typeBuiltinIsSingleArgument() throws IOException {
      assertEquals("<class 'int'>", reprOf("type(1)"));

      assertRaises(PyTypeError.class, "type()");
      assertRaises(PyTypeError.class, "type(1, 2)");
    }
  }


  @Nested
  public final class Format {
    @Test
    public void formatAppliesTheFormatSpec() throws IOException {
      assertEquals("00042", strOf("format(42, '05d')"));
      assertEquals("  a  ", strOf("format('a', '^5')"));
      assertEquals("42", strOf("format(42)"));
      assertEquals("True", strOf("format(True)"));
      assertEquals("1.5", strOf("format(1.5)"));
      assertEquals("[1, 2]", strOf("format([1, 2])"));
    }

    @Test
    public void formatRejectsBadArityAndSpecs() {
      assertRaises(PyTypeError.class, "format()");
      assertRaises(PyTypeError.class, "format(1, 2, 3)");
      assertRaises(PyTypeError.class, "format(1, None)");
      assertRaises(PyValueError.class, "format('a', '=')");
      assertRaises(PyTypeError.class, "format(None, '10')");
    }
  }


  @Nested
  public final class KeywordArguments {
    @Test
    public void intAcceptsBaseAsKeywordButNotNumber() throws IOException {
      assertEquals("255", strOf("int('ff', base=16)"));
      assertEquals("5", strOf("int('101', base=2)"));
      assertEquals("0", strOf("int()"));
      assertRaises(PyTypeError.class, "int(number=42)");
      assertRaises(PyTypeError.class, "int(base=16)");
    }

    @Test
    public void powAcceptsAllNamedParameters() throws IOException {
      assertEquals("2", strOf("pow(base=2, exp=10, mod=7)"));
      assertEquals("8", strOf("pow(exp=3, base=2)"));
      assertEquals("8", strOf("pow(2, 3, None)"));
      assertRaises(PyTypeError.class, "pow(x=2, exp=3)");
    }

    @Test
    public void roundAcceptsNamedParameters() throws IOException {
      assertEquals("1.2", strOf("round(number=1.25, ndigits=1)"));
      assertEquals("2", strOf("round(number=2.5)"));
      assertRaises(PyTypeError.class, "round(value=1)");
      assertRaises(PyTypeError.class, "round(1, number=2)");
    }

    @Test
    public void sumAllowsOnlyStartAsKeyword() throws IOException {
      assertEquals("13", strOf("sum([1, 2], start=10)"));
      assertRaises(PyTypeError.class, "sum(iterable=[1, 2])");
      assertRaises(PyTypeError.class, "sum(start=10)");
    }

    @Test
    public void dictKeywordsAreEntries() throws IOException {
      assertEquals("{'a': 1, 'b': 2}", reprOf("dict(a=1, b=2)"));
      assertEquals("{'a': 2, 'b': 3}", reprOf("dict({'a': 1}, a=2, b=3)"));
    }

    @Test
    public void maxAndMinSupportKeyAndDefault() throws IOException {
      assertEquals("-3", strOf("max([-3, 2, 1], key=abs)"));
      assertEquals("1", strOf("min([-3, 2, 1], key=abs)"));
      assertEquals("42", strOf("max([], default=42)"));
      assertEquals("None", strOf("min([], default=None)"));
      assertEquals("-3", strOf("max(-3, 2, key=abs)"));
      assertRaises(PyTypeError.class, "max(iterable=[1, 2])");
      assertRaises(PyTypeError.class, "max(1, 2, default=3)");
    }

    @Test
    public void positionalOnlyBuiltinsRejectNamedParameters() {
      assertRaises(PyTypeError.class, "abs(x=1)");
      assertRaises(PyTypeError.class, "len(object=[])");
    }

    @Test
    public void printKeepsItsKeywordOnlyOptions() throws IOException {
      assertEquals("1, 2!", runCaptureOutput("print(1, 2, sep=', ', end='!')"));
      assertRaises(PyTypeError.class, "print(1, unknown=True)");
    }
  }

  @Nested
  public final class NonInstantiableTypesTest {
    private static void assertCannotCreate(String typeName, String call) {
      var error = assertThrows(PyTypeError.class, () -> run(call), call);
      assertEquals("cannot create '" + typeName + "' instances", error.getMessage(), call);
    }

    @Test
    public void dictViewsCanNotBeCreated() {
      assertCannotCreate("dict_keys", "d = {}\ntype(d.keys())()");
      assertCannotCreate("dict_values", "d = {}\ntype(d.values())()");
      assertCannotCreate("dict_items", "d = {}\ntype(d.items())()");
    }

    @Test
    public void argumentsDoNotChangeTheError() {
      // like CPython, the arguments are never looked at
      assertCannotCreate("dict_keys", "d = {'a': 1}\ntype(d.keys())(d)");
      assertCannotCreate("dict_values", "d = {'a': 1}\ntype(d.values())(1, 2, 3)");
      assertCannotCreate("dict_items", "d = {'a': 1}\ntype(d.items())(x=1)");
    }

    @Test
    public void builtinFunctionsCanNotBeCreated() {
      assertCannotCreate("builtin_function_or_method", "type(len)()");
      assertCannotCreate("builtin_function_or_method", "type(len)(len)");
    }
  }


  @Nested
  public final class Iterators {

    @Test
    public void enumerateEmitsPairsStartingFromZeroByDefault() throws IOException {
      assertEquals("[(0, 'a'), (1, 'b'), (2, 'c')]",
          reprOf("list(enumerate(['a', 'b', 'c']))"));
    }

    @Test
    public void enumerateAcceptsAStartValue() throws IOException {
      assertEquals("[(5, 'a'), (6, 'b')]", reprOf("list(enumerate(['a', 'b'], 5))"));
      assertEquals("[(5, 'a'), (6, 'b')]", reprOf("list(enumerate(['a', 'b'], start=5))"));
      assertEquals("[(-2, 'a'), (-1, 'b')]", reprOf("list(enumerate(['a', 'b'], -2))"));
    }

    @Test
    public void enumerateHandlesAnEmptyInputAndALargeStart() throws IOException {
      assertEquals("[]", reprOf("list(enumerate([]))"));
      assertEquals("(100000000000000000000, 'x')", reprOf("next(enumerate(['x'], 10**20))"));
    }

    @Test
    public void enumerateWorksInAForLoop() throws IOException {
      assertEquals("0 one\n1 two\n", runCaptureOutput("""
          for i, name in enumerate(['one', 'two']):
              print(i, name)
          """));
    }

    @Test
    public void filterWithNoneKeepsTheTruthyValues() throws IOException {
      assertEquals("[1, 'x']", reprOf("list(filter(None, [0, 1, '', 'x', None]))"));
    }

    @Test
    public void filterKeepsTheValuesThePredicateIsTruthyAbout() throws IOException {
      assertEquals("[2, 4]\n", runCaptureOutput("""
          def is_even(x):
              return x % 2 == 0
          print(list(filter(is_even, [1, 2, 3, 4])))
          """));
    }

    @Test
    public void filterHandlesAnEmptyOrAllFilteredInput() throws IOException {
      assertEquals("[]", reprOf("list(filter(None, []))"));
      assertEquals("[]\n", runCaptureOutput("""
          def always_false(x):
              return False
          print(list(filter(always_false, [1, 2])))
          """));
    }

    @Test
    public void mapAppliesTheFunctionToEachElement() throws IOException {
      assertEquals("[2, 4, 6]\n", runCaptureOutput("""
          def double(x):
              return x * 2
          print(list(map(double, [1, 2, 3])))
          """));
    }

    @Test
    public void mapAcceptsSeveralIterablesAndStopsAtTheShortest() throws IOException {
      assertEquals("[11, 22, 33]\n", runCaptureOutput("""
          def add(a, b):
              return a + b
          print(list(map(add, [1, 2, 3, 4], [10, 20, 30])))
          """));
      assertEquals("[]\n", runCaptureOutput("""
          def add(a, b):
              return a + b
          print(list(map(add, [], [])))
          """));
    }

    @Test
    public void mapRequiresAtLeastOneIterable() {
      assertRaises(PyTypeError.class, "map(len)");
      assertRaises(PyTypeError.class, "map()");
    }

    @Test
    public void mapInStrictModeStopsCleanlyOnEqualLengths() throws IOException {
      assertEquals("[11, 22]\n", runCaptureOutput("""
          def add(a, b):
              return a + b
          print(list(map(add, [1, 2], [10, 20], strict=True)))
          """));
    }

    @Test
    public void mapInStrictModeReportsAShorterLaterArgument() {
      var exception = assertThrows(PyValueError.class,
          () -> run("list(map(lambda a, b: a + b, [1, 2, 3], [10, 20], strict=True))"));
      assertEquals("map() argument 2 is shorter than argument 1", exception.getMessage());
    }

    @Test
    public void mapInStrictModeReportsALongerLaterArgument() {
      var exception = assertThrows(PyValueError.class,
          () -> run("list(map(lambda a, b: a + b, [1], [10, 20], strict=True))"));
      assertEquals("map() argument 2 is longer than argument 1", exception.getMessage());
    }

    @Test
    public void mapInStrictModeReportsTheFirstArgumentAsShorterWithARange() {
      var exception = assertThrows(PyValueError.class,
          () -> run("list(map(lambda a, b, c: a + b, [1, 2], [10, 20], [True], strict=True))"));
      assertEquals("map() argument 3 is shorter than arguments 1-2", exception.getMessage());
    }

    @Test
    public void mapInStrictModeWithASingleIterableDoesNotRaise() throws IOException {
      assertEquals("[2, 4]\n", runCaptureOutput("""
          def double(x):
              return x * 2
          print(list(map(double, [1, 2], strict=True)))
          """));
    }

    @Test
    public void mapRejectsUnknownKeywordArguments() {
      assertRaises(PyTypeError.class, "list(map(lambda x: x, [1], other=True))");
    }

    @Test
    public void nextReturnsValuesUntilExhaustion() throws IOException {
      assertEquals("1\n2\n", runCaptureOutput("""
          it = iter([1, 2])
          print(next(it))
          print(next(it))
          """));
    }

    @Test
    public void nextReturnsTheDefaultOnExhaustion() throws IOException {
      assertEquals("done\n", runCaptureOutput("""
          it = iter([])
          print(next(it, 'done'))
          """));
      assertEquals("1", reprOf("next(iter([1]), 'default')"));
    }

    @Test
    public void nextRaisesStopIterationWithoutADefault() {
      assertRaises(PyStopIteration.class, "next(iter([]))");
      assertRaises(PyStopIteration.class, """
          it = iter([1])
          next(it)
          next(it)
          """);
    }

    @Test
    public void stopIterationCanBeCaughtInPython() throws IOException {
      assertEquals("exhausted\n", runCaptureOutput("""
          it = iter([1])
          next(it)
          try:
              next(it)
          except StopIteration:
              print('exhausted')
          """));
    }

    @Test
    public void nextDoesNotConfusePythonNoneWithExhaustion() throws IOException {
      assertEquals("None\ndone\n", runCaptureOutput("""
          it = iter([None])
          print(next(it, 'done'))
          print(next(it, 'done'))
          """));
    }

    @Test
    public void iterOfAnIteratorIsTheSameObject() throws IOException {
      assertEquals("True\n", runCaptureOutput("""
          it = iter([1])
          print(it is iter(it))
          """));
    }

    @Test
    public void iteratorNextMethodRaisesStopIteration() throws IOException {
      assertEquals("exhausted\n", runCaptureOutput("""
          it = iter([])
          try:
              it.__next__()
          except StopIteration:
              print('exhausted')
          """));
    }

    @Test
    public void iteratorIsAlwaysTruthy() throws IOException {
      assertEquals("True", reprOf("bool(iter([]))"));
      assertEquals("True", reprOf("bool(iter([1]))"));
    }

    @Test
    public void reversedReversesSequences() throws IOException {
      assertEquals("[3, 2, 1]", reprOf("list(reversed([1, 2, 3]))"));
      assertEquals("(3, 2, 1)", reprOf("tuple(reversed((1, 2, 3)))"));
      assertEquals("['c', 'b', 'a']", reprOf("list(reversed('abc'))"));
      assertEquals("[2, 1, 0]", reprOf("list(reversed(range(3)))"));
      assertEquals("[10, 7, 4, 1]", reprOf("list(reversed(range(1, 11, 3)))"));
      assertEquals("[]", reprOf("list(reversed(range(0)))"));
    }

    @Test
    public void reversedReversesDictionariesAndTheirViews() throws IOException {
      assertEquals("['b', 'a']\n", runCaptureOutput("""
          d = {'a': 1, 'b': 2}
          print(list(reversed(d)))
          """));
      assertEquals("['b', 'a']\n", runCaptureOutput("""
          d = {'a': 1, 'b': 2}
          print(list(reversed(d.keys())))
          """));
      assertEquals("[2, 1]\n", runCaptureOutput("""
          d = {'a': 1, 'b': 2}
          print(list(reversed(d.values())))
          """));
      assertEquals("[('b', 2), ('a', 1)]\n", runCaptureOutput("""
          d = {'a': 1, 'b': 2}
          print(list(reversed(d.items())))
          """));
    }

    @Test
    public void reversedRejectsSetsAndNonSequences() {
      assertRaises(PyTypeError.class, "reversed({1, 2})");
      assertRaises(PyTypeError.class, "reversed(frozenset([1]))");
      assertRaises(PyTypeError.class, "reversed(42)");
      assertRaises(PyTypeError.class, "reversed(None)");
    }

    @Test
    public void reversedStringIteratesCodePointsBackward() throws IOException {
      // a supplementary code point (here an emoji) stays one element
      assertEquals("['\uD83D\uDE00', 'a']", reprOf("list(reversed('a' + chr(0x1F600)))"));
    }

    @Test
    public void zipCombinesIterablesIntoTuples() throws IOException {
      assertEquals("[(1, 'a'), (2, 'b')]", reprOf("list(zip([1, 2], 'ab'))"));
      assertEquals("[(1,)]", reprOf("list(zip([1]))"));
      assertEquals("[]", reprOf("list(zip())"));
      assertEquals("[]", reprOf("list(zip([], [1]))"));
      assertEquals("[(1, 'x')]", reprOf("list(zip([1, 2, 3], ['x']))"));
    }

    @Test
    public void zipStopsAtTheShortestIterableWithoutStrict() throws IOException {
      assertEquals("[(1, 'a')]", reprOf("list(zip([1, 2, 3], ['a'], strict=False))"));
    }

    @Test
    public void zipInStrictModeStopsCleanlyOnEqualLengths() throws IOException {
      assertEquals("[(1, 'a'), (2, 'b')]", reprOf("list(zip([1, 2], 'ab', strict=True))"));
    }

    @Test
    public void zipInStrictModeReportsAShorterLaterArgument() {
      var exception = assertThrows(PyValueError.class,
          () -> run("list(zip([1, 2, 3], ['a', 'b'], strict=True))"));
      assertEquals("zip() argument 2 is shorter than argument 1", exception.getMessage());
    }

    @Test
    public void zipInStrictModeReportsALongerLaterArgument() {
      var exception = assertThrows(PyValueError.class,
          () -> run("list(zip([1], ['a', 'b'], strict=True))"));
      assertEquals("zip() argument 2 is longer than argument 1", exception.getMessage());
    }

    @Test
    public void zipInStrictModeReportsTheFirstArgumentAsShorterWithARange() {
      var exception = assertThrows(PyValueError.class,
          () -> run("list(zip([1, 2], ['a', 'b'], [True], strict=True))"));
      assertEquals("zip() argument 3 is shorter than arguments 1-2", exception.getMessage());
    }

    @Test
    public void zipRejectsUnknownKeywordArguments() {
      assertRaises(PyTypeError.class, "list(zip([1], [2], other=True))");
    }

    @Test
    public void forLoopsConsumeTheNewIterablesDirectly() throws IOException {
      assertEquals("0 a\n1 b\n", runCaptureOutput("""
          for i, name in zip([0, 1], ['a', 'b']):
              print(i, name)
          """));
      assertEquals("1\n2\n3\n", runCaptureOutput("""
          for x in map(lambda v: v + 1, [0, 1, 2]):
              print(x)
          """));
    }

    @Test
    public void sequenceMutationDuringReversedIterationFollowsTheDocumentedSemantics() throws IOException {
      // the reversed list iterator captures the initial size: appended elements are never visited
      assertEquals("[3, 2, 1]\n", runCaptureOutput("""
          l = [1, 2, 3]
          r = reversed(l)
          l.append(4)
          print(list(r))
          """));
      // a shrunk list suspends iteration instead of failing
      assertEquals("[3, 2, 1]\n", runCaptureOutput("""
          l = [1, 2, 3, 4]
          del l[-1]
          print(list(reversed(l)))
          """));
    }


    @Nested
    public final class IteratorThreadOwnerShip {

      /// The error message of a failed iterator ownership check.
      private static final String NOT_OWNER = "iterator is not owned by the current thread";

      /// Runs `action` on a fresh thread and returns its result, rethrowing its failure
      /// in the test thread.
      private static Object inAnotherThread(java.util.concurrent.Callable<?> action) throws InterruptedException {
        var failure = new AtomicReference<Throwable>();
        var result = new Object[1];
        var thread = new Thread(() -> {
          try {
            result[0] = action.call();
          } catch (Throwable t) {
            failure.set(t);
          }
        });
        thread.start();
        thread.join();
        var thrown = failure.get();
        if (thrown instanceof RuntimeException runtimeException) {
          throw runtimeException;
        }
        if (thrown instanceof Error error) {
          throw error;
        }
        if (thrown != null) {
          throw new AssertionError(thrown);
        }
        return result[0];
      }

      /// Asserts that stepping `iterator` from any thread but its owner raises the ownership
      /// error; called twice, because the failure must be consistent.
      private static void assertNextFromAnotherThreadFails(PyIterator iterator) throws InterruptedException {
        for (var i = 0; i < 2; i++) {
          var failure = inAnotherThread(() -> {
            try {
              IteratorIntrinsics.$next$(iterator);
              return null;
            } catch (Throwable t) {
              return t;
            }
          });
          assertInstanceOf(PyRuntimeError.class, failure);
          assertEquals(NOT_OWNER, ((Throwable) failure).getMessage());
        }
      }

      @Test
      public void iterReturnsAnIteratorConfinedToTheCreatingThread() throws InterruptedException {
        var module = run("it = iter([1, 2, 3])");
        var iterator = (PyIterator) module.getGlobal("it");
        assertEquals(1L, IteratorIntrinsics.$next$(iterator), "the creating thread consumes its iterator");

        assertNextFromAnotherThreadFails(iterator);
      }

      @Test
      public void enumerateReturnsAnIteratorConfinedToTheCreatingThread() throws InterruptedException {
        var module = run("en = enumerate(['a', 'b'])");
        var iterator = (PyIterator) module.getGlobal("en");
        assertEquals(new PyTuple.PyTuple2(0L, "a"), IteratorIntrinsics.$next$(iterator));

        assertNextFromAnotherThreadFails(iterator);
      }

      @Test
      public void filterReturnsAnIteratorConfinedToTheCreatingThread() throws InterruptedException {
        var module = run("f = filter(None, [0, 1])");
        var iterator = (PyIterator) module.getGlobal("f");
        assertEquals(1L, IteratorIntrinsics.$next$(iterator));

        assertNextFromAnotherThreadFails(iterator);
      }

      @Test
      public void mapReturnsAnIteratorConfinedToTheCreatingThread() throws InterruptedException {
        var module = run("""
            def double(x):
                return x * 2
            m = map(double, [1, 2])
            """);
        var iterator = (PyIterator) module.getGlobal("m");
        assertEquals(2L, IteratorIntrinsics.$next$(iterator));

        assertNextFromAnotherThreadFails(iterator);
      }

      @Test
      public void zipReturnsAnIteratorConfinedToTheCreatingThread() throws InterruptedException {
        var module = run("z = zip([1, 2], 'ab')");
        var iterator = (PyIterator) module.getGlobal("z");
        assertEquals(new PyTuple.PyTuple2(1L, "a"), IteratorIntrinsics.$next$(iterator));

        assertNextFromAnotherThreadFails(iterator);
      }

      @Test
      public void reversedReturnsAnIteratorConfinedToTheCreatingThread() throws InterruptedException {
        var module = run("r = reversed([1, 2, 3])");
        var iterator = (PyIterator) module.getGlobal("r");
        assertEquals(3L, IteratorIntrinsics.$next$(iterator));

        assertNextFromAnotherThreadFails(iterator);

        // the range branches create a regular range iterator internally: it is owned too
        var rangeModule = run("r = reversed(range(3))");
        var rangeIterator = (PyIterator) rangeModule.getGlobal("r");
        assertEquals(2L, IteratorIntrinsics.$next$(rangeIterator));

        assertNextFromAnotherThreadFails(rangeIterator);
      }

      @Test
      public void iterOfAnIteratorReturnsTheSameObjectWithoutChangingOwnership() throws InterruptedException {
        var module = run("it = iter([1])");
        var iterator = (PyIterator) module.getGlobal("it");

        // iter() called from another thread must return the same iterator and must not
        // transfer its ownership to the caller
        var iter = (PyFunction) module.getGlobal("iter");
        var same = (PyIterator) inAnotherThread(() -> iter.call(iterator));
        assertSame(iterator, same, "iter() of an iterator is the same object");

        assertNextFromAnotherThreadFails(iterator);
        assertEquals(1L, IteratorIntrinsics.$next$(iterator));  // the creating thread keeps consuming it
        assertNull(IteratorIntrinsics.$next$(iterator));        // ... until exhaustion
      }

      @Test
      public void enumerateDoesNotChangeTheOwnershipOfItsUnderlyingIterator() throws InterruptedException {
        var module = run("src = iter([1, 2, 3])");
        var src = (PyIterator) module.getGlobal("src");
        var enumerate = (PyFunction) module.getGlobal("enumerate");

        // the builtin runs on another thread: its outer iterator is owned by that thread,
        // while the underlying iterator stays owned by the thread that created it
        var en = (PyIterator) inAnotherThread(() -> enumerate.call(src));
        assertNextFromAnotherThreadFails(en);   // the outer iterator belongs to the calling thread
        assertEquals(1L, IteratorIntrinsics.$next$(src));           // the creating thread still owns src
        assertNextFromAnotherThreadFails(src);  // ... and only that thread
      }

      @Test
      public void filterDoesNotChangeTheOwnershipOfItsUnderlyingIterator() throws InterruptedException {
        var module = run("src = iter([0, 1, 2])");
        var src = (PyIterator) module.getGlobal("src");
        var filter = (PyFunction) module.getGlobal("filter");

        var f = (PyIterator) inAnotherThread(() -> filter.call(PyNone.INSTANCE, src));
        assertNextFromAnotherThreadFails(f);
        assertEquals(0L, IteratorIntrinsics.$next$(src));
        assertNextFromAnotherThreadFails(src);
      }

      @Test
      public void mapDoesNotChangeTheOwnershipOfItsUnderlyingIterator() throws InterruptedException {
        var module = run("""
            def double(x):
                return x * 2
            src = iter([1, 2])
            """);
        var src = (PyIterator) module.getGlobal("src");
        var map = (PyFunction) module.getGlobal("map");
        var doubleFunction = module.getGlobal("double");

        var m = (PyIterator) inAnotherThread(() -> map.call(doubleFunction, src));
        assertNextFromAnotherThreadFails(m);
        assertEquals(1L, IteratorIntrinsics.$next$(src));
        assertNextFromAnotherThreadFails(src);
      }

      @Test
      public void zipDoesNotChangeTheOwnershipOfItsUnderlyingIterator() throws InterruptedException {
        var module = run("src = iter([1, 2])");
        var src = (PyIterator) module.getGlobal("src");
        var zip = (PyFunction) module.getGlobal("zip");

        var z = (PyIterator) inAnotherThread(() -> zip.call(src));
        assertNextFromAnotherThreadFails(z);
        assertEquals(1L, IteratorIntrinsics.$next$(src));
        assertNextFromAnotherThreadFails(src);
      }

      @Test
      public void forLoopsAndUnpackingKeepWorking() throws IOException {
        assertEquals("1\n2\n3\n", runCaptureOutput("""
            for value in iter([1, 2, 3]):
                print(value)
            """));
        assertEquals("1 2\n", runCaptureOutput("""
            a, b = [1, 2]
            print(a, b)
            """));
        assertEquals("1 2\n", runCaptureOutput("""
            a, b = iter([1, 2])
            print(a, b)
            """));
      }

      @Test
      public void mutationDuringIterationStillRaisesTheSameErrors() {
        assertRaises(PyRuntimeError.class, """
            d = {'a': 1}
            for key in d:
                d['b'] = 2
            """);
        assertRaises(PyRuntimeError.class, """
            s = {1, 2, 3}
            for value in s:
                s.add(4)
            """);
      }

      @Test
      public void internalIterationStaysOwnerless() throws InterruptedException {
        var module = run("values = range(1, 3)");
        var values = module.getGlobal("values");

        // the builtins that only consume an iterable use internal iterators without owner, so
        // any thread may drive them; an immutable value like a range has no thread owner, unlike
        // the mutable containers (list, dict, set) which check their own owner
        var sum = (PyFunction) module.getGlobal("sum");
        var all = (PyFunction) module.getGlobal("all");
        var sorted = (PyFunction) module.getGlobal("sorted");
        assertEquals(3L, inAnotherThread(() -> sum.call(values)));
        assertEquals(Boolean.TRUE, inAnotherThread(() -> all.call(values)));
        var sortedLength = inAnotherThread(() -> ((PyList<?>) sorted.call("cba")).size());
        assertEquals(3, ((Number) sortedLength).intValue());
      }
    }
  }
}
