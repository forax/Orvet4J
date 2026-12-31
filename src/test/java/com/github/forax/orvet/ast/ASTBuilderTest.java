package com.github.forax.orvet.ast;

import com.github.forax.orvet.ast.Stmt.FunctionDef.SpeculativeType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static java.util.stream.Collectors.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class ASTBuilderTest {
  private static void assertAst(String source, String expected) {
    var actual = ASTPrinter.print(ASTBuilder.createScript(source), false);
    if (expected.contains("$comp$")) {
      assertTrue(actual.contains("(comprehension"), actual);
      assertFalse(actual.contains("blockexpr"), actual);
      return;
    }
    assertEquals(expected, actual, source);
  }

  private static void assertAstAt(String source, String expected) {
    var actual = ASTPrinter.print(ASTBuilder.createScript(source), true);
    if (expected.contains("$comp$")) {
      assertTrue(actual.contains("comprehension@1:4"), actual);
      assertTrue(actual.contains("clause@1:11"), actual);
      return;
    }
    assertEquals(expected, actual, source);
  }

  private static void assertUnsupported(String source, String construct, int line, int column) {
    var e = assertThrows(UnsupportedSyntaxException.class, () -> ASTBuilder.createScript(source), source);
    assertEquals(construct, e.construct(), source);
    assertEquals(line, e.line(), source);
    assertEquals(column, e.column(), source);
  }

  private static void assertSyntaxError(String source) {
    assertThrows(SyntaxErrorException.class, () -> ASTBuilder.createScript(source), source);
  }

  private static void assertSyntaxError(String source, int line, int column) {
    var e = assertThrows(SyntaxErrorException.class, () -> ASTBuilder.createScript(source), source);
    assertEquals(line, e.line(), source);
    assertEquals(column, e.column(), source);
  }

  // ---------------------------------------------------------------------------- literals

  @Test
  public void integers() {
    assertAst("x = 1\n", "(block (assign [x] 1))");
    assertAst("x = 0\n", "(block (assign [x] 0))");
    assertAst("x = 00\n", "(block (assign [x] 0))");
    assertAst("x = 1_000\n", "(block (assign [x] 1000))");
    assertAst("x = 0xFF_FF\n", "(block (assign [x] 65535))");
    assertAst("x = 0o17\n", "(block (assign [x] 15))");
    assertAst("x = 0b101\n", "(block (assign [x] 5))");
    assertAst("x = 9223372036854775807\n", "(block (assign [x] 9223372036854775807))");
    assertAst("x = 9223372036854775808\n", "(block (assign [x] big:9223372036854775808))");
    assertAst("x = 12345678901234567890\n", "(block (assign [x] big:12345678901234567890))");
  }

  @Test
  public void floats() {
    assertAst("x = 1.5\n", "(block (assign [x] 1.5))");
    assertAst("x = 1e3\n", "(block (assign [x] 1000.0))");
    assertAst("x = .5\n", "(block (assign [x] 0.5))");
    assertAst("x = 1.\n", "(block (assign [x] 1.0))");
    assertAst("x = 1_0.5\n", "(block (assign [x] 10.5))");
    assertAst("x = 1e999\n", "(block (assign [x] Infinity))");
  }

  @Test
  public void strings() {
    assertAst("x = 'a'\n", "(block (assign [x] 'a'))");
    assertAst("x = ''\n", "(block (assign [x] ''))");
    assertAst("x = \"a\" 'b'\n", "(block (assign [x] 'ab'))");
    assertAst("x = 'a\\nb'\n", "(block (assign [x] 'a\\nb'))");
    assertAst("x = r'a\\nb'\n", "(block (assign [x] 'a\\\\nb'))");
    assertAst("x = '''a\nb'''\n", "(block (assign [x] 'a\\nb'))");
    assertAst("x = 'a\\\nb'\n", "(block (assign [x] 'ab'))");
    assertAst("x = '\\x41\\u00e9\\101\\N{LATIN SMALL LETTER A}\\q'\n",
        "(block (assign [x] 'A\u00e9Aa\\\\q'))");
  }

  @Test
  public void constants() {
    assertAst("x = None\n", "(block (assign [x] None))");
    assertAst("x = True\n", "(block (assign [x] True))");
    assertAst("x = False\n", "(block (assign [x] False))");
  }

  @Test
  public void assertStatements() {
    assertAst("assert 1 + 1 == 2\n", "(block (assert (compare (+ 1 1) == 2)))");
    assertAst("assert len([1, 2]) == 3, \"unexpected size\"\n",
        "(block (assert (compare (call len (list 1 2)) == 3) 'unexpected size'))");
  }

  @Test
  public void unsupportedLiterals() {
    assertUnsupported("x = 1j\n", "imaginary literal", 1, 4);
    assertUnsupported("x = b'a'\n", "bytes literal", 1, 4);
    assertUnsupported("x = t'a'\n", "t-string", 1, 4);
    assertUnsupported("x = '\\ud83d'\n", "lone surrogate escape", 1, 4);
  }

  // ---------------------------------------------------------------------------- expressions

  @Test
  public void names() {
    assertAst("x\n", "(block (expr x))");
    assertAst("a\nb\n", "(block (expr a) (expr b))");
  }

  @Test
  public void arithmetic() {
    assertAst("1 + 2 * 3\n", "(block (expr (+ 1 (* 2 3))))");
    assertAst("1 - 2 - 3\n", "(block (expr (- (- 1 2) 3)))");
    assertAst("a // b % c\n", "(block (expr (% (// a b) c)))");
    assertAst("a / b\n", "(block (expr (/ a b)))");
    assertAst("2 ** 3 ** 2\n", "(block (expr (** 2 (** 3 2))))");
    assertAst("-2 ** 2\n", "(block (expr (unary- (** 2 2))))");
    assertAst("- - a\n", "(block (expr (unary- (unary- a))))");
    assertAst("+a\n", "(block (expr (unary+ a)))");
    assertAst("~a\n", "(block (expr (unary~ a)))");
    assertAst("(1 + 2) * 3\n", "(block (expr (* (+ 1 2) 3)))");
  }

  @Test
  public void bitwise() {
    assertAst("a << 1 >> 2\n", "(block (expr (>> (<< a 1) 2)))");
    assertAst("a | b ^ c & d\n", "(block (expr (| a (^ b (& c d)))))");
  }

  @Test
  public void booleanOperators() {
    assertAst("not a\n", "(block (expr (not a)))");
    assertAst("a and b and c\n", "(block (expr (and (and a b) c)))");
    assertAst("a or b or c\n", "(block (expr (or (or a b) c)))");
    assertAst("a and b or c and d\n", "(block (expr (or (and a b) (and c d))))");
  }

  @Test
  public void comparisons() {
    assertAst("a < b\n", "(block (expr (compare a < b)))");
    assertAst("a == b\n", "(block (expr (compare a == b)))");
    assertAst("a != b\n", "(block (expr (compare a != b)))");
    assertAst("a <= b\n", "(block (expr (compare a <= b)))");
    assertAst("a > b\n", "(block (expr (compare a > b)))");
    assertAst("a >= b\n", "(block (expr (compare a >= b)))");
    assertAst("a in b\n", "(block (expr (compare a in b)))");
    assertAst("a not in b\n", "(block (expr (compare a not in b)))");
    assertAst("a is b\n", "(block (expr (compare a is b)))");
    assertAst("a is not b\n", "(block (expr (compare a is not b)))");
    assertAst("a is b is c\n", "(block (expr (compare a is b is c)))");
    assertAst("a < b <= c\n", "(block (expr (compare a < b <= c)))");
    assertAst("a == b != c\n", "(block (expr (compare a == b != c)))");
  }

  @Test
  public void conditionalExpressions() {
    assertAst("a if b else c\n", "(block (expr (conditional b a c)))");
    assertAst("x = a if b else c if d else e\n",
        "(block (assign [x] (conditional b a (conditional d c e))))");
  }

  @Test
  public void calls() {
    assertAst("f()\n", "(block (expr (call f)))");
    assertAst("f(1, 2)\n", "(block (expr (call f 1 2)))");
    assertAst("f(1, 2,)\n", "(block (expr (call f 1 2)))");
    assertAst("f(g(1))\n", "(block (expr (call f (call g 1))))");
    assertAst("f(1)(2)\n", "(block (expr (call (call f 1) 2)))");

    // Keyword arguments
    assertAst("f(a=1)\n", "(block (expr (call f (keyword a 1))))");
    assertAst("f(1, b=2)\n", "(block (expr (call f 1 (keyword b 2))))");
    assertAst("f(c=3, a=1)\n", "(block (expr (call f (keyword c 3) (keyword a 1))))");
    assertAst("f(1, c=3, b=2)\n", "(block (expr (call f 1 (keyword c 3) (keyword b 2))))");
  }

  @Test
  public void methodCalls() {
    assertAst("a.b()\n", "(block (expr (method a b)))");
    assertAst("a.b(1, 2)\n", "(block (expr (method a b 1 2)))");
    assertAst("a.b(1).c(2)\n", "(block (expr (method (method a b 1) c 2)))");
    assertAst("'x'.join(y)\n", "(block (expr (method 'x' join y)))");
    assertAst("a[0].b()\n", "(block (expr (method (subscript a 0) b)))");

    // Keyword arguments
    assertAst("a.b(x=1)\n", "(block (expr (method a b (keyword x 1))))");
    assertAst("a.b(1, y=2)\n", "(block (expr (method a b 1 (keyword y 2))))");
    assertAst("a.b(1).c(2)\n", "(block (expr (method (method a b 1) c 2)))");
  }

  @Test
  public void subscripts() {
    assertAst("a[0]\n", "(block (expr (subscript a 0)))");
    assertAst("a[0][1]\n", "(block (expr (subscript (subscript a 0) 1)))");
    assertAst("a[1:2]\n", "(block (expr (subscript a (slice 1 2 None))))");
    assertAst("a[1:]\n", "(block (expr (subscript a (slice 1 None None))))");
    assertAst("a[:2]\n", "(block (expr (subscript a (slice None 2 None))))");
    assertAst("a[:]\n", "(block (expr (subscript a (slice None None None))))");
    assertAst("a[::2]\n", "(block (expr (subscript a (slice None None 2))))");
    assertAst("a[1:2:3]\n", "(block (expr (subscript a (slice 1 2 3))))");
    assertAst("a[1, 2]\n", "(block (expr (subscript a (tuple 1 2))))");
    assertAst("a[1,]\n", "(block (expr (subscript a (tuple 1))))");
    assertAst("a[1:2, 3]\n", "(block (expr (subscript a (tuple (slice 1 2 None) 3))))");
  }

  @Test
  public void displays() {
    assertAst("[]\n", "(block (expr (list)))");
    assertAst("[1, 2]\n", "(block (expr (list 1 2)))");
    assertAst("[1, 2,]\n", "(block (expr (list 1 2)))");
    assertAst("()\n", "(block (expr (tuple)))");
    assertAst("(1,)\n", "(block (expr (tuple 1)))");
    assertAst("(1, 2)\n", "(block (expr (tuple 1 2)))");
    assertAst("1, 2\n", "(block (expr (tuple 1 2)))");
    assertAst("(1)\n", "(block (expr 1))");
    assertAst("{}\n", "(block (expr (dict)))");
    assertAst("{1: 2, 'a': b}\n", "(block (expr (dict (entry 1 2) (entry 'a' b))))");
    assertAst("{1: 2,}\n", "(block (expr (dict (entry 1 2))))");
    assertAst("[(1, 2), [3]]\n", "(block (expr (list (tuple 1 2) (list 3))))");
  }

  @Test
  public void setDisplays() {
    assertAst("{1}\n", "(block (expr (set 1)))");
    assertAst("{1, 2}\n", "(block (expr (set 1 2)))");
    assertAst("{1, 2,}\n", "(block (expr (set 1 2)))");
    assertAst("{'a', 1 + 2, f(3)}\n", "(block (expr (set 'a' (+ 1 2) (call f 3))))");
    assertAst("{[1], (2, 3)}\n", "(block (expr (set (list 1) (tuple 2 3))))");
    assertAst("{x}\n", "(block (expr (set x)))");
    assertAstAt("{1, 2}\n", "(block@1:0 (expr@1:0 (set@1:0 1@1:1 2@1:4)))");
  }

  @Test
  public void bracesThatAreNotSetDisplays() {
    assertAst("{}\n", "(block (expr (dict)))");
    assertAst("{1: 2}\n", "(block (expr (dict (entry 1 2))))");
    assertUnsupported("x = {*values}\n", "star expression", 1, 5);
  }

  // ---------------------------------------------------------------------------- statements

  @Test
  public void pass() {
    assertAst("pass\n", "(block)");
    assertAst("", "(block)");
  }

  @Test
  public void assignments() {
    assertAst("x = 1\n", "(block (assign [x] 1))");
    assertAst("x = y = 2\n", "(block (assign [x y] 2))");
    assertAst("x = 1, 2\n", "(block (assign [x] (tuple 1 2)))");
    assertAst("x = 1,\n", "(block (assign [x] (tuple 1)))");
    assertAst("a[0] = 1\n", "(block (assign [(subscript a 0)] 1))");
    assertAst("a[0][1] = 2\n", "(block (assign [(subscript (subscript a 0) 1)] 2))");
    assertAst("a, b = 1, 2\n", "(block (assign [(tuple a b)] (tuple 1 2)))");
    assertAst("(a, b) = x\n", "(block (assign [(tuple a b)] x))");
    assertAst("(a, b), c = x\n", "(block (assign [(tuple (tuple a b) c)] x))");
    assertAst("a, = x\n", "(block (assign [(tuple a)] x))");
    assertAst("() = x\n", "(block (assign [(tuple)] x))");
    assertAst("a[0], b = x\n", "(block (assign [(tuple (subscript a 0) b)] x))");
  }

  @Test
  public void augmentedAssignments() {
    assertAst("x += 1\n", "(block (augassign + x 1))");
    assertAst("x -= 1\n", "(block (augassign - x 1))");
    assertAst("x *= 2\n", "(block (augassign * x 2))");
    assertAst("x /= 2\n", "(block (augassign / x 2))");
    assertAst("x //= 2\n", "(block (augassign // x 2))");
    assertAst("x %= 2\n", "(block (augassign % x 2))");
    assertAst("x **= 2\n", "(block (augassign ** x 2))");
    assertAst("x <<= 1\n", "(block (augassign << x 1))");
    assertAst("x >>= 1\n", "(block (augassign >> x 1))");
    assertAst("x &= 1\n", "(block (augassign & x 1))");
    assertAst("x |= 1\n", "(block (augassign | x 1))");
    assertAst("x ^= 1\n", "(block (augassign ^ x 1))");
    assertAst("a[0] += 1\n", "(block (augassign + (subscript a 0) 1))");
    assertAst("a[i()] += v()\n", "(block (augassign + (subscript a (call i)) (call v)))");
  }

  @Test
  public void deletions() {
    assertAst("del a[0]\n", "(block (del (subscript a 0)))");
    assertAst("del a[0], b[1]\n", "(block (del (subscript a 0) (subscript b 1)))");
    assertAst("del (a[0])\n", "(block (del (subscript a 0)))");
    assertAst("del (a[0], b[1])\n", "(block (del (subscript a 0) (subscript b 1)))");
    assertAst("del ((a[0], b[1]), c[2])\n", "(block (del (subscript a 0) (subscript b 1) (subscript c 2)))");
  }

  @Test
  public void returns() {
    assertAst("def f():\n    return 1\n", "(block (def f [] rest=- kwrest=- (block (return 1))))");
    assertAst("def f():\n    return\n", "(block (def f [] rest=- kwrest=- (block (return None))))");
    assertAst("def f():\n    return 1, 2\n", "(block (def f [] rest=- kwrest=- (block (return (tuple 1 2)))))");
  }

  @Test
  public void ifStatements() {
    assertAst("if x:\n    pass\n", "(block (if x (block) (block)))");
    assertAst("if x: y\n", "(block (if x (block (expr y)) (block)))");
    assertAst("if x: a; b\n", "(block (if x (block (expr a) (expr b)) (block)))");
    assertAst("if x:\n    a\nelse:\n    b\n", "(block (if x (block (expr a)) (block (expr b))))");
    assertAst("if a:\n    x\nelif b:\n    y\nelse:\n    z\n",
        "(block (if a (block (expr x)) (block (if b (block (expr y)) (block (expr z))))))");
    assertAst("if a:\n    x\nelif b:\n    y\n",
        "(block (if a (block (expr x)) (block (if b (block (expr y)) (block)))))");
  }

  @Test
  public void whileStatements() {
    assertAst("while x:\n    a\n", "(block (while x (block (expr a)) (block)))");
    assertAst("while x:\n    a\nelse:\n    b\n", "(block (while x (block (expr a)) (block (expr b))))");
    assertAst("while x:\n    break\n", "(block (while x (block (break)) (block)))");
    assertAst("while x:\n    continue\n", "(block (while x (block (continue)) (block)))");
  }

  @Test
  public void forStatements() {
    assertAst("for i in range(3):\n    a\n", "(block (for i (call range 3) (block (expr a)) (block)))");
    assertAst("for a, b in x:\n    pass\n", "(block (for (tuple a b) x (block) (block)))");
    assertAst("for a[0] in x:\n    pass\n", "(block (for (subscript a 0) x (block) (block)))");
    assertAst("for i in 1, 2:\n    pass\n", "(block (for i (tuple 1 2) (block) (block)))");
    assertAst("for i in x:\n    a\nelse:\n    b\n", "(block (for i x (block (expr a)) (block (expr b))))");
    assertAst("for i in x:\n    continue\n", "(block (for i x (block (continue)) (block)))");
  }

  @Test
  public void elseClauseOfALoopBelongsToTheEnclosingContext() {
    assertAst("while a:\n    while b:\n        pass\n    else:\n        break\n",
        "(block (while a (block (while b (block) (block (break)))) (block)))");
  }

  @Test
  public void functionDefinitions() {
    assertAst("def f():\n    pass\n", "(block (def f [] rest=- kwrest=- (block)))");
    assertAst("def f(a, b):\n    pass\n", "(block (def f [a b] rest=- kwrest=- (block)))");
    assertAst("def f(a, *r):\n    pass\n", "(block (def f [a] rest=r kwrest=- (block)))");
    assertAst("def f(*r):\n    pass\n", "(block (def f [] rest=r kwrest=- (block)))");
    assertAst("def f(*r,):\n    pass\n", "(block (def f [] rest=r kwrest=- (block)))");
    assertAst("def f(a): return a\n", "(block (def f [a] rest=- kwrest=- (block (return a))))");
    assertAst("def f():\n    def g():\n        return 1\n    return g\n",
        "(block (def f [] rest=- kwrest=- (block (def g [] rest=- kwrest=- (block (return 1))) (return g))))");
    assertAst("while a:\n    def f():\n        return 1\n    break\n",
        "(block (while a (block (def f [] rest=- kwrest=- (block (return 1))) (break)) (block)))");
  }

  // ---------------------------------------------------------------------------- positions

  @Test
  public void positionsOfStatementsAndExpressions() {
    assertAstAt("x = 1\ny = x + 2\n",
        "(block@1:0 (assign@1:0 [x@1:0] 1@1:4) (assign@2:0 [y@2:0] (+@2:4 x@2:4 2@2:8)))");
    assertAstAt("a < b\n", "(block@1:0 (expr@1:0 (compare@1:0 a@1:0 < b@1:4)))");
  }

  @Test
  public void positionsInsideFunctions() {
    assertAstAt("def f(a):\n    return a.b(1)\n",
        "(block@1:0 (def@1:0 f [a@1:6] rest=- kwrest=- (block@2:4 (return@2:4 (method@2:11 a@2:11 b 1@2:15)))))");
  }

  // -- default arguments

  @Test
  void defaultArguments() {
    assertAst("def f(a, b=2, c=1 + 2, d=None):\n    pass\n",
        "(block (def f [a (default b 2) (default c (+ 1 2)) (default d None)] rest=- kwrest=- (block)))");

    assertAst("def f(a=1, *rest):\n    pass\n",
        "(block (def f [(default a 1)] rest=rest kwrest=- (block)))");
  }

  @Test
  public void positionalOnlyAndKeywordOnlyParameters() {
    // positional-only marker '/'
    assertAst("def f(a, /):\n    pass\n", "(block (def f [a /] rest=- kwrest=- (block)))");
    assertAst("def f(a, /, b):\n    pass\n", "(block (def f [a / b] rest=- kwrest=- (block)))");
    assertAst("def f(a=1, /, b=2):\n    pass\n",
        "(block (def f [(default a 1) / (default b 2)] rest=- kwrest=- (block)))");
    assertAst("def f(a, b=1, /, c=2):\n    pass\n",
        "(block (def f [a (default b 1) / (default c 2)] rest=- kwrest=- (block)))");

    // keyword-only marker '*'
    assertAst("def f(*, a):\n    pass\n", "(block (def f [* a] rest=- kwrest=- (block)))");
    assertAst("def f(a, *, b):\n    pass\n", "(block (def f [a * b] rest=- kwrest=- (block)))");
    assertAst("def f(a, *, b=2, c=3):\n    pass\n",
        "(block (def f [a * (default b 2) (default c 3)] rest=- kwrest=- (block)))");
    assertAst("def f(a, b=1, *, c):\n    pass\n",
        "(block (def f [a (default b 1) * c] rest=- kwrest=- (block)))");

    // keyword-only parameters after a rest parameter
    assertAst("def f(*a, b):\n    pass\n", "(block (def f [* b] rest=a kwrest=- (block)))");
    assertAst("def f(*a, b, c=1):\n    pass\n",
        "(block (def f [* b (default c 1)] rest=a kwrest=- (block)))");
    assertAst("def f(a, *r, b=1, **kw):\n    pass\n",
        "(block (def f [a * (default b 1)] rest=r kwrest=kw (block)))");
    assertAst("def f(a, /, *args, b, **kw):\n    pass\n",
        "(block (def f [a / * b] rest=args kwrest=kw (block)))");
  }

  @Test
  void defaultArgumentPositions() {
    assertAstAt("def f(a=1 + 2):\n    pass\n",
        "(block@1:0 (def@1:0 f [(default@1:6 a (+@1:8 1@1:8 2@1:12))] rest=- kwrest=- (block@2:4)))");
  }

  // -- keyword rest

  @Test
  public void keywordRestParameter() {
    assertAst("def f(**kw):\n    pass\n", "(block (def f [] rest=- kwrest=kw (block)))");
    assertAst("def f(a, *r, **kw):\n    pass\n", "(block (def f [a] rest=r kwrest=kw (block)))");
    assertAst("def f(a=1, **kw):\n    pass\n",
        "(block (def f [(default a 1)] rest=- kwrest=kw (block)))");
    assertAstAt("def f(**kw):\n    pass\n",
        "(block@1:0 (def@1:0 f [] rest=- kwrest=kw@1:8 (block@2:4)))");
  }

  @Test
  public void duplicateKeywordRestParameter() {
    assertSyntaxError("def f(a, **a):\n    pass\n", 1, 11);
  }

  // ---------------------------------------------------------------------------- parameter annotations

  /// The first statement of the script, as a function definition.
  private static Stmt.FunctionDef functionDef(String source) {
    return (Stmt.FunctionDef) ASTBuilder.createScript(source).body().stmts().getFirst();
  }

  @Test
  public void intAndFloatAnnotationsAreRetained() {
    var def = functionDef("def f(a: int, b: float):\n    pass\n");
    assertSame(SpeculativeType.INT, def.parameters().get(0).speculativeType());
    assertSame(SpeculativeType.FLOAT, def.parameters().get(1).speculativeType());
  }

  @Test
  public void unknownAnnotationsAreAcceptedWithoutBeingEvaluated() {
    var def = functionDef("def f(a: list[int], b: \"SomeType\", c: (int), d: int | str):\n    pass\n");
    for (var parameter : def.parameters()) {
      assertSame(SpeculativeType.OTHER_OR_NONE, parameter.speculativeType(), parameter.name());
    }
  }

  @Test
  public void unannotatedParametersUseOtherOrNone() {
    var def = functionDef("def f(a, b=2):\n    pass\n");
    assertSame(SpeculativeType.OTHER_OR_NONE, def.parameters().get(0).speculativeType());
    assertSame(SpeculativeType.OTHER_OR_NONE, def.parameters().get(1).speculativeType());
  }

  @Test
  public void annotationsOfPositionalOnlyAndKeywordOnlyParametersAreRetained() {
    var def = functionDef("def f(x: int, /, y: float, *, z: int):\n    pass\n");
    assertSame(SpeculativeType.INT, def.parameters().get(0).speculativeType());
    assertSame(SpeculativeType.FLOAT, def.parameters().get(1).speculativeType());
    assertSame(SpeculativeType.INT, def.parameters().get(2).speculativeType());
  }

  @Test
  public void annotatedRestAndKeywordRestParametersAreNotScalarSpeculations() {
    var def = functionDef("def f(x: int, *rest: int, **kwargs: float):\n    pass\n");
    assertSame(SpeculativeType.INT, def.parameters().getFirst().speculativeType());
    assertSame(SpeculativeType.OTHER_OR_NONE, def.rest().orElseThrow().speculativeType());
    assertSame(SpeculativeType.OTHER_OR_NONE, def.keywordRest().orElseThrow().speculativeType());
  }

  @Test
  public void annotatedKeywordOnlyParametersAfterARestParameter() {
    var def = functionDef("def f(*rest: int, x: float):\n    pass\n");
    assertSame(SpeculativeType.OTHER_OR_NONE, def.rest().orElseThrow().speculativeType());
    assertSame(SpeculativeType.FLOAT, def.parameters().getFirst().speculativeType());
  }

  @Test
  public void returnAnnotationsAreAccepted() {
    assertAst("def f() -> int:\n    return 1\n",
        "(block (def f [] rest=- kwrest=- (block (return 1))))");
    var def = functionDef("def f(x: int) -> float:\n    return x\n");
    assertSame(SpeculativeType.INT, def.parameters().getFirst().speculativeType());
  }

  @Test
  public void lambdaParametersHaveNoAnnotations() {
    var assignment = (Stmt.Assign) ASTBuilder.createScript("f = lambda x: x\n")
        .body().stmts().getFirst();
    var lambda = (Expr.Lambda) assignment.value();
    assertSame(SpeculativeType.OTHER_OR_NONE,
        lambda.function().parameters().getFirst().speculativeType());
  }

  @Test
  public void annotatedFunctionPrintsLikeAnUnannotatedOne() {
    assertAst("def f(a: int, b: float = 2.0):\n    pass\n",
        "(block (def f [a (default b 2.0)] rest=- kwrest=- (block)))");
  }

  // -- variable annotations

  @Test
  public void annotatedNamesWithoutValueAreIgnored() {
    assertAst("x: int\n", "(block)");
    assertAst("x: list[int]\n", "(block)");
    assertAst("x: UnknownType\n", "(block)");
    assertAst("x: int\nx: list[int]\nx: UnknownType\n", "(block)");
    assertAst("x: int; y = 1\n", "(block (assign [y] 1))");
  }

  @Test
  public void annotatedAssignmentsBehaveLikeOrdinaryAssignments() {
    assertAst("x: int = 42\n", "(block (assign [x] 42))");
    assertAst("x: list[int] = []\n", "(block (assign [x] (list)))");
    assertAst("(x): int = 42\n", "(block (assign [x] 42))");
    assertAst("a[0]: int = 42\n", "(block (assign [(subscript a 0)] 42))");
    assertAst("x: int\nx: int = 42\n", "(block (assign [x] 42))");
  }

  @Test
  public void annotationExpressionIsNotRetainedNorEvaluated() {
    // the annotation is not retained in the AST
    assertAst("x: UnknownType = 42\n", "(block (assign [x] 42))");
  }

  @Test
  public void parameterAndReturnAnnotationsKeepTheirBehavior() {
    var def = functionDef("def f(x: int, y: float):\n    pass\n");
    assertSame(SpeculativeType.INT, def.parameters().get(0).speculativeType());
    assertSame(SpeculativeType.FLOAT, def.parameters().get(1).speculativeType());

    var unknownDef = functionDef("def f(x: UnknownType):\n    pass\n");
    assertSame(SpeculativeType.OTHER_OR_NONE, unknownDef.parameters().getFirst().speculativeType());

    assertAst("def f() -> UnknownType:\n    pass\n",
        "(block (def f [] rest=- kwrest=- (block)))");
  }

  @Test
  public void annotatedAssignmentsKeepTargetRestrictions() {
    assertUnsupported("obj.field: int = 42\n", "attribute store", 1, 3);
    assertUnsupported("(obj.field): int = 42\n", "attribute store", 1, 4);
    // no right-hand side: the whole statement is discarded, no target is built
    assertAst("obj.field: int\n", "(block)");
  }


  // -- unsupported syntax

  @Test
  public void unsupportedExpressions() {
    assertUnsupported("v = [x async for x in xs]\n", "async comprehension", 1, 7);
    assertUnsupported("d = {k: v async for k, v in items}\n", "async comprehension", 1, 10);
    assertUnsupported("v = (i async for i in y)\n", "async comprehension", 1, 7);
    assertUnsupported("f(i async for i in y)\n", "async comprehension", 1, 4);
    assertUnsupported("x = a @ b\n", "matrix multiplication", 1, 6);
    assertUnsupported("await x\n", "await", 1, 0);
  }

  @Test
  public void unsupportedStarAndKeywordArguments() {
    assertUnsupported("f(*a)\n", "star-unpacking in call", 1, 2);
    assertUnsupported("f(**a)\n", "**-unpacking in call", 1, 2);
    assertUnsupported("x = *a, b\n", "star expression", 1, 4);
    assertUnsupported("x = [*a]\n", "star expression", 1, 5);
    assertUnsupported("a[*b]\n", "star expression", 1, 2);
    assertUnsupported("x = {**a}\n", "dict unpacking", 1, 5);
  }

  @Test
  public void attributeAccess() {
    assertAst("x = a.b\n", "(block (assign [x] (attribute a b)))");
    assertAst("(a.b)(1)\n", "(block (expr (call (attribute a b) 1)))");
    assertAst("a.b.c()\n", "(block (expr (method (attribute a b) c)))");
    assertAst("x = a.b.c.d\n", "(block (assign [x] (attribute (attribute (attribute a b) c) d)))");
    assertAstAt("x = a.b\n", "(block@1:0 (assign@1:0 [x@1:0] (attribute@1:4 a@1:4 b@1:4)))");
  }

  @Test
  public void unsupportedAttributes() {
    assertUnsupported("x.y = 1\n", "attribute store", 1, 1);
    assertUnsupported("x.y += 1\n", "attribute store", 1, 1);
    assertUnsupported("a.b, c = x\n", "attribute store", 1, 1);
    assertUnsupported("del x.y\n", "attribute deletion", 1, 5);
  }

  @Test
  public void unsupportedTargets() {
    assertUnsupported("x @= 1\n", "matrix multiplication", 1, 2);
    assertUnsupported("del x\n", "del of a name", 1, 4);
    assertUnsupported("del (a, b)\n", "del of a name", 1, 5);
  }

  @Nested
  public final class SequenceTargets {
    @Test
    public void tupleStyleAndListStyleSequenceTargets() {
      assertAst("a, b = x\n", "(block (assign [(tuple a b)] x))");
      assertAst("(a, b) = x\n", "(block (assign [(tuple a b)] x))");
      assertAst("[a, b] = x\n", "(block (assign [(tuple a b)] x))");
      assertAst("a, = x\n", "(block (assign [(tuple a)] x))");
      assertAst("() = x\n", "(block (assign [(tuple)] x))");
      assertAst("[] = x\n", "(block (assign [(tuple)] x))");
      assertAst("[a,] = x\n", "(block (assign [(tuple a)] x))");
    }

    @Test
    public void nestedSequenceTargets() {
      assertAst("a, (b, c) = x\n", "(block (assign [(tuple a (tuple b c))] x))");
      assertAst("[a, [b, c]] = x\n", "(block (assign [(tuple a (tuple b c))] x))");
      assertAst("(a, (b, c)), d = x\n", "(block (assign [(tuple (tuple a (tuple b c)) d)] x))");
      assertAst("a[0], (b, c[1]) = x\n",
          "(block (assign [(tuple (subscript a 0) (tuple b (subscript c 1)))] x))");
    }

    @Test
    public void starredTargets() {
      assertAst("a, *rest = x\n", "(block (assign [(tuple a (star rest))] x))");
      assertAst("*head, tail = x\n", "(block (assign [(tuple (star head) tail)] x))");
      assertAst("first, *middle, last = x\n",
          "(block (assign [(tuple first (star middle) last)] x))");
      assertAst("[a, *rest] = x\n", "(block (assign [(tuple a (star rest))] x))");
      assertAst("a, (*b,) = x\n", "(block (assign [(tuple a (tuple (star b)))] x))");
    }

    @Test
    public void sequenceTargetsOfForStatements() {
      assertAst("for a, b in x:\n    pass\n", "(block (for (tuple a b) x (block) (block)))");
      assertAst("for [a, b] in x:\n    pass\n", "(block (for (tuple a b) x (block) (block)))");
      assertAst("for a, (b, c) in x:\n    pass\n", "(block (for (tuple a (tuple b c)) x (block) (block)))");
      assertAst("for a, *rest in x:\n    pass\n", "(block (for (tuple a (star rest)) x (block) (block)))");
    }

    @Test
    public void callSiteUnpackingRemainsRejected() {
      assertUnsupported("f(*args)\n", "star-unpacking in call", 1, 2);
      assertUnsupported("f(**kwargs)\n", "**-unpacking in call", 1, 2);
      assertUnsupported("f(a, *args)\n", "star-unpacking in call", 1, 5);
      assertUnsupported("f(x=1, **kwargs)\n", "**-unpacking in call", 1, 7);
    }

    @Test
    public void starredDisplaysRemainUnsupported() {
      assertUnsupported("x = *a, b\n", "star expression", 1, 4);
      assertUnsupported("x = [*a]\n", "star expression", 1, 5);
      assertUnsupported("x = (*a,)\n", "star expression", 1, 5);
      assertUnsupported("a[*b]\n", "star expression", 1, 2);
    }

    @Test
    public void moreThanOneStarredTargetInASequenceIsRejected() {
      assertSyntaxError("*a, *b = x\n", 1, 0);
      assertSyntaxError("a, *b, c, *d = x\n", 1, 0);
      assertSyntaxError("[*a, *b] = x\n", 1, 0);
    }

    @Test
    public void invalidStarredTargetPlacements() {
      assertSyntaxError("*a = x\n", 1, 0);
      assertSyntaxError("for *a in x:\n    pass\n", 1, 4);
      assertSyntaxError("**a = x\n", 1, 0);
      // a starred target with a trailing comma is a valid one-element sequence
      assertAst("*a, = x\n", "(block (assign [(tuple (star a))] x))");
      assertAst("[*a,] = x\n", "(block (assign [(tuple (star a))] x))");
    }

    @Test
    public void sequenceUnpackingInAugmentedAssignmentIsRejected() {
      assertSyntaxError("a, b += x\n", 1, 5);
      assertSyntaxError("[a, b] += x\n");
      assertSyntaxError("*a, b += x\n");
    }
  }

  @Test
  public void unsupportedFunctionFeatures() {
    assertUnsupported("@d\ndef f():\n    pass\n", "decorator", 1, 0);
    assertUnsupported("async def f():\n    pass\n", "async function", 1, 0);
    assertUnsupported("def f[T]():\n    pass\n", "type parameters", 1, 5);
  }

  @Test
  public void duplicateKeywordArguments() {
    assertSyntaxError("f(a=1, a=2)\n", 1, 7);
    assertSyntaxError("obj.f(a=1, a=2)\n", 1, 11);
  }

  @Test
  public void unsupportedStatements() {
    assertUnsupported("class A:\n    pass\n", "class", 1, 0);
    assertUnsupported("nonlocal x\n", "nonlocal", 1, 0);
    assertUnsupported("match x:\n    case 1:\n        pass\n", "match", 1, 0);
    assertUnsupported("type X = int\n", "type alias", 1, 0);
    assertUnsupported("async for x in y:\n    pass\n", "async for", 1, 0);
  }

  @Test
  public void globalStatements() {
    assertAst("global x\n", "(block (global x))");
    assertAst("global x, y\n", "(block (global x y))");
    assertAst("global x,y\n", "(block (global x y))");
    assertAst("def f():\n    global x\n", "(block (def f [] rest=- kwrest=- (block (global x))))");
    assertAst("def f():\n    global x, y\n    x = y = 1\n",
        "(block (def f [] rest=- kwrest=- (block (global x y) (assign [x y] 1))))");
    assertAst("if a:\n    global x\n",
        "(block (if a (block (global x)) (block)))");
    assertAstAt("global x\n", "(block@1:0 (global@1:0 x))");
    assertAstAt("def f():\n    global x, y\n",
        "(block@1:0 (def@1:0 f [] rest=- kwrest=- (block@2:4 (global@2:4 x y))))");
  }

  /// The `hasGlobalDeclaration` hint is scoped to the function that contains the declaration:
  /// a `global` inside a nested function does not mark the enclosing one, and a declaration
  /// inside a control-flow block still marks the function it belongs to.
  @Test
  public void globalDeclarationFlags() {
    var plain = (Stmt.FunctionDef) ASTBuilder.createScript("""
        def f():
            pass
        """).body().stmts().getFirst();
    assertFalse(plain.hasGlobalDeclaration());

    var direct = (Stmt.FunctionDef) ASTBuilder.createScript("""
        def f():
            global x
        """).body().stmts().getFirst();
    assertTrue(direct.hasGlobalDeclaration());

    var controlFlow = (Stmt.FunctionDef) ASTBuilder.createScript("""
        def f():
            if a:
                while b:
                    global x
        """).body().stmts().getFirst();
    assertTrue(controlFlow.hasGlobalDeclaration());

    var outer = (Stmt.FunctionDef) ASTBuilder.createScript("""
        def outer():
            def inner():
                global x
        """).body().stmts().getFirst();
    assertFalse(outer.hasGlobalDeclaration());
    var inner = (Stmt.FunctionDef) outer.body().stmts().getFirst();
    assertTrue(inner.hasGlobalDeclaration());
  }

  @Test
  public void importStatements() {
    assertAst("import a\n", "(block (import a))");
    assertAst("import a.b.c\n", "(block (import a.b.c))");
    assertAst("import a as b\n", "(block (import a as b))");
    assertAst("import a.b as c, d\n", "(block (import a.b as c d))");
    assertAst("import a, b as c\nx = a\nx = c\n",
        "(block (import a b as c) (assign [x] a) (assign [x] c))");
    assertAstAt("import a.b as c\n", "(block@1:0 (import@1:0 a.b as c@1:7))");
  }

  @Test
  public void fromImportStatements() {
    assertAst("from a import b\n", "(block (from a b))");
    assertAst("from a import b as c\n", "(block (from a b as c))");
    assertAst("from a.b.c import d\n", "(block (from a.b.c d))");
    assertAst("from a import b, c as d, e\n", "(block (from a b c as d e))");
    assertAst("from a import (b, c as d)\n", "(block (from a b c as d))");
    assertAst("from a import (\n    b,\n    c as d,\n)\n", "(block (from a b c as d))");
    assertAstAt("from math import sin as s\n", "(block@1:0 (from@1:0 math@1:0 sin as s@1:17))");
  }

  @Test
  public void unsupportedFromImports() {
    // relative imports
    assertUnsupported("from . import b\n", "relative import", 1, 5);
    assertUnsupported("from .a import b\n", "relative import", 1, 5);
    assertUnsupported("from .. import b\n", "relative import", 1, 5);
    assertUnsupported("from ... import b\n", "relative import", 1, 5);
    // wildcard import
    assertUnsupported("from a import *\n", "wildcard import", 1, 14);
  }

  // ---------------------------------------------------------------------------- syntax errors

  @Test
  public void syntaxErrors() {
    assertSyntaxError("x = = 1\n");
    assertSyntaxError("if x:\n    a\n  b\n");
    assertSyntaxError("x = '\\xZZ'\n");
  }

  @Test
  public void errorsReportedAfterParsing() {
    assertSyntaxError("return 1\n", 1, 0);
    assertSyntaxError("break\n", 1, 0);
    assertSyntaxError("continue\n", 1, 0);
    assertSyntaxError("while a:\n    def f():\n        break\n", 3, 8);
    assertSyntaxError("while x:\n    pass\nelse:\n    break\n", 4, 4);
    assertSyntaxError("def f(a, a):\n    pass\n", 1, 9);
  }

  @Nested
  public final class FString {
    /// A concatenation call site has at most 200 dynamic String arguments; since every
    /// replacement field is one String argument, this is the replacement-field count per
    /// concatenation. Below the JVM parameter-slot limit, with room for the runtime linkage.
    private static final int MAX_CONCAT_DYNAMIC_ARGUMENTS = 200;

    /// A CONSTANT_Utf8_info entry cannot exceed 65535 bytes.
    private static final int MAX_UTF8_CONSTANT = 65_535;

    @Test
    public void fStrings() {
      assertAst("x = f'a'\n", "(block (assign [x] 'a'))");  // no replacement field: a literal
      assertAst("x = f''\n", "(block (assign [x] ''))");
      assertAst("x = f\"\"\n", "(block (assign [x] ''))");
      assertAst("x = f'{name}'\n", "(block (assign [x] (fstring [(field name)])))");
      assertAst("x = f'a{name}b'\n", "(block (assign [x] (fstring ['a' (field name) 'b'])))");
      assertAst("x = f'{a}{b}'\n", "(block (assign [x] (fstring [(field a) (field b)])))");
      assertAst("x = f'{a + b}'\n", "(block (assign [x] (fstring [(field (+ a b))])))");
      assertAst("x = f'{f(b)}'\n", "(block (assign [x] (fstring [(field (call f b))])))");
      assertAst("x = f'{a if b else c}'\n",
          "(block (assign [x] (fstring [(field (conditional b a c))])))");
    }

    @Test
    public void fStringQuoteVariants() {
      assertAst("x = f'name'\n", "(block (assign [x] 'name'))");
      assertAst("x = f\"{name}\"\n", "(block (assign [x] (fstring [(field name)])))");
      assertAst("x = f'''{name}'''\n", "(block (assign [x] (fstring [(field name)])))");
      assertAst("x = f\"\"\"{name}\"\"\"\n", "(block (assign [x] (fstring [(field name)])))");
      assertAst("x = f'''a\nb{name}'''\n", "(block (assign [x] (fstring ['a\\nb' (field name)])))");
    }

    @Test
    public void fStringEscapes() {
      assertAst("x = f'a\\t{name}\\n'\n",
          "(block (assign [x] (fstring ['a\\t' (field name) '\\n'])))");
      assertAst("x = fr'a\\t{name}'\n", "(block (assign [x] (fstring ['a\\\\t' (field name)])))");
      assertAst("x = fR'a\\t{name}'\n", "(block (assign [x] (fstring ['a\\\\t' (field name)])))");
      assertAst("x = rf'a\\t{name}'\n", "(block (assign [x] (fstring ['a\\\\t' (field name)])))");
      assertAst("x = f'{{a}} {name} {{}}'\n",
          "(block (assign [x] (fstring ['{a} ' (field name) ' {}'])))");
      assertAst("x = f'a\\N{BULLET}{name}'\n", "(block (assign [x] (fstring ['a•' (field name)])))");
      assertAst("x = f'\\'{name}\\''\n", "(block (assign [x] (fstring ['\\'' (field name) '\\''])))");
      assertAst("x = f'\\N{BULLET}'\n", "(block (assign [x] '•'))");  // text-only: a literal
    }

    @Test
    public void adjacentStringAndFStringConcatenation() {
      assertAst("x = 'a' f'{name}' 'b'\n", "(block (assign [x] (fstring ['a' (field name) 'b'])))");
      assertAst("x = f'Hello ' 'there ' f'{name}'\n",
          "(block (assign [x] (fstring ['Hello there ' (field name)])))");
      assertAst("x = f'a' f'\\n{b}'\n", "(block (assign [x] (fstring ['a\\n' (field b)])))");
      assertAst("x = f'a' 'b'\n", "(block (assign [x] 'ab'))");  // no replacement field: a literal
      assertAst("x = f'' ''\n", "(block (assign [x] ''))");
    }

    @Test
    public void fStringConversions() {
      assertAst("x = f'{v!s}'\n", "(block (assign [x] (fstring [(field v !s)])))");
      assertAst("x = f'{v!r}'\n", "(block (assign [x] (fstring [(field v !r)])))");
      assertAst("x = f'{v!a}'\n", "(block (assign [x] (fstring [(field v !a)])))");
      assertAst("x = f'{v!s:>5}'\n", "(block (assign [x] (fstring [(field v !s (: ['>5']))])))");
    }

    @Test
    public void fStringFormatSpecifications() {
      assertAst("x = f'{v:>10}'\n", "(block (assign [x] (fstring [(field v (: ['>10']))])))");
      assertAst("x = f'{v:}'\n", "(block (assign [x] (fstring [(field v (: []))])))");  // explicit empty spec
      assertAst("x = f'{v}'\n", "(block (assign [x] (fstring [(field v)])))");  // absent spec
      assertAst("x = f'{v:>{w}}'\n", "(block (assign [x] (fstring [(field v (: ['>' (field w)]))])))");
      assertAst("x = f'{v:{w}.{p}f}'\n",
          "(block (assign [x] (fstring [(field v (: [(field w) '.' (field p) 'f']))])))");
      assertAst("x = f'{v:{w:>{p}}}'\n",
          "(block (assign [x] (fstring [(field v (: [(field w (: ['>' (field p)]))]))])))");
    }

    @Test
    public void fStringDebugFields() {
      assertAst("x = f'{v=}'\n", "(block (assign [x] (fstring [(field 'v=' v !r)])))");
      assertAst("s = \"😀\"\nf'{v=}'\n",
          "(block (assign [s] '😀') (expr (fstring [(field 'v=' v !r)])))");
      assertAst("x = f'😀{v =  }'\n", "(block (assign [x] (fstring ['😀' (field 'v =  ' v !r)])))");
      assertAst("x = f'{ v = }'\n", "(block (assign [x] (fstring [(field ' v = ' v !r)])))");
      assertAst("x = f'{v =  }'\n", "(block (assign [x] (fstring [(field 'v =  ' v !r)])))");
      assertAst("x = f'{v=!r}'\n", "(block (assign [x] (fstring [(field 'v=' v !r)])))");
      assertAst("x = f'{v=!s}'\n", "(block (assign [x] (fstring [(field 'v=' v !s)])))");
      assertAst("x = f'{v=!a}'\n", "(block (assign [x] (fstring [(field 'v=' v !a)])))");
      assertAst("x = f'{v=:}'\n", "(block (assign [x] (fstring [(field 'v=' v (: []))])))");
      assertAst("x = f'{v=:>8}'\n", "(block (assign [x] (fstring [(field 'v=' v (: ['>8']))])))");
      assertAst("x = f'{v + 1=}'\n", "(block (assign [x] (fstring [(field 'v + 1=' (+ v 1) !r)])))");
      assertAst("x = f'{d[\"k\"]=}'\n",
          "(block (assign [x] (fstring [(field 'd[\"k\"]=' (subscript d 'k') !r)])))");
      assertAst("x = f'{ (v) = }'\n", "(block (assign [x] (fstring [(field ' (v) = ' v !r)])))");
    }

    @Test
    public void fStringPositions() {
      assertAstAt("x = f'a{b}c'\n",
          "(block@1:0 (assign@1:0 [x@1:0] (fstring@1:4 ['a' (field@1:7 b@1:8) 'c'])))");
      assertAstAt("x = f'{v=}'\n",
          "(block@1:0 (assign@1:0 [x@1:0] (fstring@1:4 [(field@1:6 'v=' v@1:7 !r)])))");
    }

    @Test
    public void fStringSyntaxErrors() {
      assertSyntaxError("x = f'{v!q}'\n");  // invalid conversion character
      assertSyntaxError("x = f'{v!}'\n");
      assertSyntaxError("x = f'{v'\n");
      assertSyntaxError("x = 'a' t'{w}'\n");  // t-strings can not be concatenated
    }

    @Test
    public void fStringDynamicArgumentLimit() {
      var accepted = "x = f\"" + IntStream.rangeClosed(1, MAX_CONCAT_DYNAMIC_ARGUMENTS)
          .mapToObj(i -> "{" + i + "}")
          .collect(joining()) + "\"\n";
      assertAst(accepted, "(block (assign [x] (fstring [" +
          IntStream.rangeClosed(1, MAX_CONCAT_DYNAMIC_ARGUMENTS)
              .mapToObj(i -> "(field " + i + ")")
              .collect(joining(" ")) + "])))");
    }

    @Test
    public void fStringNestedSpecificationDynamicArgumentLimit() {
      // the limit is per concatenation call site: a nested specification has its own budget
      var accepted = "x = f\"{'a':" + IntStream.rangeClosed(1, MAX_CONCAT_DYNAMIC_ARGUMENTS)
          .mapToObj(i -> "{" + i + "}")
          .collect(joining()) + "}\"\n";
      assertAst(accepted, "(block (assign [x] (fstring [(field 'a' (: [" +
          IntStream.rangeClosed(1, MAX_CONCAT_DYNAMIC_ARGUMENTS)
              .mapToObj(i -> "(field " + i + ")")
              .collect(joining(" ")) + "]))])))");
    }

    @Test
    public void fStringUtf8ConstantLimit() {
      // the recipe is encoded in modified UTF-8: 'a' is 1 byte, 'é' 2 bytes, '\u0800' 3 bytes
      var accepted = "x = f\"" + "a".repeat(MAX_UTF8_CONSTANT - 1) + "{1}\"\n";
      ASTBuilder.createScript(accepted);
      var accepted2 = "x = f\"" + "é".repeat((MAX_UTF8_CONSTANT - 1) / 2) + "{1}\"\n";
      ASTBuilder.createScript(accepted2);
      var accepted3 = "x = f\"" + "\u0800".repeat((MAX_UTF8_CONSTANT - 2) / 3) + "{1}\"\n";
      ASTBuilder.createScript(accepted3);
    }

    @Test
    public void fStringNestedSpecificationUtf8ConstantLimit() {
      // an oversized nested specification is rejected as its own concatenation
      var accepted = "x = f\"{1:" + "a".repeat(MAX_UTF8_CONSTANT - 1) + "{1}}\"\n";
      ASTBuilder.createScript(accepted);
    }
  }

  @Nested
  public final class WithStatements {
    @Test
    public void singleItemWithoutTarget() {
      assertAst("with open('f'):\n    pass\n",
          "(block (with (item (call open 'f')) (block)))");
    }

    @Test
    public void singleItemWithTarget() {
      assertAst("with open('f') as f:\n    pass\n",
          "(block (with (item (call open 'f') as f) (block)))");
    }

    @Test
    public void severalItemsInSourceOrder() {
      assertAst("with a, b as x, c:\n    pass\n",
          "(block (with (item a) (item b as x) (item c) (block)))");
    }

    @Test
    public void parenthesizedItems() {
      // the parenthesized form is a list of context managers, not one tuple expression
      assertAst("with (a, b as x):\n    pass\n",
          "(block (with (item a) (item b as x) (block)))");
    }

    @Test
    public void parenthesizedSingleItem() {
      assertAst("with (a):\n    pass\n", "(block (with (item a) (block)))");
    }

    @Test
    public void targetIsAnyStarTarget() {
      assertAst("with open('f') as (header, *rest):\n    pass\n",
          "(block (with (item (call open 'f') as (tuple header (star rest))) (block)))");
      assertAst("with m as a.b[c]:\n    pass\n",
          "(block (with (item m as (subscript (attribute a b) c)) (block)))");
    }

    @Test
    public void suiteBody() {
      assertAst("""
          with m as x:
              a = x
              print(x)
          """, """
          (block (with (item m as x) (block (assign [a] x) (expr (call print x)))))""");
    }

    @Test
    public void nestedWith() {
      assertAst("""
          with a:
              with b as x:
                  pass
          """, "(block (with (item a) (block (with (item b as x) (block)))))");
    }

    @Test
    public void insideAFunction() {
      assertAst("""
          def f():
              with open('f') as file:
                  return file.read()
          """, """
          (block (def f [] rest=- kwrest=- (block (with (item (call open 'f') as file) (block (return (method file read)))))))""");
    }

    @Test
    public void asyncWithIsRejected() {
      assertUnsupported("async with m:\n    pass\n", "async with", 1, 0);
    }

    @Test
    public void withPositions() {
      assertAstAt("with open('f') as f:\n    pass\n",
          "(block@1:0 (with@1:0 (item@1:5 (call@1:5 open@1:5 'f'@1:10) as f@1:18) (block@2:4)))");
    }
  }

  @Nested
  public final class ExceptionStmt {
    private static void assertAst(String expected, Script script) {
      assertEquals(expected, ASTPrinter.print(script, false));
    }

    private static void assertUnsupported(String source, String construct, int line, int column) {
      var e = assertThrows(UnsupportedSyntaxException.class, () -> ASTBuilder.createScript(source), source);
      assertEquals(construct, e.construct(), source);
      assertEquals(line, e.line(), source);
      assertEquals(column, e.column(), source);
    }

    private static void assertSyntaxError(String source) {
      assertThrows(SyntaxErrorException.class, () -> ASTBuilder.createScript(source), source);
    }

    // ------------------------------------------------------------------ construction helpers

    private static Block block(int line, int column, Stmt... stmts) {
      return new Block(List.of(stmts), line, column);
    }

    private static Script script(Stmt... stmts) {
      return new Script(block(1, 1, stmts), false, false, false, false, false, -1, -1);
    }

    private static Expr.Name name(String id) {
      return new Expr.Name(id, 1, 1);
    }

    private static Expr.Literal str(String value) {
      return new Expr.Literal(value, 1, 1);
    }

    private static Expr.Call call(String func, Expr... args) {
      return new Expr.Call(name(func), new Expr.CallArguments(List.of(args), List.of()), 1, 1);
    }

    private static Stmt.ExprStmt exprStmt(Expr expr) {
      return new Stmt.ExprStmt(expr, 1, 1);
    }

    private static Stmt.ExceptHandler handler(List<Expr.Name> exceptionNames, String alias, Block body) {
      return new Stmt.ExceptHandler(exceptionNames, Optional.ofNullable(alias), body, 1, 1);
    }

    private static Stmt.Try tryStmt(Block body, List<Stmt.ExceptHandler> handlers,
                                    Block orElse, Block finallyBody) {
      return new Stmt.Try(body, handlers, Optional.ofNullable(orElse), Optional.ofNullable(finallyBody), 1, 1);
    }

    // ------------------------------------------------------------------ raise

    @Test
    public void raiseOfACall() {
      assertAst("(block (raise (call ValueError 'invalid value')))",
          script(new Stmt.Raise(call("ValueError", str("invalid value")), 1, 1)));
    }

    @Test
    public void raiseOfAVariable() {
      assertAst("(block (raise error))", script(new Stmt.Raise(name("error"), 1, 1)));
    }

    @Test
    public void raiseRequiresAnExceptionExpression() {
      assertThrows(NullPointerException.class, () -> new Stmt.Raise(null, 1, 1));
    }

    // ------------------------------------------------------------------ handlers

    @Test
    public void simpleExcept() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError] (block (expr (call handle))))))",
          script(tryStmt(
              block(1, 1, exprStmt(call("operation"))),
              List.of(handler(List.of(new Expr.Name("ValueError", 1, 1)), null, block(1, 1, exprStmt(call("handle"))))),
              null, null)));
    }

    @Test
    public void multipleHandlers() {
      assertAst("""
        (block (try (block (expr (call operation))) (except [ValueError] (block (expr (call handle_value)))) \
        (except [TypeError] (block (expr (call handle_type))))))""",
          script(tryStmt(
              block(1, 1, exprStmt(call("operation"))),
              List.of(
                  handler(List.of(new Expr.Name("ValueError", 1, 1)), null, block(1, 1, exprStmt(call("handle_value")))),
                  handler(List.of(new Expr.Name("TypeError", 1, 1)), null, block(1, 1, exprStmt(call("handle_type"))))),
              null, null)));
    }

    @Test
    public void exceptionTuple() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError TypeError] (block (expr (call handle))))))",
          script(tryStmt(
              block(1, 1, exprStmt(call("operation"))),
              List.of(handler(List.of(new Expr.Name("ValueError", 1, 1), new Expr.Name("TypeError", 1, 1)), null,
                  block(1, 1, exprStmt(call("handle"))))),
              null, null)));
    }

    @Test
    public void exceptionAlias() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError] as error (block (expr error)))))",
          script(tryStmt(
              block(1, 1, exprStmt(call("operation"))),
              List.of(handler(List.of(new Expr.Name("ValueError", 1, 1)), "error",
                  block(1, 1, exprStmt(name("error"))))),
              null, null)));
    }

    @Test
    public void bareExcept() {
      assertAst("(block (try (block (expr (call operation))) (except [] (block (expr (call handle))))))",
          script(tryStmt(
              block(1, 1, exprStmt(call("operation"))),
              List.of(handler(List.of(), null, block(1, 1, exprStmt(call("handle"))))),
              null, null)));
    }

    @Test
    public void exceptHandlerRequiresAllComponents() {
      assertThrows(NullPointerException.class,
          () -> new Stmt.ExceptHandler(null, Optional.empty(), block(1, 1), 1, 1));
      assertThrows(NullPointerException.class,
          () -> new Stmt.ExceptHandler(List.of(new Expr.Name("ValueError", 1, 1)), null, block(1, 1), 1, 1));
      assertThrows(NullPointerException.class,
          () -> new Stmt.ExceptHandler(List.of(new Expr.Name("ValueError", 1, 1)), Optional.empty(), null, 1, 1));
    }

    @Test
    public void exceptHandlerCopiesTheExceptionTypes() {
      var types = new ArrayList<Expr.Name>();
      types.add(new Expr.Name("ValueError", 1, 1));
      var handler = new Stmt.ExceptHandler(types, Optional.empty(), block(1, 1), 1, 1);
      types.add(new Expr.Name("TypeError", 1, 1));
      assertEquals(List.of(new Expr.Name("ValueError", 1, 1)), handler.names());
    }

    // ------------------------------------------------------------------ else / finally

    @Test
    public void tryWithElse() {
      var body = block(1, 1, exprStmt(call("operation")));
      var handlers = List.of(handler(List.of(new Expr.Name("ValueError", 1, 1)), null, block(1, 1, exprStmt(call("handle")))));
      var orElse = block(1, 1, exprStmt(call("success")));
      assertAst("""
        (block (try (block (expr (call operation))) (except [ValueError] (block (expr (call handle)))) \
        (else (block (expr (call success))))))""",
          script(tryStmt(body, handlers, orElse, null)));
    }

    @Test
    public void tryWithFinally() {
      var body = block(1, 1, exprStmt(call("operation")));
      var finallyBody = block(1, 1, exprStmt(call("cleanup")));
      assertAst("(block (try (block (expr (call operation))) (finally (block (expr (call cleanup))))))",
          script(tryStmt(body, List.of(), null, finallyBody)));
    }

    @Test
    public void tryWithHandlersElseAndFinally() {
      var body = block(1, 1, exprStmt(call("operation")));
      var handlers = List.of(handler(List.of(new Expr.Name("ValueError", 1, 1)), "error",
          block(1, 1, exprStmt(call("handle")))));
      var orElse = block(1, 1, exprStmt(call("success")));
      var finallyBody = block(1, 1, exprStmt(call("cleanup")));
      assertAst("""
        (block (try (block (expr (call operation))) (except [ValueError] as error (block (expr (call handle)))) \
        (else (block (expr (call success)))) (finally (block (expr (call cleanup))))))""",
          script(tryStmt(body, handlers, orElse, finallyBody)));
    }

    @Test
    public void tryRequiresAllComponents() {
      var body = block(1, 1);
      var handlers = List.of(handler(List.of(new Expr.Name("ValueError", 1, 1)), null, block(1, 1)));
      assertThrows(NullPointerException.class,
          () -> new Stmt.Try(null, handlers, Optional.empty(), Optional.empty(), 1, 1));
      assertThrows(NullPointerException.class,
          () -> new Stmt.Try(body, null, Optional.empty(), Optional.empty(), 1, 1));
      assertThrows(NullPointerException.class,
          () -> new Stmt.Try(body, handlers, null, Optional.empty(), 1, 1));
      assertThrows(NullPointerException.class,
          () -> new Stmt.Try(body, handlers, Optional.empty(), null, 1, 1));
    }

    // ------------------------------------------------------------------ positions

    @Test
    public void positions() {
      var script = new Script(new Block(List.of(new Stmt.Try(
          block(2, 5, new Stmt.ExprStmt(call("operation"), 2, 5)),
          List.of(new Stmt.ExceptHandler(List.of(new Expr.Name("ValueError", 1, 1)), Optional.of("error"),
              block(4, 5, new Stmt.ExprStmt(name("error"), 4, 5)), 3, 1)),
          Optional.empty(),
          Optional.of(block(6, 5, new Stmt.ExprStmt(call("cleanup"), 6, 5))),
          1, 1)), 1, 1), false, false, false, false, false, -1, -1);
      assertEquals("""
        (block@1:1 (try@1:1 (block@2:5 (expr@2:5 (call@1:1 operation@1:1))) \
        (except@3:1 [ValueError] as error (block@4:5 (expr@4:5 error@1:1))) \
        (finally@6:5 (block@6:5 (expr@6:5 (call@1:1 cleanup@1:1))))))""",
          ASTPrinter.print(script, true));
    }

    // ------------------------------------------------------------------ ASTBuilder construction and rejection

    @Test
    public void raiseIsBuiltByTheBuilder() {
      assertAst("(block (raise (call ValueError 'invalid value')))",
          ASTBuilder.createScript("raise ValueError('invalid value')\n"));
      assertAst("(block (raise error))", ASTBuilder.createScript("raise error\n"));
    }

    @Test
    public void tryIsBuiltByTheBuilder() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError] (block (expr (call handle))))))",
          ASTBuilder.createScript("""
            try:
                operation()
            except ValueError:
                handle()
            """));
    }

    @Test
    public void exceptionTupleAndPython314List() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError TypeError] (block (expr (call handle))))))",
          ASTBuilder.createScript("""
            try:
                operation()
            except (ValueError, TypeError):
                handle()
            """));
      assertAst("(block (try (block (expr (call operation))) (except [ValueError TypeError] (block (expr (call handle))))))",
          ASTBuilder.createScript("""
            try:
                operation()
            except ValueError, TypeError:
                handle()
            """));
    }

    @Test
    public void parenthesizedSingleException() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError] (block (expr (call handle))))))",
          ASTBuilder.createScript("""
            try:
                operation()
            except (ValueError):
                handle()
            """));
    }

    @Test
    public void aliasIsBuiltByTheBuilder() {
      assertAst("(block (try (block (expr (call operation))) (except [ValueError] as error (block (expr (call print error))))))",
          ASTBuilder.createScript("""
            try:
                operation()
            except ValueError as error:
                print(error)
            """));
    }

    @Test
    public void bareExceptIsBuiltByTheBuilder() {
      assertAst("(block (try (block (expr (call operation))) (except [] (block (expr (call handle))))))",
          ASTBuilder.createScript("""
            try:
                operation()
            except:
                handle()
            """));
    }

    @Test
    public void elseAndFinallyAreBuiltByTheBuilder() {
      assertAst("""
        (block (try (block (expr (call operation))) (except [ValueError] as error (block (expr (call handle)))) \
        (else (block (expr (call success)))) (finally (block (expr (call cleanup))))))""",
          ASTBuilder.createScript("""
            try:
                operation()
            except ValueError as error:
                handle()
            else:
                success()
            finally:
                cleanup()
            """));
    }

    @Test
    public void bareRaiseIsRejected() {
      assertUnsupported("raise\n", "bare raise", 1, 0);
    }

    @Test
    public void raiseFromIsRejected() {
      assertUnsupported("raise error from cause\n", "exception chaining", 1, 12);
    }

    @Test
    public void exceptStarIsRejected() {
      assertUnsupported("""
        try:
            operation()
        except* ValueError:
            handle()
        """, "except*", 3, 0);
    }

    @Test
    public void dynamicExceptionExpressionIsRejected() {
      assertUnsupported("""
        try:
            operation()
        except ValueError('x'):
            handle()
        """, "dynamic exception expression", 3, 7);
      assertUnsupported("""
        try:
            operation()
        except (ValueError, TypeError, 42):
            handle()
        """, "dynamic exception expression", 3, 31);
      assertUnsupported("""
        try:
            operation()
        except ():
            handle()
        """, "empty exception tuple", 3, 7);
    }

    @Test
    public void bareExceptMustBeLast() {
      var e = assertThrows(SyntaxErrorException.class, () -> ASTBuilder.createScript("""
        try:
            operation()
        except:
            handle()
        except ValueError:
            handle()
        """));
      assertEquals(3, e.line());
      assertEquals(0, e.column());
    }

    @Test
    public void listAndAliasTogetherIsASyntaxError() {
      assertSyntaxError("""
        try:
            operation()
        except ValueError, TypeError as error:
            handle()
        """);
    }
  }

  // ---------------------------------------------------------------------------- assignment expressions

  @Nested
  public final class AssignmentExpressions {

    @Test
    public void walrusInParentheses() {
      assertAst("x = (n := 42)\n", "(block (assign [x] (:= n 42)))");
      assertAst("(y := 1)\n", "(block (expr (:= y 1)))");
    }

    @Test
    public void walrusPositionIsTheTargetName() {
      assertAstAt("x = (n := 42)\n", "(block@1:0 (assign@1:0 [x@1:0] (:=@1:5 n@1:5 42@1:10)))");
    }

    @Test
    public void walrusInIfAndWhileTests() {
      assertAst("if (n := f()) > 10:\n    x = n\n",
          "(block (if (compare (:= n (call f)) > 10) (block (assign [x] n)) (block)))");
      assertAst("while (line := read()):\n    x = line\n",
          "(block (while (:= line (call read)) (block (assign [x] line)) (block)))");
    }

    @Test
    public void walrusInConditionalExpression() {
      assertAst("x = (a := 1) if flag else (b := 2)\n",
          "(block (assign [x] (conditional flag (:= a 1) (:= b 2))))");
    }

    @Test
    public void walrusInShortCircuitOperands() {
      assertAst("x = flag and (n := 1)\n", "(block (assign [x] (and flag (:= n 1))))");
      assertAst("x = flag or (n := 1)\n", "(block (assign [x] (or flag (:= n 1))))");
    }

    @Test
    public void walrusInCallArgument() {
      assertAst("f(n := 3)\n", "(block (expr (call f (:= n 3))))");
    }

    @Test
    public void walrusInTupleAndListDisplays() {
      assertAst("pair = (a := 1, b := 2)\n", "(block (assign [pair] (tuple (:= a 1) (:= b 2))))");
      assertAst("xs = [a := 1]\n", "(block (assign [xs] (list (:= a 1))))");
    }

    @Test
    public void walrusInSubscriptIndex() {
      assertAst("a = xs[n := 1]\n", "(block (assign [a] (subscript xs (:= n 1))))");
    }

    @Test
    public void nestedWalrus() {
      assertAst("x = (a := (b := 5))\n", "(block (assign [x] (:= a (:= b 5))))");
    }

    @Test
    public void walrusInFStringReplacementField() {
      assertAst("s = f'{(x := 5)}'\n", "(block (assign [s] (fstring [(field (:= x 5))])))");
    }

    @Test
    public void bareWalrusStatementIsASyntaxError() {
      assertSyntaxError("n := 1\n");
    }
  }

  @Nested
  public final class WalrusFlags {

    private static Stmt.FunctionDef functionDef(Script script, String name) {
      for (var stmt : script.body().stmts()) {
        if (stmt instanceof Stmt.FunctionDef def && def.name().equals(name)) {
          return def;
        }
      }
      throw new AssertionError("no function named '" + name + "'");
    }

    private static Stmt.FunctionDef nestedFunctionDef(Stmt.FunctionDef def) {
      return (Stmt.FunctionDef) def.body().stmts().getFirst();
    }

    @Test
    public void walrusInBodySetsTheFlag() {
      var script = ASTBuilder.createScript("""
          def f():
              x = (n := 42)
              return x
          """);
      assertTrue(functionDef(script, "f").hasNamedAssignment());
    }

    @Test
    public void noWalrusSetsNoFlag() {
      var script = ASTBuilder.createScript("""
          def f(a):
              return a + 1
          """);
      var scriptWithoutFunction = ASTBuilder.createScript("x = 1\n");
      assertFalse(functionDef(script, "f").hasNamedAssignment());
      assertFalse(scriptWithoutFunction.hasNamedAssignment());
    }

    @Test
    public void walrusInNestedBodyOnlyFlagsTheNestedFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              def g():
                  return (n := 42)
              return g
          """);
      assertFalse(functionDef(script, "f").hasNamedAssignment());
      assertTrue(nestedFunctionDef(functionDef(script, "f")).hasNamedAssignment());
    }

    @Test
    public void walrusInNestedParameterDefaultFlagsTheEnclosingFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              def g(a=(n := 42)):
                  return a
              return g
          """);
      assertTrue(functionDef(script, "f").hasNamedAssignment());
      assertFalse(nestedFunctionDef(functionDef(script, "f")).hasNamedAssignment());
    }

    @Test
    public void walrusInTopLevelParameterDefaultFlagsTheScript() {
      var script = ASTBuilder.createScript("""
          def f(a=(n := 42)):
              return a
          """);
      assertFalse(functionDef(script, "f").hasNamedAssignment());
      assertTrue(script.hasNamedAssignment());
    }

    @Test
    public void moduleLevelWalrusFlagsTheScript() {
      var script = ASTBuilder.createScript("""
          if (n := 42) > 10:
              x = n
          """);
      assertTrue(script.hasNamedAssignment());
    }

    @Test
    public void walrusAfterANestedFunctionFlagsTheEnclosingFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              def g():
                  return 1
              return (n := 42)
          """);
      assertTrue(functionDef(script, "f").hasNamedAssignment());
    }

    @Test
    public void walrusInFStringSetsTheFlag() {
      var script = ASTBuilder.createScript("""
          def f():
              return f'{(x := 5)}'
          """);
      assertTrue(functionDef(script, "f").hasNamedAssignment());
    }
  }

  @Nested
  public final class Lambdas {

    private static Stmt.FunctionDef functionDef(Script script, String name) {
      for (var stmt : script.body().stmts()) {
        if (stmt instanceof Stmt.FunctionDef def && def.name().equals(name)) {
          return def;
        }
      }
      throw new AssertionError("no function named '" + name + "'");
    }

    /// The first `Stmt.FunctionDef` found in the value of the first assignment, the lambda
    /// assigned to a module variable.
    private static Stmt.FunctionDef lambdaFunctionDef(Script script) {
      var assign = (Stmt.Assign) script.body().stmts().getFirst();
      return ((Expr.Lambda) assign.value()).function();
    }

    @Test
    public void zeroArgumentLambda() {
      assertAst("f = lambda: 1\n",
          "(block (assign [f] (lambda [] rest=- kwrest=- (block (return 1)))))");
    }

    @Test
    public void singleParameterLambda() {
      assertAst("f = lambda x: x\n",
          "(block (assign [f] (lambda [x] rest=- kwrest=- (block (return x)))))");
    }

    @Test
    public void multipleParametersLambda() {
      assertAst("f = lambda x, y: x + y\n",
          "(block (assign [f] (lambda [x y] rest=- kwrest=- (block (return (+ x y))))))");
    }

    @Test
    public void defaultParametersLambda() {
      assertAst("f = lambda x, y=10: x + y\n",
          "(block (assign [f] (lambda [x (default y 10)] rest=- kwrest=- (block (return (+ x y))))))");
    }

    @Test
    public void positionalOnlyParametersLambda() {
      assertAst("f = lambda x, /, y: x + y\n",
          "(block (assign [f] (lambda [x / y] rest=- kwrest=- (block (return (+ x y))))))");
      assertAst("f = lambda x, /: x\n",
          "(block (assign [f] (lambda [x /] rest=- kwrest=- (block (return x)))))");
    }

    @Test
    public void keywordOnlyParametersLambda() {
      assertAst("f = lambda *, k: k\n",
          "(block (assign [f] (lambda [* k] rest=- kwrest=- (block (return k)))))");
      assertAst("f = lambda x, *, k=2: x + k\n",
          "(block (assign [f] (lambda [x * (default k 2)] rest=- kwrest=- (block (return (+ x k))))))");
    }

    @Test
    public void restAndKeywordRestParametersLambda() {
      assertAst("f = lambda *args, **kwargs: args\n",
          "(block (assign [f] (lambda [] rest=args kwrest=kwargs (block (return args)))))");
      assertAst("f = lambda x, *rest, k=1: x + k\n",
          "(block (assign [f] (lambda [x * (default k 1)] rest=rest kwrest=- (block (return (+ x k))))))");
    }

    @Test
    public void lambdaBodyIsASyntheticFunctionDefNamedDollarLambda() {
      var script = ASTBuilder.createScript("f = lambda x: x + 1\n");
      var def = lambdaFunctionDef(script);
      assertEquals("$lambda", def.name());
      assertEquals(1, def.body().stmts().size());
      assertAst("f = lambda x: x + 1\n",
          "(block (assign [f] (lambda [x] rest=- kwrest=- (block (return (+ x 1))))))");
    }

    @Test
    public void nestedLambda() {
      assertAst("f = lambda x: lambda y: x + y\n",
          "(block (assign [f] (lambda [x] rest=- kwrest=- (block (return (lambda [y] rest=- kwrest=- (block (return (+ x y)))))))))");
    }

    @Test
    public void lambdaInsideAConditionalExpression() {
      assertAst("f = lambda x: 1 if x else 2\n",
          "(block (assign [f] (lambda [x] rest=- kwrest=- (block (return (conditional x 1 2))))))");
      assertAst("f = (lambda: 1) if flag else (lambda: 2)\n",
          "(block (assign [f] (conditional flag (lambda [] rest=- kwrest=- (block (return 1))) (lambda [] rest=- kwrest=- (block (return 2))))))");
    }

    @Test
    public void lambdaInsideAnotherLambdaDefaultExpression() {
      assertAst("f = lambda f=lambda: 1: f()\n",
          "(block (assign [f] (lambda [(default f (lambda [] rest=- kwrest=- (block (return 1))))] "
              + "rest=- kwrest=- (block (return (call f))))))");
    }

    @Test
    public void lambdaAsCallArgumentAndInDisplay() {
      assertAst("apply(lambda x: x, [lambda: 1])\n",
          "(block (expr (call apply (lambda [x] rest=- kwrest=- (block (return x))) (list (lambda [] rest=- kwrest=- (block (return 1)))))))");
    }

    @Test
    public void duplicateLambdaParameter() {
      assertSyntaxError("f = lambda a, a: a\n", 1, 14);
    }

    @Test
    public void lambdaInsideComprehensionIsAcceptedByTheParser() {
      // the rejection of a capture of an iteration variable moved to the scope analysis
      ASTBuilder.createScript("v = [lambda y: x for x in xs]\n");
      ASTBuilder.createScript("v = [x for x in (lambda: 1)]\n");
      ASTBuilder.createScript("v = [x for x in xs if (lambda: 1)]\n");
      ASTBuilder.createScript("d = {k: (lambda: 1) for k in ks}\n");
      ASTBuilder.createScript("v = {(lambda: 1) for x in xs}\n");
    }

    @Test
    public void lambdaAtModuleLevelFlagsTheScript() {
      assertTrue(ASTBuilder.createScript("f = lambda: 1\n").hasLambda());
      assertFalse(ASTBuilder.createScript("x = 1\n").hasLambda());
    }

    @Test
    public void lambdaInFunctionBodyFlagsTheFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              return lambda: 1
          """);
      assertTrue(functionDef(script, "f").hasLambda());
      assertFalse(script.hasLambda());
    }

    @Test
    public void lambdaInNestedBodyOnlyFlagsTheNestedFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              def g():
                  return lambda: 1
              return g
          """);
      assertFalse(functionDef(script, "f").hasLambda());
      assertTrue(nestedFunctionDefHelper(functionDef(script, "f")).hasLambda());
    }

    @Test
    public void lambdaInNestedParameterDefaultFlagsTheEnclosingFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              def g(a=lambda: 1):
                  return a
              return g
          """);
      assertTrue(functionDef(script, "f").hasLambda());
      assertFalse(nestedFunctionDefHelper(functionDef(script, "f")).hasLambda());
    }

    @Test
    public void lambdaInTopLevelParameterDefaultFlagsTheScript() {
      var script = ASTBuilder.createScript("""
          def f(a=lambda: 1):
              return a
          """);
      assertFalse(functionDef(script, "f").hasLambda());
      assertTrue(script.hasLambda());
    }

    @Test
    public void walrusInLambdaBodyFlagsTheLambdaNotTheScript() {
      var script = ASTBuilder.createScript("f = lambda x: (y := x)\n");
      var def = lambdaFunctionDef(script);
      assertTrue(def.hasNamedAssignment());
      assertFalse(script.hasNamedAssignment());
    }

    @Test
    public void walrusInLambdaDefaultFlagsTheScript() {
      var script = ASTBuilder.createScript("f = lambda a=(w := 1): a\n");
      var def = lambdaFunctionDef(script);
      assertFalse(def.hasNamedAssignment());
      assertTrue(script.hasNamedAssignment());
    }

    @Test
    public void lambdaInLoopDoesNotResetTheLoopContext() {
      // the default expression is evaluated in the enclosing scope, the body of the lambda
      // can not contain a break/continue, only the enclosing loop context matters
      assertAst("while a:\n    f = lambda: a\n    break\n",
          "(block (while a (block (assign [f] (lambda [] rest=- kwrest=- (block (return a)))) (break)) (block)))");
    }

    private static Stmt.FunctionDef nestedFunctionDefHelper(Stmt.FunctionDef def) {
      return (Stmt.FunctionDef) def.body().stmts().getFirst();
    }
  }


  @Nested
  public final class Comprehensions {

    @Test
    public void comprehensionsHaveFirstClassAstNodes() {
      var script = ASTBuilder.createScript("""
          list = [x * 2 for x in values if x > 0]
          set = {x for x in values}
          dict = {x: x * 2 for x in values}
          """);
      var statements = script.body().stmts();
      var list = (Expr.Comprehension) ((Stmt.Assign) statements.get(0)).value();
      var set = (Expr.Comprehension) ((Stmt.Assign) statements.get(1)).value();
      var dict = (Expr.Comprehension) ((Stmt.Assign) statements.get(2)).value();

      assertEquals(Expr.Comprehension.Kind.LIST, list.kind());
      assertEquals(1, list.clauses().size());
      assertEquals(1, list.clauses().getFirst().filters().size());
      assertEquals("x", ((Target.NameTarget) list.clauses().getFirst().target()).id());
      assertEquals(Expr.Comprehension.Kind.SET, set.kind());
      assertTrue(set.key().isEmpty());
      assertEquals(Expr.Comprehension.Kind.DICT, dict.kind());
      assertTrue(dict.key().isPresent());
    }

    @Test
    public void listComprehension() {
      assertAst("v = [x for x in values]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x values (block (collect LIST $comp$0$acc $comp$0$x)) (block))) $comp$0$acc)))");
    }

    @Test
    public void listComprehensionWithFilter() {
      assertAst("v = [x * 2 for x in values if x > 0]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x values (block (if (compare $comp$0$x > 0) (block (collect LIST $comp$0$acc (* $comp$0$x 2))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void twoClauses() {
      assertAst("v = [x + y for x in xs for y in ys]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x $comp$0$y] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x xs (block (for $comp$0$y ys (block (collect LIST $comp$0$acc (+ $comp$0$x $comp$0$y))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void twoFiltersInOneClause() {
      assertAst("v = [x for x in xs if x > 0 if x < 10]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x xs (block (if (compare $comp$0$x > 0) (block (if (compare $comp$0$x < 10) "
              + "(block (collect LIST $comp$0$acc $comp$0$x)) (block))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void filterBetweenClauses() {
      assertAst("v = [x + y for x in xs if x > 0 for y in ys if y < 10]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x $comp$0$y] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x xs (block (if (compare $comp$0$x > 0) (block (for $comp$0$y ys (block "
              + "(if (compare $comp$0$y < 10) (block (collect LIST $comp$0$acc (+ $comp$0$x $comp$0$y))) (block))) (block))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void setComprehension() {
      assertAst("v = {x for x in values}\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (set)) "
              + "(for $comp$0$x values (block (collect SET $comp$0$acc $comp$0$x)) (block))) $comp$0$acc)))");
    }

    @Test
    public void dictComprehension() {
      assertAst("d = {x: x * x for x in values if x > 0}\n",
          "(block (assign [d] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (dict)) "
              + "(for $comp$0$x values (block (if (compare $comp$0$x > 0) "
              + "(block (collect DICT $comp$0$acc $comp$0$x (* $comp$0$x $comp$0$x))) (block))) (block))) "
              + "$comp$0$acc)))");
      assertAst("d = {x: y for x in xs for y in ys if y > 0}\n",
          "(block (assign [d] (blockexpr [$comp$0$acc $comp$0$x $comp$0$y] (block (assign [$comp$0$acc] (dict)) "
              + "(for $comp$0$x xs (block (for $comp$0$y ys (block (if (compare $comp$0$y > 0) "
              + "(block (collect DICT $comp$0$acc $comp$0$x $comp$0$y)) (block))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void firstIterableIsNotRenamed() {
      // the first iterable is evaluated in the containing scope, so its own target is not visible
      assertAst("v = [x for x in x]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x x (block (collect LIST $comp$0$acc $comp$0$x)) (block))) $comp$0$acc)))");
    }

    @Test
    public void laterIterableSeesEarlierTarget() {
      assertAst("v = [y for x in xs for y in x]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x $comp$0$y] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x xs (block (for $comp$0$y $comp$0$x (block (collect LIST $comp$0$acc $comp$0$y)) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void duplicateTargetNamesAcrossClauses() {
      // the second `x` simply replaces the mapping of the first, no special case needed
      assertAst("v = [x * 2 for x in xs for x in x]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x xs (block (for $comp$0$x $comp$0$x (block (collect LIST $comp$0$acc (* $comp$0$x 2))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void tupleAndStarredTargets() {
      assertAst("v = [first for first, *rest in pairs]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$first $comp$0$rest] (block (assign [$comp$0$acc] (list)) "
              + "(for (tuple $comp$0$first (star $comp$0$rest)) pairs (block (collect LIST $comp$0$acc $comp$0$first)) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void subscriptTarget() {
      // the subscript sub-expression is parsed with the renaming active, so `a` is the iteration variable
      assertAst("v = [a[i] for a in xs]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$a] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$a xs (block (collect LIST $comp$0$acc (subscript $comp$0$a i))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void nestedComprehension() {
      assertAst("m = [[y for y in row] for row in matrix]\n",
          "(block (assign [m] (blockexpr [$comp$0$acc $comp$0$row] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$row matrix (block (collect LIST $comp$0$acc (blockexpr [$comp$1$acc $comp$1$y] "
              + "(block (assign [$comp$1$acc] (list)) (for $comp$1$y $comp$0$row (block (collect LIST $comp$1$acc $comp$1$y)) (block))) "
              + "$comp$1$acc))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void nestedComprehensionShadowingAnOuterVariable() {
      // the inner comprehension is the first iterable of the outer one, so its `x` is its own
      assertAst("v = [x for x in [x for x in xs]]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x (blockexpr [$comp$1$acc $comp$1$x] (block (assign [$comp$1$acc] (list)) "
              + "(for $comp$1$x xs (block (collect LIST $comp$1$acc $comp$1$x)) (block))) $comp$1$acc) "
              + "(block (collect LIST $comp$0$acc $comp$0$x)) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void walrusInElementKeepsItsSourceName() {
      assertAst("v = [(last := x) for x in values]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x values (block (collect LIST $comp$0$acc (:= last $comp$0$x))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void walrusInFilterBindsInTheContainingScope() {
      assertAst("v = [x for x in xs if (z := 1) for y in ys]\n",
          "(block (assign [v] (blockexpr [$comp$0$acc $comp$0$x $comp$0$y] (block (assign [$comp$0$acc] (list)) "
              + "(for $comp$0$x xs (block (if (:= z 1) (block (for $comp$0$y ys "
              + "(block (collect LIST $comp$0$acc $comp$0$x)) (block))) (block))) (block))) "
              + "$comp$0$acc)))");
    }

    @Test
    public void walrusInComprehensionSetsTheFlag() {
      assertTrue(ASTBuilder.createScript("v = [(last := x) for x in values]\n").hasNamedAssignment());
      var script = ASTBuilder.createScript("""
          def f(values):
              return [(last := x) for x in values]
          """);
      var def = (Stmt.FunctionDef) script.body().stmts().getFirst();
      assertTrue(def.hasNamedAssignment());
    }

    @Test
    public void comprehensionPositions() {
      assertAstAt("v = [x * 2 for x in values if x > 0]\n",
          "(block@1:0 (assign@1:0 [v@1:0] (blockexpr@1:4 [$comp$0$acc $comp$0$x] (block@1:4 "
              + "(assign@1:4 [$comp$0$acc@1:4] (list@1:4)) (for@1:11 $comp$0$x@1:15 values@1:20 (block@1:11 "
              + "(if@1:30 (compare@1:30 $comp$0$x@1:30 > 0@1:34) (block@1:30 (collect@1:5 LIST $comp$0$acc@1:5 "
              + "(*@1:5 $comp$0$x@1:5 2@1:9))) (block@1:30))) (block@1:11))) $comp$0$acc@1:4)))");
    }


    @Test
    public void walrusInAnIterableIsASyntaxError() {
      assertSyntaxError("v = [x for x in (w := xs)]\n", 1, 17);
      // also inside a comprehension nested in an iterable
      assertSyntaxError("v = [x for x in [[y := 2]]]\n", 1, 18);
    }

    @Test
    public void walrusRebindingAnIterationVariableIsASyntaxError() {
      assertSyntaxError("v = [x := 1 for x in xs]\n", 1, 5);
      assertSyntaxError("v = [x for x in xs if (x := 1)]\n", 1, 23);
      // a later-clause rebinding is reported at the clause's iteration variable, as CPython does
      assertSyntaxError("[i for i in range(5) if (j := 0) for j in range(5)]\n", 1, 37);
      assertSyntaxError("[i for i in range(5) if (j := 0) for j, k in [(0, 1)]]\n", 1, 37);
      assertSyntaxError("[i for i in range(5) if (k := 0) for j, k in [(0, 1)]]\n", 1, 40);
      assertSyntaxError("[i for i in range(5) if (j := 0) for *j, k in [(0, 1)]]\n", 1, 38);
    }

    @Test
    public void walrusRebindingAnEnclosingIterationVariableIsASyntaxError() {
      assertSyntaxError("v = [[x := 1 for y in z] for x in w]\n", 1, 6);
    }

    @Test
    public void walrusAndIterationVariableInDifferentComprehensionsIsAllowed() {
      // CPython: the inner-loop check is confined to the comprehension containing the walrus;
      // an iteration variable of another comprehension only shadows the walrus binding
      ASTBuilder.createScript("[i for i in xs if [(j := 0) for _ in ys] for j in zs]\n");
      ASTBuilder.createScript("[i for i in xs if [(j := 0) for _ in ys] for j, k in zs]\n");
      ASTBuilder.createScript("[i for i in xs if (j := 0) if [[y for j in zs]] ]\n");
    }
  }


  @Nested
  public final class LambdasInsideComprehensions {

    /// The element of the comprehension of the first assignment of the script.
    private static Expr comprehensionElement(String source) {
      var script = ASTBuilder.createScript(source);
      var comprehension = (Expr.Comprehension) ((Stmt.Assign) script.body().stmts().getFirst()).value();
      return comprehension.element();
    }

    private static Expr.Lambda lambdaElement(String source) {
      return (Expr.Lambda) comprehensionElement(source);
    }

    @Test
    public void lambdaInsideEachComprehensionKind() {
      assertEquals(Expr.Comprehension.Kind.LIST,
          ((Expr.Comprehension) ((Stmt.Assign) ASTBuilder.createScript(
              "functions = [lambda: x for x in xs]\n").body().stmts().getFirst()).value()).kind());
      assertEquals(Expr.Comprehension.Kind.SET,
          ((Expr.Comprehension) ((Stmt.Assign) ASTBuilder.createScript(
              "functions = {lambda: x for x in xs}\n").body().stmts().getFirst()).value()).kind());
      var dict = (Expr.Comprehension) ((Stmt.Assign) ASTBuilder.createScript(
          "functions = {lambda: x: lambda: x for x in xs}\n").body().stmts().getFirst()).value();
      assertEquals(Expr.Comprehension.Kind.DICT, dict.kind());
      assertInstanceOf(Expr.Lambda.class, dict.key().orElseThrow());
      assertInstanceOf(Expr.Lambda.class, dict.element());
    }

    @Test
    public void lambdaInsideAListComprehension() {
      var lambda = lambdaElement("functions = [lambda: x for x in xs]\n");
      assertEquals("$lambda", lambda.function().name());
      assertEquals(List.of(), lambda.function().parameters());
      var body = lambda.function().body().stmts();
      assertEquals(1, body.size());
      assertInstanceOf(Expr.Name.class, ((Stmt.Return) body.getFirst()).value());
    }

    @Test
    public void lambdaDefaultReadsTheIterationVariable() {
      var lambda = lambdaElement("functions = [lambda x=x: x for x in xs]\n");
      var parameters = lambda.function().parameters();
      assertEquals(1, parameters.size());
      assertEquals("x", parameters.getFirst().name());
      assertInstanceOf(Expr.Name.class, parameters.getFirst().defaultExpr().orElseThrow());
    }

    @Test
    public void nestedLambdaInsideADefaultExpression() {
      var lambda = lambdaElement("functions = [lambda f=lambda: x: f() for x in xs]\n");
      var defaultExpr = lambda.function().parameters().getFirst().defaultExpr().orElseThrow();
      assertInstanceOf(Expr.Lambda.class, defaultExpr);
    }

    @Test
    public void nestedLambdaInsideTheBody() {
      var lambda = lambdaElement("functions = [lambda x=x: lambda: x for x in xs]\n");
      var innerLambda = (Expr.Lambda) ((Stmt.Return) lambda.function().body().stmts().getFirst()).value();
      assertEquals("$lambda", innerLambda.function().name());
    }

    @Test
    public void comprehensionInsideALambdaBody() {
      var lambda = lambdaElement("functions = [lambda: [y for y in ys] for x in xs]\n");
      var innerComprehension = (Expr.Comprehension) ((Stmt.Return) lambda.function().body().stmts().getFirst()).value();
      assertEquals(Expr.Comprehension.Kind.LIST, innerComprehension.kind());
      assertEquals("y", ((Target.NameTarget) innerComprehension.clauses().getFirst().target()).id());
      assertEquals("ys", ((Expr.Name) innerComprehension.clauses().getFirst().iterable()).id());
    }

    @Test
    public void walrusInsideALambdaBody() {
      // the walrus belongs to the scope of the lambda, the comprehension rules do not apply
      var lambda = lambdaElement("functions = [lambda: (v := 1) for x in xs]\n");
      var value = ((Stmt.Return) lambda.function().body().stmts().getFirst()).value();
      assertInstanceOf(Expr.NamedAssignment.class, value);
      // the walrus flags the function of the lambda, not the script
      assertTrue(lambda.function().hasNamedAssignment());
      assertFalse(ASTBuilder.createScript("functions = [lambda: (v := 1) for x in xs]\n").hasNamedAssignment());
    }

    @Test
    public void walrusRebindingAnIterationVariableInsideALambdaBodyIsAllowed() {
      // the body of the lambda does not see the iteration variables of the enclosing comprehension,
      // the binding is a local of the lambda itself
      var lambda = lambdaElement("functions = [lambda: (x := 1) for x in xs]\n");
      var value = ((Stmt.Return) lambda.function().body().stmts().getFirst()).value();
      assertEquals("x", ((Expr.NamedAssignment) value).name());
    }

    @Test
    public void lambdaInsideAComprehensionFlagsTheScript() {
      var script = ASTBuilder.createScript("functions = [lambda: 1 for x in xs]\n");
      assertTrue(script.hasLambda());
      assertTrue(script.hasComprehension());
    }

    @Test
    public void aModuleLevelLambdaOutsideAComprehensionDoesNotFlagTheScript() {
      var script = ASTBuilder.createScript("f = lambda: 1\n");
      assertTrue(script.hasLambda());
      assertFalse(script.hasComprehension());
    }

    @Test
    public void aComprehensionLambdaInsideAFunctionBodyDoesNotFlagTheScript() {
      // that lambda is resolved lazily, when the function body is compiled
      var script = ASTBuilder.createScript("""
          def f():
              return [lambda: 1 for x in xs]
          """);
      assertFalse(script.hasLambda());
      assertFalse(script.hasComprehension());
    }

    @Test
    public void aComprehensionLambdaInsideAModuleLevelLambdaBodyDoesNotFlagTheScript() {
      // the comprehension lambda is resolved with the scope tree of the enclosing lambda
      var script = ASTBuilder.createScript("f = lambda: [lambda: 1 for x in xs]\n");
      assertTrue(script.hasLambda());
      assertFalse(script.hasComprehension());
    }

    @Test
    public void aComprehensionLambdaInADefaultExpressionOfATopLevelFunctionFlagsTheScript() {
      // the default expression is evaluated by the top-level statement itself
      var script = ASTBuilder.createScript("def f(callbacks=[lambda: 1 for x in xs]): return callbacks\n");
      assertTrue(script.hasComprehension());
    }

    @Test
    public void aLambdaInsideAComprehensionIterableFlagsTheScript() {
      var script = ASTBuilder.createScript("v = [x for x in (lambda: xs)()]\n");
      assertTrue(script.hasComprehension());
    }
  }

  @Nested
  public final class Yields {
    private static Stmt.FunctionDef functionNamed(Script script, String name) {
      for (var stmt : script.body().stmts()) {
        if (stmt instanceof Stmt.FunctionDef def && def.name().equals(name)) {
          return def;
        }
      }
      throw new AssertionError("no function named '" + name + "'");
    }

    @Test
    public void yieldWithValue() {
      assertAst("""
        def gen():
            yield 42
        """, """
        (block (def gen [] rest=- kwrest=- (block (yield 42))))""");
    }

    @Test
    public void bareYieldYieldsNone() {
      assertAst("""
        def gen():
            yield
        """, """
        (block (def gen [] rest=- kwrest=- (block (yield None))))""");
    }

    @Test
    public void multipleYieldsContinueTheControlFlow() {
      assertAst("""
        def gen():
            yield 1
            yield 2
        """, """
        (block (def gen [] rest=- kwrest=- (block (yield 1) (yield 2))))""");
    }

    @Test
    public void yieldOfATuple() {
      assertAst("""
        def gen():
            yield 1, 2
        """, """
        (block (def gen [] rest=- kwrest=- (block (yield (tuple 1 2)))))""");
    }

    @Test
    public void yieldPositions() {
      assertAstAt("""
        def gen():
            yield 42
        """, """
        (block@1:0 (def@1:0 gen [] rest=- kwrest=- (block@2:4 (yield@2:4 42@2:10))))""");
    }

    @Test
    public void yieldOutsideAFunctionIsASyntaxError() {
      assertSyntaxError("yield 1", 1, 0);
    }

    @Test
    public void yieldFromIsUnsupported() {
      assertUnsupported("""
        def gen():
            yield from xs
        """, "yield from", 2, 10);
    }

    @Test
    public void yieldExpressionInAssignment() {
      assertAst("""
        def gen():
            x = yield 42
        """, """
        (block (def gen [] rest=- kwrest=- (block (assign [x] (yield 42)))))""");
    }

    @Test
    public void yieldExpressionInParentheses() {
      assertAst("""
        def gen():
            x = (yield 42)
        """, """
        (block (def gen [] rest=- kwrest=- (block (assign [x] (yield 42)))))""");
    }

    @Test
    public void yieldExpressionInAnArithmeticExpression() {
      assertAst("""
        def gen():
            x = (yield 42) + 1
        """, """
        (block (def gen [] rest=- kwrest=- (block (assign [x] (+ (yield 42) 1)))))""");
    }

    @Test
    public void yieldExpressionAsACallArgument() {
      assertAst("""
        def gen():
            log((yield 42))
        """, """
        (block (def gen [] rest=- kwrest=- (block (expr (call log (yield 42))))))""");
    }

    @Test
    public void yieldExpressionAsAReturnValue() {
      assertAst("""
        def gen():
            return (yield 42)
        """, """
        (block (def gen [] rest=- kwrest=- (block (return (yield 42)))))""");
    }

    @Test
    public void yieldExpressionPositions() {
      assertAstAt("""
        def gen():
            x = (yield 42)
        """, """
        (block@1:0 (def@1:0 gen [] rest=- kwrest=- (block@2:4 (assign@2:4 [x@2:4] (yield@2:9 42@2:15)))))""");
    }

    @Test
    public void aYieldExpressionOutsideAFunctionIsASyntaxError() {
      assertSyntaxError("x = yield 42", 1, 4);
      assertSyntaxError("x = (yield 42)", 1, 5);
    }

    @Test
    public void aYieldExpressionFlagsTheFunction() {
      var script = ASTBuilder.createScript("""
        def gen():
            x = yield 1
        """);
      assertTrue(functionNamed(script, "gen").hasYield());
    }

    @Test
    public void aYieldExpressionInALambdaFlagsTheLambda() {
      var script = ASTBuilder.createScript("f = lambda: (yield 1)\n");
      var lambda = (Expr.Lambda) ((Stmt.Assign) script.body().stmts().getFirst()).value();
      assertTrue(lambda.function().hasYield());
      assertTrue(script.hasYield());
      assertEquals(1, script.firstYieldLine());
      assertEquals(13, script.firstYieldColumn());
    }

    @Test
    public void aScriptWithAYieldFlagsTheScript() {
      var script = ASTBuilder.createScript("""
        def gen():
            yield 1
        """);
      assertTrue(script.hasYield());
      assertEquals(2, script.firstYieldLine());
      assertEquals(4, script.firstYieldColumn());
    }

    @Test
    public void aScriptWithoutYieldDoesNotFlagTheScript() {
      var script = ASTBuilder.createScript("""
        def f():
            return 1
        """);
      assertFalse(script.hasYield());
      assertEquals(-1, script.firstYieldLine());
    }

    @Test
    public void theFirstYieldOfTheScriptWins() {
      var script = ASTBuilder.createScript("""
        def gen():
            yield 1
            def nested():
                yield 2
            yield 3
        """);
      assertEquals(2, script.firstYieldLine());
    }

    @Test
    public void aYieldInANestedFunctionFlagsTheNestedFunctionOnly() {
      var script = ASTBuilder.createScript("""
        def outer():
            def inner():
                yield 1
        """);
      var outer = functionNamed(script, "outer");
      var inner = (Stmt.FunctionDef) outer.body().stmts().getFirst();
      assertFalse(outer.hasYield());
      assertTrue(inner.hasYield());
    }

    @Test
    public void aGeneratorFunctionFlagsItself() {
      var script = ASTBuilder.createScript("""
        def gen():
            yield 1
        """);
      assertTrue(functionNamed(script, "gen").hasYield());
    }

    @Test
    public void aYieldInTheIterableOfTheFirstForClauseIsAllowed() {
      var script = ASTBuilder.createScript("""
        def gen():
            return [x for x in (yield source)]
        """);
      var comprehension = (Expr.Comprehension) ((Stmt.Return) functionNamed(script, "gen").body().stmts().getFirst()).value();
      assertInstanceOf(Expr.Yield.class, comprehension.clauses().getFirst().iterable());
    }

    @Test
    public void aYieldInTheIterableOfTheFirstForClauseOfANestedComprehensionIsAllowed() {
      var script = ASTBuilder.createScript("""
        def gen():
            return [x for x in [y for y in (yield source)]]
        """);
      var outer = (Expr.Comprehension) ((Stmt.Return) functionNamed(script, "gen").body().stmts().getFirst()).value();
      var inner = (Expr.Comprehension) outer.clauses().getFirst().iterable();
      assertInstanceOf(Expr.Yield.class, inner.clauses().getFirst().iterable());
    }

    @Test
    public void aYieldInsideALambdaInsideAComprehensionIsAllowed() {
      // the lambda body is a function scope, it does not inherit the comprehension restriction
      var script = ASTBuilder.createScript("""
        def gen():
            return [lambda: (yield x) for x in source]
        """);
      var comprehension = (Expr.Comprehension) ((Stmt.Return) functionNamed(script, "gen").body().stmts().getFirst()).value();
      var lambda = (Expr.Lambda) comprehension.element();
      assertTrue(lambda.function().hasYield());
    }

    @Test
    public void aYieldInTheIterableOfTheFirstForClauseOfASetOrDictComprehensionIsAllowed() {
      ASTBuilder.createScript("""
        def gen():
            return {x for x in (yield source)}
        """);
      ASTBuilder.createScript("""
        def gen():
            return {k: v for k, v in (yield source)}
        """);
    }

    @Test
    public void aYieldInAComprehensionElementIsASyntaxError() {
      assertSyntaxError("""
        def gen():
            return [(yield x) for x in source]
        """, 2, 13);
      // the rule applies to every comprehension kind, they share the same implementation
      assertSyntaxError("""
        def gen():
            return {(yield x) for x in source}
        """, 2, 13);
      assertSyntaxError("""
        def gen():
            return {(yield k): v for k, v in source}
        """, 2, 13);
      assertSyntaxError("""
        def gen():
            return {k: (yield v) for k, v in source}
        """, 2, 16);
    }

    @Test
    public void aYieldInAComprehensionFilterIsASyntaxError() {
      assertSyntaxError("""
        def gen():
            return [x for x in source if (yield x)]
        """, 2, 34);
    }

    @Test
    public void aYieldInALaterIterableIsASyntaxError() {
      assertSyntaxError("""
        def gen():
            return [(x, y) for x in source for y in (yield x)]
        """, 2, 45);
    }

    @Test
    public void aYieldInANestedComprehensionInsideTheElementIsASyntaxError() {
      // the enclosing comprehension has already entered its restricted scope,
      // so even the iterable of the first `for` clause of the nested one can not use `yield`
      assertSyntaxError("""
        def gen():
            return [[y for y in (yield source)] for x in source]
        """, 2, 25);
    }
  }
  @Nested
  public final class GeneratorExpressions {
    private static Expr.GeneratorExpr generatorExpr(Script script) {
      return (Expr.GeneratorExpr) ((Stmt.Assign) script.body().stmts().getFirst()).value();
    }

    private static Stmt.FunctionDef functionNamed(Script script, String name) {
      for (var stmt : script.body().stmts()) {
        if (stmt instanceof Stmt.FunctionDef def && def.name().equals(name)) {
          return def;
        }
      }
      throw new AssertionError("no function named '" + name + "'");
    }

    @Test
    public void generatorExpression() {
      assertAst("gen = (x * x for x in range(10))\n",
          "(block (assign [gen] (genexp (call range 10) [.0] rest=- kwrest=- "
              + "(block (for x .0 (block (yield (* x x))) (block))))))");
    }

    @Test
    public void generatorExpressionPositions() {
      assertAstAt("gen = (x * x for x in range(10))\n",
          "(block@1:0 (assign@1:0 [gen@1:0] (genexp@1:6 (call@1:22 range@1:22 10@1:28) [.0@1:6] rest=- kwrest=- "
              + "(block@1:13 (for@1:13 x@1:17 .0@1:13 (block@1:7 (yield@1:7 (*@1:7 x@1:7 x@1:11))) (block@1:13))))))");
    }

    @Test
    public void generatorExpressionWithFilters() {
      assertAst("gen = (x for x in values if x > 0 if x < 10)\n",
          "(block (assign [gen] (genexp values [.0] rest=- kwrest=- "
              + "(block (for x .0 (block "
              + "(if (compare x > 0) (block (if (compare x < 10) (block (yield x)) (block))) (block))) (block))))))");
    }

    @Test
    public void generatorExpressionWithTwoClauses() {
      assertAst("gen = (x + y for x in xs for y in ys)\n",
          "(block (assign [gen] (genexp xs [.0] rest=- kwrest=- "
              + "(block (for x .0 (block (for y ys (block (yield (+ x y))) (block))) (block))))))");
    }

    @Test
    public void generatorExpressionWithFilterBetweenClauses() {
      assertAst("gen = (x + y for x in xs if x > 0 for y in ys if y < 10)\n",
          "(block (assign [gen] (genexp xs [.0] rest=- kwrest=- "
              + "(block (for x .0 (block (if (compare x > 0) (block (for y ys (block "
              + "(if (compare y < 10) (block (yield (+ x y))) (block))) (block))) (block))) (block))))))");
    }

    @Test
    public void generatorExpressionWithAnUnpackingTarget() {
      assertAst("gen = ((a, b) for a, b in pairs)\n",
          "(block (assign [gen] (genexp pairs [.0] rest=- kwrest=- "
              + "(block (for (tuple a b) .0 (block (yield (tuple a b))) (block))))))");
    }

    @Test
    public void generatorExpressionAsTheSoleArgumentOfACall() {
      // the parentheses belong to the call, the generator expression is unparenthesized
      assertAst("total = sum(x * x for x in range(4))\n",
          "(block (assign [total] (call sum (genexp (call range 4) [.0] rest=- kwrest=- "
              + "(block (for x .0 (block (yield (* x x))) (block)))))))");
    }

    @Test
    public void nestedGeneratorExpression() {
      assertAst("gen = (y * 10 for y in (x + 1 for x in range(3)))\n",
          "(block (assign [gen] (genexp (genexp (call range 3) [.0] rest=- kwrest=- "
              + "(block (for x .0 (block (yield (+ x 1))) (block)))) [.0] rest=- kwrest=- "
              + "(block (for y .0 (block (yield (* y 10))) (block))))))");
    }

    @Test
    public void theSyntheticFunctionIsAGeneratorFunctionWithOneIteratorParameter() {
      var function = generatorExpr(ASTBuilder.createScript("gen = (x * x for x in range(10))\n")).function();
      assertEquals("$genexpr", function.name());
      assertTrue(function.hasYield());
      assertFalse(function.hasLambda());
      assertFalse(function.hasGeneratorExpr());
      assertFalse(function.hasNamedAssignment());
      assertFalse(function.hasGlobalDeclaration());
      assertTrue(function.rest().isEmpty());
      assertTrue(function.keywordRest().isEmpty());
      assertEquals(1, function.parameters().size());
      assertEquals(".0", function.parameters().getFirst().name());
    }

    @Test
    public void theEnclosingFunctionIsNotAGeneratorFunction() {
      var script = ASTBuilder.createScript("""
          def f():
              return (x for x in xs)
          """);
      var def = functionNamed(script, "f");
      assertTrue(def.hasGeneratorExpr());
      assertFalse(def.hasYield());
      var genexp = (Expr.GeneratorExpr) ((Stmt.Return) def.body().stmts().getFirst()).value();
      assertTrue(genexp.function().hasYield());
    }

    @Test
    public void aGenexpInsideAFunctionBodyDoesNotFlagTheScript() {
      // the synthetic function is resolved lazily, when the function body is compiled
      var script = ASTBuilder.createScript("""
          def f():
              return (x for x in xs)
          """);
      assertFalse(script.hasGeneratorExpr());
      assertFalse(script.hasComprehension());
    }

    @Test
    public void aModuleLevelGenexpFlagsTheScript() {
      var script = ASTBuilder.createScript("gen = (x for x in xs)\n");
      assertTrue(script.hasGeneratorExpr());
      assertFalse(script.hasComprehension());
      assertTrue(script.hasYield());
      assertEquals(1, script.firstYieldLine());
      assertEquals(6, script.firstYieldColumn());
    }

    @Test
    public void aGenexpCreatedByATopLevelComprehensionFlagsTheScript() {
      var script = ASTBuilder.createScript("gens = [(x for x in xs) for _ in range(3)]\n");
      assertTrue(script.hasGeneratorExpr());
      assertTrue(script.hasComprehension());
      assertTrue(script.hasYield());
    }

    @Test
    public void anExplicitYieldBeforeAGenexpWinsTheFirstYieldPosition() {
      var script = ASTBuilder.createScript("""
          def gen():
              yield 1
          gen2 = (x for x in xs)
          """);
      assertEquals(2, script.firstYieldLine());
      assertEquals(4, script.firstYieldColumn());
    }

    @Test
    public void aYieldInTheIterableOfTheFirstForClauseOfAGenexpIsAllowed() {
      // like for a comprehension, the outermost iterable is evaluated in the enclosing scope
      var script = ASTBuilder.createScript("""
          def gen():
              return (x for x in (yield source))
          """);
      var def = functionNamed(script, "gen");
      assertTrue(def.hasYield());
      var genexp = (Expr.GeneratorExpr) ((Stmt.Return) def.body().stmts().getFirst()).value();
      assertInstanceOf(Expr.Yield.class, genexp.iterable());
    }

    @Test
    public void anAssignmentExpressionAsTheElementIsUnsupported() {
      assertUnsupported("gen = (v := 1 for v in range(3))\n",
          "assignment expression in a generator expression", 1, 7);
    }

    @Test
    public void anAssignmentExpressionInAFilterIsUnsupported() {
      assertUnsupported("gen = (x for x in range(3) if (v := x) > 1)\n",
          "assignment expression in a generator expression", 1, 31);
    }

    @Test
    public void anAssignmentExpressionInALaterIterableIsUnsupported() {
      assertUnsupported("gen = (x for x in range(3) for y in (v := range(2)))\n",
          "assignment expression in a generator expression", 1, 37);
    }

    @Test
    public void anAssignmentExpressionInTheOutermostIterableIsASyntaxError() {
      // PEP 572, like for the iterables of a comprehension
      assertSyntaxError("gen = (x for x in (v := range(3)))\n", 1, 19);
    }

    @Test
    public void walrusInsideALambdaBodyOfAGenexp() {
      var genexp = generatorExpr(ASTBuilder.createScript("gen = (lambda: (v := 1) for x in xs)\n"));
      assertFalse(genexp.function().hasNamedAssignment());
      assertTrue(genexp.function().hasLambda());

      var forStmt = (Stmt.For) genexp.function().body().stmts().getFirst();
      var lambda = (Expr.Lambda) ((Stmt.Yield) forStmt.body().stmts().getFirst()).value();
      assertTrue(lambda.function().hasNamedAssignment());
    }

    @Test
    public void walrusInsideALambdaBodyOfAGenexpOfAScript() {
      var script = ASTBuilder.createScript("gen = (lambda: (v := 1) for x in xs)\n");
      assertFalse(script.hasNamedAssignment());
      assertTrue(script.hasGeneratorExpr());
      assertTrue(script.hasYield());
    }

    @Test
    public void walrusInsideALambdaParameterDefaultStillBelongsToTheGenexpBody() {
      // the default is evaluated in the enclosing scope, so the restriction of a generator
      // expression body still applies to it
      assertUnsupported("gen = (lambda a=(w := 1): a for x in xs)\n",
          "assignment expression in a generator expression", 1, 17);
    }

    @Test
    public void aDirectWalrusElsewhereInTheGenexpBodyStillIsUnsupported() {
      // the body of a lambda is the only exempted scope, a walrus in the element or the
      // filters of the generator expression itself stays rejected
      assertUnsupported("gen = (lambda: (v := 1) for x in xs if (u := 0))\n",
          "assignment expression in a generator expression", 1, 40);
    }

    @Test
    public void aYieldInAGenexpFilterIsASyntaxError() {
      assertSyntaxError("gen = (x for x in range(3) if (yield x))\n", 1, 31);
    }

    @Test
    public void aYieldInALaterIterableOfAGenexpIsASyntaxError() {
      assertSyntaxError("gen = (x for x in range(3) for y in (yield x))\n", 1, 37);
    }

    @Test
    public void aYieldInANestedGenexpIterableInsideTheBodyIsASyntaxError() {
      // the enclosing genexp has already entered its restricted scope
      assertSyntaxError("gen = (x for x in (y for y in (yield source)))\n", 1, 31);
    }

    @Test
    public void anAsyncGenexpIsUnsupported() {
      assertUnsupported("gen = (x async for x in xs)\n", "async comprehension", 1, 9);
    }
  }
}
