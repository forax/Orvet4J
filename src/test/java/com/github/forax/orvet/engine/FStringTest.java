package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.SyntaxErrorException;
import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.error.PyNameError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// End-to-end f-string tests: source -> AST -> bytecode -> runtime, with the values compared
/// against CPython.
public final class FStringTest {
  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static String evalString(String source) {
    return (String) run(source).getGlobal("result");
  }

  private static String fields(int from, int to) {
    return IntStream.rangeClosed(from, to)
        .mapToObj(i -> "{" + i + "}")
        .collect(Collectors.joining());
  }


  @Nested
  public final class Interpolation {
    @Test
    public void basicInterpolation() {
      assertEquals("Hello Alice, age 42", evalString("""
          name = "Alice"
          age = 42
          result = f"Hello {name}, age {age}"
          """));
    }

    @Test
    public void emptyFString() {
      assertEquals("", evalString("result = f\"\""));
      assertEquals("", evalString("result = f''"));
      assertEquals("", evalString("result = f''''''"));
    }

    @Test
    public void textOnlyFString() {
      assertEquals("text only", evalString("result = f'text only'"));
      assertEquals("{x}", evalString("result = f'{{x}}'"));
    }

    @Test
    public void multipleReplacementFields() {
      assertEquals("1 2 3", evalString("a = 1\nb = 2\nc = 3\nresult = f'{a} {b} {c}'"));
      assertEquals("7 times 12", evalString("x = 3\ny = 4\nresult = f'{x + y} times {x * y}'"));
    }

    @Test
    public void adjacentOrdinaryAndFormattedLiterals() {
      assertEquals("abc1d", evalString("result = f\"a\" \"b\" f\"c{1}\" \"d\""));
      assertEquals("Hello there Alice", evalString("""
          name = "Alice"
          result = f"Hello " 'there ' f"{name}"
          """));
    }

    @Test
    public void rawFStrings() {
      assertEquals("a\\n1b", evalString("result = fr'a\\n{1}b'"));
      assertEquals("a\\t1", evalString("result = fR'a\\t{1}'"));
      assertEquals("\\n", evalString("result = rf'\\n'"));  // rf is raw: no escape decoding
      assertEquals("a\\1", evalString("result = fr'a\\{1}'"));
    }

    @Test
    public void escapesAreDecodedInMiddleText() {
      assertEquals("a\t1\n2", evalString("result = f'a\\t{1}\\n{2}'"));
      assertEquals("'1'", evalString("result = f'\\'{1}\\''"));
      assertEquals("•1", evalString("result = f'\\N{BULLET}{1}'"));
    }

    @Test
    public void newlinesAreNormalizedInFStringText() {
      assertEquals("first\n1\nlast",
          evalString("result = f'''first\r\n{1}\r\nlast'''"));
      assertEquals("first\n1\nlast",
          evalString("result = fr'''first\r\n{1}\r\nlast'''"));
      assertEquals("first\n1\nlast",
          evalString("result = f'''first\r{1}\rlast'''"));
      assertEquals("first\n1\nlast",
          evalString("result = fr'''first\r{1}\rlast'''"));

      assertEquals("ab1",
          evalString("result = f'a\\\r\nb{1}'"));
      assertEquals("a\\\nb1",
          evalString("result = fr'a\\\r\nb{1}'"));
    }

    @Test
    public void quoteVariants() {
      assertEquals("42", evalString("result = f'{42}'"));
      assertEquals("42", evalString("result = f\"{42}\""));
      assertEquals("42", evalString("result = f'''{42}'''"));
      assertEquals("42", evalString("result = f\"\"\"{42}\"\"\""));
      assertEquals("multi\n42", evalString("result = f'''multi\n{42}'''"));
    }

    @Test
    public void bracesAreEscapedByDoubling() {
      assertEquals("{literal} 1 }{", evalString("result = f'{{literal}} {1} }}{{'"));
    }

    @Test
    public void valuesAreFormattedByDefaultConversion() {
      assertEquals("None", evalString("result = f'{None}'"));
      assertEquals("True", evalString("result = f'{True}'"));
      assertEquals("1.5", evalString("result = f'{1.5}'"));
      assertEquals("[1, 2]", evalString("l = [1, 2]\nresult = f'{l}'"));
      assertEquals("{'a': 1}", evalString("d = {'a': 1}\nresult = f'{d}'"));
      assertEquals("123456789012345678901234567890",
          evalString("result = f'{123456789012345678901234567890}'"));
    }

    @Test
    public void unicode() {
      assertEquals("été 1 à", evalString("s = '\\u00e9t\\u00e9'\nresult = f'{s} {1} \\u00e0'"));
    }

    @Test
    public void recipeTagCharactersInTextBecomeConstantPlaceholders() {
      // a literal \x01 or \x02 in the text can not go into the recipe verbatim: it is
      // passed as a String constant and referenced by a constant tag
      assertEquals("\u00011\u0002", evalString("result = f'\\x01{1}\\x02'"));
    }
  }

  @Nested
  public final class ExpressionsInsideFields {
    @Test
    public void dictDisplayAndSubscriptInsideField() {
      // the '{' of a dict display must not be confused with the field braces and the ':'
      // of a key/value pair must not start a format specification
      assertEquals("1", evalString("result = f'{ {\"a\": 1}[\"a\"] }'"));
      assertEquals("{'a': 1}", evalString("result = f'{ {\"a\": 1} }'"));
      assertEquals("{}", evalString("result = f'{ {} }'"));
      assertEquals("20", evalString("result = f'{ {\"k\": [10, 20]}[\"k\"][1] }'"));
    }

    @Test
    public void dictDisplayWithTupleKeyAndSubscriptInsideField() {
      assertEquals("v", evalString("result = f'{ {(1, 2): \"v\"}[(1, 2)] }'"));
    }

    @Test
    public void sameQuoteNestingInsideField() {
      // PEP 701: the expression is tokenized in normal mode, so it can reuse the quote
      // character of the enclosing f-string
      assertEquals("v", evalString("""
          d = {"k": "v"}
          result = f"{d["k"]}"
          """));
      assertEquals("v", evalString("""
          d = {'k': 'v'}
          result = f'{d['k']}'
          """));
      assertEquals("7", evalString("""
          d = {"k": {"in": 7}}
          result = f"{d["k"]["in"]}"
          """));
    }

    @Test
    public void sameQuoteNestingInsideFormatSpecification() {
      assertEquals("    42", evalString("""
          keys = {"w": 6}
          result = f"{42:{keys["w"]}}"
          """));
    }

    @Test
    public void backslashInsideFieldExpression() {
      // PEP 701: backslashes are allowed inside the expression of a replacement field
      assertEquals("\n", evalString("result = f\"{'\\n'}\""));
      assertEquals("['a', 'b']", evalString("result = f\"{'a\\tb'.split()}\""));
    }

    @Test
    public void multilineExpressionInsideTripleQuotedFString() {
      // PEP 701: the expression of a replacement field may span several lines
      assertEquals("\n3\n", evalString("""
          result = f\"""
          {
            1 +
            2
          }
          \"""
          """));
      assertEquals("3", evalString("""
          def add(a, b):
              return a + b
          result = f\"""{
              add(1,
                  2)
          }\"""
          """));
    }

    @Test
    public void multilineExpressionInsideSingleQuotedFString() {
      assertEquals("3", evalString("result = f'{1 +\n2}'"));
    }

    @Test
    public void tupleExpressionInsideField() {
      // a field accepts star_expressions, so a tuple display is formatted with its repr,
      // like CPython
      assertEquals("(1, 2)", evalString("a = 1\nb = 2\nresult = f'{a, b}'"));
      assertEquals("(1,)", evalString("a = 1\nresult = f'{a,}'"));
      assertEquals("(1, 2)", evalString("result = f'{(1, 2)}'"));
      assertEquals("()", evalString("result = f'{()}'"));
      assertEquals("('x', None)", evalString("a = 'x'\nresult = f'{a, None}'"));
    }
  }

  @Nested
  public final class Conversions {
    @Test
    public void conversionCharacters() {
      assertEquals("hello|'hello'|'hello'", evalString("""
          value = "hello"
          result = f'{value!s}|{value!r}|{value!a}'
          """));
    }

    @Test
    public void reprQuotesStringsOnly() {
      assertEquals("'a'", evalString("result = f'{\"a\"!r}'"));
      assertEquals("42", evalString("result = f'{42!r}'"));
    }

    @Test
    public void asciiEscapesNonAscii() {
      assertEquals("'\\xe9'", evalString("result = f'{\"\\u00e9\"!a}'"));
    }

    @Test
    public void conversionIsAppliedBeforeTheFormatSpecification() {
      // the conversion produces a str, so the '.1f' format code is rejected, like CPython
      var e = assertThrows(PyValueError.class, () -> run("result = f'{3.5!s:.1f}'"));
      assertTrue(e.getMessage().contains("Unknown format code"), e.getMessage());
      assertEquals("     3.5", evalString("result = f'{3.5!r:>8}'"));
    }

    @Test
    public void invalidConversionCharacterIsRejected() {
      assertThrows(SyntaxErrorException.class, () -> run("result = f'{42!q}'"));
    }

    @Test
    public void conversionWithNestedFormatSpecification() {
      assertEquals("  'hi'  ", evalString("""
          x = 'hi'
          w = 8
          result = f'{x!r:^{w}}'
          """));
    }
  }

  @Nested
  public final class FormatSpecifications {
    @Test
    public void formatSpecifications() {
      assertEquals("00042", evalString("result = f'{42:05d}'"));
      assertEquals("3.14", evalString("result = f'{3.14159:.2f}'"));
      assertEquals("     hello", evalString("result = f\"{'hello':>10}\""));
      assertEquals("hello     ", evalString("result = f\"{'hello':<10}\""));
      assertEquals("1,234,567", evalString("result = f'{1234567:,}'"));
      assertEquals("ff", evalString("result = f'{255:x}'"));
    }

    @Test
    public void emptyFormatSpecification() {
      // format(value, '') is str(value), like CPython
      assertEquals("42", evalString("result = f'{42:}'"));
      assertEquals("3.14", evalString("result = f'{3.14:}'"));
    }

    @Test
    public void unknownFormatCodeRaisesValueError() {
      var e = assertThrows(PyValueError.class, () -> run("result = f'{1:q}'"));
      assertTrue(e.getMessage().contains("Unknown format code"), e.getMessage());
    }

    @Test
    public void formatSpecificationOnUnsupportedTypeRaisesTypeError() {
      var e = assertThrows(PyTypeError.class, () -> run("result = f'{[1]:>3}'"));
      assertTrue(e.getMessage().contains("unsupported format string"), e.getMessage());
    }

    @Test
    public void nestedFormatSpecifications() {
      assertEquals("     3.142", evalString("""
          width = 10
          precision = 3
          value = 3.14159
          result = f'{value:{width}.{precision}f}'
          """));
      assertEquals("3.14", evalString("result = f'{3.14159:.{2}f}'"));
      assertEquals("     42", evalString("width = 7\nresult = f'{42:>{width}}'"));
    }

    @Test
    public void nestedExpressionsAreEvaluatedOnceInOrder() {
      var context = run("""
          seen = []
          def probe(v):
              seen.append(v)
              return v
          result = f'{probe(7):{probe(10)}}'
          """);
      assertEquals("         7", context.getGlobal("result"));
      var seen = (PyList<?>) context.getGlobal("seen");
      assertEquals(2, seen.size());
      assertEquals(7L, seen.get(0));
      assertEquals(10L, seen.get(1));
    }
  }

  @Nested
  public final class DebugExpressions {
    @Test
    public void debugUsesReprByDefault() {
      assertEquals("value=42", evalString("value = 42\nresult = f'{value=}'"));
      assertEquals("value='hi'", evalString("value = 'hi'\nresult = f'{value=}'"));
    }

    @Test
    public void debugUsesReprByDefaultInTripleQuotedFString() {
      assertEquals("\nvalue=42", evalString("value = 42\nresult = f'''\n{value=}'''"));
    }

    @Test
    public void debugWithFormatSpecificationUsesStrConversion() {
      assertEquals("value=hi", evalString("value = 'hi'\nresult = f'{value=:}'"));
      assertEquals("value=      42", evalString("value = 42\nresult = f'{value=:>8}'"));
    }

    @Test
    public void debugWithExplicitConversion() {
      assertEquals("value='hi'", evalString("value = 'hi'\nresult = f'{value=!r}'"));
      assertEquals("value=hi", evalString("value = 'hi'\nresult = f'{value=!s}'"));
      assertEquals("value='hi'", evalString("value = 'hi'\nresult = f'{value=!a}'"));
    }

    @Test
    public void debugPreservesSourceWhitespace() {
      assertEquals("value = 42", evalString("value = 42\nresult = f'{value = }'"));
      assertEquals("value  =  42", evalString("value = 42\nresult = f'{value  =  }'"));
      assertEquals(" (value) = 42", evalString("value = 42\nresult = f'{ (value) = }'"));
    }

    @Test
    public void debugPrefixIsTheExactSourceText() {
      assertEquals("d['a']=1", evalString("d = {'a': 1}\nresult = f\"{d['a']=}\""));
      assertEquals("value + 1=43", evalString("value = 42\nresult = f'{value + 1=}'"));
    }

    @Test
    public void debugExpressionIsEvaluatedOnce() {
      var context = run("""
          seen = []
          def probe(v):
              seen.append(v)
              return v
          result = f'{probe(7)=}'
          """);
      assertEquals("probe(7)=7", context.getGlobal("result"));
      assertEquals(1, ((PyList<?>) context.getGlobal("seen")).size());
    }

    @Test
    public void debugWithExplicitConversionAndNestedFormatSpecification() {
      // the debug prefix is concatenated with the converted value formatted by the nested
      // specification; with a specification, the explicit conversion still applies
      assertEquals("x=   'hi'   ", evalString("""
          x = 'hi'
          w = 10
          result = f'{x=!r:^{w}}'
          """));
      assertEquals("x=   42   ", evalString("""
          x = 42
          w = 8
          result = f'{x=:^{w}}'
          """));
    }
  }

  @Nested
  public final class EvaluationOrder {
    @Test
    public void exceptionFromLaterFieldAfterEarlierFieldsAreEvaluated() {
      // the fields are evaluated left to right and the exception propagates as soon as a
      // field fails, so the side effects of the earlier fields are visible
      var context = new ModuleContext();
      assertThrows(PyNameError.class, () -> Engine.run(context, """
          seen = []
          def probe(v):
              seen.append(v)
              return v
          result = f'{probe(1)} {probe(2)} {missing}'
          """));
      var seen = (PyList<?>) context.getGlobal("seen");
      assertEquals(2, seen.size());
      assertEquals(1L, seen.get(0));
      assertEquals(2L, seen.get(1));
    }

    @Test
    public void exceptionFromLaterFieldIsZeroDivision() {
      var context = new ModuleContext();
      assertThrows(PyZeroDivisionError.class, () -> Engine.run(context, """
          seen = []
          def probe(v):
              seen.append(v)
              return v
          result = f'{probe(1)} {1/0}'
          """));
      var seen = (PyList<?>) context.getGlobal("seen");
      assertEquals(1, seen.size());
      assertEquals(1L, seen.get(0));
    }

    @Test
    public void exceptionFromFirstFieldSkipsLaterFields() {
      var context = new ModuleContext();
      assertThrows(PyNameError.class, () -> Engine.run(context, """
          seen = []
          def probe(v):
              seen.append(v)
              return v
          result = f'{missing} {probe(1)}'
          """));
      assertEquals(0, ((PyList<?>) context.getGlobal("seen")).size());
    }

    @Test
    public void exceptionFromNestedFormatSpecificationAfterMainExpressionIsEvaluated() {
      var context = new ModuleContext();
      assertThrows(PyNameError.class, () -> Engine.run(context, """
          seen = []
          def probe(v):
              seen.append(v)
              return v
          result = f'{probe(7):{missing}}'
          """));
      var seen = (PyList<?>) context.getGlobal("seen");
      assertEquals(1, seen.size());
      assertEquals(7L, seen.get(0));
    }
  }

  @Nested
  public final class Scoping {
    @Test
    public void closureCaptureInsideReplacementField() {
      assertEquals("value=42", evalString("""
          def outer():
              value = 42
              def inner():
                  return f'value={value}'
              return inner()
          result = outer()
          """));
    }

    @Test
    public void closureCaptureInsideNestedFormatSpecification() {
      assertEquals("42", evalString("""
          def outer():
              width = 2
              def inner():
                  return f'{42:0{width}d}'
              return inner()
          result = outer()
          """));
    }

    @Test
    public void localVariableUsedBeforeAssignmentInReplacementField() {
      var e = assertThrows(SemanticErrorException.class, () -> run("""
          def f():
              print(f'{x}')
              x = 1
          f()
          """));
      assertTrue(e.getMessage().contains("may be used before assignment"), e.getMessage());
    }

    @Test
    public void localVariableUsedBeforeAssignmentInNestedFormatSpecification() {
      assertThrows(SemanticErrorException.class, () -> run("""
          def f():
              print(f'{1:{x}}')
              x = 1
          f()
          """));
    }

    @Test
    public void assignmentInsideReplacementFieldBindsLocally() {
      assertEquals("f(x) = 42", evalString("""
          def f(v):
              x = v
              return f'f(x) = {x}'
          result = f(42)
          """));
    }
  }

  @Nested
  public final class JvmLimits {
    @Test
    public void twoHundredReplacementFieldsAreAccepted() {
      assertEquals(IntStream.rangeClosed(1, 200).mapToObj(Integer::toString).collect(Collectors.joining()),
          evalString("result = f'" + fields(1, 200) + "'"));
    }

    @Test
    public void twoHundredAndOneReplacementFieldsAreRejected() {
      var source = "result = f'" + fields(1, 201) + "'";
      var e = assertThrows(SemanticErrorException.class, () -> run(source), source);
      assertTrue(e.getMessage().contains("more than 200 replacement fields"), e.getMessage());
    }

    @Test
    public void twoHundredNestedFieldsInASpecificationAreAccepted() {
      assertEquals("1", evalString("result = f\"{1:" + "{''}".repeat(199) + "{'d'}" + "}\""));
    }

    @Test
    public void twoHundredAndOneNestedFieldsInASpecificationAreRejected() {
      var source = "result = f\"{1:" + fields(1, 201) + "}\"";
      assertThrows(SemanticErrorException.class, () -> run(source), source);
    }

    @Test
    public void recipeAtTheUtf8LimitIsAccepted() {
      // 65534 one-byte chars + 1 argument tag = 65535 bytes
      var text = "a".repeat(65535 - 1);
      assertEquals(text + "1", evalString("result = f'" + text + "{1}'"));
    }

    @Test
    public void modifiedUtf8Counting() {
      // 'é' is 2 bytes: 32767 'é' + 1 tag = 65535 bytes, accepted
      assertEquals("é".repeat(32767) + "1", evalString("result = f'" + "é".repeat(32767) + "{1}'"));
      // '\u0800' is 3 bytes: 21844 × 3 + 1 = 65533, accepted; 21845 × 3 + 1 = 65536, rejected
      assertEquals("\u0800".repeat(21844) + "1",
          evalString("result = f'" + "\u0800".repeat(21844) + "{1}'"));
    }

    @Test
    public void oneHundredNinetyNineReplacementFieldsAreAccepted() {
      assertEquals(IntStream.rangeClosed(1, 199).mapToObj(Integer::toString).collect(Collectors.joining()),
          evalString("result = f'" + fields(1, 199) + "'"));
    }

    @Test
    public void textOnlyFStringsKeepTheSplitLiteralPath() {
      // a text-only f-string is a literal: pushString() splits long LDC constants
      var text = "a".repeat(80_000);
      assertEquals(text, evalString("result = f'" + text + "'"));
    }
  }

  @Nested
  public final class Unsupported {
    @Test
    public void tStringsRemainUnsupported() {
      var e = assertThrows(UnsupportedSyntaxException.class,
          () -> ASTBuilder.createScript("x = t'a'\n"));
      assertEquals("t-string", e.construct());
    }

    @Test
    public void tStringConcatenationRemainsUnsupported() {
      assertThrows(UnsupportedSyntaxException.class,
          () -> ASTBuilder.createScript("x = t'{a}' t'{b}'\n"));
    }
  }
}
