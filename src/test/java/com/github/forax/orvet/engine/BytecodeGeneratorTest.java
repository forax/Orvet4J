package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.SyntaxErrorException;
import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyGenerator;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySet;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.error.PyAssertionError;
import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyIndexError;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyNameError;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class BytecodeGeneratorTest {
  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static Object eval(String source, String global) {
    return run(source).getGlobal(global);
  }

  private static String runCaptureOutput(String source) {
    return captureOutput(() -> run(source));
  }

  /// Runs the source, capturing stdout, letting any exception propagate.
  private static String captureOutput(Runnable action) {
    try (var out = new ByteArrayOutputStream();
         var printStream = new PrintStream(out)) {
      var originalOut = System.out;
      System.setOut(printStream);
      try {
        action.run();
      } finally {
        System.setOut(originalOut);
      }
      return out.toString();
    } catch (IOException e) {
      throw new AssertionError(e);
    }
  }


  @Nested
  public final class Literal {

    @Test
    public void literalVariants() {
      assertEquals(42L, eval("x = 42", "x"));
      assertEquals(-7L, eval("x = -7", "x"));
      assertEquals(3.14, eval("x = 3.14", "x"));
      assertEquals(true, eval("x = True", "x"));
      assertEquals(false, eval("x = False", "x"));
      assertEquals("hello", eval("x = 'hello'", "x"));
      assertEquals("hello", eval("x = \"hello\"", "x"));
      assertEquals("", eval("x = ''", "x"));
    }

    @Test
    public void numericLiteralFormats() {
      assertEquals(31L, eval("x = 0x1F", "x"));
      assertEquals(15L, eval("x = 0o17", "x"));
      assertEquals(5L, eval("x = 0b101", "x"));
      assertEquals(1_000_000L, eval("x = 1_000_000", "x"));
      assertEquals(1.5e10, eval("x = 1.5e10", "x"));
      assertEquals(0.0015, eval("x = 1.5e-3", "x"));
    }

    @Test
    public void largeIntegerLiterals() {
      assertEquals(new BigInteger("123456789012345678901234567890"),
          eval("x = 123456789012345678901234567890", "x"));
    }

    @Test
    public void stringEscapes() {
      assertEquals("line1\nline2", eval("x = 'line1\\nline2'", "x"));
      assertEquals("tab\there", eval("x = 'tab\\there'", "x"));
      assertEquals("\\", eval("x = '\\\\'", "x"));
    }

    @Test
    public void noneCanBeComparedAndSelected() {
      assertEquals(true, eval("x = None == None", "x"));
      assertEquals(7L, eval("x = 7 if not None else 9", "x"));
      assertEquals(9L, eval("x = 7 if None else 9", "x"));
    }

    @Test
    public void integerLongBoundaryAndPromotion() {
      assertEquals(Long.MAX_VALUE, eval("x = 9223372036854775807", "x"));
      assertEquals(new BigInteger("9223372036854775808"),
          eval("x = 9223372036854775808", "x"));
      assertEquals(new BigInteger("9223372036854775808"),
          eval("x = 9223372036854775807 + 1", "x"));
    }

    @Test
    public void scientificNotationVariants() {
      assertEquals(1.0e3, eval("x = 1e3", "x"));
      assertEquals(2.5e-4, eval("x = 2.5e-4", "x"));
      assertEquals(6.0e2, eval("x = 6E+2", "x"));
    }

    @Test
    public void escapedQuotesAndCarriageReturn() {
      assertEquals("it's", eval("x = 'it\\'s'", "x"));
      assertEquals("say \"hi\"", eval("x = \"say \\\"hi\\\"\"", "x"));
      assertEquals("a\rb", eval("x = 'a\\rb'", "x"));
    }

    @Test
    public void unicodeCodePointsSurviveStringConstruction() {
      assertEquals("A😀Ω", eval("x = 'A😀Ω'", "x"));
      assertEquals("𝄞", eval("x = '𝄞'", "x"));
    }
  }

  @Nested
  public final class LongString {

    @Test
    public void veryLongAsciiStringLiteral() {
      var longStr = "a".repeat(70_000);  // > 65535 modified-UTF-8 bytes
      assertEquals(longStr, eval("x = '" + longStr + "'", "x"));
    }

    @Test
    public void veryLongEmojiStringLiteral() {
      var emoji = Character.toString(0x1F600);     // one supplementary char
      var longEmoji = emoji.repeat(20_000);        // 40000 Java chars, chunked
      assertEquals(longEmoji, eval("x = '" + longEmoji + "'", "x"));
    }

    @Test
    public void shortUnicodeString() {
      assertEquals("héllo", eval("x = 'héllo'", "x"));
      assertEquals("😀", eval("x = '😀'", "x"));
    }
  }

  @Nested
  public final class Arithmetic {

    @Test
    public void floatArithmetic() {
      assertEquals(4.0, eval("x = 1.5 + 2.5", "x"));
      assertEquals(0.5, eval("x = 1.5 - 1.0", "x"));
      assertEquals(2.25, eval("x = 1.5 * 1.5", "x"));
      assertEquals(0.75, eval("x = 1.5 / 2", "x"));
    }

    @Test
    public void mixedIntFloatArithmetic() {
      assertEquals(3.5, eval("x = 1 + 2.5", "x"));
      assertEquals(2.5, eval("x = 1.5 + 1", "x"));
    }

    @Test
    public void stringConcatenation() {
      assertEquals("ab", eval("x = 'a' + 'b'", "x"));
      assertEquals("a", eval("x = '' + 'a'", "x"));
      assertEquals("abcabc", eval("x = 'abc' + 'abc'", "x"));
    }

    @Test
    public void stringRepetition() {
      assertEquals("ababab", eval("x = 'ab' * 3", "x"));
      assertEquals("ababab", eval("x = 3 * 'ab'", "x"));
      assertEquals("", eval("x = 'ab' * 0", "x"));
    }

    @Test
    public void floorDivisionAndModuloWithNegatives() {
      assertEquals(-4L, eval("x = -7 // 2", "x"));
      assertEquals(-4L, eval("x = 7 // -2", "x"));
      assertEquals(3L, eval("x = -7 // -2", "x"));
      assertEquals(2L, eval("x = -7 % 3", "x"));
      assertEquals(-2L, eval("x = 7 % -3", "x"));
    }

    @Test
    public void power() {
      assertEquals(1L, eval("x = 5 ** 0", "x"));
      assertEquals(0.5, eval("x = 2 ** -1", "x"));
      assertEquals(1024L, eval("x = 2 ** 10", "x"));
      assertEquals(BigInteger.ONE.shiftLeft(100), eval("x = 2 ** 100", "x"));
    }

    @Test
    public void bitwiseOperators() {
      assertEquals(1L, eval("x = 5 & 3", "x"));
      assertEquals(7L, eval("x = 5 | 3", "x"));
      assertEquals(6L, eval("x = 5 ^ 3", "x"));
      assertEquals(-6L, eval("x = ~5", "x"));
    }

    @Test
    public void shiftOperators() {
      assertEquals(1024L, eval("x = 1 << 10", "x"));
      assertEquals(128L, eval("x = 1024 >> 3", "x"));
    }

    @Test
    public void unaryOperators() {
      assertEquals(5L, eval("x = +5", "x"));
      assertEquals(-5L, eval("x = -5", "x"));
      assertEquals(-3L, eval("x = -(1 + 2)", "x"));
      assertEquals(6L, eval("x = -(-6)", "x"));
    }

    @Test
    public void operatorPrecedence() {
      assertEquals(7L, eval("x = 1 + 2 * 3", "x"));
      assertEquals(9L, eval("x = (1 + 2) * 3", "x"));
      assertEquals(1L, eval("x = 1 + 2 - 2", "x"));
    }

    @Test
    public void integerArithmeticAndOperatorPrecedence() {
      assertEquals(7L, eval("x = 20 - 3 * 4 - 1", "x"));
      assertEquals(20L, eval("x = 2 * (3 + 7)", "x"));
      assertEquals(6L, eval("x = 20 // 3", "x"));
      assertEquals(2L, eval("x = 20 % 3", "x"));
    }

    @Test
    public void exponentiationIsRightAssociative() {
      assertEquals(512L, eval("x = 2 ** 3 ** 2", "x"));
      assertEquals(64L, eval("x = (2 ** 3) ** 2", "x"));
    }

    @Test
    public void unaryMinusBindsAsPythonDoesAroundPower() {
      assertEquals(-4L, eval("x = -2 ** 2", "x"));
      assertEquals(4L, eval("x = (-2) ** 2", "x"));
      assertEquals(-4L, eval("x = -(2 ** 2)", "x"));
    }

    @Test
    public void floorDivisionAndModuloHaveConsistentSigns() {
      assertEquals(-3L, eval("x = -7 // 3", "x"));
      assertEquals(2L, eval("x = -7 % 3", "x"));
      assertEquals(-3L, eval("x = 7 // -3", "x"));
      assertEquals(-2L, eval("x = 7 % -3", "x"));
      assertEquals(2L, eval("x = -7 // -3", "x"));
      assertEquals(-1L, eval("x = -7 % -3", "x"));
    }

    @Test
    public void integerAndBigIntegerBitwiseOperations() {
      assertEquals(4L, eval("x = 12 & 5", "x"));
      assertEquals(13L, eval("x = 12 | 5", "x"));
      assertEquals(9L, eval("x = 12 ^ 5", "x"));
      assertEquals(-13L, eval("x = ~12", "x"));
      assertEquals(BigInteger.ONE.shiftLeft(100),
          eval("x = 1 << 100", "x"));
    }

    @Test
    public void shiftsAndInversionOnNegativeNumbers() {
      assertEquals(-8L, eval("x = -2 << 2", "x"));
      assertEquals(-2L, eval("x = -8 >> 2", "x"));
      assertEquals(1L, eval("x = ~(-2)", "x"));
    }

    @Test
    public void floatingPointFloorDivisionAndModulo() {
      assertEquals(-3.0, eval("x = -7.0 // 3.0", "x"));
      assertEquals(2.0, eval("x = -7.0 % 3.0", "x"));
      assertEquals(-3.0, eval("x = 7.0 // -3.0", "x"));
      assertEquals(-2.0, eval("x = 7.0 % -3.0", "x"));
    }

    @Test
    public void stringConcatenationAndRepetitionCompose() {
      assertEquals("abababab", eval("x = ('ab' * 2) + ('ab' * 2)", "x"));
      assertEquals("xxxx", eval("x = 'x' * (2 + 2)", "x"));
      assertEquals("", eval("x = 'x' * -3", "x"));
    }

    @Test
    public void nestedUnaryOperators() {
      assertEquals(3L, eval("x = -(-(+3))", "x"));
      assertEquals(false, eval("x = not not False", "x"));
    }

    @Test
    public void arithmeticWithLargeIntegersRemainsExact() {
      assertEquals(new BigInteger("246913578024691357802469135780"),
          eval("x = 123456789012345678901234567890 * 2", "x"));
      assertEquals(new BigInteger("123456789012345678901234567890"),
          eval("x = 123456789012345678901234567891 - 1", "x"));
    }
  }

  @Nested
  public final class AugmentedAssignment {

    @Test
    public void allAugmentedAssignments() {
      assertEquals(8L, eval("x = 5\nx += 3", "x"));
      assertEquals(2L, eval("x = 5\nx -= 3", "x"));
      assertEquals(15L, eval("x = 5\nx *= 3", "x"));
      assertEquals(2.5, eval("x = 5\nx /= 2", "x"));
      assertEquals(1L, eval("x = 5\nx //= 3", "x"));
      assertEquals(2L, eval("x = 5\nx %= 3", "x"));
      assertEquals(125L, eval("x = 5\nx **= 3", "x"));
      assertEquals(20L, eval("x = 5\nx <<= 2", "x"));
      assertEquals(1L, eval("x = 5\nx >>= 2", "x"));
      assertEquals(1L, eval("x = 5\nx &= 3", "x"));
      assertEquals(7L, eval("x = 5\nx |= 3", "x"));
      assertEquals(6L, eval("x = 5\nx ^= 3", "x"));
    }

    @Test
    public void augAssignOnUndefinedNameIsANameError() {
      assertThrows(PyNameError.class, () -> run("x += 1"));
    }

    @Test
    public void augmentedAssignmentReadsOldValueBeforeWriting() {
      assertEquals(10L, eval("x = 5\nx += x", "x"));
      assertEquals(25L, eval("x = 5\nx *= x", "x"));
    }

    @Test
    public void augmentedAssignmentCanUseAnExpressionAsItsRightHandSide() {
      assertEquals(14L, eval("x = 2\ny = 3\nx += y * 4", "x"));
      assertEquals(2L, eval("x = 20\ny = 3\nx //= y + 7", "x"));
    }

    @Test
    public void augmentedStringAssignment() {
      assertEquals("hello world", eval("x = 'hello'\nx += ' world'", "x"));
      assertEquals("ababab", eval("x = 'ab'\nx *= 3", "x"));
    }

    @Test
    public void augmentedAssignmentInsideFunctionUsesLocalSlot() {
      var source = """
          def f(value):
              value += 3
              value *= 2
              return value
          r = f(4)
          """;
      assertEquals(14L, eval(source, "r"));
    }

    @Test
    public void augmentedAssignmentOnParameterDoesNotChangeCallerValue() {
      var source = """
          def f(value):
              value += 1
              return value
          original = 10
          changed = f(original)
          """;
      var module = run(source);

      assertEquals(10L, module.getGlobal("original"));
      assertEquals(11L, module.getGlobal("changed"));
    }
  }

  @Nested
  public final class Assignment {

    @Test
    public void chainedAssignment() {
      var module = run("a = b = c = 1");

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(1L, module.getGlobal("b"));
      assertEquals(1L, module.getGlobal("c"));
    }

    @Test
    public void reassignmentReferencingSelf() {
      assertEquals(2L, eval("x = 1\nx = x + 1", "x"));
    }

    @Test
    public void reassignmentDoesNotAffectEarlierCopies() {
      var module = run("x = 1\ny = x\nx = 2");

      assertEquals(2L, module.getGlobal("x"));
      assertEquals(1L, module.getGlobal("y"));
    }
  }


  @Nested
  public final class Comparison {

    @Test
    public void comparisonOperators() {
      assertEquals(true, eval("x = 1 < 2", "x"));
      assertEquals(true, eval("x = 2 <= 2", "x"));
      assertEquals(true, eval("x = 3 > 2", "x"));
      assertEquals(true, eval("x = 3 >= 3", "x"));
      assertEquals(true, eval("x = 1 == 1", "x"));
      assertEquals(true, eval("x = 1 != 2", "x"));
    }

    @Test
    public void identityComparisons() {
      assertEquals(true, eval("x = None is None", "x"));
      assertEquals(false, eval("x = None is not None", "x"));
      assertEquals(true, eval("a = []\nb = a\nx = a is b", "x"));
      assertEquals(false, eval("x = [] is []", "x"));
      assertEquals(true, eval("x = [] is not []", "x"));
      assertEquals(true, eval("a = []\nb = a\nc = a\nx = a is b is c", "x"));
    }

    @Test
    public void comparisonChainsEvaluateEachOperandOnce() {
      assertEquals(true, eval("x = 1 < 2 < 3 < 4", "x"));
      assertEquals(false, eval("x = 1 < 2 < 3 > 4", "x"));
      assertEquals(false, eval("x = 1 < 2 > 2", "x"));
      assertEquals(true, eval("x = 1 == 1 == 1", "x"));
      assertEquals(true, eval("x = 1 < 2 > 1", "x"));
    }

    @Test
    public void stringComparisons() {
      assertEquals(true, eval("x = 'a' < 'b'", "x"));
      assertEquals(true, eval("x = 'abc' > 'abb'", "x"));
      assertEquals(true, eval("x = 'abc' == 'abc'", "x"));
    }

    @Test
    public void equalityAcrossSupportedTypes() {
      assertEquals(true, eval("x = True == True", "x"));
      assertEquals(true, eval("x = None == None", "x"));
      assertEquals(false, eval("x = 'a' == 'b'", "x"));
      assertEquals(false, eval("x = 'a' != 'a'", "x"));
    }

    @Test
    public void containment() {
      assertEquals(true, eval("x = 'a' in 'abc'", "x"));
      assertEquals(false, eval("x = 'z' in 'abc'", "x"));
      assertEquals(true, eval("x = 'z' not in 'abc'", "x"));
      assertEquals(true, eval("x = 'abc' in 'abcdef'", "x"));
    }

    @Test
    public void containmentCombinedWithAnd() {
      assertEquals(true, eval("x = 'a' in 'abc' and 'b' in 'abc'", "x"));
      assertEquals(false, eval("x = 'a' in 'abc' and 'z' in 'abc'", "x"));
    }

    @Test
    public void comparisonOperatorsReturnFalseAsWellAsTrue() {
      assertEquals(false, eval("x = 2 < 1", "x"));
      assertEquals(false, eval("x = 2 <= 1", "x"));
      assertEquals(false, eval("x = 1 > 2", "x"));
      assertEquals(false, eval("x = 1 >= 2", "x"));
      assertEquals(false, eval("x = 1 == 2", "x"));
      assertEquals(false, eval("x = 1 != 1", "x"));
    }

    @Test
    public void comparisonChainsStopAfterFirstFalseComparison() {
      assertEquals(false, eval("x = 3 < 2 < undefined", "x"));
      assertEquals(false, eval("x = 1 > 2 < undefined", "x"));
      assertEquals(true, eval("x = 1 < 2 < 3 < 4 < 5", "x"));
    }

    @Test
    public void comparisonChainsCanMixOperators() {
      assertEquals(true, eval("x = 1 < 2 <= 2 == 2 < 3", "x"));
      assertEquals(false, eval("x = 1 < 2 != 2 < 3", "x"));
    }

    @Test
    public void containmentCanBeUsedInChains() {
      assertEquals(true, eval("x = 'a' in 'abc' == 'abc'", "x"));
      assertEquals(true, eval("x = 'a' in 'abc' and 'bc' in 'abcd'", "x"));
      assertEquals(false, eval("x = 'z' in 'abc' or 'z' in 'def'", "x"));
    }

    @Test
    public void stringOrderingUsesLexicographicComparison() {
      assertEquals(true, eval("x = 'abc' < 'abcd'", "x"));
      assertEquals(true, eval("x = 'b' > 'azzz'", "x"));
      assertEquals(true, eval("x = '' <= 'a'", "x"));
    }

    @Test
    public void equalValuesOfDifferentNumericRepresentationsCompare() {
      assertEquals(true, eval("x = 1 == 1.0", "x"));
      assertEquals(false, eval("x = 1 != 1.0", "x"));
    }
  }

  @Nested
  public final class BooleanOpKind {

    @Test
    public void truthinessOfCommonValues() {
      assertEquals(false, eval("x = not 1", "x"));
      assertEquals(true, eval("x = not 0", "x"));
      assertEquals(false, eval("x = not 'a'", "x"));
      assertEquals(true, eval("x = not ''", "x"));
      assertEquals(true, eval("x = not None", "x"));
      assertEquals(false, eval("x = not True", "x"));
      assertEquals(true, eval("x = not False", "x"));
    }

    @Test
    public void andOrCornerCases() {
      assertEquals(2L, eval("x = 1 and 2", "x"));
      assertEquals(0L, eval("x = 0 or 0", "x"));
      assertEquals(3L, eval("x = 1 and 2 and 3", "x"));
      assertEquals(1L, eval("x = 1 or 2 or 3", "x"));
      assertEquals(3L, eval("x = 0 and 2 or 3", "x"));
      assertEquals(3L, eval("x = (1 or 2) and 3", "x"));
    }

    @Test
    public void andOrWithNone() {
      assertEquals("a", eval("x = None or 'a'", "x"));
      assertEquals(true, eval("x = (None and 'a') == None", "x"));
    }

    @Test
    public void shortCircuitAvoidsEvaluation() {
      // undefined would raise a NameError if it were evaluated
      assertEquals(false, eval("x = False and undefined", "x"));
      assertEquals(true, eval("x = True or undefined", "x"));
      assertEquals(1L, eval("x = 1 if True else undefined", "x"));
    }

    @Test
    public void chainedShortCircuitReturningOperands() {
      assertEquals(true, eval("x = (0 or '') == ''", "x"));
      assertEquals(true, eval("x = (0 and '') == 0", "x"));
    }

    @Test
    public void truthinessCoversNumericAndStringEdgeValues() {
      assertEquals(true, eval("x = not 0.0", "x"));
      assertEquals(true, eval("x = not -0.0", "x"));
      assertEquals(false, eval("x = not -0.25", "x"));
      assertEquals(true, eval("x = not ''", "x"));
      assertEquals(false, eval("x = not '0'", "x"));
    }

    @Test
    public void andAndOrReturnTheActualSelectedOperand() {
      assertEquals("", eval("x = 'left' and ''", "x"));
      assertEquals("left", eval("x = 'left' or 'right'", "x"));
      assertEquals(0L, eval("x = 0 and 'right'", "x"));
      assertEquals("right", eval("x = 0 or 'right'", "x"));
    }

    @Test
    public void andOrPrecedenceAndParentheses() {
      assertEquals(1L, eval("x = 1 or 0 and 2", "x"));
      assertEquals(0L, eval("x = (1 or 0) and 0", "x"));
      assertEquals(3L, eval("x = 0 or 1 and 3", "x"));
    }

    @Test
    public void everySkippedBooleanOperandRemainsUnevaluated() {
      assertEquals(false, eval("x = False and missing_a and missing_b", "x"));
      assertEquals(true, eval("x = True or missing_a or missing_b", "x"));
      assertEquals("ok", eval("x = None or '' or 'ok'", "x"));
    }

    @Test
    public void nestedNotAndBooleanExpressions() {
      assertEquals(true, eval("x = not (0 or '')", "x"));
      assertEquals(false, eval("x = not (1 and 'yes')", "x"));
      assertEquals(true, eval("x = not (1 and 0)", "x"));
    }
  }


  @Nested
  public final class ConditionalExpression {

    @Test
    public void nestedConditionalExpressions() {
      assertEquals(1L, eval("x = 1 if True else (2 if False else 3)", "x"));
      assertEquals(3L, eval("x = 1 if False else (2 if False else 3)", "x"));
      assertEquals(2L, eval("x = 1 if False else (2 if True else 3)", "x"));
    }

    @Test
    public void conditionalExpressionIsLazy() {
      assertEquals(1L, eval("x = 1 if True else undefined", "x"));
      assertEquals(2L, eval("x = undefined if False else 2", "x"));
    }

    @Test
    public void conditionalUsesTruthinessRatherThanBooleanIdentity() {
      assertEquals("yes", eval("x = 'yes' if 1 else 'no'", "x"));
      assertEquals("no", eval("x = 'yes' if 0 else 'no'", "x"));
      assertEquals("yes", eval("x = 'yes' if 'truthy' else 'no'", "x"));
      assertEquals("no", eval("x = 'yes' if '' else 'no'", "x"));
    }

    @Test
    public void nestedConditionalExpressionsChooseOnlyOneBranch() {
      assertEquals(30L, eval("x = 10 if False else 20 if False else 30", "x"));
      assertEquals(20L, eval("x = 10 if False else 20 if True else 30", "x"));
      assertEquals(10L, eval("x = 10 if True else 20 if True else 30", "x"));
    }

    @Test
    public void onlySelectedConditionalBranchIsEvaluated() {
      assertEquals(1L, eval("x = 1 if 1 else missing", "x"));
      assertEquals(2L, eval("x = missing if 0 else 2", "x"));
    }
  }


  @Nested
  public final class ControlFlow {

    // -- if / else

    @Test
    public void ifWithAndWithoutElse() {
      assertEquals(2L, eval("x = 1\nif True:\n    x = 2", "x"));
      assertEquals(1L, eval("x = 1\nif False:\n    x = 2", "x"));
      assertEquals(2L, eval("x = 1\nif False:\n    x = 1\nelse:\n    x = 2", "x"));
    }

    @Test
    public void ifVariableAssignedInsideIsReadable() {
      assertEquals(10L, eval("x = 1\nif x:\n    y = 10\nr = y", "r"));
    }

    @Test
    public void elifSelectsTheFirstTruthyBranch() {
      var source = """
          value = 0
          if False:
              value = 1
          elif 0:
              value = 2
          elif 'yes':
              value = 3
          else:
              value = 4
          r = value
          """;

      assertEquals(3L, eval(source, "r"));
    }

    @Test
    public void elifFallsThroughToElse() {
      var source = """
          value = 0
          if False:
              value = 1
          elif False:
              value = 2
          else:
              value = 3
          r = value
          """;

      assertEquals(3L, eval(source, "r"));
    }

    @Test
    public void nestedIfElseBindsToNearestIf() {
      var source = """
          value = 0
          if True:
              if False:
                  value = 1
              else:
                  value = 2
          else:
              value = 3
          r = value
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void branchesCanContainMultipleStatements() {
      var source = """
          x = 1
          y = 2
          if True:
              x += 4
              y *= 3
              z = x + y
          r = z
          """;

      assertEquals(11L, eval(source, "r"));
    }

    // -- while

    @Test
    public void whileElseWithoutBreak() {
      var source = """
          i = 0
          while i < 3:
              i += 1
          else:
              i = 100
          r = i
          """;

      assertEquals(100L, eval(source, "r"));
    }

    @Test
    public void whileElseWithBreak() {
      var source = """
          i = 0
          while i < 10:
              i += 1
              if i == 3:
                  break
          else:
              i = 100
          r = i
          """;

      assertEquals(3L, eval(source, "r"));
    }

    @Test
    public void whileContinue() {
      var source = """
          i = 0
          s = 0
          while i < 5:
              i += 1
              if i == 3:
                  continue
              s += i
          r = s
          """;

      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void whileFalseSkipsBody() {
      var source = """
          x = 0
          while False:
              x = 1
          else:
              x = 2
          r = x
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void whileConditionIsReevaluatedAfterEachIteration() {
      var source = """
          i = 0
          total = 0
          while i < 4:
              total += i
              i += 1
          r = total
          """;

      assertEquals(6L, eval(source, "r"));
    }

    @Test
    public void whileElseRunsWhenConditionIsInitiallyFalse() {
      var source = """
          value = 1
          while False:
              value = 2
          else:
              value = 3
          r = value
          """;

      assertEquals(3L, eval(source, "r"));
    }

    @Test
    public void whileElseRunsAfterContinueAndNormalExhaustion() {
      var source = """
          i = 0
          total = 0
          while i < 4:
              i += 1
              if i % 2 == 0:
                  continue
              total += i
          else:
              total += 10
          r = total
          """;

      assertEquals(14L, eval(source, "r"));
    }

    @Test
    public void breakSkipsWhileElseEvenWhenNestedInIf() {
      var source = """
          i = 0
          value = 0
          while i < 10:
              i += 1
              if i == 2:
                  if True:
                      break
          else:
              value = 100
          r = i + value
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void nestedWhileLoopsUseTheirOwnContinueTargets() {
      var source = """
          outer = 0
          total = 0
          while outer < 3:
              outer += 1
              inner = 0
              while inner < 3:
                  inner += 1
                  if inner == 2:
                      continue
                  total += 1
          r = total
          """;

      assertEquals(6L, eval(source, "r"));
    }

    @Test
    public void nestedWhileBreakOnlyExitsInnerLoop() {
      var source = """
          outer = 0
          total = 0
          while outer < 3:
              outer += 1
              inner = 0
              while inner < 5:
                  inner += 1
                  if inner == 2:
                      break
                  total += 1
          r = total
          """;

      assertEquals(3L, eval(source, "r"));
    }


    // -- for

    @Test
    public void forElseWithoutBreak() {
      var source = """
          n = 0
          for c in 'ab':
              n += 1
          else:
              n += 10
          r = n
          """;

      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void forElseWithBreak() {
      var source = """
          n = 0
          for c in 'abcd':
              if c == 'c':
                  break
              n += 1
          else:
              n = 100
          r = n
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void forEmptyIterableRunsElse() {
      var source = """
          n = 0
          for c in '':
              n = 1
          else:
              n = 2
          r = n
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void forContinue() {
      var source = """
          s = 0
          for c in 'abc':
              if c == 'b':
                  continue
              s += 1
          r = s
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void forVariableVisibleAfterLoop() {
      assertEquals("b", eval("for c in 'ab':\n    x = c\nr = x", "r"));
    }

    @Test
    public void nestedLoopsBreakInnerOnly() {
      var source = """
          total = 0
          for i in 'abc':
              for j in 'xyz':
                  if j == 'y':
                      break
                  total += 1
          r = total
          """;

      assertEquals(3L, eval(source, "r"));
    }

    @Test
    public void nestedLoopsContinueInnerOnly() {
      var source = """
          total = 0
          for i in 'ab':
              for j in 'xyz':
                  if j == 'y':
                      continue
                  total += 1
          r = total
          """;

      assertEquals(4L, eval(source, "r"));
    }

    @Test
    public void forIteratesEveryStringCharacterInOrder() {
      var source = """
          result = ''
          for ch in 'abcd':
              result += ch
          r = result
          """;

      assertEquals("abcd", eval(source, "r"));
    }

    @Test
    public void forIteratesSupplementaryUnicodeAsOneCodePoint() {
      var source = """
          count = 0
          result = ''
          for ch in 'a😀b':
              count += 1
              result += ch
          r1 = count
          r2 = result
          """;

      var module = run(source);
      assertEquals(3L, module.getGlobal("r1"));
      assertEquals("a😀b", module.getGlobal("r2"));
    }

    @Test
    public void forElseRunsAfterContinueAndNormalExhaustion() {
      var source = """
          total = 0
          for ch in 'abc':
              if ch == 'b':
                  continue
              total += 1
          else:
              total += 10
          r = total
          """;

      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void nestedForLoopsReuseLoopVariableSlotsSafely() {
      var source = """
          total = 0
          for a in 'ab':
              for b in 'xyz':
                  total += 1
          r = total
          """;

      assertEquals(6L, eval(source, "r"));
    }

    @Test
    public void innerForBreakDoesNotSuppressOuterForElse() {
      var source = """
          total = 0
          for a in 'ab':
              for b in 'xyz':
                  break
              total += 1
          else:
              total += 10
          r = total
          """;

      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void forLoopVariableRetainsLastValueAfterExhaustion() {
      assertEquals("c", eval("for ch in 'abc':\n    last = ch\nr = ch", "r"));
    }

    @Test
    public void forLoopCanAccumulateAStringAndACharacterCount() {
      var source = """
          count = 0
          joined = ''
          for ch in 'xy':
              count += 1
              joined += ch
          r = count * 10 + (1 if joined == 'xy' else 0)
          """;

      assertEquals(21L, eval(source, "r"));
    }

    @Test
    public void mixedNestedLoopsRestoreTheirParentTargets() {
      var source = """
      total = 0
      for outer in [1, 2]:
          inner = 0
          while inner < 3:
              inner += 1
              if inner == 2:
                  continue
              if outer == 2 and inner == 3:
                  break
              total += 1
          else:
              total += 10
      result = total
      """;

      assertEquals(13L, eval(source, "result"));
    }
  }


  @Nested
  public final class Function {

    @Test
    public void zeroArgumentFunction() {
      assertEquals(42L, eval("def f():\n    return 42\nr = f()", "r"));
    }

    @Test
    public void defaultReturnIsNone() {
      assertEquals(true, eval("def f():\n    x = 1\nr = f() == None", "r"));
    }

    @Test
    public void explicitReturnNone() {
      assertEquals(true, eval("def f():\n    return None\nr = f() == None", "r"));
    }

    @Test
    public void returnInsideForLoop() {
      var source = """
          def find(s, c):
              for ch in s:
                  if ch == c:
                      return 1
              return 0
          r1 = find('abc', 'b')
          r2 = find('abc', 'z')
          """;
      var module = run(source);

      assertEquals(1L, module.getGlobal("r1"));
      assertEquals(0L, module.getGlobal("r2"));
    }

    @Test
    public void earlyReturnInsideIf() {
      var source = """
          def sign(x):
              if x > 0:
                  return 1
              if x < 0:
                  return -1
              return 0
          p = sign(5)
          n = sign(-3)
          z = sign(0)
          """;
      var module = run(source);

      assertEquals(1L, module.getGlobal("p"));
      assertEquals(-1L, module.getGlobal("n"));
      assertEquals(0L, module.getGlobal("z"));
    }

    @Test
    public void restParameterOnly() {
      var source = """
          def count(*args):
              n = 0
              for x in args:
                  n += 1
              return n
          a = count()
          b = count(1)
          c = count(1, 2, 3)
          """;
      var module = run(source);

      assertEquals(0L, module.getGlobal("a"));
      assertEquals(1L, module.getGlobal("b"));
      assertEquals(3L, module.getGlobal("c"));
    }

    @Test
    public void oneAndSeveralPositionalParameters() {
      var source = """
          def one(a):
              return a
          def many(a, b, c, d, e):
              return a + b + c + d + e
          r1 = one(42)
          r2 = many(1, 2, 3, 4, 5)
          """;
      var module = run(source);

      assertEquals(42L, module.getGlobal("r1"));
      assertEquals(15L, module.getGlobal("r2"));
    }

    @Test
    public void parametersCanBeReassignedIndependently() {
      var source = """
          def f(a, b):
              a += 10
              b *= 2
              return a + b
          r = f(1, 3)
          """;
      assertEquals(17L, eval(source, "r"));
    }

    @Test
    public void functionCanReturnFromNestedControlFlow() {
      var source = """
          def choose(x):
              if x < 0:
                  return -1
              elif x == 0:
                  return 0
              else:
                  return 1
          a = choose(-5)
          b = choose(0)
          c = choose(7)
          """;
      var module = run(source);

      assertEquals(-1L, module.getGlobal("a"));
      assertEquals(0L, module.getGlobal("b"));
      assertEquals(1L, module.getGlobal("c"));
    }

    @Test
    public void directRecursionWorksAcrossRepeatedCalls() {
      var source = """
          def factorial(n):
              if n <= 1:
                  return 1
              return n * factorial(n - 1)
          a = factorial(5)
          b = factorial(6)
          """;
      var module = run(source);

      assertEquals(120L, module.getGlobal("a"));
      assertEquals(720L, module.getGlobal("b"));
    }

    @Test
    public void repeatedCallsUseTheSameFunctionCorrectly() {
      var source = """
          def add(a, b):
              return a + b
          total = 0
          total += add(1, 2)
          total += add(3, 4)
          total += add(5, 6)
          r = total
          """;

      assertEquals(21L, eval(source, "r"));
    }

    @Test
    public void functionValuesCanBePassedAndCalledAtOneCallSite() {
      var source = """
          def increment(x):
              return x + 1
          def double(x):
              return x * 2
          def apply(fn, value):
              return fn(value)
          a = apply(increment, 10)
          b = apply(double, 10)
          """;
      var module = run(source);

      assertEquals(11L, module.getGlobal("a"));
      assertEquals(20L, module.getGlobal("b"));
    }

    @Test
    public void functionCanBeAliasedBeforeOriginalNameIsRebound() {
      var source = """
          def f():
              return 1
          old_f = f
          def f():
              return 2
          a = old_f()
          b = f()
          """;
      var module = run(source);

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(2L, module.getGlobal("b"));
    }

    @Test
    public void fixedParametersAndEmptyRestArray() {
      var source = """
          def f(first, *rest):
              count = 0
              for item in rest:
                  count += 1
              return first + count
          a = f(10)
          b = f(10, 20, 30)
          """;
      var module = run(source);

      assertEquals(10L, module.getGlobal("a"));
      assertEquals(12L, module.getGlobal("b"));
    }

    @Test
    public void fixedParametersAndRestValuesCanBeAccumulated() {
      var source = """
          def sum_from(first, *rest):
              total = first
              for item in rest:
                  total += item
              return total
          r1 = sum_from(5)
          r2 = sum_from(5, 1, 2, 3)
          """;
      var module = run(source);

      assertEquals(5L, module.getGlobal("r1"));
      assertEquals(11L, module.getGlobal("r2"));
    }

    @Test
    public void varargsFunctionAcceptsManyArguments() {
      var source = """
          def count(*items):
              n = 0
              for item in items:
                  n += 1
              return n
          r = count(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
          """;

      assertEquals(10L, eval(source, "r"));
    }

    @Test
    public void tooFewArgumentsRaisesTypeError() {
      assertThrows(PyTypeError.class, () -> run("def f(a, b):\n    return a + b\nf(1)"));
    }

    @Test
    public void tooManyArgumentsRaisesTypeErrorForFixedArityFunction() {
      assertThrows(PyTypeError.class, () -> run("def f(a):\n    return a\nf(1, 2)"));
    }

    @Test
    public void missingFixedArgumentRaisesTypeErrorForVarargsFunction() {
      assertThrows(PyTypeError.class, () -> run("def f(a, *rest):\n    return a\nf()"));
    }

    @Test
    public void callingFunctionWithWrongArityAfterEarlierValidCallStillFails() {
      var source = """
          def f(value):
              return value
          first = f(1)
          f(1, 2)
          """;

      assertThrows(PyTypeError.class, () -> run(source));
    }
  }

  @Nested
  public final class Signature {

    @Test
    public void positionalOnlyParameters() {
      var module = run("""
          def greet(name, /, punctuation="!"):
              return "hi " + name + punctuation
          a = greet("ada")
          b = greet("ada", "?")
          c = greet("ada", punctuation=".")
          """);

      assertEquals("hi ada!", module.getGlobal("a"));
      assertEquals("hi ada?", module.getGlobal("b"));
      assertEquals("hi ada.", module.getGlobal("c"));
    }

    @Test
    public void keywordOnlyParametersWithDefault() {
      var module = run("""
          def make_url(host, *, port=80, path="/"):
              return "http://" + host + ":" + str(port) + path
          a = make_url("example.com")
          b = make_url("example.com", port=8080)
          c = make_url("example.com", port=8080, path="/index")
          """);

      assertEquals("http://example.com:80/", module.getGlobal("a"));
      assertEquals("http://example.com:8080/", module.getGlobal("b"));
      assertEquals("http://example.com:8080/index", module.getGlobal("c"));
    }

    @Test
    public void boundariesOfAFunctionPassedAsValue() {
      var module = run("""
          def apply(fn, value, /):
              return fn(value)
          def scale(x, *, factor=2):
              return x * factor
          a = apply(scale, 5)
          b = apply(scale, 5)
          """);

      assertEquals(10L, module.getGlobal("a"));
      assertEquals(10L, module.getGlobal("b"));
    }

    @Test
    public void keywordOnlyParameterCanNotBeReachedPositionally() {
      assertThrows(PyTypeError.class, () -> run("""
          def f(a, *, b):
              return a + b
          f(1, 2)
          """));
    }

    @Test
    public void positionalOnlyParameterCanNotBeReachedByKeyword() {
      assertThrows(PyTypeError.class, () -> run("""
          def f(a, /):
              return a
          f(a=1)
          """));
    }

    @Test
    public void restAndKeywordOnlyWorkTogether() {
      var module = run("""
          def collect(first, *rest, separator=", "):
              total = first
              for item in rest:
                  total = total + separator + item
              return total
          a = collect("a")
          b = collect("a", "b", "c")
          c = collect("a", "b", separator=" - ")
          """);

      assertEquals("a", module.getGlobal("a"));
      assertEquals("a, b, c", module.getGlobal("b"));
      assertEquals("a - b", module.getGlobal("c"));
    }
  }

  @Nested
  public final class Closure {

    @Test
    public void captureByValueLocal() {
      var source = """
          def make():
              x = 1
              def get():
                  return x
              return get
          r = make()()
          """;

      assertEquals(1L, eval(source, "r"));
    }

    @Test
    public void captureByReferenceGlobal() {
      var source = """
          x = 1
          def outer():
              def inner():
                  return x
              return inner
          f = outer()
          x = 2
          r = f()
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void independentCapturesPerCall() {
      var source = """
          def make_adder(x):
              def add(y):
                  return x + y
              return add
          a = make_adder(1)
          b = make_adder(10)
          r1 = a(1)
          r2 = b(1)
          """;
      var module = run(source);

      assertEquals(2L, module.getGlobal("r1"));
      assertEquals(11L, module.getGlobal("r2"));
    }

    @Test
    public void deepNesting() {
      var source = """
          def a():
              def b():
                  def c():
                      return 42
                  return c()
              return b()
          r = a()
          """;

      assertEquals(42L, eval(source, "r"));
    }

    @Test
    public void captureThroughNestedLevels() {
      var source = """
          def a(x):
              def b():
                  def c():
                      return x
                  return c()
              return b()
          r = a(42)
          """;

      assertEquals(42L, eval(source, "r"));
    }

    @Test
    public void captureAndSelfRecursion() {
      var source = """
          def outer(base):
              def fact(k):
                  if k <= 1:
                      return base
                  return k * fact(k - 1)
              return fact(3)
          r = outer(1)
          """;

      assertEquals(6L, eval(source, "r"));
    }

    @Test
    public void multipleCapturedValuesKeepTheirDeclaredOrder() {
      var source = """
          def outer(a):
              b = a + 10
              c = b + 100
              def inner(d):
                  return a + b + c + d
              return inner(1)
          r = outer(2)
          """;

      assertEquals(127L, eval(source, "r"));
    }

    @Test
    public void differentClosuresFromSameDefinitionKeepIndependentCaptures() {
      var source = """
          def make(value):
              def read():
                  return value
              return read
          first = make(10)
          second = make(20)
          a = first()
          b = second()
          c = first()
          """;
      var module = run(source);

      assertEquals(10L, module.getGlobal("a"));
      assertEquals(20L, module.getGlobal("b"));
      assertEquals(10L, module.getGlobal("c"));
    }

    @Test
    public void closureCanCaptureParameterAndLocalTogether() {
      var source = """
          def make(base):
              extra = base * 2
              def compute(value):
                  return base + extra + value
              return compute
          f = make(3)
          r = f(4)
          """;

      assertEquals(13L, eval(source, "r"));
    }

    @Test
    public void nestedClosureCanCaptureThroughMoreThanOneLexicalLevel() {
      var source = """
          def outer(value):
              def middle():
                  def inner():
                      return value
                  return inner
              return middle()
          f = outer(42)
          r = f()
          """;

      assertEquals(42L, eval(source, "r"));
    }

    @Test
    public void localCaptureAndGlobalLookupCanCoexist() {
      var source = """
          global_value = 1
          def outer(local_value):
              def inner():
                  return global_value + local_value
              return inner
          f = outer(10)
          global_value = 5
          r = f()
          """;

      assertEquals(15L, eval(source, "r"));
    }

    @Test
    public void innerLocalShadowsOuterCapture() {
      var source = """
          def outer():
              value = 1
              def inner():
                  value = 2
                  return value
              return inner()
          r = outer()
          """;

      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void closuresCreatedInSeparateCallsDoNotShareCaptureState() {
      var source = """
          def make(value):
              def get():
                  return value
              return get
          a = make(3)
          b = make(8)
          r = a() * 10 + b()
          """;

      assertEquals(38L, eval(source, "r"));
    }
  }

  @Nested
  public final class ReassignMutableCapture {

    @Test
    public void reassignedCapturedLocalIsObservedByTheClosure() {
      var source = """
          def outer():
              x = 1
              def get():
                  return x
              x = 2
              return get()
          result = outer()
          """;

      assertEquals(2L, eval(source, "result"));
    }

    @Test
    public void reassignedCapturedParameterIsObservedByTheClosure() {
      var source = """
          def outer(p):
              def get():
                  return p
              p = p + 1
              return get()
          result = outer(41)
          """;

      assertEquals(42L, eval(source, "result"));
    }

    @Test
    public void reassignedCapturedRestAndKeywordRestAreObserved() {
      var source = """
          def outer(*args, **kwargs):
              def read():
                  return args[0] + kwargs["k"]
              args = (10, 20)
              kwargs = {"k": 5}
              return read()
          result = outer(1, 2, k=3)
          """;

      assertEquals(15L, eval(source, "result"));
    }

    @Test
    public void ownerAugAssignUpdatesTheCell() {
      var source = """
          def outer():
              total = 10
              def read():
                  return total
              total += 5
              total += 2
              return read()
          result = outer()
          """;

      assertEquals(17L, eval(source, "result"));
    }

    @Test
    public void ownerWalrusUpdatesTheCell() {
      var source = """
          def outer():
              x = 1
              def read():
                  return x
              (x := 5)
              return read()
          result = outer()
          """;

      assertEquals(5L, eval(source, "result"));
    }

    @Test
    public void ownerUnpackingUpdatesTheCell() {
      var source = """
          def outer():
              a, b = 1, 2
              def read():
                  return a, b
              a, b = 10, 20
              return read()[0] * 100 + read()[1]
          result = outer()
          """;

      assertEquals(1020L, eval(source, "result"));
    }

    @Test
    public void closuresCreatedInALoopShareTheFinalBinding() {
      var source = """
          def make_readers():
              readers = []
              for i in range(3):
                  readers.append(lambda: i)
              return readers

          readers = make_readers()
          result = readers[0]() * 100 + readers[1]() * 10 + readers[2]()
          """;

      assertEquals(222L, eval(source, "result"));
    }

    @Test
    public void closuresCreatedInALoopShareOneCellPerOwnerBinding() {
      var source = """
          def make():
              fns = []
              for i in range(3):
                  def get():
                      return i
                  fns.append(get)
              return fns

          fns = make()
          first = fns[0]()
          second = fns[1]()
          third = fns[2]()
          """;
      var module = run(source);

      assertEquals(2L, module.getGlobal("first"));
      assertEquals(2L, module.getGlobal("second"));
      assertEquals(2L, module.getGlobal("third"));
    }

    @Test
    public void captureForwardedThroughANonReadingIntermediate() {
      // `middle` never reads `x`, it forwards the cell unchanged, so `inner` sees the
      // value of the binding at the time of the call, not of the forwarding
      var source = """
          def outer():
              x = 1
              def middle():
                  def inner():
                      return x
                  return inner
              f = middle()
              x = 2
              x = 3
              return f()
          result = outer()
          """;

      assertEquals(3L, eval(source, "result"));
    }

    @Test
    public void selfRecursionStillWorksWhenTheNameIsCellBacked() {
      // the def binding and the later reassign make `fact` a cell; the recursive call
      // reads the current binding of the cell
      var source = """
          def outer():
              def fact(n):
                  return 1 if n <= 1 else n * fact(n - 1)
              r = fact(3)
              fact = 0
              return r
          result = outer()
          """;

      assertEquals(6L, eval(source, "result"));
    }

    @Test
    public void selfNameIsReadThroughTheCellWhenTheOwnerRebindsIt() {
      var source = """
          def outer():
              def h():
                  return h
              saved = h
              h = 42
              return saved()
          result = outer()
          """;

      assertEquals(42L, eval(source, "result"));
    }

    @Test
    public void lambdasInAGeneratorExprObserveTheFinalIterationBinding() {
      var source = """
          gen = (lambda: x for x in range(3))
          fns = list(gen)
          result = fns[0]() * 100 + fns[1]() * 10 + fns[2]()
          """;

      assertEquals(222L, eval(source, "result"));
    }

    @Test
    public void closureCreatedWhileAGeneratorIsRunningOutlivesIt() {
      var source = """
          def run():
              box = [None]
              def gen():
                  for i in range(3):
                      box[0] = lambda: i
                      yield i
              list(gen())
              return box[0]()
          result = run()
          """;

      assertEquals(2L, eval(source, "result"));
    }

    @Test
    public void speculativeCellBackedParametersAreObservedByTheClosure() {
      var source = """
          def outer(a: int, b: float):
              def read():
                  return a + b
              a = a + 1
              b = b * 2
              return read()
          result = outer(1, 2.5)
          """;

      assertEquals(7.0, eval(source, "result"));
    }

    @Test
    public void megamorphicCallSiteWithDifferentCellBackedClosures() {
      // the call site `f()` sees one closure per iteration, going through its
      // polymorphic chain and then its megamorphic path; each closure reads its own cell
      var source = """
          def make(x):
              def get():
                  return x
              x = x + 1
              return get

          fns = [make(i) for i in range(20)]
          total = 0
          for f in fns:
              total = total + f()
          result = total
          """;

      assertEquals(210L, eval(source, "result"));
    }

    @Test
    public void cellBackedClosureIsConfinedToItsOwnerThread() throws Exception {
      var module = run("""
          def outer():
              x = 1
              def get():
                  return x
              x = 2
              return get

          f = outer()
          r = f()
          """);

      assertEquals(2L, module.getGlobal("r"));
      var f = (PyFunction) module.getGlobal("f");

      // the owner thread can still use the closure
      assertEquals(2L, f.call());

      // another thread is rejected when it touches the cell
      var failure = new AtomicReference<Throwable>();
      var thread = Thread.ofVirtual().start(() -> {
        try {
          f.call();
        } catch (Throwable t) {
          failure.set(t);
        }
      });
      thread.join();

      assertInstanceOf(PyRuntimeError.class, failure.get());
      assertEquals(2L, f.call());
    }

    @Test
    public void byValueClosureIsUsableFromAnotherThread() throws Exception {
      var module = run("""
          def outer():
              x = 1
              def get():
                  return x
              return get

          f = outer()
          """);
      var f = (PyFunction) module.getGlobal("f");

      var result = new AtomicReference<>();
      var failure = new AtomicReference<Throwable>();
      var thread = Thread.ofVirtual().start(() -> {
        try {
          result.set(f.call());
        } catch (Throwable t) {
          failure.set(t);
        }
      });
      thread.join();

      assertNull(failure.get());
      assertEquals(1L, result.get());
    }

  }

  @Nested
  public final class Lambda {

    @Test
    public void zeroArgumentLambda() {
      assertEquals(42L, eval("f = lambda: 42\nr = f()", "r"));
    }

    @Test
    public void singleParameterLambda() {
      assertEquals(42L, eval("f = lambda x: x + 1\nresult = f(41)", "result"));
    }

    @Test
    public void multipleParametersLambda() {
      assertEquals(42L, eval("f = lambda x, y: x + y\nresult = f(2, 40)", "result"));
    }

    @Test
    public void defaultParameterLambda() {
      assertEquals(42L, eval("f = lambda x, y=10: x + y\nresult = f(32)", "result"));
      assertEquals(45L, eval("f = lambda x, y=10: x + y\nresult = f(32, y=13)", "result"));
    }

    @Test
    public void positionalOnlyAndKeywordOnlyParametersLambda() {
      assertEquals(6L, eval("f = lambda x, /, y, *, z=3: x + y + z\nresult = f(1, 2)", "result"));
      assertEquals(9L, eval("f = lambda x, /, y, *, z=3: x + y + z\nresult = f(1, 2, z=6)", "result"));
    }

    @Test
    public void variadicParametersLambda() {
      var module = run("""
          f = lambda *args: args
          r = f(1, 2, 3)
          g = lambda **kwargs: sorted(kwargs.keys())
          k = g(a=1, b=2)
          """);
      assertEquals(List.of(1L, 2L, 3L), ((PyTuple) module.getGlobal("r")).asJavaList());
      assertEquals(List.of("a", "b"), ((PyList<?>) module.getGlobal("k")).asJavaList());
    }

    @Test
    public void lambdaImmediatelyCalled() {
      assertEquals(6L, eval("r = (lambda a, b: a - b)(10, 4)", "r"));
    }

    @Test
    public void lambdaInAConditionalExpression() {
      assertEquals(7L, eval("r = (lambda: 7)() if True else (lambda: 9)()", "r"));
      assertEquals(9L, eval("r = (lambda: 7)() if None else (lambda: 9)()", "r"));
    }

    @Test
    public void lambdaAsArgumentOfACall() {
      assertEquals(8L, eval("def apply(fn, v):\n    return fn(v)\nr = apply(lambda x: x * 2, 4)", "r"));
    }

    @Test
    public void lambdaInsideAFunctionCapturesTheParameter() {
      var source = """
          def outer(x):
              return lambda y: x + y
          f = outer(40)
          result = f(2)
          """;

      assertEquals(42L, eval(source, "result"));
    }

    @Test
    public void lambdaCapturesALocalVariableOfTheEnclosingFunction() {
      var source = """
          def outer():
              v = 42
              return lambda: v
          f = outer()
          result = f()
          """;

      assertEquals(42L, eval(source, "result"));
    }

    @Test
    public void nestedLambdas() {
      var source = """
          f = lambda x: lambda y: x + y
          g = f(40)
          result = g(2)
          """;

      assertEquals(42L, eval(source, "result"));
    }

    @Test
    public void lambdaInAParameterDefault() {
      var source = """
          def make(n=lambda: 42):
              return n()
          r = make()
          s = make(lambda: 7)
          """;

      assertEquals(42L, eval(source, "r"));
      assertEquals(7L, eval(source, "s"));
    }

    @Test
    public void lambdaWithWalrusBody() {
      assertEquals(42L, eval("f = lambda x: (y := x)\nresult = f(42)", "result"));
    }

    @Test
    public void lambdasCreatedInSeparateCallsDoNotShareCaptureState() {
      var source = """
          def adder(n):
              return lambda v: v + n
          a = adder(100)
          b = adder(200)
          r = a(1) * 10 + b(1)
          """;

      assertEquals(1211L, eval(source, "r"));
    }

    @Test
    public void repeatedLambdaCreationCreatesFreshObjects() {
      var source = """
          results = []
          for i in range(3):
              f = lambda x=i: x
              results.append(f())
          a, b, c = results
          """;
      var module = run(source);

      assertEquals(0L, module.getGlobal("a"));
      assertEquals(1L, module.getGlobal("b"));
      assertEquals(2L, module.getGlobal("c"));
    }

    @Test
    public void lambdaCallingARecursiveFunction() {
      var source = """
          def fact(n):
              return 1 if n <= 1 else n * fact(n - 1)
          f = lambda n: fact(n)
          result = f(5)
          """;

      assertEquals(120L, eval(source, "result"));
    }

    @Test
    public void lambdaWithKeywordArguments() {
      var source = """
          f = lambda a, b, c=0: a * 100 + b * 10 + c
          r = f(1, c=3, b=2)
          """;

      assertEquals(123L, eval(source, "r"));
    }

    @Test
    public void lambdaRejectsTooManyArguments() {
      assertThrows(PyTypeError.class, () -> run("f = lambda x: x\nf(1, 2)"));
    }
  }

  @Nested
  public final class KeywordArguments {
    @Test
    public void functionCallWithOneKeywordArgument() {
      var source = """
            def f(a, b):
                return a * 10 + b
            r = f(a=1, b=2)
            """;
      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void functionCallWithMixedPositionalAndKeywordArguments() {
      var source = """
            def f(a, b, c):
                return a * 100 + b * 10 + c
            r = f(1, c=3, b=2)
            """;
      assertEquals(123L, eval(source, "r"));
    }

    @Test
    public void functionCallWithOnlyKeywordArguments() {
      var source = """
            def f(a, b):
                return a - b
            r = f(b=5, a=10)
            """;
      assertEquals(5L, eval(source, "r"));
    }

    @Test
    public void missingRequiredKeywordArgumentRaisesTypeError() {
      var source = """
            def f(a, b):
                return a + b
            r = f(a=1)
            """;
      assertThrows(PyTypeError.class, () -> run(source));
    }
  }

  @Nested
  public final class Scope {

    @Test
    public void globalReadFromFunction() {
      var source = """
          x = 1
          def f():
              return x + 1
          r1 = f()
          x = 10
          r2 = f()
          """;
      var module = run(source);

      assertEquals(2L, module.getGlobal("r1"));
      assertEquals(11L, module.getGlobal("r2"));
    }

    @Test
    public void localAssignmentDoesNotTouchGlobal() {
      var source = """
          x = 1
          def f():
              x = 2
              return x
          r1 = f()
          r2 = x
          """;
      var module = run(source);

      assertEquals(2L, module.getGlobal("r1"));
      assertEquals(1L, module.getGlobal("r2"));
    }

    @Test
    public void globalFromFunctionDoesNotLeakOut() {
      var source = """
          def f():
              x = 1
              return x
          f()
          r = x
          """;

      assertThrows(PyNameError.class, () -> run(source));
    }

    @Test
    public void functionReadsGlobalAssignedAfterDefinition() {
      var source = """
          def read_later():
              return later
          later = 73
          r = read_later()
          """;

      assertEquals(73L, eval(source, "r"));
    }

    @Test
    public void functionReadsMostRecentGlobalValue() {
      var source = """
          value = 1
          def read_value():
              return value
          first = read_value()
          value = 99
          second = read_value()
          """;
      var module = run(source);

      assertEquals(1L, module.getGlobal("first"));
      assertEquals(99L, module.getGlobal("second"));
    }

    @Test
    public void localNameShadowsGlobalForEntireFunction() {
      var source = """
          value = 100
          def f():
              value = 7
              return value
          local = f()
          global_copy = value
          """;
      var module = run(source);

      assertEquals(7L, module.getGlobal("local"));
      assertEquals(100L, module.getGlobal("global_copy"));
    }

    @Test
    public void undefinedGlobalRaisesNameErrorWhenFunctionIsCalled() {
      var source = """
          def f():
              return never_defined
          f()
          """;

      assertThrows(PyNameError.class, () -> run(source));
    }

    @Test
    public void nameAssignedOnlyInsideFunctionDoesNotBecomeGlobal() {
      var source = """
          def f():
              created_inside = 1
          f()
          result = created_inside
          """;

      assertThrows(PyNameError.class, () -> run(source));
    }
  }


  @Nested
  public final class ListLiteral {
    @Test
    public void emptyList() {
      var list = (PyList<?>) eval("x = []", "x");

      assertEquals(0, list.size());
    }

    @Test
    public void listWithElements() {
      var list = (PyList<?>) eval("x = [1, 2, 3]", "x");

      assertEquals(3, list.size());
      assertEquals(1L, list.get(0));
      assertEquals(2L, list.get(1));
      assertEquals(3L, list.get(2));
    }

    @Test
    public void nestedList() {
      var list = (PyList<?>) eval("x = [[1, 2], [3, 4]]", "x");
      assertEquals(2, list.size());

      var sub0 = (PyList<?>) list.get(0);
      var sub1 = (PyList<?>) list.get(1);
      assertEquals(1L, sub0.get(0));
      assertEquals(4L, sub1.get(1));
    }

    @Test
    public void mixedTypes() {
      var list = (PyList<?>) eval("x = [1, 'a', True, None]", "x");

      assertEquals(1L, list.get(0));
      assertEquals("a", list.get(1));
      assertEquals(Boolean.TRUE, list.get(2));
      assertEquals(PyNone.INSTANCE, list.get(3));
    }

    @Test
    public void elementsAreEvaluatedOnceFromLeftToRight() {
      var list = (PyList<?>) eval("""
          counter = [0]
          def next_value():
              counter[0] += 1
              return counter[0]
          result = [next_value(), next_value(), next_value()]
          """, "result");

      assertEquals(3, list.size());
      assertEquals(1L, list.get(0));
      assertEquals(2L, list.get(1));
      assertEquals(3L, list.get(2));
    }

    @Test
    public void eachListDisplayCreatesANewList() {
      var module = run("""
          first = [1]
          second = [1]
          first[0] = 2
          """);

      var first = (PyList<?>) module.getGlobal("first");
      var second = (PyList<?>) module.getGlobal("second");

      assertNotSame(first, second);
      assertEquals(2L, first.get(0));
      assertEquals(1L, second.get(0));
    }

    @Test
    public void nestedListDisplaysCreateIndependentChildren() {
      var outer = (PyList<?>) eval("x = [[], []]", "x");
      var first = (PyList<?>) outer.get(0);
      var second = (PyList<?>) outer.get(1);

      assertNotSame(first, second);
    }
  }


  @Nested
  public final class ListIndexing {
    @Test
    public void positiveIndex() {
      assertEquals(2L, eval("x = [1, 2, 3]; y = x[1]", "y"));
    }

    @Test
    public void negativeIndex() {
      assertEquals(3L, eval("x = [1, 2, 3]; y = x[-1]", "y"));
    }

    @Test
    public void outOfBounds() {
      assertThrows(PyIndexError.class,
          () -> eval("x = [1]; y = x[2]", "y"));
    }

    @Test
    public void negativeIndexBoundaries() {
      assertEquals(10L, eval("x = [10, 20, 30]; y = x[-3]", "y"));
      assertEquals(30L, eval("x = [10, 20, 30]; y = x[-1]", "y"));
      assertThrows(PyIndexError.class, () -> eval("x = [10, 20, 30]; y = x[-4]", "y"));
    }

    @Test
    public void booleanIndicesAreAcceptedAsIntegerIndices() {
      assertEquals(10L, eval("x = [10, 20]; y = x[False]", "y"));
      assertEquals(20L, eval("x = [10, 20]; y = x[True]", "y"));
    }

    @Test
    public void listSliceAssignmentAndDeletionWorkEndToEnd() {
      var module = run("""
                xs = [0, 1, 2, 3, 4, 5]
                full = xs[:]
                stepped = xs[1:6:2]
                reversed = xs[::-1]
                
                xs[::2] = [10, 20, 30]
                del xs[::-2]
                """);

      assertEquals(new PyList<>(0L, 1L, 2L, 3L, 4L, 5L),
          module.getGlobal("full"));
      assertEquals(new PyList<>(1L, 3L, 5L),
          module.getGlobal("stepped"));
      assertEquals(new PyList<>(5L, 4L, 3L, 2L, 1L, 0L),
          module.getGlobal("reversed"));
      assertEquals(new PyList<>(10L, 20L, 30L),
          module.getGlobal("xs"));
    }

    @Test
    public void invalidIndexTypesRaiseTypeError() {
      assertThrows(PyTypeError.class, () -> eval("x = [1]; y = x['0']", "y"));
      assertThrows(PyTypeError.class, () -> eval("x = [1]; y = x[0.0]", "y"));
      assertThrows(PyTypeError.class, () -> eval("x = [1]; y = x[None]", "y"));
    }

    @Test
    public void bigIntegerIndexRaisesIndexError() {
      assertThrows(PyOverflowError.class,
          () -> eval("x = [1]; y = x[9223372036854775808]", "y"));
    }
  }


  @Nested
  public final class ListAssignment {
    @Test
    public void setElement() {
      var list = (PyList<?>) eval("x = [1, 2, 3]; x[1] = 4", "x");

      assertEquals(1L, list.get(0));
      assertEquals(4L, list.get(1));
      assertEquals(3L, list.get(2));
    }

    @Test
    public void setNegativeIndex() {
      var list = (PyList<?>) eval("x = [1, 2, 3]; x[-1] = 9", "x");

      assertEquals(9L, list.get(2));
    }

    @Test
    public void chainedSubscriptAssignmentStoresTheSameValueInBothTargets() {
      var module = run("""
          calls = [0]
          def next_value():
              calls[0] += 1
              return 7
          left = [0]
          right = [0]
          left[0] = right[0] = next_value()
          """);

      assertEquals(7L, ((PyList<?>) module.getGlobal("left")).get(0));
      assertEquals(7L, ((PyList<?>) module.getGlobal("right")).get(0));
      assertEquals(1L, ((PyList<?>) module.getGlobal("calls")).get(0));
    }

    @Test
    public void subscriptAssignmentEvaluatesRightHandSideBeforeTheIndex() {
      var module = run("""
          events = [0]
          values = [0]
          def right_hand_side():
              events[0] = events[0] * 10 + 1
              return 42
          def index():
              events[0] = events[0] * 10 + 2
              return 0
          values[index()] = right_hand_side()
          """);

      assertEquals(12L, ((PyList<?>) module.getGlobal("events")).get(0));
      assertEquals(42L, ((PyList<?>) module.getGlobal("values")).get(0));
    }

    @Test
    public void augmentedSubscriptAssignmentMutatesTheList() {
      var list = (PyList<?>) eval("x = [2, 3]; x[0] += 5; x[-1] *= 4", "x");

      assertEquals(7L, list.get(0));
      assertEquals(12L, list.get(1));
    }

    @Test
    public void augmentedSubscriptAssignmentEvaluatesContainerAndIndexOnce() {
      var module = run("""
          values = [10]
          calls = [0, 0]
          def select_values():
              calls[0] += 1
              return values
          def select_index():
              calls[1] += 1
              return 0
          select_values()[select_index()] += 5
          """);

      assertEquals(15L, ((PyList<?>) module.getGlobal("values")).get(0));

      var calls = (PyList<?>) module.getGlobal("calls");
      assertEquals(1L, calls.get(0));
      assertEquals(1L, calls.get(1));
    }
  }

  @Nested
  public final class ListDeletion {
    @Test
    public void deleteKey() {
      var list = (PyList<?>) eval("x = [1, 2, 3]; del x[1]", "x");

      assertEquals(2, list.size());
      assertEquals(1L, list.get(0));
      assertEquals(3L, list.get(1));
    }

    @Test
    public void deleteWithNegativeIndex() {
      var list = (PyList<?>) eval("x = [1, 2, 3]; del x[-1]", "x");

      assertEquals(2, list.size());
      assertEquals(1L, list.get(0));
      assertEquals(2L, list.get(1));
    }

    @Test
    public void deletingAnOutOfRangeIndexRaisesIndexError() {
      assertThrows(PyIndexError.class, () -> run("x = [1]; del x[1]"));
    }

    @Test
    public void deletingWithANonIntegerIndexRaisesTypeError() {
      assertThrows(PyTypeError.class, () -> run("x = [1]; del x['0']"));
    }
  }


  @Nested
  public final class SetLiteral {
    @Test
    public void emptyBracesAreAnEmptyDictionaryNotASet() {
      var value = eval("x = {}", "x");

      assertInstanceOf(PyDict.class, value);
      assertEquals(0, ((PyDict<?, ?>) value).size());
    }

    @Test
    public void setWithOneElement() {
      var set = (PySet<?>) eval("x = {1}", "x");

      assertEquals(1, set.size());
      assertTrue(set.contains(1L));
    }

    @Test
    public void setWithElementsAndTrailingComma() {
      var set = (PySet<?>) eval("x = {1, 2, 3,}", "x");

      assertEquals(3, set.size());
      assertTrue(set.contains(1L));
      assertTrue(set.contains(2L));
      assertTrue(set.contains(3L));
    }

    @Test
    public void duplicatesAreEliminated() {
      var set = (PySet<?>) eval("x = {1, 2, 2, 3}", "x");

      assertEquals(3, set.size());
      assertTrue(set.contains(1L));
      assertTrue(set.contains(2L));
      assertTrue(set.contains(3L));
    }

    @Test
    public void numericEqualityEliminatesDuplicatesAndKeepsTheFirstOccurrence() {
      var set = (PySet<?>) eval("x = {1, 1.0, True}", "x");

      assertEquals(1, set.size());
    }

    @Test
    public void nestedSetDisplaysCreateIndependentSets() {
      var list = (PyList<?>) eval("x = [{1}, {1}]", "x");

      var first = (PySet<?>) list.get(0);
      var second = (PySet<?>) list.get(1);
      assertNotSame(first, second);
      assertEquals(1, first.size());
      assertEquals(1, second.size());
    }

    @Test
    public void elementsAreEvaluatedOnceFromLeftToRight() {
      var module = run("""
          order = []
          def emit(value):
              order.append(value)
              return value
          result = {emit(2), emit(1), emit(2)}
          """);

      var set = (PySet<?>) module.getGlobal("result");
      var order = (PyList<?>) module.getGlobal("order");

      assertEquals(2, set.size());      // emit(2) is evaluated twice but kept once
      assertTrue(set.contains(1L));
      assertTrue(set.contains(2L));
      assertEquals(3, order.size());    // each element expression is evaluated exactly once
      assertEquals(2L, order.get(0));
      assertEquals(1L, order.get(1));
      assertEquals(2L, order.get(2));
    }

    @Test
    public void unhashableElementRaisesTypeError() {
      var e = assertThrows(PyTypeError.class, () -> eval("x = {[1]}", "x"));

      assertEquals("unhashable type: 'list'", e.getMessage());
    }

    @Test
    public void eachEvaluationCreatesAFreshSet() {
      var module = run("""
          def make():
              return {1, 2}
          first = make()
          second = make()
          """);

      var first = (PySet<?>) module.getGlobal("first");
      var second = (PySet<?>) module.getGlobal("second");

      assertNotSame(first, second);
      assertEquals(2, first.size());
      assertEquals(2, second.size());
    }
  }


  @Nested
  public final class DictLiteral {
    @Test
    public void emptyDict() {
      var dict = (PyDict<?, ?>) eval("x = {}", "x");

      assertEquals(0, dict.size());
    }

    @Test
    public void dictWithEntries() {
      var dict = (PyDict<?, ?>) eval("x = {'a': 1, 'b': 2}", "x");

      assertEquals(2, dict.size());
      assertEquals(1L, dict.get("a"));
      assertEquals(2L, dict.get("b"));
    }

    @Test
    public void nestedDict() {
      var dict = (PyDict<?, ?>) eval("x = {'a': {'b': 2}}", "x");
      var inner = (PyDict<?, ?>) dict.get("a");

      assertNotNull(inner);
      assertEquals(2L, inner.get("b"));
    }

    @Test
    public void mixedKeyTypes() {
      var dict = (PyDict<?, ?>) eval("x = {1: 'a', 'b': 2}", "x");

      assertEquals("a", dict.get(1L));
      assertEquals(2L, dict.get("b"));
    }

    @Test
    public void duplicateKeysReplaceTheEarlierValue() {
      var dict = (PyDict<?, ?>) eval("x = {'key': 1, 'key': 2}", "x");

      assertEquals(1, dict.size());
      assertEquals(2L, dict.get("key"));
    }

    @Test
    public void equalNumericKeysReferToTheSameEntry() {
      var dict = (PyDict<?, ?>) eval("x = {1: 'integer', True: 'boolean'}", "x");

      assertEquals(1, dict.size());
      assertEquals("boolean", dict.get(1L));
      assertEquals("boolean", dict.get(Boolean.TRUE));
    }

    @Test
    public void noneCanBeUsedAsAKeyAndAsAValue() {
      var dict = (PyDict<?, ?>) eval("x = {None: None, 'empty': None}", "x");

      assertEquals(2, dict.size());
      assertEquals(PyNone.INSTANCE, dict.get(PyNone.INSTANCE));
      assertEquals(PyNone.INSTANCE, dict.get("empty"));
    }

    @Test
    public void keysAndValuesAreEvaluatedOnceFromLeftToRight() {
      var dict = (PyDict<?, ?>) eval("""
          counter = [0]
          def next_value():
              counter[0] += 1
              return counter[0]
          result = {
              next_value(): next_value(),
              next_value(): next_value()
          }
          """, "result");

      assertEquals(2, dict.size());
      assertEquals(2L, dict.get(1L));
      assertEquals(4L, dict.get(3L));
    }

    @Test
    public void eachDictDisplayCreatesANewDictionary() {
      var module = run("""
          first = {'key': 1}
          second = {'key': 1}
          first['key'] = 2
          """);
      var first = (PyDict<?, ?>) module.getGlobal("first");
      var second = (PyDict<?, ?>) module.getGlobal("second");

      assertNotSame(first, second);
      assertEquals(2L, first.get("key"));
      assertEquals(1L, second.get("key"));
    }
  }


  @Nested
  public final class DictIndexing {
    @Test
    public void getExistingKey() {
      assertEquals(1L, eval("x = {'a': 1}; y = x['a']", "y"));
    }

    @Test
    public void missingKey() {
      assertThrows(PyKeyError.class,
          () -> eval("x = {}; y = x['a']", "y"));
    }

    @Test
    public void noneValueIsNotConfusedWithAMissingKey() {
      assertEquals(PyNone.INSTANCE, eval("x = {'key': None}; y = x['key']", "y"));
    }

    @Test
    public void unhashableListKeyRaisesTypeError() {
      assertThrows(PyTypeError.class, () -> eval("x = {}; y = x[[1]]", "y"));
    }
  }


  @Nested
  public final class DictAssignment {
    @Test
    public void setNewKey() {
      var dict = (PyDict<?, ?>) eval("x = {'a': 1}; x['b'] = 2", "x");

      assertEquals(2, dict.size());
      assertEquals(2L, dict.get("b"));
    }

    @Test
    public void overwriteKey() {
      var dict = (PyDict<?, ?>) eval("x = {'a': 1}; x['a'] = 9", "x");

      assertEquals(1, dict.size());
      assertEquals(9L, dict.get("a"));
    }

    @Test
    public void augmentedSubscriptAssignmentUpdatesDictionaryValue() {
      var dict = (PyDict<?, ?>) eval("x = {'count': 2}; x['count'] += 3", "x");

      assertEquals(1, dict.size());
      assertEquals(5L, dict.get("count"));
    }

    @Test
    public void nestedContainersCanBeUpdatedThroughChainedSubscripts() {
      var dict = (PyDict<?, ?>) eval("""
          x = {'items': [[1]]}
          x['items'][0][0] = 9
          """, "x");

      var items = (PyList<?>) dict.get("items");
      assertNotNull(items);
      var first = (PyList<?>) items.get(0);
      assertNotNull(first);
      assertEquals(9L, first.get(0));
    }

    @Test
    public void unhashableKeyCannotBeAssigned() {
      assertThrows(PyTypeError.class, () -> run("x = {}; x[[1]] = 2"));
    }
  }


  @Nested
  public final class DictDeletion {
    @Test
    public void deleteKey() {
      var dict = (PyDict<?, ?>) eval("x = {'a': 1, 'b': 2}; del x['a']", "x");
      assertEquals(1, dict.size());
      assertFalse(dict.containsKey("a"));
    }

    @Test
    public void deletingAMissingKeyRaisesKeyError() {
      assertThrows(PyKeyError.class, () -> run("x = {'a': 1}; del x['missing']"));
    }

    @Test
    public void unhashableKeyCannotBeDeleted() {
      assertThrows(PyTypeError.class, () -> run("x = {}; del x[[1]]"));
    }
  }


  @Nested
  public final class TupleLiteral {

    @Test
    public void emptyTuple() {
      var tuple = (PyTuple) eval("x = ()", "x");
      assertEquals(0, tuple.size());
    }

    @Test
    public void singleElementTupleWithTrailingComma() {
      var tuple = (PyTuple) eval("x = (42,)", "x");
      assertEquals(1, tuple.size());
      assertEquals(42L, tuple.get(0));
    }

    @Test
    public void twoElementTuple() {
      var tuple = (PyTuple) eval("x = (1, 2)", "x");
      assertEquals(2, tuple.size());
      assertEquals(1L, tuple.get(0));
      assertEquals(2L, tuple.get(1));
    }

    @Test
    public void threeElementTuple() {
      var tuple = (PyTuple) eval("x = (1, 2, 3)", "x");
      assertEquals(3, tuple.size());
      assertEquals(1L, tuple.get(0));
      assertEquals(2L, tuple.get(1));
      assertEquals(3L, tuple.get(2));
    }

    @Test
    public void fourElementTuple() {
      var tuple = (PyTuple) eval("x = (1, 2, 3, 4)", "x");
      assertEquals(4, tuple.size());
      assertEquals(1L, tuple.get(0));
      assertEquals(2L, tuple.get(1));
      assertEquals(3L, tuple.get(2));
      assertEquals(4L, tuple.get(3));
    }

    @Test
    public void largeTupleUsesPyTupleN() {
      var tuple = (PyTuple) eval("x = (1, 2, 3, 4, 5, 6, 7, 8, 9, 10)", "x");
      assertEquals(10, tuple.size());
      for (var i = 0; i < 10; i++) {
        assertEquals((long) (i + 1), tuple.get(i));
      }
    }

    @Test
    public void tupleWithMixedTypes() {
      var tuple = (PyTuple) eval("x = (1, 2.5, 'hello', True, None)", "x");
      assertEquals(5, tuple.size());
      assertEquals(1L, tuple.get(0));
      assertEquals(2.5, tuple.get(1));
      assertEquals("hello", tuple.get(2));
      assertEquals(true, tuple.get(3));
      assertEquals(PyNone.INSTANCE, tuple.get(4));
    }

    @Test
    public void tupleWithExpressions() {
      var tuple = (PyTuple) eval("x = (1 + 2, 3 * 4, 'a' + 'b')", "x");
      assertEquals(3, tuple.size());
      assertEquals(3L, tuple.get(0));
      assertEquals(12L, tuple.get(1));
      assertEquals("ab", tuple.get(2));
    }

    @Test
    public void nestedTuples() {
      var tuple = (PyTuple) eval("x = ((1, 2), (3, 4))", "x");
      assertEquals(2, tuple.size());
      var first = (PyTuple) tuple.get(0);
      var second = (PyTuple) tuple.get(1);
      assertEquals(1L, first.get(0));
      assertEquals(2L, first.get(1));
      assertEquals(3L, second.get(0));
      assertEquals(4L, second.get(1));
    }

    @Test
    public void tupleEquality() {
      assertEquals(true, eval("x = (1, 2) == (1, 2)", "x"));
      assertEquals(false, eval("x = (1, 2) == (1, 3)", "x"));
    }

    @Test
    public void tupleIndexing() {
      assertEquals(2L, eval("x = (1, 2, 3)[1]", "x"));
      assertEquals(3L, eval("x = (1, 2, 3)[-1]", "x"));
    }

    @Test
    public void tupleImmutability() {
      assertThrows(PyTypeError.class, () -> run("x = (1, 2, 3)\nx[0] = 9"));
    }
  }

  @Nested
  public final class TupleIndexing {

    @Test
    public void indexFirst() {
      assertEquals(1L, eval("x = (1, 2, 3)[0]", "x"));
    }

    @Test
    public void indexLast() {
      assertEquals(3L, eval("x = (1, 2, 3)[2]", "x"));
    }

    @Test
    public void indexNegative() {
      assertEquals(3L, eval("x = (1, 2, 3)[-1]", "x"));
      assertEquals(1L, eval("x = (1, 2, 3)[-3]", "x"));
    }

    @Test
    public void indexPositiveOutOfRange() {
      assertThrows(PyIndexError.class, () -> run("x = (1, 2, 3)[3]"));
    }

    @Test
    public void indexNegativeOutOfRange() {
      assertThrows(PyIndexError.class, () -> run("x = (1, 2, 3)[-4]"));
    }

    @Test
    public void indexEmptyTuple() {
      assertThrows(PyIndexError.class, () -> run("x = ()[0]"));
    }

    @Test
    public void indexWithVariable() {
      assertEquals(20L, eval("i = 1\nx = (10, 20, 30)[i]", "x"));
    }

    @Test
    public void indexWithExpression() {
      assertEquals(30L, eval("x = (10, 20, 30)[1 + 1]", "x"));
    }

    @Test
    public void indexNestedTuple() {
      assertEquals(2L, eval("x = ((1, 2), (3, 4))[0][1]", "x"));
      assertEquals(4L, eval("x = ((1, 2), (3, 4))[1][1]", "x"));
    }

    @Test
    public void indexMixedTypes() {
      assertEquals("hello", eval("x = (1, 'hello', True)[1]", "x"));
      assertEquals(true, eval("x = (1, 'hello', True)[2]", "x"));
    }

    @Test
    public void indexInvalidType() {
      assertThrows(PyTypeError.class, () -> run("x = (1, 2)[1.5]"));
    }
  }

  @Nested
  public final class TupleAssignment {
    @Test
    public void assignToTupleElementFails() {
      // tuple is immutable
      assertThrows(PyTypeError.class, () -> run("t = (1, 2, 3)\nt[0] = 9"));
    }
  }

  @Nested
  public final class SequenceUnpacking {

    // -- fixed-size targets

    @Test
    public void tupleStyleAndListStyleTargetsHaveTheSameSemantics() {
      var module = run("""
          a, b = 1, 2
          [c, d] = 3, 4
          (e, f) = (5, 6)
          g, = (7,)
          """);

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(2L, module.getGlobal("b"));
      assertEquals(3L, module.getGlobal("c"));
      assertEquals(4L, module.getGlobal("d"));
      assertEquals(5L, module.getGlobal("e"));
      assertEquals(6L, module.getGlobal("f"));
      assertEquals(7L, module.getGlobal("g"));
    }

    @Test
    public void everySmallTupleImplementationUnpacks() {
      assertEquals(1L, eval("a, = (1,)", "a"));
      var two = run("a, b = (1, 2)");
      assertEquals(1L, two.getGlobal("a"));
      assertEquals(2L, two.getGlobal("b"));
      var three = run("a, b, c = (1, 2, 3)");
      assertEquals(1L, three.getGlobal("a"));
      assertEquals(2L, three.getGlobal("b"));
      assertEquals(3L, three.getGlobal("c"));
      var four = run("a, b, c, d = (1, 2, 3, 4)");
      assertEquals(1L, four.getGlobal("a"));
      assertEquals(4L, four.getGlobal("d"));
    }

    @Test
    public void swapAssignmentsDoNotBuildATuple() {
      assertEquals(2L, eval("""
          a = 1
          b = 2
          a, b = b, a
          """, "a"));
      assertEquals(1L, eval("a = 1\nb = 2\na, b = b, a", "b"));
    }

    @Test
    public void threeWayRotationFuses() {
      assertEquals(3L, eval("""
          a = 1
          b = 2
          c = 3
          a, b, c = c, a, b
          """, "a"));
      assertEquals(1L, eval("""
          a = 1
          b = 2
          c = 3
          a, b, c = c, a, b
          """, "b"));
      assertEquals(2L, eval("""
          a = 1
          b = 2
          c = 3
          a, b, c = c, a, b
          """, "c"));
    }

    @Test
    public void multiReturnValueUnpackFuses() {
      var source = """
          def f():
              return 5
          def g():
              return 6
          a, b = f(), g()
          """;
      assertEquals(5L, eval(source, "a"));
      assertEquals(6L, eval(source, "b"));
    }

    @Test
    public void rhsFailureLeavesTargetsUnassigned() {
      var context = new ModuleContext();
      assertThrows(PyZeroDivisionError.class, () -> Engine.run(context, """
          a = 0
          a, b = 1, 1 // 0
          """));
      assertEquals(0L, context.getGlobal("a"));
    }

    @Test
    public void tupleDisplayAssignmentEvaluatesRhsBeforeTargets() {
      var module = run("""
          events = []
          values = [0, 0]

          def rhs1():
              events.append("rhs1")
              return 10

          def rhs2():
              events.append("rhs2")
              return 20

          def index1():
              events.append("index1")
              return 0

          def index2():
              events.append("index2")
              return 1

          values[index1()], values[index2()] = rhs1(), rhs2()
          """);

      assertEquals(new PyList<Object>("rhs1", "rhs2", "index1", "index2"),
          module.getGlobal("events"));
      assertEquals(new PyList<Object>(10L, 20L), module.getGlobal("values"));
    }

    @Test
    public void longTupleAndListUnpack() {
      var tuple = run("a, b, c, d, e, f = (1, 2, 3, 4, 5, 6)");
      assertEquals(1L, tuple.getGlobal("a"));
      assertEquals(6L, tuple.getGlobal("f"));
      var list = run("[a, b, c, d, e, f] = [10, 20, 30, 40, 50, 60]");
      assertEquals(60L, list.getGlobal("f"));
    }

    @Test
    public void pyTupleNAndPyListUnpackByTheirDynamicSize() {
      var module = run("""
          values = (1, 2, 3, 4, 5)
          a, b, c, d, e = values
          other = [10, 20]
          f, g = other
          """);

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(5L, module.getGlobal("e"));
      assertEquals(10L, module.getGlobal("f"));
      assertEquals(20L, module.getGlobal("g"));
    }

    @Test
    public void emptyTargetUnpacksEmptySequence() {
      run("() = ()");
      run("[] = []");
      assertThrows(PyValueError.class, () -> run("() = (1,)"));
      assertThrows(PyValueError.class, () -> run("[] = [1]"));
    }

    @Test
    public void genericIterablesUnpackThroughTheIteratorProtocol() {
      assertEquals("x", eval("a, b = 'xy'", "a"));
      assertEquals("y", eval("a, b = 'xy'", "b"));
      var range = run("a, b, c = range(3)");
      assertEquals(0L, range.getGlobal("a"));
      assertEquals(2L, range.getGlobal("c"));
    }

    @Test
    public void builtinIteratorsUnpackByTheirValues() {
      var mapped = run("a, b = map(int, ['1', '2'])");
      assertEquals(1L, mapped.getGlobal("a"));
      assertEquals(2L, mapped.getGlobal("b"));

      var zipped = run("first, second = zip([1, 2], ['a', 'b'])");
      assertEquals(new PyTuple.PyTuple2(1L, "a"), zipped.getGlobal("first"));
      assertEquals(new PyTuple.PyTuple2(2L, "b"), zipped.getGlobal("second"));

      var backwards = run("r, s = reversed([1, 2])");
      assertEquals(2L, backwards.getGlobal("r"));
      assertEquals(1L, backwards.getGlobal("s"));
    }

    @Test
    public void builtinIteratorWithASingleElementUnpacks() {
      var module = run("a, = filter(lambda v: v % 2 == 0, [10, 21])");
      assertEquals(10L, module.getGlobal("a"));
    }

    @Test
    public void builtinIteratorsReportTooFewOrTooManyValues() {
      var tooFew = assertThrows(PyValueError.class, () -> run("a, b = map(int, ['1'])"));
      assertEquals("not enough values to unpack (expected 2, got 1)", tooFew.getMessage());

      var tooMany = assertThrows(PyValueError.class, () -> run("a, b = map(int, ['1', '2', '3'])"));
      assertEquals("too many values to unpack (expected 2)", tooMany.getMessage());
    }

    @Test
    public void tooFewValuesRaisesValueErrorWithBothCounts() {
      var e = assertThrows(PyValueError.class, () -> run("a, b = (1,)"));
      assertEquals("not enough values to unpack (expected 2, got 1)", e.getMessage());
      var listError = assertThrows(PyValueError.class, () -> run("a, b, c = [1, 2]"));
      assertEquals("not enough values to unpack (expected 3, got 2)", listError.getMessage());
    }

    @Test
    public void tooManyValuesRaisesValueErrorWithBothCounts() {
      var e = assertThrows(PyValueError.class, () -> run("a, b = (1, 2, 3)"));
      assertEquals("too many values to unpack (expected 2, got 3)", e.getMessage());
      var emptyTarget = assertThrows(PyValueError.class, () -> run("() = (1,)"));
      assertEquals("too many values to unpack (expected 0, got 1)", emptyTarget.getMessage());
    }

    private static void assertNotUnpackable(String source, String typeName) {
      var error = assertThrows(PyTypeError.class, () -> run(source));
      assertEquals("cannot unpack non-iterable " + typeName + " object", error.getMessage());
    }

    @Test
    public void nonIterableRightHandSideRaisesTypeErrorWithTheUnpackingMessage() {
      assertNotUnpackable("a, b = 5", "int");
      assertNotUnpackable("[a, b] = 5", "int");
      assertNotUnpackable("() = 5", "int");
      assertNotUnpackable("a, b = True", "bool");
    }

    @Test
    public void nonIterableRightHandSideOfAStarredTargetRaisesTypeError() {
      assertNotUnpackable("a, *b = 5", "int");
      assertNotUnpackable("*a, b = 2.5", "float");
      assertNotUnpackable("a, b, *c = None", "NoneType");
    }

    @Test
    public void nonIterableNestedValueRaisesTypeError() {
      assertNotUnpackable("a, (b, c) = 1, 2", "int");
      assertNotUnpackable("a, (*b, c) = 1, 2", "int");
    }

    @Test
    public void nonIterableForLoopElementRaisesTheUnpackingMessage() {
      assertNotUnpackable("for a, b in [1]:\n    pass", "int");

      // a plain iteration over a non-iterable keeps the message of the for loop
      var error = assertThrows(PyTypeError.class, () -> run("for a in 5:\n    pass"));
      assertEquals("'int' object is not iterable", error.getMessage());
    }

    @Test
    public void earlierTargetsRemainAssignedWhenANestedValueIsNotIterable() {
      var module = new ModuleContext();

      var error = assertThrows(PyTypeError.class, () -> Engine.run(module, """
          first = 0
          first, (second, third) = 1, 5
          """));

      assertEquals("cannot unpack non-iterable int object", error.getMessage());
      assertEquals(1L, module.getGlobal("first"));
    }

    @Test
    public void laterSubscriptTargetsSeeTheEarlierAssignments() {
      // the subscript of a target is evaluated when its turn comes, after `i` was rebound
      var module = run("""
          values = [0, 0, 0]
          i = 0
          i, values[i] = 1, 99
          """);

      assertEquals(1L, module.getGlobal("i"));
      assertEquals(new PyList<Object>(0L, 99L, 0L), module.getGlobal("values"));
    }

    @Test
    public void nestedSequenceTargetsUnpackRecursively() {
      var module = run("""
          a, (b, c) = 1, (2, 3)
          [d, [e, f]] = [4, [5, 6]]
          g, (h, (i, j)) = 7, (8, (9, 10))
          """);

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(2L, module.getGlobal("b"));
      assertEquals(3L, module.getGlobal("c"));
      assertEquals(4L, module.getGlobal("d"));
      assertEquals(6L, module.getGlobal("f"));
      assertEquals(10L, module.getGlobal("j"));
    }

    @Test
    public void subscriptAndNestedTargetsMix() {
      var module = run("""
          container = [0, 0]
          container[1], other = 9, 8
          """);

      assertEquals(new PyList<Object>(0L, 9L), module.getGlobal("container"));
      assertEquals(8L, module.getGlobal("other"));
    }

    @Test
    public void unpackingInAFunctionUsesLocals() {
      var source = """
          def swap(pair):
              left, right = pair
              return right, left
          r = swap((1, 2))
          """;
      assertEquals(new PyTuple.PyTuple2(2L, 1L), eval(source, "r"));
    }

    @Test
    public void tooManyValuesMessageMatchesCPython() {
      var e = assertThrows(PyValueError.class, () -> run("a, b = 'xyz'"));
      assertEquals("too many values to unpack (expected 2)", e.getMessage());

      var dictError = assertThrows(PyValueError.class, () -> run("a, b = {1: 'x', 2: 'y', 3: 'z'}"));
      assertEquals("too many values to unpack (expected 2, got 3)", dictError.getMessage());

      // with exactly enough values the unpack succeeds
      assertEquals(3L, eval("a, b = {1: 'x', 2: 'y'}\nr = a + b", "r"));
    }

    @Test
    public void iteratorTooFewValuesRaisesValueErrorWithValuesObtainedSoFar() {
      var e = assertThrows(PyValueError.class, () -> run("a, b, c = range(2)"));
      assertEquals("not enough values to unpack (expected 3, got 2)", e.getMessage());

      var dictError = assertThrows(PyValueError.class, () -> run("a, b, c = {'k': 1, 'j': 2}"));
      assertEquals("not enough values to unpack (expected 3, got 2)", dictError.getMessage());
    }

    @Test
    public void rhsIsEvaluatedOncePerAssignmentTarget() {
      var source = """
          calls = []
          def value():
              calls.append(1)
              return (1, 2)
          a, b = value()
          [c, d] = value()
          """;

      assertEquals(new PyList<Object>(1L, 1L), eval(source, "calls"));
    }

    @Test
    public void assignmentTargetsAreEvaluatedFromLeftToRight() {
      var module = run("""
          events = []
          values = [0, 0]
          def index(i):
              events.append(i)
              return i
          values[index(0)], values[index(1)] = [10, 20]
          """);

      assertEquals(new PyList<Object>(0L, 1L), module.getGlobal("events"));
      assertEquals(new PyList<Object>(10L, 20L), module.getGlobal("values"));
    }

    @Test
    public void earlierTargetsRemainAssignedWhenLaterNestedUnpackingFails() {
      var module = new ModuleContext();

      var error = assertThrows(PyValueError.class, () -> Engine.run(module, """
          first = 0
          first, (second, third) = [1, [2]]
          """));

      assertEquals("not enough values to unpack (expected 2, got 1)", error.getMessage());
      assertEquals(1L, module.getGlobal("first"));
    }

    // -- starred targets

    @Test
    public void starredTargetAtTheEnd() {
      var module = run("first, *rest = (1, 2, 3)");

      assertEquals(1L, module.getGlobal("first"));
      assertEquals(new PyList<Object>(2L, 3L), module.getGlobal("rest"));
    }

    @Test
    public void starredTargetAtTheBeginning() {
      var module = run("*head, tail = (1, 2, 3)");

      assertEquals(new PyList<Object>(1L, 2L), module.getGlobal("head"));
      assertEquals(3L, module.getGlobal("tail"));
    }

    @Test
    public void starredTargetInTheMiddle() {
      var module = run("first, *middle, last = (1, 2, 3, 4, 5)");

      assertEquals(1L, module.getGlobal("first"));
      assertEquals(new PyList<Object>(2L, 3L, 4L), module.getGlobal("middle"));
      assertEquals(5L, module.getGlobal("last"));
    }

    @Test
    public void emptyStarredResult() {
      var module = run("a, *rest = [1]");
      assertEquals(1L, module.getGlobal("a"));
      assertEquals(new PyList<>(), module.getGlobal("rest"));

      var bothEnds = run("a, *rest, z = [1, 2]");
      assertEquals(1L, bothEnds.getGlobal("a"));
      assertEquals(new PyList<>(), bothEnds.getGlobal("rest"));
      assertEquals(2L, bothEnds.getGlobal("z"));

      var headOnly = run("*head, tail = (1,)");
      assertEquals(new PyList<>(), headOnly.getGlobal("head"));
      assertEquals(1L, headOnly.getGlobal("tail"));
    }

    @Test
    public void oneElementStarredResult() {
      var module = run("a, *rest, z = (1, 2, 3)");

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(new PyList<Object>(2L), module.getGlobal("rest"));
      assertEquals(3L, module.getGlobal("z"));
    }

    @Test
    public void starredResultIsAlwaysAFreshPyList() {
      var source = """
          values = [1, 2, 3]
          *rest, = values
          rest.append(4)
          """;

      assertEquals(new PyList<Object>(1L, 2L, 3L), eval(source, "values"));
      assertEquals(new PyList<Object>(1L, 2L, 3L, 4L), eval(source, "rest"));
    }

    @Test
    public void starredUnpackingOfListsAndStringsAndRanges() {
      assertEquals(new PyList<Object>(20L, 30L), eval("[a, *rest] = [10, 20, 30]", "rest"));
      assertEquals(new PyList<Object>("a", "b", "c"), eval("*head, tail = 'abcd'", "head"));
      assertEquals(new PyList<Object>(1L, 2L, 3L), eval("a, *rest, z = range(5)", "rest"));
    }

    @Test
    public void starredUnpackingOfAGenericIterator() {
      // a range iterates through the generic iterator protocol
      var module = run("a, *rest, z = range(5)");

      assertEquals(0L, module.getGlobal("a"));
      assertEquals(new PyList<Object>(1L, 2L, 3L), module.getGlobal("rest"));
      assertEquals(4L, module.getGlobal("z"));

      var twoSided = run("a, b, *rest, c, d = range(6)");
      assertEquals(1L, twoSided.getGlobal("b"));
      assertEquals(new PyList<Object>(2L, 3L), twoSided.getGlobal("rest"));
      assertEquals(5L, twoSided.getGlobal("d"));
    }

    @Test
    public void starredUnpackingOfABuiltinIterator() {
      // enumerate() returns a PyIterator: the starred target consumes the remaining pairs
      var module = run("a, *b = enumerate('abc')");

      assertEquals(new PyTuple.PyTuple2(0L, "a"), module.getGlobal("a"));
      assertEquals(new PyList<Object>(new PyTuple.PyTuple2(1L, "b"), new PyTuple.PyTuple2(2L, "c")),
          module.getGlobal("b"));

      var middle = run("first, *rest, last = map(int, ['1', '2', '3', '4'])");
      assertEquals(1L, middle.getGlobal("first"));
      assertEquals(new PyList<Object>(2L, 3L), middle.getGlobal("rest"));
      assertEquals(4L, middle.getGlobal("last"));
    }

    @Test
    public void starredUnpackingRaisesValueErrorWhenTooFewValues() {
      // a, *rest, z has two required values (one before and one after the star)
      var e = assertThrows(PyValueError.class, () -> run("a, *rest, z = [1]"));
      assertEquals("not enough values to unpack (expected at least 2, got 1)", e.getMessage());

      var iteratorError = assertThrows(PyValueError.class, () -> run("a, b, *rest, c, d = (1, 2)"));
      assertEquals("not enough values to unpack (expected at least 4, got 2)", iteratorError.getMessage());
    }

    @Test
    public void starredWithIteratorConsumesIteratorOnlyOnce() {
      // the starred result is built by consuming the remaining iterator once; the suffix
      // values are popped from that same list, so nothing is iterated twice
      var module = run("a, *rest, z = range(5)");

      assertEquals(0L, module.getGlobal("a"));
      assertEquals(new PyList<Object>(1L, 2L, 3L), module.getGlobal("rest"));
      assertEquals(4L, module.getGlobal("z"));

      // the suffix extraction order does not scramble the values
      var module2 = run("*head, x, y = 'abcde'");
      assertEquals(new PyList<Object>("a", "b", "c"), module2.getGlobal("head"));
      assertEquals("d", module2.getGlobal("x"));
      assertEquals("e", module2.getGlobal("y"));
    }

    @Test
    public void nestedSequenceTargetsCanContainAStarredTarget() {
      var module = run("""
          a, (*b,) = [1, [2, 3]]
          (c, *d), e = [7, 8, 9], 10
          """);

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(new PyList<Object>(2L, 3L), module.getGlobal("b"));
      assertEquals(7L, module.getGlobal("c"));
      assertEquals(new PyList<Object>(8L, 9L), module.getGlobal("d"));
      assertEquals(10L, module.getGlobal("e"));
    }

    @Test
    public void starredUnpackingInsideAFunction() {
      var source = """
          def head_and_tail(values):
              first, *rest, last = values
              return first, last
          r = head_and_tail([1, 2, 3, 4])
          """;

      assertEquals(new PyTuple.PyTuple2(1L, 4L), eval(source, "r"));
    }

    // -- chained assignments

    @Test
    public void sequenceTargetInAChainedAssignment() {
      var module = run("a, b = c = [1, 2]");

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(2L, module.getGlobal("b"));
      assertEquals(new PyList<Object>(1L, 2L), module.getGlobal("c"));
    }

    @Test
    public void chainedSequenceTargets() {
      var module = run("a, b = [c, d] = (1, 2)");

      assertEquals(1L, module.getGlobal("a"));
      assertEquals(2L, module.getGlobal("b"));
      assertEquals(1L, module.getGlobal("c"));
      assertEquals(2L, module.getGlobal("d"));
    }

    // -- for loops

    @Test
    public void forLoopWithFixedSequenceTargets() {
      var source = """
          out = []
          for a, b in [(1, 2), (3, 4), (5, 6)]:
              out.append(a * 10 + b)
          """;

      assertEquals(new PyList<Object>(12L, 34L, 56L), eval(source, "out"));
    }

    @Test
    public void forLoopWithListStyleAndNestedTargets() {
      var source = """
          out = []
          for [a, b] in [[1, 2], [3, 4]]:
              out.append(a + b)
          for a, (b, c) in [(1, (2, 3))]:
              out.append(a + b + c)
          """;

      assertEquals(new PyList<Object>(3L, 7L, 6L), eval(source, "out"));
    }

    @Test
    public void forLoopWithStarredTarget() {
      var source = """
          out = []
          for first, *rest in [[1, 2, 3], [4], [5, 6]]:
              out.append(rest)
          """;

      assertEquals(new PyList<Object>(new PyList<Object>(2L, 3L), new PyList<>(), new PyList<Object>(6L)),
          eval(source, "out"));
    }

    @Test
    public void forLoopUnpackingErrorsPropagate() {
      assertThrows(PyValueError.class, () -> run("""
          for a, b in [(1, 2, 3)]:
              pass
          """));
      assertThrows(PyValueError.class, () -> run("""
          for a, *b, c in [[1]]:
              pass
          """));
    }

    @Test
    public void forLoopOverOtherIterablesWithSequenceTargets() {
      // each item of a string iteration is a one-character string, so the pairs come
      // from a list of two-character strings
      var module = run("""
          out = []
          for a, b in ['xy', 'zw']:
              out.append(a + b)
          """);

      // a one-character item has too few values for a two-target sequence
      assertThrows(PyValueError.class, () -> run("""
          out = []
          for a, b in 'xyz':
              out.append(b)
          """));

      assertEquals(new PyList<Object>("xy", "zw"), module.getGlobal("out"));
    }

    @Test
    public void forLoopElseClauseStillRunsAfterUnpacking() {
      var source = """
          out = []
          for a, b in [(1, 2)]:
              out.append(a + b)
          else:
              out.append('done')
          """;

      assertEquals(new PyList<Object>(3L, "done"), eval(source, "out"));
    }
  }

  @Nested
  public final class TupleDeletion {
    @Test
    public void deleteFromTupleElementFails() {
      // tuples are immutable, so items cannot be deleted
      assertThrows(PyTypeError.class, () -> run("t = (1, 2, 3)\ndel t[0]"));
    }
  }


  @Nested
  public final class ContainerOperations {
    @Test
    public void containmentUsesListElementsAndDictionaryKeys() {
      assertEquals(true, eval("x = 2 in [1, 2]", "x"));
      assertEquals(false, eval("x = 3 in [1, 2]", "x"));
      assertEquals(true, eval("x = 'key' in {'key': 'value'}", "x"));
      assertEquals(false, eval("x = 'value' in {'key': 'value'}", "x"));
    }

    @Test
    public void emptyAndNonEmptyContainersHaveExpectedTruthiness() {
      assertEquals(true, eval("x = not []", "x"));
      assertEquals(true, eval("x = not {}", "x"));
      assertEquals(false, eval("x = not [0]", "x"));
      assertEquals(false, eval("x = not {'key': None}", "x"));
    }

    @Test
    public void listEqualityComparesNestedContents() {
      assertEquals(true, eval("x = [1, [2]] == [1, [2]]", "x"));
      assertEquals(false, eval("x = [1, [2]] == [1, [3]]", "x"));
    }

    @Test
    public void dictionaryEqualityIgnoresInsertionOrder() {
      assertEquals(true,
          eval("x = {'a': 1, 'b': [2]} == {'b': [2], 'a': 1}", "x"));
    }
  }


  @Nested
  public final class MethodCall {
    @Test
    public void listAppend() {
      assertEquals(new PyList<Object>(1L), eval("""
        list = [];
        list.append(1)
        """, "list"));
    }

    @Test
    public void attributeNotFound() {
     assertThrows(PyAttributeError.class, () -> run("x = 1\ny = x.m()"));
    }
  }


  @Nested
  public final class ExceptionRaise {
    @Test
    public void uncaughtRaisePropagatesWithItsMessage() {
      var e = assertThrows(PyValueError.class, () -> run("raise ValueError('boom')\n"));
      assertEquals("boom", e.getMessage());
    }

    @Test
    public void raiseAVariableHoldingAThrowable() {
      assertEquals("same object\n", runCaptureOutput("""
          boom = ValueError('boom')
          try:
              raise boom
          except ValueError as caught:
              if caught is boom:
                  print('same object')
          """));
    }

    @Test
    public void raisingANonExceptionFailsWithATypeError() {
      assertThrows(PyTypeError.class, () -> run("raise 42\n"));
      assertThrows(PyTypeError.class, () -> run("raise 'not an exception'\n"));
    }

    @Test
    public void everySupportedExceptionConstructorWorks() {
      var sources = List.of(
          "BaseException", "Exception", "ArithmeticError", "OverflowError", "ZeroDivisionError",
          "LookupError", "IndexError", "KeyError", "AttributeError", "ImportError",
          "NameError", "RuntimeError", "TypeError", "ValueError");
      for (var name : sources) {
        var source = "try:\n    raise " + name + "('boom')\nexcept " + name + ":\n    print('caught')\n";
        assertEquals("caught\n", runCaptureOutput(source), name);
      }
    }

    @Test
    public void assertionsPassAndFailWithAssertionError() {
      run("assert 1 + 1 == 2\n");
      var error = assertThrows(PyAssertionError.class,
          () -> run("assert len([1, 2]) == 3, \"unexpected size\"\n"));
      assertEquals("unexpected size", error.getMessage());
    }

    @Test
    public void assertionMessageIsEvaluatedOnlyWhenTheTestFails() {
      run("""
          def message():
              raise ValueError('message was evaluated')
          assert True, message()
          """);
    }

    @Test
    public void assertionWithoutMessageHasAnEmptyMessage() {
      var error = assertThrows(PyAssertionError.class, () -> run("assert False\n"));
      assertEquals("", error.getMessage());
    }

    @Test
    public void assertionErrorCanBeCaughtByExcept() {
      assertEquals("caught\n", runCaptureOutput("""
          try:
              assert False, 'boom'
          except AssertionError:
              print('caught')
          """));
    }

    @Test
    public void raiseWithoutMessage() {
      assertEquals("caught\n", runCaptureOutput("""
          try:
              raise ValueError()
          except ValueError:
              print('caught')
          """));
    }
  }


  @Nested
  public final class ExceptionMatching {
    @Test
    public void javaInheritanceProvidesThePythonMatching() {
      // ZeroDivisionError is a subclass of ArithmeticError
      assertEquals("caught\n", runCaptureOutput("""
          try:
              1 / 0
          except ArithmeticError:
              print('caught')
          """));
      assertEquals("caught\n", runCaptureOutput("""
          try:
              1 / 0
          except Exception:
              print('caught')
          """));
      assertEquals("caught\n", runCaptureOutput("""
          try:
              1 / 0
          except:
              print('caught')
          """));
    }

    @Test
    public void aMoreSpecificHandlerIsCheckedBeforeItsParent() {
      assertEquals("specific\n", runCaptureOutput("""
          try:
              1 / 0
          except ZeroDivisionError:
              print('specific')
          except ArithmeticError:
              print('generic')
          """));
    }

    @Test
    public void handlersAreCheckedInSourceOrder() {
      assertEquals("value\ntype\n", runCaptureOutput("""
          def f(kind):
              try:
                  if kind == 0:
                      raise ValueError('v')
                  raise TypeError('t')
              except ValueError:
                  print('value')
              except TypeError:
                  print('type')
          f(0)
          f(1)
          """));
    }

    @Test
    public void exceptionTupleMatchesSeveralTypes() {
      assertEquals("value\ntype\n", runCaptureOutput("""
          def f(kind):
              try:
                  if kind == 0:
                      raise ValueError('v')
                  raise TypeError('t')
              except (ValueError, TypeError):
                  print(kind == 0 and 'value' or 'type')
          f(0)
          f(1)
          """));
    }

    @Test
    public void python314UnparenthesizedExceptionList() {
      assertEquals("caught\n", runCaptureOutput("""
          try:
              raise ValueError('v')
          except ValueError, TypeError:
              print('caught')
          """));
    }

    @Test
    public void bareExceptIsCheckedAfterTheTypedHandlers() {
      assertEquals("typed\n", runCaptureOutput("""
          try:
              raise ValueError('v')
          except ValueError:
              print('typed')
          except:
              print('bare')
          """));
      assertEquals("bare\n", runCaptureOutput("""
          try:
              raise TypeError('t')
          except ValueError:
              print('typed')
          except:
              print('bare')
          """));
    }

    @Test
    public void anExceptionRaisedInsideAHandlerEscapesItsOwnTry() {
      var e = assertThrows(PyTypeError.class, () -> runCaptureOutput("""
          try:
              raise ValueError('first')
          except ValueError:
              raise TypeError('second')
          except TypeError:
              print('not reached')
          """));
      assertEquals("second", e.getMessage());
    }

    @Test
    public void anExceptionRaisedInsideAHandlerIsCaughtByAnOuterTry() {
      assertEquals("outer\n", runCaptureOutput("""
          try:
              try:
                  raise ValueError('inner')
              except ValueError:
                  raise TypeError('in handler')
          except TypeError:
              print('outer')
          """));
    }

    @Test
    public void nonMatchingExceptionsPropagate() {
      var e = assertThrows(PyValueError.class, () -> run("""
          try:
              raise ValueError('v')
          except TypeError:
              print('not reached')
          """));
      assertEquals("v", e.getMessage());
    }
  }


  @Nested
  public final class ExceptionAlias {
    @Test
    public void theAliasIsBoundInsideItsHandler() {
      assertEquals("same object\n", runCaptureOutput("""
          boom = ValueError('boom')
          try:
              raise boom
          except ValueError as error:
              if error is boom:
                  print('same object')
          """));
    }

    @Test
    public void theAliasIsUsableInCallsInsideTheHandler() {
      assertEquals("described\n", runCaptureOutput("""
          def describe(e):
              return 'described'
          try:
              raise ValueError('boom')
          except ValueError as error:
              print(describe(error))
          """));
    }
  }


  @Nested
  public final class ExceptionPropagation {
    @Test
    public void exceptionsPropagateThroughSeveralCalls() {
      assertEquals("caught same object\n", runCaptureOutput("""
          boom = ValueError('boom')
          def inner():
              raise boom

          def middle():
              inner()

          def outer():
              middle()

          try:
              outer()
          except ValueError as error:
              if error is boom:
                  print('caught', 'same object')
          """));
    }

    @Test
    public void anUncaughtExceptionKeepsItsTypeThroughTheCalls() {
      var e = assertThrows(PyZeroDivisionError.class, () -> run("""
          def f():
              return 1 / 0
          def g():
              return f()
          g()
          """));
      assertEquals(PyZeroDivisionError.class, e.getClass());
    }
  }


  @Nested
  public final class ExceptionElse {
    @Test
    public void elseRunsOnlyAfterANormalCompletionOfTheBody() {
      assertEquals("body\nelse\n", runCaptureOutput("""
          try:
              print('body')
          except ValueError:
              print('handler')
          else:
              print('else')
          """));
    }

    @Test
    public void elseDoesNotRunAfterAnExceptionHasBeenHandled() {
      assertEquals("handler\n", runCaptureOutput("""
          try:
              raise ValueError('v')
          except ValueError:
              print('handler')
          else:
              print('else')
          """));
    }

    @Test
    public void anExceptionRaisedByTheElseIsNotCaughtByTheHandlersOfTheSameTry() {
      var e = assertThrows(PyValueError.class, () -> runCaptureOutput("""
          try:
              print('body')
          except ValueError:
              print('handler')
          else:
              raise ValueError('in else')
          """));
      assertEquals("in else", e.getMessage());
    }

    @Test
    public void anExceptionRaisedByTheElseIsCaughtByAnOuterTry() {
      assertEquals("body\nouter\n", runCaptureOutput("""
          try:
              try:
                  print('body')
              except ValueError:
                  print('handler')
              else:
                  raise ValueError('in else')
          except ValueError:
              print('outer')
          """));
    }
  }


  @Nested
  public final class ExceptionFinally {
    @Test
    public void finallyRunsOnNormalCompletion() {
      assertEquals("body\ncleanup\n", runCaptureOutput("""
          try:
              print('body')
          finally:
              print('cleanup')
          """));
    }

    @Test
    public void finallyRunsOnExceptionalCompletionAndTheExceptionPropagates() {
      var output = captureOutput(() ->
          assertThrows(PyValueError.class,
              () -> run("try:\n    print('body')\n    raise ValueError('boom')\nfinally:\n    print('cleanup')\n")));
      assertEquals("body\ncleanup\n", output);
    }

    @Test
    public void finallyRunsOnReturn() {
      assertEquals("cleanup\n42\n", runCaptureOutput("""
          def f():
              try:
                  return 42
              finally:
                  print('cleanup')
          print(f())
          """));
    }

    @Test
    public void finallyRunsOnBreak() {
      assertEquals("cleanup\ndone\n", runCaptureOutput("""
          while True:
              try:
                  break
              finally:
                  print('cleanup')
          print('done')
          """));
    }

    @Test
    public void finallyRunsOnContinue() {
      assertEquals("iter\ncleanup\niter\ncleanup\ndone\n", runCaptureOutput("""
          for i in range(2):
              try:
                  print('iter')
                  continue
              finally:
                  print('cleanup')
          print('done')
          """));
    }

    @Test
    public void aBreakThatDoesNotLeaveTheTryDoesNotRunItsFinalizerPrematurely() {
      assertEquals("after loop\ncleanup\n", runCaptureOutput("""
          try:
              while True:
                  break
              print('after loop')
          finally:
              print('cleanup')
          """));
    }

    @Test
    public void nestedFinalizersRunFromInnermostToOutermost() {
      assertEquals("inner\nouter\n1\n", runCaptureOutput("""
          def f():
              try:
                  try:
                      return 1
                  finally:
                      print('inner')
              finally:
                  print('outer')
          print(f())
          """));
    }

    @Test
    public void anOuterFinalizerStillRunsWhenAnInnerFinalizerRaises() {
      var output = captureOutput(() -> assertThrows(PyValueError.class, () -> run("""
          def f():
              try:
                  try:
                      return 1
                  finally:
                      print('inner')
                      raise ValueError('inner boom')
              finally:
                  print('outer')
          f()
          """)));
      assertEquals("inner\nouter\n", output);
    }

    @Test
    public void anExceptionRaisedByAFinalizerIsNotCaughtByTheHandlersOfTheSameTry() {
      var e = assertThrows(PyValueError.class, () -> run("""
          try:
              print('body')
          except ValueError:
              print('handler')
          finally:
              raise ValueError('second')
          """));
      assertEquals("second", e.getMessage());
    }

    @Test
    public void anExceptionRaisedByAFinalizerPropagatesToTheEnclosingHandlers() {
      assertEquals("body\nouter\n", runCaptureOutput("""
          try:
              try:
                  print('body')
              finally:
                  raise ValueError('cleanup boom')
          except ValueError:
              print('outer')
          """));
    }

    @Test
    public void finalizersRunInOrderOnAnExceptionalExitOfNestedTries() {
      var output = captureOutput(() -> assertThrows(PyValueError.class, () -> run("""
          try:
              try:
                  raise ValueError('boom')
              finally:
                  print('inner')
          finally:
              print('outer')
          """)));
      assertEquals("inner\nouter\n", output);
    }

    @Test
    public void returnInsideHandlersAndElseWithAFinally() {
      assertEquals("handler cleanup\n1\nelse cleanup\n2\n", runCaptureOutput("""
          def f(kind):
              try:
                  if kind == 0:
                      raise ValueError('v')
              except ValueError:
                  try:
                      return 1
                  finally:
                      print('handler cleanup')
              else:
                  try:
                      return 2
                  finally:
                      print('else cleanup')
          print(f(0))
          print(f(1))
          """));
    }

    @Test
    public void breakThroughTwoNestedFinalizersRunsThemInOrder() {
      assertEquals("inner\nouter\ndone\n", runCaptureOutput("""
          while True:
              try:
                  try:
                      break
                  finally:
                      print('inner')
              finally:
                  print('outer')
          print('done')
          """));
    }
  }


  @Nested
  public final class RuntimeError {

    @Test
    public void typeErrors() {
      assertThrows(PyTypeError.class, () -> run("x = 1 / 'a'"));
      assertThrows(PyTypeError.class, () -> run("x = 'a' + 1"));
      assertThrows(PyTypeError.class, () -> run("x = None + 1"));
      assertThrows(PyTypeError.class, () -> run("x = 1\nx()"));
    }

    // -- unsupported constructs

    @Test
    public void moreUnsupportedConstructs() {
      assertThrows(UnsupportedSyntaxException.class, () -> run("x = 1\ndel x"));
    }

    @Test
    public void invalidNumericAndBitwiseOperandCombinationsRaiseTypeError() {
      assertThrows(PyTypeError.class, () -> run("x = 1 - 'a'"));
      assertThrows(PyTypeError.class, () -> run("x = 1 * None"));
      assertThrows(PyTypeError.class, () -> run("x = 1 << 1.5"));
      assertThrows(PyTypeError.class, () -> run("x = 'a' // 2"));
      assertThrows(PyTypeError.class, () -> run("x = 1\ny = x[1:2]"));
    }

    @Test
    public void callingNonFunctionValuesRaisesTypeError() {
      assertThrows(PyTypeError.class, () -> run("value = 42\nvalue()"));
      assertThrows(PyTypeError.class, () -> run("value = 'text'\nvalue(1)"));
    }

    @Test
    public void readingUndefinedTopLevelNameRaisesNameError() {
      assertThrows(PyNameError.class, () -> run("result = not_defined"));
    }
  }

  @Nested
  public final class BytecodeStress {
    @Test
    public void manyMainLocalsReceiveDistinctSlots() {
      var source = new StringBuilder();
      var expected = 0L;
      for (int i = 0; i < 100; i++) {
        source.append('v').append(i).append(" = ").append(i).append('\n');
        expected += i;
      }
      source.append("result = ");
      for (int i = 0; i < 100; i++) {
        if (i != 0) {
          source.append(" + ");
        }
        source.append('v').append(i);
      }
      source.append('\n');

      assertEquals(expected, eval(source.toString(), "result"));
    }

    @Test
    public void manyFunctionLocalsAndTemporariesDoNotOverlap() {
      var source = new StringBuilder("def calculate(seed):\n    total = seed\n");
      for (int i = 0; i < 60; i++) {
        source.append("    value").append(i).append(" = ").append(i).append('\n');
        source.append("    total += value").append(i).append('\n');
      }
      source.append("    return total\nr = calculate(10)\n");

      assertEquals(10L + (59L * 60L / 2L), eval(source.toString(), "r"));
    }

    @Test
    public void manyFunctionParametersAreLoadedFromCorrectSlots() {
      var source = """
          def combine(a, b, c, d, e, f, g, h):
              return a + b * 10 + c * 100 + d * 1000 + e * 10000 + f * 100000 + g * 1000000 + h * 10000000
          r = combine(1, 2, 3, 4, 5, 6, 7, 8)
          """;

      assertEquals(87_654_321L, eval(source, "r"));
    }

    @Test
    public void chainedComparisonUsesManyIntermediateValues() {
      assertEquals(true, eval("x = 0 < 1 < 2 < 3 < 4 < 5 < 6 < 7 < 8 < 9", "x"));
    }

    @Test
    public void nestedBranchesAndLoopsPreserveStackAndLoopTargets() {
      var source = """
          total = 0
          for outer in 'abc':
              i = 0
              while i < 4:
                  i += 1
                  if i == 2:
                      continue
                  elif i == 4:
                      break
                  else:
                      if outer == 'b':
                          total += 2
                      else:
                          total += 1
          else:
              total += 10
          r = total
          """;

      assertEquals(18L, eval(source, "r"));
    }

    @Test
    public void manyCapturedNamesAreBoundToTheirOwnValues() {
      var source = """
          def outer():
              a = 1
              b = 2
              c = 3
              d = 4
              e = 5
              f = 6
              def inner():
                  return a + b + c + d + e + f
              return inner
          get_values = outer()
          r = get_values()
          """;

      assertEquals(21L, eval(source, "r"));
    }

    @Test
    public void functionLocalSlotsBeyond255UseWideInstructions() {
      var source = new StringBuilder("""
          def calculate():
              total = 0
          """);

      var expected = 0L;
      for (var i = 0; i < 300; i++) {
        source.append("    value").append(i)
            .append(" = ").append(i).append('\n');
        source.append("    total += value").append(i).append('\n');
        expected += i;
      }

      source.append("""
          for item in [1, 2]:
              total += item
          return total
      
      result = calculate()
      """);

      assertEquals(expected + 3, eval(source.toString(), "result"));
    }

    private String callWithArguments(int count) {
      var source = new StringBuilder("""
          def count(*args):
              return len(args)
          result = count(
          """);

      for (var i = 0; i < count; i++) {
        if (i != 0) {
          source.append(", ");
        }
        source.append(i);
      }

      return source.append(")\n").toString();
    }

    @Test
    public void maximumSupportedCallArguments() {
      assertEquals(252L, eval(callWithArguments(252), "result"));
    }

    @Test
    public void tooManyCallArgumentsAreRejected() {
      var error = assertThrows(
          SemanticErrorException.class, () -> run(callWithArguments(253)));

      assertTrue(error.getMessage().contains("call with more than 252 arguments"));
      assertEquals(3, error.line());
    }

    private String closureWithCaptures(int count) {
      var source = new StringBuilder("def outer():\n");
      for (int i = 0; i < count; i++) {
        source.append("    value").append(i)
            .append(" = ").append(i).append('\n');
      }

      source.append("    def inner():\n        return ");
      for (int i = 0; i < count; i++) {
        if (i != 0) {
          source.append(" + ");
        }
        source.append("value").append(i);
      }
      source.append('\n');

      source.append("""
              return inner
          result = outer()()
          """);
      return source.toString();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "CI", matches = "true")
    public void maximumSupportedNumberOfCapturedVariables() {
      // Sum of 0 through 199.
      assertEquals(19_701L, eval(closureWithCaptures(199), "result"));

      // Sum of 0 through 252.
      assertEquals(31_626L, eval(closureWithCaptures(252), "result"));
    }

    @Test
    public void tooManyCapturedVariablesAreRejected() {
      var error = assertThrows(
          SemanticErrorException.class,
          () -> run(closureWithCaptures(253)));

      assertTrue(error.getMessage().contains(
              "too many parameters and captured variables"));
    }

    @Test
    public void longForwardConditionalBranchIsHandled() {
      // Produce a branch body large enough to exceed a short JVM branch offset.
      var source = """
          def calculate():
              value = 0
              if False:
          """
          +
          """
                  value += 1
          """.repeat(4_000)
          +
          """
              return value
          result = calculate()
          """;

      assertEquals(0L, eval(source, "result"));
    }

    @Test
    public void deeplyNestedIfStatements() {
      var depth = 64;

      var source = new StringBuilder();
      for (var i = 0; i < depth; i++) {
        source.repeat("    ", i)
            .append("if True:\n");
      }
      source.repeat("    ", depth)
          .append("result = 42\n");

      assertEquals(42L, eval(source.toString(), "result"));
    }

    @Test
    public void veryLargeTupleLiteral() {
      var source = new StringBuilder("result = (");
      for (var i = 0; i < 1_000; i++) {
        if (i != 0) {
          source.append(", ");
        }
        source.append(i);
      }
      source.append(")\n");

      var tuple = (PyTuple) eval(source.toString(), "result");

      assertEquals(1_000, tuple.size());
      assertEquals(0L, tuple.get(0));
      assertEquals(500L, tuple.get(500));
      assertEquals(999L, tuple.get(999));
    }

    private String oversizedFunction() {
      return """
          def huge():
              total = 0
          """
          +
          """
              total += 1
          """.repeat(10_000)
          +
          """
              return total
          result = huge()
          """;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "CI", matches = "true")
    public void oversizedGeneratedMethodHasUsefulDiagnostic() {
      var error = assertThrows(
          SemanticErrorException.class,
          () -> run(oversizedFunction()));

      assertTrue(error.getMessage().contains("method bytecode limit"));
      assertEquals(1, error.line());
    }
  }

  @Nested
  public final class WalrusOperator {

    @Test
    public void walrusInIfTestBindsAndLeavesItsValueAsTheResult() {
      var source = """
          def compute():
              return 42

          if (value := compute()) > 10:
              print(value)
          """;
      assertEquals("42\n", runCaptureOutput(source));
    }

    @Test
    public void walrusResultAssignsToItsTargetAndToTheStatementTarget() {
      var source = """
          result = (number := 42)
          print(number)
          """;
      assertEquals("42\n", runCaptureOutput(source));
      assertEquals(42L, eval(source, "result"));
      assertEquals(42L, eval(source, "number"));
    }

    @Test
    public void moduleLevelWalrusCreatesAGlobalReadableFromAFunction() {
      var source = """
          if (n := 42) > 10:
              pass

          def read():
              return n

          r = read()
          """;
      assertEquals(42L, eval(source, "r"));
    }

    @Test
    public void walrusInsideAFunctionCreatesALocalNotAGlobal() {
      var source = """
          def f():
              (v := 1)
              return v

          r = f()
          """;
      assertEquals(1L, eval(source, "r"));
      assertThrows(PyNameError.class, () -> run(source + "\nr = v\n"));
    }

    @Test
    public void walrusRebindsAParameter() {
      var source = """
          def f(x):
              return (x := x + 1)

          r = f(5)
          """;
      assertEquals(6L, eval(source, "r"));
    }

    @Test
    public void walrusValueIsEvaluatedExactlyOnce() {
      var source = """
          calls = []

          def track():
              calls.append(1)
              return 7

          y = (x := track()) + x
          """;
      assertEquals(14L, eval(source, "y"));
      assertEquals(7L, eval(source, "x"));
      var calls = (PyList<?>) eval(source, "calls");
      assertEquals(1, calls.size());
      assertEquals(1L, calls.get(0));
    }

    @Test
    public void chainedTargetsReceiveTheWalrusValue() {
      var source = """
          a = b = (x := 5)
          """;
      assertEquals(5L, eval(source, "a"));
      assertEquals(5L, eval(source, "b"));
      assertEquals(5L, eval(source, "x"));
    }

    @Test
    public void nestedWalrus() {
      var source = """
          x = (a := (b := 5))
          """;
      assertEquals(5L, eval(source, "x"));
      assertEquals(5L, eval(source, "a"));
      assertEquals(5L, eval(source, "b"));
    }

    @Test
    public void walrusAsCallArgument() {
      var source = """
          def pair(a, b):
              return a + b

          r = pair((x := 2), 5)
          """;
      assertEquals(7L, eval(source, "r"));
      assertEquals(2L, eval(source, "x"));
    }

    @Test
    public void walrusInSubscriptIndex() {
      var source = """
          xs = [10, 20]
          a = xs[n := 1]
          """;
      assertEquals(20L, eval(source, "a"));
      assertEquals(1L, eval(source, "n"));
    }

    @Test
    public void walrusInFStringReplacementField() {
      var source = """
          s = f'{(x := 5)}'
          """;
      assertEquals("5", eval(source, "s"));
      assertEquals(5L, eval(source, "x"));
    }

    @Test
    public void andShortCircuitSkipsTheRightOperandBinding() {
      var source = """
          calls = []

          def track():
              calls.append(1)
              return 5

          r = 0 and (x := track())
          """;
      assertEquals(0L, eval(source, "r"));
      assertEquals(0, ((PyList<?>) eval(source, "calls")).size());
      assertThrows(PyNameError.class, () -> run(source + "\nr = x\n"));
    }

    @Test
    public void orShortCircuitSkipsTheRightOperandBinding() {
      var source = """
          calls = []

          def track():
              calls.append(1)
              return 5

          r = 0 or (x := track())
          s = 9 or (y := track())
          """;
      assertEquals(5L, eval(source, "r"));
      assertEquals(9L, eval(source, "s"));
      var calls = (PyList<?>) eval(source, "calls");
      assertEquals(1, calls.size());
      assertEquals(1L, calls.get(0));
      assertThrows(PyNameError.class, () -> run(source + "\nr = y\n"));
    }

    @Test
    public void conditionalExpressionBindsOnlyTheTakenBranch() {
      var source = """
          flag = True
          r = (x := 1) if flag else 2
          flag = False
          s = (y := 3) if flag else 4
          """;
      assertEquals(1L, eval(source, "r"));
      assertEquals(4L, eval(source, "s"));
      assertEquals(1L, eval(source, "x"));
      assertThrows(PyNameError.class, () -> run(source + "\nr = y\n"));
    }

    @Test
    public void whileLoopWithWalrusTestReadsEveryIterationValue() {
      var source = """
          data = [1, 0, 3]
          out = []
          while (item := data.pop()):
              out.append(item)
          """;
      var out = (PyList<?>) eval(source, "out");
      assertEquals(1, out.size());
      assertEquals(3L, out.get(0));
      var data = (PyList<?>) eval(source, "data");
      assertEquals(1, data.size());
      assertEquals(1L, data.get(0));
    }

    @Test
    public void capturedWalrusLocalIsReadThroughTheClosure() {
      var source = """
          def outer():
              (x := 10)
              def inner():
                  return x
              return inner()

          r = outer()
          """;
      assertEquals(10L, eval(source, "r"));
    }

    @Test
    public void walrusInsideAssertTestBinds() {
      var source = """
          assert (x := 42) > 0
          r = x
          """;
      assertEquals(42L, eval(source, "r"));
    }
  }

  // =====================================================================
  // `global` declarations
  // =====================================================================

  @Nested
  public final class GlobalDeclarations {

    @Test
    public void assignToAnExistingGlobalFromAFunction() {
      var source = """
          counter = 0

          def increment():
              global counter
              counter += 1

          increment()
          increment()
          result = counter
          """;
      assertEquals(2L, eval(source, "result"));
    }

    @Test
    public void createAPreviouslyUndefinedGlobalFromAFunction() {
      var source = """
          def define():
              global fresh
              fresh = 41

          define()
          result = fresh
          """;
      assertEquals(41L, eval(source, "result"));
    }

    @Test
    public void readAndAssignADeclaredGlobal() {
      var source = """
          value = 10

          def f():
              global value
              result = value
              value = 20
              return result

          r = f()
          """;
      assertEquals(10L, eval(source, "r"));
      assertEquals(20L, eval(source, "value"));
    }

    @Test
    public void augmentedAssignOfADeclaredGlobal() {
      var source = """
          total = 100

          def f():
              global total
              total += 5
              total *= 2

          f()
          """;
      assertEquals(210L, eval(source, "total"));
    }

    @Test
    public void severalNamesDeclaredInOneStatement() {
      var source = """
          def f():
              global first, second
              first, second = 1, 2

          f()
          a = first
          b = second
          """;
      assertEquals(1L, eval(source, "a"));
      assertEquals(2L, eval(source, "b"));
    }

    @Test
    public void declarationInsideAControlFlowBlockAppliesToTheWholeFunction() {
      var source = """
          flag = True

          def f():
              if flag:
                  global later
              later = 7
              return later

          r = f()
          """;
      assertEquals(7L, eval(source, "r"));
      assertEquals(7L, eval(source, "later"));
    }

    @Test
    public void readAndWriteThroughControlFlowBlocks() {
      var source = """
          def f():
              global seen
              seen = []
              for i in [1, 2, 3]:
                  if i != 2:
                      seen.append(i)
              try:
                  seen.append(4)
              except ValueError as e:
                  pass
              finally:
                  seen.append(5)

          f()
          """;
      var seen = run(source).getGlobal("seen");
      assertInstanceOf(PyList.class, seen);
      var elements = (PyList<?>) seen;
      assertEquals(4, elements.size());
      for (var i = 0; i < 4; i++) {
        assertEquals(List.of(1L, 3L, 4L, 5L).get(i), elements.get(i));
      }
    }

    @Test
    public void globalWriteDoesNotMutateAnEnclosingClosureLocal() {
      var source = """
          def outer():
              value = 'local'
              def inner():
                  global value
                  value = 'global'
              inner()
              return value

          r = outer()
          """;
      assertEquals("local", eval(source, "r"));
      assertEquals("global", eval(source, "value"));
    }

    @Test
    public void nestedFunctionUpdatesTheModuleGlobalIndependently() {
      var source = """
          counter = 0

          def outer():
              counter = 'outer shadow'
              def inner():
                  global counter
                  counter += 1
              inner()
              return counter

          r = outer()
          """;
      // the enclosing local is returned, the module global is updated by the nested function
      assertEquals("outer shadow", eval(source, "r"));
      assertEquals(1L, eval(source, "counter"));
    }

    @Test
    public void nestedFunctionCanDeclareAndUpdateAModuleGlobal() {
      var source = """
          def outer():
              def inner():
                  global deep
                  deep = 99
              inner()

          outer()
          result = deep
          """;
      assertEquals(99L, eval(source, "result"));
    }

    @Test
    public void walrusTargetDeclaredGlobalBindsTheModuleGlobal() {
      var source = """
          def f():
              global wal
              (wal := 5)
              return wal

          r = f()
          """;
      assertEquals(5L, eval(source, "r"));
      assertEquals(5L, eval(source, "wal"));
    }

    @Test
    public void importBoundNameDeclaredGlobalBindsTheModuleGlobal() {
      var source = """
          def f():
              global m
              import math as m
              return m.floor(2.7)

          r = f()
          """;
      // the value comes back from the foreign runtime, its Java representation may be a long
      assertEquals(2.0, ((Number) eval(source, "r")).doubleValue());
      assertNotNull(run(source).getGlobal("m"));
    }

    @Test
    public void functionDefinitionNameDeclaredGlobalBindsTheModuleGlobal() {
      var source = """
          def f():
              global callback
              def callback():
                  return 42
              return callback()

          r = f()
          c = callback
          """;
      assertEquals(42L, eval(source, "r"));
      assertNotNull(run(source).getGlobal("c"));
    }

    @Test
    public void forTargetDeclaredGlobalBindsTheModuleGlobal() {
      var source = """
          def f():
              global last
              for last in [1, 2, 3]:
                  pass

          f()
          """;
      assertEquals(3L, eval(source, "last"));
    }

    @Test
    public void exceptionAliasDeclaredGlobalBindsTheModuleGlobal() {
      var source = """
          def f():
              global err
              try:
                  raise ValueError('boom')
              except ValueError as err:
                  message = str(err)

          f()
          r = str(err)
          """;
      assertEquals("boom", eval(source, "r"));
    }

    @Test
    public void valuesAreVisibleThroughModuleContextAndOtherCompiledFunctions() {
      var source = """
          shared = 1

          def writer():
              global shared
              shared = 2

          def reader():
              global shared
              return shared

          writer()
          r = reader()
          """;
      // reader is a separate compiled function reading the same ModuleContext cell
      assertEquals(2L, eval(source, "r"));
      var context = run(source);
      assertEquals(2L, context.getGlobal("shared"));
    }

    @Test
    public void readingAnUnboundDeclaredGlobalRaisesPyNameError() {
      var source = """
          def f():
              global missing
              return missing

          f()
          """;
      assertThrows(PyNameError.class, () -> run(source));
    }

    @Test
    public void augmentedAssignToAnUnboundDeclaredGlobalRaisesPyNameError() {
      var source = """
          def f():
              global absent
              absent += 1

          f()
          """;
      assertThrows(PyNameError.class, () -> run(source));
    }

    @Test
    public void globalStatementAtModuleScopeIsANoop() {
      var source = """
          global top
          top = 3
          r = top
          """;
      assertEquals(3L, eval(source, "r"));
    }
  }

  @Nested
  public final class FromImports {

    @Test
    public void fromImportBindsTheImportedMember() {
      var source = """
          from math import sin
          result = sin(0)
          """;
      assertEquals(0.0, ((Number) eval(source, "result")).doubleValue());
      assertNotNull(eval(source, "sin"));
    }

    @Test
    public void fromImportWithAliasBindsTheAlias() {
      var source = """
          from math import sin as sine
          result = sine(1)
          """;
      assertEquals(StrictMath.sin(1), ((Number) eval(source, "result")).doubleValue(), 1e-12);
      // the imported name and the module are not bound
      assertThrows(PyNameError.class, () -> eval(source, "sin"));
      assertThrows(PyNameError.class, () -> eval(source, "math"));
    }

    @Test
    public void fromImportWithSeveralNamesBindsEachMemberLeftToRight() {
      var source = """
          from math import pi, sin as sine
          result = sine(pi)
          """;
      assertEquals(StrictMath.sin(StrictMath.PI), ((Number) eval(source, "result")).doubleValue(), 1e-12);
      assertEquals(StrictMath.PI, (double) eval(source, "pi"));
      assertNotNull(eval(source, "sine"));
    }

    @Test
    public void fromImportBoundNameDeclaredGlobalBindsTheModuleGlobal() {
      var source = """
          def f():
              global sine
              from math import sin as sine
              return sine(2)

          r = f()
          """;
      assertEquals(StrictMath.sin(2), ((Number) eval(source, "r")).doubleValue(), 1e-12);
      assertNotNull(eval(source, "sine"));
    }

    @Test
    public void fromImportInsideAFunctionBindsALocal() {
      var source = """
          def f():
              from math import pi
              return pi * 2

          r = f()
          """;
      assertEquals(StrictMath.PI * 2, ((Number) eval(source, "r")).doubleValue(), 1e-12);
      // pi is a local of f, it is not bound at module scope
      assertThrows(PyNameError.class, () -> eval(source, "pi"));
    }
  }

  @Nested
  public final class Comprehensions {

    // ------------------------------------------------------------------ the three kinds

    @Test
    public void listComprehensionAtModuleAndFunctionLevel() {
      var expected = new PyList<>(0L, 2L, 4L, 6L, 8L, 10L, 12L, 14L, 16L, 18L);
      assertEquals(expected, eval("v = [x * 2 for x in range(10)]", "v"));
      assertEquals(expected, eval("""
          def f():
              return [x * 2 for x in range(10)]
          
          v = f()
          """, "v"));
    }

    @Test
    public void setComprehensionWithFilterAtModuleAndFunctionLevel() {
      var expected = new PyList<>(0L, 2L, 4L, 6L, 8L);
      assertEquals(expected, eval("v = sorted({x for x in range(10) if x % 2 == 0})", "v"));
      assertEquals(expected, eval("""
          def f():
              return sorted({x for x in range(10) if x % 2 == 0})
          
          v = f()
          """, "v"));
    }

    @Test
    public void dictComprehensionAtModuleAndFunctionLevel() {
      assertEquals(true, eval("""
          d = {x: x * x for x in range(5)}
          ok = d == {0: 0, 1: 1, 2: 4, 3: 9, 4: 16} and len(d) == 5
          """, "ok"));
      assertEquals(true, eval("""
          def f():
              d = {x: x * x for x in range(5)}
              return d == {0: 0, 1: 1, 2: 4, 3: 9, 4: 16} and len(d) == 5

          ok = f()
          """, "ok"));
    }

    // ------------------------------------------------------------------ clauses and filters

    @Test
    public void twoClausesWithTheLaterIterableSeeingTheEarlierTarget() {
      assertEquals(new PyList<>(0L, 0L, 1L), eval("v = [y for x in range(3) for y in range(x)]", "v"));
      assertEquals(3, ((PyList<?>) eval("v = [(x, y) for x in range(3) for y in range(x)]", "v")).size());
      assertEquals(true, eval("v = [(x, y) for x in range(3) for y in range(x)]\nok = v[2] == (2, 1)", "ok"));
    }

    @Test
    public void twoFiltersOfOneClauseAreNestedNotAnAnd() {
      assertEquals(new PyList<>(2L, 3L), eval("v = [i for i in range(10) if i > 1 if i < 4]", "v"));
      assertEquals(true, eval("v = [i for i in range(10) if i > 1 if i < 4]\nok = v == [2, 3]", "ok"));
    }

    @Test
    public void aFilterBetweenClausesAppliesToTheFollowingLoop() {
      assertEquals(true, eval("""
          v = [(x, y) for x in range(4) if x % 2 == 0 for y in range(x)]
          ok = v == [(2, 0), (2, 1)]
          """, "ok"));
    }

    @Test
    public void emptyIterableProducesAnEmptyResult() {
      assertEquals(new PyList<>(), eval("v = [x for x in []]", "v"));
      assertEquals(true, eval("v = {x for x in []}\nok = len(v) == 0", "ok"));
      assertEquals(true, eval("v = {x: x for x in []}\nok = len(v) == 0", "ok"));
    }

    // ------------------------------------------------------------------ collection semantics

    @Test
    public void duplicateSetElementsAndRepeatedDictKeys() {
      assertEquals(true, eval("""
          v = {x % 3 for x in range(10)}
          ok = v == {0, 1, 2} and len(v) == 3
          """, "ok"));
      // the last write wins, the key keeps the position of its first insertion
      assertEquals(true, eval("""
          d = {x % 2: x for x in range(10)}
          ks = [k for k in d]
          ok = d[0] == 8 and d[1] == 9 and len(d) == 2 and ks == [0, 1]
          """, "ok"));
    }

    @Test
    public void nestedComprehensionsReuseTheSameVariableNames() {
      assertEquals(true, eval("""
          matrix = [[1, 2], [3, 4]]
          m = [[y * 10 for y in row] for row in matrix]
          ok = m == [[10, 20], [30, 40]]
          """, "ok"));
      assertEquals(true, eval("""
          m = [[y for y in row] for row in [[1], [2]]]
          ok = m == [[1], [2]]
          """, "ok"));
    }

    // ------------------------------------------------------------------ scoping

    @Test
    public void iterationVariablesNeverLeak() {
      assertEquals(true, eval("""
          x = 42
          lost = [x for x in range(3)]
          ok = x == 42 and len(lost) == 3
          """, "ok"));
      assertEquals(true, eval("""
          def f():
              x = 42
              lost = [x for x in range(3)]
              return x == 42

          ok = f()
          """, "ok"));
    }

    @Test
    public void walrusBindsInTheContainingScope() {
      // at module level, the walrus target becomes a module global
      assertEquals(9L, eval("v = [(last := x) for x in range(10)]", "last"));
      // inside a function with an assignment before the comprehension, the walrus
      // rebinding is visible after it
      assertEquals(9L, eval("""
          def f():
              last = 0
              v = [(last := x) for x in range(10)]
              return last

          ok = f()
          """, "ok"));
      // a walrus in a filter binds in the containing scope; it is readable at module level
      assertEquals(9L, eval("""
          last = 0
          v = [x for x in range(10) if (last := x) > 8]
          ok = last
          """, "ok"));
      // and usable inside the comprehension body, after the filter passed
      assertEquals(true, eval("""
          def f(values):
              pairs = [(x, flag) for x in values if (flag := x % 2) == 1]
              return pairs
          ok = f(range(6)) == [(1, 1), (3, 1), (5, 1)]
          """, "ok"));
    }

    @Test
    public void rebindingTheSetBuiltinDoesNotBreakSetComprehensions() {
      // the accumulator is created by an intrinsic, not by a lookup of the `set` builtin
      assertEquals(true, eval("""
          set = 42
          v = {x % 2 for x in range(6)}
          set = len(v)
          ok = set == 2 and v == {0, 1}
          """, "ok"));
    }

    // ------------------------------------------------------------------ evaluation order

    @Test
    public void evaluationOrderOfIterablesAndElements() {
      // the first iterable is evaluated once, in the containing scope
      assertEquals(true, eval("""
          log = []
          def m(v):
              log.append(v)
              return v
          v = [m(i) for i in (m(1), m(2))]
          ok = v == [1, 2] and log == [1, 2, 1, 2]
          """, "ok"));
      // a later iterable is evaluated at every iteration with earlier targets visible
      assertEquals(true, eval("""
          log = []
          def m(v):
              log.append(v)
              return v
          v = [y for x in (m(1), m(2)) for y in (m(x * 10),)]
          ok = v == [10, 20] and log == [1, 2, 10, 20]
          """, "ok"));
    }

    @Test
    public void evaluationOrderOfFiltersAndElements() {
      assertEquals(true, eval("""
          log = []
          def m(v):
              log.append(v)
              return v
          v = [m(i) for i in (m(1), m(2)) if m(i) > 1]
          ok = v == [2] and log == [1, 2, 1, 2, 2]
          """, "ok"));
      // multiple filters of one clause run in source order, before the element
      assertEquals(true, eval("""
          log = []
          def m(v):
              log.append(v)
              return v
          v = [i for i in (1, 2, 3, 4) if m(i) > 1 if m(i) < 4]
          ok = v == [2, 3] and log == [1, 2, 2, 3, 3, 4, 4]
          """, "ok"));
    }

    @Test
    public void dictKeyIsEvaluatedBeforeItsValue() {
      assertEquals(true, eval("""
          log = []
          def m(v):
              log.append(v)
              return v
          d = {m(k): m(k * 10) for k in (1, 2)}
          ok = d == {1: 10, 2: 20} and log == [1, 10, 2, 20]
          """, "ok"));
    }

    // ------------------------------------------------------------------ fresh accumulator

    @Test
    public void eachExecutionGetsAFreshAccumulator() {
      assertEquals(true, eval("""
          def collect(n):
              return [i for i in range(n)]
          a = collect(3)
          b = collect(2)
          a.append(99)
          ok = len(a) == 4 and len(b) == 2 and a[3] == 99
          """, "ok"));
      // inside a recursive function
      assertEquals(true, eval("""
          def rec(n):
              if n == 0:
                  return []
              return [n * 10 + i for i in range(2)] + rec(n - 1)
          ok = rec(2) == [20, 21, 10, 11]
          """, "ok"));
      // inside a loop
      assertEquals(true, eval("""
          out = []
          for n in range(3):
              out = out + [n for i in range(1)]
          ok = out == [0, 1, 2]
          """, "ok"));
    }

    // ------------------------------------------------------------------ operand stack (risk R1)

    @Test
    public void comprehensionInOperandPositions() {
      // tuple elements: a backward branch while an uninitialized tuple is on the stack
      assertEquals(true, eval("""
          pair = (1, [i for i in range(3)])
          quad = (0, [i for i in range(2)], 2, [j for j in range(2)])
          ok = pair[1] == [0, 1, 2] and quad[1] == [0, 1] and quad[3] == [0, 1] and len(quad) == 4
          """, "ok"));
      // binary operator operand and call argument
      assertEquals(6L, eval("v = 1 + len([i for i in range(5)])", "v"));
      assertEquals(true, eval("""
          def f(xs):
              return len(xs)
          ok = f([i for i in range(4)]) == 4
          """, "ok"));
      // f-string replacement field
      assertEquals("[0, 1, 2]", eval("v = f'{[i for i in range(3)]}'", "v"));
      // try body
      assertEquals(true, eval("""
          try:
              t = [i for i in range(2)]
          except ZeroDivisionError:
              t = []
          ok = len(t) == 2
          """, "ok"));
      // finally body, emitted once per exit path
      assertEquals(true, eval("""
          def with_finally():
              try:
                  return [i for i in range(3)]
              finally:
                  pass
          ok = len(with_finally()) == 3
          """, "ok"));
      // default parameter value
      assertEquals(true, eval("""
          def defaulted(n=[i for i in range(3)]):
              return len(n)
          ok = defaulted() == 3
          """, "ok"));
    }

    // ------------------------------------------------------------------ exceptions

    @Test
    public void exceptionFromAComprehensionPropagatesAndLeavesTheFunctionUsable() {
      assertEquals(true, eval("""
          def risky():
              return [1 // x for x in (1, 0, 2)]
          caught = False
          try:
              risky()
          except ZeroDivisionError:
              caught = True
          after = [i for i in range(3)]
          ok = caught and len(after) == 3
          """, "ok"));
    }

    @Test
    public void compileTheWorldCompilesFunctionsWithComprehensions() {
      var context = FunctionScopeContext.create();
      var script = ASTBuilder.createScript("""
          def f(values):
              return [x * 2 for x in values if x > 0]

          g = {k: v for k, v in [(1, 2)]}
          """);

      Engine.compileTheWorld(context, script);
    }
  }


  @Nested
  public final class GeneratorTest {
    private static List<Object> list(ModuleContext context, String name) {
      @SuppressWarnings("unchecked")
      var list = (PyList<Object>) context.getGlobal(name);
      return list.asJavaList();
    }

    /// Calls Python `next()` on the generator bound to `name`, returning null once it is
    /// exhausted (a PyStopIteration is raised by the generator protocol).
    private static Object nextOrThrow(ModuleContext context, String name) {
      var generator = (PyGenerator) context.getGlobal(name);
      try {
        return generator.nextOrThrow();
      } catch (PyStopIteration _) {
        return null;
      }
    }

    @SafeVarargs
    private static void assertTupleList(ModuleContext context, String name, List<Object>... expected) {
      @SuppressWarnings("unchecked")
      var list = (PyList<Object>) context.getGlobal(name);
      assertEquals(expected.length, list.size());
      for (var i = 0; i < expected.length; i++) {
        var tuple = (PyTuple) list.get(i);
        for (var j = 0; j < expected[i].size(); j++) {
          assertEquals(expected[i].get(j), TupleIntrinsics.$get$(tuple, j));
        }
      }
    }


    @Test
    public void generatorInAForLoop() {
      var ctx = run("""
        res = []
        def count():
            yield 1
            yield 2
            yield 3
        for value in count():
            res.append(value)
        """);
      assertEquals(List.of(1L, 2L, 3L), list(ctx, "res"));
    }

    @Test
    public void callingAGeneratorFunctionDoesNotExecuteItsBody() {
      var ctx = run("""
        trace = []
        def gen():
            trace.append('start')
            yield 1
            trace.append('middle')
            yield 2
            trace.append('end')
        g = gen()
        trace.append('created')
        for value in g:
            trace.append('got')
        trace.append('done')
        res = trace
        """);
      assertEquals(List.of("created", "start", "got", "middle", "got", "end", "done"), list(ctx, "res"));
    }

    @Test
    public void bareYieldProducesNone() {
      var ctx = run("""
        res = []
        def gen():
            yield
            yield 42
        for value in gen():
            res.append(value)
        """);
      assertEquals(List.of(PyNone.INSTANCE, 42L), list(ctx, "res"));
    }

    @Test
    public void explicitYieldNoneProducesNone() {
      var ctx = run("""
        res = []
        def values():
            yield None
            yield 42
        for value in values():
            res.append(value)
        """);
      assertEquals(List.of(PyNone.INSTANCE, 42L), list(ctx, "res"));
    }

    @Test
    public void localVariablesArePreservedAcrossSuspensions() {
      var ctx = run("""
        res = []
        def accum(limit):
            total = 0
            while total < limit:
                total = total + 10
                yield total
        for value in accum(30):
            res.append(value)
        """);
      assertEquals(List.of(10L, 20L, 30L), list(ctx, "res"));
    }

    @Test
    public void generatorWithArgumentsAndCapturedVariables() {
      var ctx = run("""
        res = []
        def make(start):
            def gen():
                yield start
                yield start + 1
            return gen
        for value in make(7)():
            res.append(value)
        """);
      assertEquals(List.of(7L, 8L), list(ctx, "res"));
    }

    @Test
    public void independentGeneratorInstancesAreInterleaved() {
      var ctx = run("""
        res = []
        def counter(prefix):
            yield prefix + '1'
            yield prefix + '2'
        a = counter('a')
        b = counter('b')
        for value in a:
            res.append(value)
            for other in b:
                res.append(other)
                break
        """);
      assertEquals(List.of("a1", "b1", "a2", "b2"), list(ctx, "res"));
    }

    @Test
    public void codeAfterTheLastYieldRunsWhenResumedToCompletion() {
      var ctx = run("""
        trace = []
        def gen():
            yield 1
            trace.append('tail')
        g = gen()
        for value in g:
            trace.append('got')
        res = trace
        """);
      assertEquals(List.of("got", "tail"), list(ctx, "res"));
    }

    @Test
    public void aReturnEndsTheIteration() {
      var ctx = run("""
        res = []
        def gen(flag):
            if flag:
                return
            yield 1
        for value in gen(True):
            res.append(value)
        for value in gen(False):
            res.append(value)
        """);
      assertEquals(List.of(1L), list(ctx, "res"));
    }

    @Test
    public void repeatedNextAfterExhaustionWithADefault() {
      var ctx = run("""
        def gen():
            yield 1
        g = gen()
        next(g)
        first = next(g, 'exhausted')
        second = next(g, 'exhausted')
        res = [first, second]
        """);
      assertEquals(List.of("exhausted", "exhausted"), list(ctx, "res"));
    }

    @Test
    public void nextWithoutDefaultRaisesStopIterationAfterExhaustion() {
      assertThrows(PyStopIteration.class, () -> run("""
        def gen():
            yield 1
        g = gen()
        next(g)
        res = next(g)
        """));
    }

    @Test
    public void builtinsConsumingIteratorsWorkOnGenerators() {
      var ctx = run("""
        def digits():
            yield 1
            yield 2
            yield 3
        total = sum(digits())
        values = list(digits())
        count = len(values)
        """);
      assertEquals(6L, ctx.getGlobal("total"));
      assertEquals(List.of(1L, 2L, 3L), list(ctx, "values"));
      assertEquals(3L, ctx.getGlobal("count"));
    }

    @Test
    public void iteratorBuiltinsWorkOnGenerators() {
      var ctx = run("""
        def gen():
            yield 1
            yield 2
            yield 3
        pairs = list(enumerate(gen()))
        doubles = list(map(lambda x: x * 2, gen()))
        evens = list(filter(lambda x: x % 2 == 0, gen()))
        zipped = list(zip(gen(), [4, 5, 6]))
        """);
      assertTupleList(ctx, "pairs", List.of(0L, 1L), List.of(1L, 2L), List.of(2L, 3L));
      assertEquals(List.of(2L, 4L, 6L), list(ctx, "doubles"));
      assertEquals(List.of(2L), list(ctx, "evens"));
      assertTupleList(ctx, "zipped", List.of(1L, 4L), List.of(2L, 5L), List.of(3L, 6L));
    }

    @Test
    public void comprehensionOverAGenerator() {
      var ctx = run("""
        def gen():
            yield 1
            yield 2
            yield 3
        squares = [value * value for value in gen()]
        """);
      assertEquals(List.of(1L, 4L, 9L), list(ctx, "squares"));
    }

    @Test
    public void anExceptionRaisedByTheBodyPropagatesToTheLoop() {
      assertThrows(PyValueError.class, () -> run("""
        res = []
        def gen():
            yield 1
            raise ValueError('boom')
        for value in gen():
            res.append(value)
        """));
    }

    @Test
    public void ordinaryFunctionsKeepWorkingAlongsideGenerators() {
      var ctx = run("""
        res = []
        def add(a, b):
            return a + b
        def gen():
            yield add(1, 2)
            yield add(3, 4)
        for value in gen():
            res.append(value)
        """);
      assertEquals(List.of(3L, 7L), list(ctx, "res"));
    }

    // -------------------------------------------------------------------
    // generator protocol: type, equality and containment
    // -------------------------------------------------------------------

    @Test
    public void typeOfAGeneratorIsTheGeneratorType() {
      var ctx = run("""
        def gen():
            yield 1
        res = str(type(gen()))
        """);
      assertEquals("<class 'generator'>", ctx.getGlobal("res"));
    }

    @Test
    public void generatorEqualityIsIdentity() {
      var ctx = run("""
        def gen():
            yield 1
        a = gen()
        b = gen()
        res = [a == a, a == b]
        """);
      assertEquals(List.of(true, false), list(ctx, "res"));
    }

    @Test
    public void containmentOverAGenerator() {
      var ctx = run("""
        trace = []
        def gen():
            trace.append('a')
            yield 'a'
            trace.append('b')
            yield 'b'
        found = 'b' in gen()
        exhausted = 'z' in gen()
        """);
      assertEquals(true, ctx.getGlobal("found"));
      assertEquals(false, ctx.getGlobal("exhausted"));
      // each generator was consumed only as far as the containment needed
      assertEquals(List.of("a", "b", "a", "b"), list(ctx, "trace"));
    }

    // -------------------------------------------------------------------
    // generator protocol: StopIteration value and message
    // -------------------------------------------------------------------

    @Test
    public void stopIterationCarriesTheReturnValue() {
      var ctx = run("""
        def gen():
            yield 1
            return 42
        g = gen()
        got = []
        value = None
        try:
            while True:
                got.append(next(g))
        except StopIteration as e:
            value = e.value
        """);
      assertEquals(List.of(1L), list(ctx, "got"));
      assertEquals(42L, ctx.getGlobal("value"));
    }

    @Test
    public void anImplicitReturnHasAValueOfNone() {
      var ctx = run("""
        def gen():
            yield 1
        g = gen()
        next(g)
        value = 'unset'
        try:
            next(g)
        except StopIteration as e:
            value = e.value
        res = value
        """);
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("res"));
    }

    @Test
    public void theStopIterationMessageUsesThePythonSpelling() {
      var ctx = run("""
        def gen():
            yield 1
            return True
        g = gen()
        next(g)
        message = 'unset'
        try:
            next(g)
        except StopIteration as e:
            message = str(e)
        res = message
        """);
      assertEquals("True", ctx.getGlobal("res"));
    }

    @Test
    public void stopIterationEscapingTheBodyBecomesARuntimeError() {
      var ctx = run("""
        def gen():
            yield 1
            raise StopIteration(42)
        g = gen()
        next(g)
        message = 'unset'
        try:
            next(g)
        except RuntimeError as e:
            message = str(e)
        res = message
        """);
      assertEquals("generator raised StopIteration", ctx.getGlobal("res"));
    }

    // -------------------------------------------------------------------
    // generator protocol: send()
    // -------------------------------------------------------------------

    @Test
    public void sendResumesTheGeneratorAndRaisesTheCompletionValue() {
      var ctx = run("""
        def gen():
            received = yield 1
            second = yield received + 1
            return second * 10
        g = gen()
        first = g.send(None)      # starts the generator, yields 1
        second = g.send(10)       # received = 10, yields 11
        value = None
        try:
            g.send(4)             # second = 4, the body returns 40
        except StopIteration as e:
            value = e.value
        res = [first, second, value]
        """);
      assertEquals(List.of(1L, 11L, 40L), list(ctx, "res"));
    }

    @Test
    public void sendingANonNoneValueToAJustStartedGeneratorRaisesTypeError() {
      var ctx = run("""
        def gen():
            yield 1
        g = gen()
        rejected = False
        try:
            g.send(10)
        except TypeError:
            rejected = True
        res = rejected
        """);
      assertEquals(true, ctx.getGlobal("res"));
    }

    // -------------------------------------------------------------------
    // generator protocol: throw()
    // -------------------------------------------------------------------

    @Test
    public void throwRaisesTheExceptionAtThePausedYield() {
      var ctx = run("""
        def gen():
            try:
                yield 1
            except ValueError as e:
                yield str(e)
        g = gen()
        first = next(g)
        second = g.throw(ValueError('boom'))
        res = [first, second]
        """);
      assertEquals(List.of(1L, "boom"), list(ctx, "res"));
    }

    @Test
    public void throwingIntoAnUnstartedGeneratorClosesIt() {
      var ctx = run("""
        trace = []
        def gen():
            trace.append('started')
            yield 1
        g = gen()
        raised = False
        try:
            g.throw(ValueError('too soon'))
        except ValueError:
            raised = True
        exhausted = next(g, 'exhausted')
        """);
      assertEquals(true, ctx.getGlobal("raised"));
      assertEquals(List.of(), list(ctx, "trace"));  // the body never runs
      assertEquals("exhausted", ctx.getGlobal("exhausted"));
    }

    @Test
    public void throwingOnAnExhaustedGeneratorRaisesIt() {
      var ctx = run("""
        def gen():
            yield 1
        g = gen()
        next(g)
        raised = False
        try:
            g.throw(ValueError('late'))
        except ValueError:
            raised = True
        res = raised
        """);
      assertEquals(true, ctx.getGlobal("res"));
    }

    @Test
    public void throwOnlyAcceptsOneArgument() {
      var ctx = run("""
        def gen():
            yield 1
        g = gen()
        next(g)
        raised = False
        try:
            g.throw(ValueError('boom'), 'extra')
        except TypeError:
            raised = True
        res = raised
        """);
      assertEquals(true, ctx.getGlobal("res"));
    }

    // -------------------------------------------------------------------
    // generator protocol: close()
    // -------------------------------------------------------------------

    @Test
    public void closeOfAnUnstartedGeneratorDoesNotRunItsBody() {
      var ctx = run("""
        trace = []
        def gen():
            trace.append('ran')
            yield 1
        g = gen()
        result = g.close()
        """);
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      assertEquals(List.of(), list(ctx, "trace"));  // the body never runs
    }

    @Test
    public void closeReturnsTheValueReturnedAfterCatchingGeneratorExit() {
      var ctx = run("""
        def gen():
            try:
                yield 1
            except GeneratorExit:
                return 7
        g = gen()
        next(g)
        res = g.close()
        """);
      assertEquals(7L, ctx.getGlobal("res"));
    }

    @Test
    public void aGeneratorThatYieldsDuringCloseRaisesRuntimeError() {
      var ctx = run("""
        def gen():
            try:
                yield 1
            except GeneratorExit:
                yield 2
        g = gen()
        next(g)
        failed = False
        try:
            g.close()
        except RuntimeError:
            failed = True
        res = failed
        """);
      assertEquals(true, ctx.getGlobal("res"));
    }

    // -------------------------------------------------------------------
    // generator protocol: attribute lookup
    // -------------------------------------------------------------------

    @Test
    public void generatorMethodAttributesAreBoundCallables() {
      var ctx = run("""
        def gen():
            yield 1
            yield 2
        g = gen()
        it = g.__iter__
        nxt = g.__next__
        same = it() == g
        first = nxt()
        second = nxt()
        closer = g.close
        closer()
        exhausted = next(g, 'exhausted')
        res = [same, first, second, exhausted]
        """);
      assertEquals(List.of(true, 1L, 2L, "exhausted"), list(ctx, "res"));
    }

    @Test
    public void sendAndThrowAreAlsoCallableAttributes() {
      var ctx = run("""
        def gen():
            try:
                yield 1
            except ValueError as e:
                yield str(e)
        g = gen()
        sender = g.send
        thrower = g.throw
        first = sender(None)
        second = thrower(ValueError('boom'))
        res = [first, second]
        """);
      assertEquals(List.of(1L, "boom"), list(ctx, "res"));
    }

    @Test
    public void anUnknownGeneratorAttributeRaisesAttributeError() {
      var ctx = run("""
        def gen():
            yield 1
        g = gen()
        raised = False
        try:
            g.no_such_method
        except AttributeError:
            raised = True
        res = raised
        """);
      assertEquals(true, ctx.getGlobal("res"));
    }

    @Test
    public void compileTheWorldCompilesGeneratorBodies() {
      var context = FunctionScopeContext.create();
      var script = ASTBuilder.createScript("""
        def gen():
            yield 1
        """);
      Engine.compileTheWorld(context, script);
    }

    @Test
    public void yieldFromIsUnsupported() {
      assertThrows(UnsupportedSyntaxException.class, () -> run("""
        def gen():
            yield from [1, 2]
        """));
    }

    @Test
    public void yieldOutsideAFunctionIsRejectedAtParseTime() {
      assertThrows(SyntaxErrorException.class, () -> run("yield 1\n"));
    }

    // -------------------------------------------------------------------
    // yield expressions
    // -------------------------------------------------------------------

    @Test
    public void aYieldExpressionReceivesTheValueSentOnResume() {
      var ctx = run("""
        def gen():
            value = yield 42
            yield value
        g = gen()
        first = next(g)
        second = g.send(123)
        res = [first, second]
        """);
      assertEquals(List.of(42L, 123L), list(ctx, "res"));
    }

    @Test
    public void aYieldExpressionWorksWithOperators() {
      var ctx = run("""
        def gen():
            value = (yield 42) + 1
            yield value
        g = gen()
        first = next(g)
        second = g.send(9)
        res = [first, second]
        """);
      assertEquals(List.of(42L, 10L), list(ctx, "res"));
    }

    @Test
    public void aYieldExpressionResultCanBePassedToAnotherFunction() {
      var ctx = run("""
        res = []
        def log(value):
            res.append(value)
            return len(res)
        def gen():
            return log((yield 'first'))
        g = gen()
        first = next(g)
        value = None
        try:
            g.send('second')
        except StopIteration as e:
            value = e.value
        res.append(value)
        """);
      // the sent value goes to log, whose return value becomes the generator return value
      assertEquals(List.of("second", 1L), list(ctx, "res"));
      assertEquals("first", ctx.getGlobal("first"));
    }

    @Test
    public void nextMakesTheSuspendedYieldExpressionEvaluateToNone() {
      var ctx = run("""
        res = []
        def gen():
            received = yield 1
            res.append(received)
        g = gen()
        first = next(g)
        second = next(g, 'done')
        res.append(first)
        """);
      assertEquals(PyNone.INSTANCE, list(ctx, "res").getFirst());
      assertEquals(1L, ctx.getGlobal("first"));
      assertEquals("done", ctx.getGlobal("second"));
    }

    @Test
    public void sendNoneStartsAnUnstartedGenerator() {
      var ctx = run("""
        def gen():
            received = yield 42
            yield received
        g = gen()
        first = g.send(None)
        second = g.send(123)
        res = [first, second]
        """);
      assertEquals(List.of(42L, 123L), list(ctx, "res"));
    }

    @Test
    public void anAccumulatorGeneratorExchangesValuesWithSend() {
      var ctx = run("""
        def accumulator():
            total = 0
            while True:
                value = yield total
                total += value
        g = accumulator()
        first = next(g)
        second = g.send(10)
        third = g.send(20)
        res = [first, second, third]
        """);
      assertEquals(List.of(0L, 10L, 30L), list(ctx, "res"));
    }

    @Test
    public void aVariableAssignedFromAYieldExpressionIsUsableAfterTheYield() {
      var ctx = run("""
        res = []
        def gen():
            x = 10
            received = yield x
            res.append(received)
        g = gen()
        yielded = next(g)
        next(g, 'done')
        """);
      assertEquals(List.of(PyNone.INSTANCE), list(ctx, "res"));
      assertEquals(10L, ctx.getGlobal("yielded"));
    }

    @Test
    public void aYieldExpressionResultCanBeReturnedToTheCallerOfSend() {
      var ctx = run("""
        def gen():
            return (yield 'running')
        g = gen()
        first = next(g)
        value = None
        try:
            g.send('stopped')
        except StopIteration as e:
            value = e.value
        res = [first, value]
        """);
      assertEquals(List.of("running", "stopped"), list(ctx, "res"));
    }

    @Test
    public void aLambdaCanBeAGeneratorThroughAParenthesizedYield() {
      var ctx = run("""
        res = []
        f = lambda: (yield 'from lambda')
        g = f()
        first = next(g)
        value = None
        try:
            g.send('sent')
        except StopIteration as e:
            value = e.value
        res.append(first)
        """);
      assertEquals(List.of("from lambda"), list(ctx, "res"));
      assertEquals("sent", ctx.getGlobal("value"));
    }

    @Test
    public void throwInjectsAnExceptionAtAYieldExpression() {
      var ctx = run("""
        res = []
        def gen():
            try:
                received = yield 'ready'
            except ValueError as e:
                received = str(e)
            yield received
        g = gen()
        first = next(g)
        second = g.throw(ValueError('boom'))
        res = [first, second]
        """);
      assertEquals(List.of("ready", "boom"), list(ctx, "res"));
    }

    @Test
    public void aYieldExpressionOutsideAFunctionIsRejectedAtParseTime() {
      assertThrows(SyntaxErrorException.class, () -> run("value = yield 1\n"));
      assertThrows(SyntaxErrorException.class, () -> run("value = (yield 1)\n"));
    }

    @Test
    public void usingTheResultOfAYieldExpressionBeforeAssignmentIsRejected() {
      assertThrows(SemanticErrorException.class, () -> run("""
        def gen():
            received = yield received
        g = gen()
        """));
    }

    @Test
    public void aYieldExpressionInANestedFunctionClassifiesOnlyThatFunction() {
      var ctx = run("""
        res = []
        def make():
            def inner():
                received = yield 1
                yield received
            return inner()
        g = make()
        first = next(g)
        second = g.send(41)
        res = [first, second]
        """);
      assertEquals(List.of(1L, 41L), list(ctx, "res"));
    }

    @Test
    public void capturedVariablesWorkAcrossAYieldExpressionSuspension() {
      var ctx = run("""
        res = []
        def make(prefix):
            def gen():
                received = yield prefix + '!'
                yield prefix + received
            return gen()
        g = make('a')
        first = next(g)
        second = g.send('b')
        res = [first, second]
        """);
      assertEquals(List.of("a!", "ab"), list(ctx, "res"));
    }

    // -------------------------------------------------------------------
    // generator finally
    // -------------------------------------------------------------------

    @Test
    public void aFinallyBlockIsAcceptedInAFunctionWithAYieldStatement() {
      var ctx = run("""
        trace = []
        def gen():
            yield 1
            try:
                pass
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        next(g, 'done')
        """);
      assertEquals(List.of("cleanup"), list(ctx, "trace"));
    }

    @Test
    public void aFinallyBlockIsAcceptedInAFunctionWithAYieldExpression() {
      var ctx = run("""
        trace = []
        def gen():
            received = yield 1
            try:
                pass
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        next(g, 'done')
        """);
      assertEquals(List.of("cleanup"), list(ctx, "trace"));
    }

    @Test
    public void aFinallyBlockIsAcceptedEvenWhenItPrecedesTheFirstYield() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                pass
            finally:
                trace.append('before')
            received = yield 1
        g = gen()
        next(g)
        next(g, 'done')
        """);
      assertEquals(List.of("before"), list(ctx, "trace"));
    }

    @Test
    public void anOrdinaryNestedFunctionOfAGeneratorCanUseFinally() {
      var ctx = run("""
        res = []
        def gen():
            received = yield 1
            def ordinary():
                try:
                    value = 'computed'
                finally:
                    res.append('cleaned')
                return value
            res.append(ordinary())
        g = gen()
        next(g)
        next(g, 'done')
        """);
      assertEquals(List.of("cleaned", "computed"), list(ctx, "res"));
    }

    /// A generator script without the required JVM option fails with a message naming the
    /// option, instead of an opaque linking error; this needs a subprocess without the flag.
    @Test
    public void aScriptWithYieldFailsWithAClearMessageWithoutTheContinuationOption(@TempDir Path tempDir)
        throws Exception {
      var java = Path.of(System.getProperty("java.home"), "bin", "java");
      var script = tempDir.resolve("gen.py");
      Files.writeString(script, """
        def gen():
            yield 1
        for value in gen():
            print(value)
        """, StandardCharsets.UTF_8);
      var process = new ProcessBuilder(java.toString(),
          "-cp", System.getProperty("java.class.path"),
          "com.github.forax.orvet.Main", script.toString())
          .redirectErrorStream(true)
          .start();
      var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertEquals(1, process.waitFor(), output);
      assertTrue(output.contains("--add-opens=java.base/jdk.internal.vm=ALL-UNNAMED"), output);
    }

    // -------------------------------------------------------------------
    // generator protocol: try/except inside a generator
    // -------------------------------------------------------------------

    @Test
    public void aGeneratorCanCatchGeneratorExitExplicitly() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            except GeneratorExit:
                trace.append('closing')
            trace.append('after')
        g = gen()
        next(g)
        result = g.close()
        trace.append('closed')
        """);
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      // the handler runs, then the normal execution continues and the generator completes
      assertEquals(List.of("closing", "after", "closed"), list(ctx, "trace"));
      assertNull(nextOrThrow(ctx, "g"));  // the generator is exhausted after the close
    }

    @Test
    public void exceptBaseExceptionCatchesGeneratorExit() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            except BaseException:
                trace.append('caught by BaseException')
        g = gen()
        next(g)
        result = g.close()
        """);
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      assertEquals(List.of("caught by BaseException"), list(ctx, "trace"));
    }

    @Test
    public void exceptExceptionDoesNotCatchGeneratorExit() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            except Exception:
                trace.append('caught by Exception')
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        closeFailed = False
        try:
            g.close()
        except GeneratorExit:
            closeFailed = True
        trace.append('closed')
        """);
      // GeneratorExit derives from BaseException, so the handler does not run: the
      // finalizer runs and the GeneratorExit propagates out of the body
      assertEquals(false, ctx.getGlobal("closeFailed"));  // close() swallows the propagating GeneratorExit
      assertEquals(List.of("cleanup", "closed"), list(ctx, "trace"));
      assertNull(nextOrThrow(ctx, "g"));  // the generator is closed
    }

    @Test
    public void anUnrelatedExceptionRaisedInsideAGeneratorRunsTheFinalizersAndPropagates() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
                raise ValueError('boom')
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        message = None
        try:
            next(g)
        except ValueError as e:
            message = str(e)
        trace.append('propagated')
        """);
      assertEquals("boom", ctx.getGlobal("message"));
      assertEquals(List.of("cleanup", "propagated"), list(ctx, "trace"));
    }

    @Test
    public void anExceptionRaisedWhileExecutingAFinalizerPropagatesToTheConsumer() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            finally:
                trace.append('start-cleanup')
                raise RuntimeError('cleanup boom')
        g = gen()
        next(g)
        failed = False
        try:
            next(g)
        except RuntimeError as e:
            failed = str(e)
        trace.append('propagated')
        """);
      assertEquals("cleanup boom", ctx.getGlobal("failed"));
      assertEquals(List.of("start-cleanup", "propagated"), list(ctx, "trace"));
    }

    // -------------------------------------------------------------------
    // generator protocol: try/finally inside a generator
    // -------------------------------------------------------------------

    @Test
    public void finalizersRunExactlyOnceWhenAGeneratorIsExhaustedNormally() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
                yield 2
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        next(g)
        next(g, 'done')
        """);
      assertEquals(List.of("cleanup"), list(ctx, "trace"));
    }

    @Test
    public void finalizersRunOnExplicitCloseAfterAYield() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
                yield 2
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        result = g.close()
        """);
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      assertEquals(List.of("cleanup"), list(ctx, "trace"));
      assertNull(nextOrThrow(ctx, "g"));  // the generator is closed
    }

    @Test
    public void closeRunsAllFinalizersOfNestedTryBlocksInOrder() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                try:
                    try:
                        yield 1
                    finally:
                        trace.append('inner')
                finally:
                    trace.append('middle')
            finally:
                trace.append('outer')
        g = gen()
        next(g)
        result = g.close()
        """);
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      assertEquals(List.of("inner", "middle", "outer"), list(ctx, "trace"));
    }

    @Test
    public void nestedFinalizersRunInOrderOnNormalExhaustion() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                try:
                    yield 1
                finally:
                    trace.append('inner')
                yield 2
            finally:
                trace.append('outer')
        g = gen()
        next(g)
        next(g)
        next(g, 'done')
        """);
      assertEquals(List.of("inner", "outer"), list(ctx, "trace"));
    }

    @Test
    public void returnInsideAGeneratorRunsTheFinalizers() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
                return 42
            finally:
                trace.append('cleanup')
        g = gen()
        next(g)
        value = None
        try:
            next(g)
        except StopIteration as e:
            value = e.value
        """);
      assertEquals(42L, ctx.getGlobal("value"));
      assertEquals(List.of("cleanup"), list(ctx, "trace"));
    }

    @Test
    public void breakInsideAGeneratorRunsTheFinalizers() {
      var ctx = run("""
        trace = []
        def gen():
            while True:
                try:
                    yield 1
                    break
                finally:
                    trace.append('loop-cleanup')
            yield 'after'
        g = gen()
        first = next(g)
        second = next(g)
        """);
      assertEquals(1L, ctx.getGlobal("first"));
      assertEquals("after", ctx.getGlobal("second"));
      assertEquals(List.of("loop-cleanup"), list(ctx, "trace"));
    }

    @Test
    public void continueInsideAGeneratorRunsTheFinalizers() {
      var ctx = run("""
        trace = []
        def gen():
            for i in range(3):
                try:
                    yield i
                    if i < 2:
                        continue
                finally:
                    trace.append(i)
            yield 'end'
        g = gen()
        first = next(g)
        second = next(g)
        third = next(g)
        fourth = next(g, 'done')
        """);
      assertEquals(List.of(0L, 1L, 2L), list(ctx, "trace"));  // one finalizer execution per loop iteration
      assertEquals(0L, ctx.getGlobal("first"));
      assertEquals(1L, ctx.getGlobal("second"));
      assertEquals(2L, ctx.getGlobal("third"));
      assertEquals("end", ctx.getGlobal("fourth"));
    }

    @Test
    public void anExceptionEscapingNestedTryBlocksRunsEachFinalizerOnceAndRunsTheHandler() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                try:
                    yield 1
                    raise ValueError('boom')
                finally:
                    trace.append('inner')
            except ValueError as e:
                yield 'caught'
            finally:
                trace.append('outer')
        g = gen()
        first = next(g)
        second = next(g)
        third = next(g, 'done')
        """);
      assertEquals(1L, ctx.getGlobal("first"));
      assertEquals("caught", ctx.getGlobal("second"));
      assertEquals("done", ctx.getGlobal("third"));
      assertEquals(List.of("inner", "outer"), list(ctx, "trace"));
    }

    @Test
    public void aGeneratorCanSuspendAndResumeInsideAFinallyClause() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            finally:
                trace.append('before-suspend')
                yield 2
                trace.append('after-suspend')
        g = gen()
        first = next(g)
        second = next(g)
        third = next(g, 'done')
        """);
      assertEquals(1L, ctx.getGlobal("first"));
      assertEquals(2L, ctx.getGlobal("second"));
      assertEquals("done", ctx.getGlobal("third"));
      assertEquals(List.of("before-suspend", "after-suspend"), list(ctx, "trace"));
    }

    @Test
    public void closeOfAGeneratorSuspendedInsideAFinalizerClosesIt() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            finally:
                yield 2
        g = gen()
        next(g)
        next(g)  # suspended inside the finalizer at `yield 2`
        result = g.close()
        """);
      // the GeneratorExit is raised at the suspended yield of the finalizer; the finalizer
      // is no longer protected by its own try, so it propagates and closes the generator
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      assertNull(nextOrThrow(ctx, "g"));
    }

    @Test
    public void closeOfAGeneratorSuspendedInAFinalizerRunsTheEnclosingFinalizers() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                try:
                    yield 1
                finally:
                    trace.append('inner')
                    yield 2
            finally:
                trace.append('outer')
        g = gen()
        next(g)
        next(g)  # suspended inside the inner finalizer at `yield 2`
        result = g.close()
        """);
      // the GeneratorExit raised inside the inner finalizer propagates to the enclosing
      // try, whose finalizer runs before the GeneratorExit reaches close()
      assertEquals(PyNone.INSTANCE, ctx.getGlobal("result"));
      assertEquals(List.of("inner", "outer"), list(ctx, "trace"));
      assertNull(nextOrThrow(ctx, "g"));
    }

    @Test
    public void aGeneratorYieldingInAFinalizerDuringCloseRaisesRuntimeError() {
      var ctx = run("""
        def gen():
            try:
                yield 1
            finally:
                yield 2
        g = gen()
        next(g)
        failed = False
        try:
            g.close()
        except RuntimeError:
            failed = True
        res = failed
        """);
      // closing resumes the body at `yield 1`, the finalizer starts and yields instead of
      // finishing, so the generator ignored the GeneratorExit
      assertEquals(true, ctx.getGlobal("res"));
    }

    // -------------------------------------------------------------------
    // generator protocol: no implicit close on abandonment
    // -------------------------------------------------------------------

    @Test
    public void abandoningAGeneratorDoesNotRunItsFinalizers() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
            finally:
                trace.append('abandoned-cleanup')
        g = gen()
        next(g)
        g = None  # the last reference is dropped, close() is never called
        trace.append('abandoned')
        """);
      // no implicit close: the finalizer has not run when the script ends, whatever the
      // garbage collector does later
      assertEquals(List.of("abandoned"), list(ctx, "trace"));
    }

    @Test
    public void exitingAForLoopEarlyDoesNotCloseTheGenerator() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
                yield 2
            finally:
                trace.append('cleanup')
        for value in gen():
            break
        trace.append('loop-exited')
        """);
      assertEquals(List.of("loop-exited"), list(ctx, "trace"));
    }

    @Test
    public void aResponsibleConsumerClosesTheGeneratorItAbandons() {
      var ctx = run("""
        trace = []
        def gen():
            try:
                yield 1
                yield 2
            finally:
                trace.append('cleanup')
        g = gen()
        try:
            for value in g:
                break
        finally:
            g.close()
        trace.append('closed')
        """);
      assertEquals(List.of("cleanup", "closed"), list(ctx, "trace"));
    }
  }
}