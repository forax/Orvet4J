package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.error.PyNameError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.UndeclaredThrowableException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static java.lang.invoke.MethodHandles.identity;
import static java.lang.invoke.MethodHandles.permuteArguments;
import static java.lang.invoke.MethodType.methodType;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Tests of the function / closure machinery of FunctionSupport:
/// `def` (DefCallSite), value calls (FunctionCallSite: monomorphic, polymorphic, megamorphic),
/// captured values and rest parameters.
///
/// Vocabulary used below:
///  - "distinct callees":  functions with different bodies, called through one call site
///  - "same code":         several closures created by one `def` (same body, different captured values)
///  - "warm":              each function is called once directly (from its own call site) before it reaches the
///                         shared call site, so the function is already compiled and bound
///  - "cold":              the first call of a function is the one done through the shared call site
public final class FunctionSupportTest {

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static Object eval(String source, String global) {
    return run(source).getGlobal(global);
  }

  /// Compiles and runs a script in an existing module: its globals and the call sites inside
  /// the already defined functions are kept.
  private static void runIn(ModuleContext context, String source) {
    var main = Engine.compile(context, ASTBuilder.createScript(source));
    try {
      main.invokeExact();
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new UndeclaredThrowableException(e);
    }
  }

  private static PyTuple tuple(Object... items) {
    return TupleIntrinsics.fromArray(items);
  }

  private static PyDict<Object, Object> dict(Object... keysAndValues) {
    var dict = new PyDict<>();
    for (var i = 0; i < keysAndValues.length; i += 2) {
      dict.put(keysAndValues[i], keysAndValues[i + 1]);
    }
    return dict;
  }

  private static String csv(int n, IntFunction<String> element) {
    return IntStream.range(0, n).mapToObj(element).collect(Collectors.joining(", "));
  }

  private static String assertTypeErrorMessage(String source) {
    return assertThrows(PyTypeError.class, () -> run(source)).getMessage();
  }

  private static void assertGlobal(ModuleContext module, String name, Object expected) {
    assertEquals(expected, module.getGlobal(name), name);
  }


  // -- sources generators

  /// n functions with a different body each, one shared call site (`apply`), three rounds
  /// (forward, backward, forward). `r<round>_<i>` is `100 + i`.
  private static String distinctCallees(int n, boolean warm) {
    var builder = new StringBuilder();
    for (var i = 0; i < n; i++) {
      builder.append("def f").append(i).append("(x):\n    return x + ").append(i).append('\n');
    }
    builder.append("""
        def apply(fn, v):
            return fn(v)
        """);
    if (warm) {
      for (var i = 0; i < n; i++) {
        builder.append('w').append(i).append(" = f").append(i).append("(0)\n");
      }
    }
    for (var round = 0; round < 3; round++) {
      for (var j = 0; j < n; j++) {
        var i = round == 1 ? n - 1 - j : j;
        builder.append('r').append(round).append('_').append(i)
            .append(" = apply(f").append(i).append(", 100)\n");
      }
    }
    return builder.toString();
  }

  private static void checkDistinctCallees(int n, boolean warm) {
    var module = run(distinctCallees(n, warm));
    for (var round = 0; round < 3; round++) {
      for (var i = 0; i < n; i++) {
        assertGlobal(module, "r" + round + "_" + i, 100L + i);
      }
    }
    if (warm) {
      for (var i = 0; i < n; i++) {
        assertGlobal(module, "w" + i, (long) i);
      }
    }
  }

  /// n functions with a different body each, selected by a `pick(i)` function (a single call site sees
  /// a mix of callees in a loop). The total is `sum(1 + 10 * (i % n))`.
  private static String picker(int n, int iterations, boolean warm) {
    var builder = new StringBuilder();
    for (var k = 0; k < n; k++) {
      builder.append("def f").append(k).append("(x):\n    return x + ").append(10 * k).append('\n');
    }
    builder.append("""
        def apply(fn, v):
            return fn(v)
        """);
    builder.append("def pick(i):\n");
    if (n == 1) {
      builder.append("    return f0\n");
    } else {
      builder.append("    k = i % ").append(n).append('\n');
      for (var k = 0; k < n - 1; k++) {
        builder.append("    ").append(k == 0 ? "if" : "elif").append(" k == ").append(k).append(":\n");
        builder.append("        return f").append(k).append('\n');
      }
      builder.append("    else:\n        return f").append(n - 1).append('\n');
    }
    if (warm) {
      for (var k = 0; k < n; k++) {
        builder.append('w').append(k).append(" = f").append(k).append("(0)\n");
      }
    }
    builder.append("i = 0\ntotal = 0\nwhile i < ").append(iterations)
        .append(":\n    total += apply(pick(i), 1)\n    i += 1\n");
    return builder.toString();
  }

  private static void checkPicker(int n, int iterations, boolean warm) {
    var total = 0L;
    for (var i = 0; i < iterations; i++) {
      total += 1 + 10L * (i % n);
    }
    assertEquals(total, eval(picker(n, iterations, warm), "total"));
  }

  /// n distinct makers; each maker creates exactly one closure (so n distinct codes, n instances).
  private static String distinctClosures(int n, boolean warm) {
    var builder = new StringBuilder();
    for (var i = 0; i < n; i++) {
      builder.append("def mk").append(i).append("(k):\n")
          .append("    def h(x):\n")
          .append("        return x + k + ").append(i).append('\n')
          .append("    return h\n");
    }
    builder.append("""
        def apply(fn, v):
            return fn(v)
        """);
    for (var i = 0; i < n; i++) {
      builder.append('c').append(i).append(" = mk").append(i).append('(').append(1000 * i).append(")\n");
    }
    if (warm) {
      for (var i = 0; i < n; i++) {
        builder.append('w').append(i).append(" = c").append(i).append("(0)\n");
      }
    }
    for (var i = 0; i < n; i++) {
      builder.append('r').append(i).append(" = apply(c").append(i).append(", 100)\n");
    }
    return builder.toString();
  }

  private static void checkDistinctClosures(int n, boolean warm) {
    var module = run(distinctClosures(n, warm));
    for (var i = 0; i < n; i++) {
      assertGlobal(module, "r" + i, 100L + 1000L * i + i);
    }
  }

  /// n closures made by the same `def` (same code, different captured values) called through one site.
  /// `r<round>_<i>` is `1 + 1000 * i`.
  private static String sameCode(int n) {
    var builder = new StringBuilder();
    builder.append("""
        def make(k):
            def add(x):
                return x + k
            return add
        def apply(fn, v):
            return fn(v)
        """);
    for (var i = 0; i < n; i++) {
      builder.append('c').append(i).append(" = make(").append(1000 * i).append(")\n");
    }
    for (var round = 0; round < 3; round++) {
      for (var j = 0; j < n; j++) {
        var i = round == 1 ? n - 1 - j : j;
        builder.append('r').append(round).append('_').append(i)
            .append(" = apply(c").append(i).append(", 1)\n");
      }
    }
    return builder.toString();
  }

  /// The same function is redefined n times; `g` always calls the current global `f`.
  private static String rebinding(int n, boolean warm) {
    var builder = new StringBuilder("""
        def g(v):
            return f(v)
        """);
    for (var k = 0; k < n; k++) {
      builder.append("""
          def f(x):
              return x +\s""").append(k).append('\n');
      if (warm) {
        builder.append('w').append(k).append(" = f(0)\n");
      }
      builder.append('r').append(k).append(" = g(100)\n");
    }
    return builder.toString();
  }

  private record Case(String name, Object expected) {}

  private static final Case PLAIN = new Case("plain", 123L);
  private static final Case REVERSED = new Case("reversed3", 321L);
  private static final Case REST0 = new Case("rest0", tuple(1L, 2L, 3L));
  private static final Case REST1 = new Case("rest1", tuple(2L, 3L));
  private static final Case REST2 = new Case("rest2", tuple(3L));
  private static final Case REST3 = new Case("rest3", tuple());
  private static final Case HEAD3 = new Case("head3", 6L);

  private static String kindsSource(List<Case> cases, boolean warm) {
    var builder = new StringBuilder("""
        def apply3(fn, a, b, c):
            return fn(a, b, c)
        def plain(a, b, c):
            return a * 100 + b * 10 + c
        def reversed3(a, b, c):
            return c * 100 + b * 10 + a
        def rest0(*r):
            return r
        def rest1(a, *r):
            return r
        def rest2(a, b, *r):
            return r
        def rest3(a, b, c, *r):
            return r
        def head3(a, b, c, *r):
            return a + b + c
        """);
    if (warm) {
      for (var c : cases) {
        builder.append("w_").append(c.name()).append(" = ").append(c.name()).append("(1, 2, 3)\n");
      }
    }
    for (var round = 0; round < 3; round++) {
      for (var j = 0; j < cases.size(); j++) {
        var c = cases.get(round == 1 ? cases.size() - 1 - j : j);
        builder.append('r').append(round).append('_').append(c.name())
            .append(" = apply3(").append(c.name()).append(", 1, 2, 3)\n");
      }
    }
    return builder.toString();
  }

  private static void checkKinds(List<Case> cases, boolean warm) {
    var module = run(kindsSource(cases, warm));
    for (var round = 0; round < 3; round++) {
      for (var c : cases) {
        assertGlobal(module, "r" + round + "_" + c.name(), c.expected());
      }
    }
  }

  /// Eight distinct functions, already compiled and called through `apply`, so that the site of `apply`
  /// is megamorphic. Every `f<i>` returns `x + i`.
  private static ModuleContext megamorphicSession() {
    var ctx = new ModuleContext();
    var builder = new StringBuilder();
    for (var i = 0; i < 8; i++) {
      builder.append("def f").append(i).append("(x):\n    return x + ").append(i).append('\n');
    }
    builder.append("""
        def apply(fn, v):
            return fn(v)
        """);
    for (var i = 0; i < 8; i++) {
      builder.append('w').append(i).append(" = f").append(i).append("(0)\n");
    }
    for (var i = 0; i < 8; i++) {
      builder.append('p').append(i).append(" = apply(f").append(i).append(", 100)\n");
    }
    runIn(ctx, builder.toString());
    for (var i = 0; i < 8; i++) {
      assertGlobal(ctx, "p" + i, 100L + i);
    }
    return ctx;
  }


  private enum CallShape {
    POSITIONAL, KEYWORDS, MIXED,
    // 'a' and 'b' can only be passed by position, 'c' only by keyword
    POSITIONAL_ONLY, KEYWORD_ONLY,
    // 'a' positional-only, 'b' positional-or-keyword, 'c' keyword-only after a rest parameter
    MIXED_BOUNDARIES,
    // keyword-only parameters with defaults, the call omits the first one
    KEYWORD_ONLY_DEFAULTS;

    static final List<CallShape> ALL = List.of(POSITIONAL, KEYWORDS, MIXED,
        POSITIONAL_ONLY, KEYWORD_ONLY, MIXED_BOUNDARIES, KEYWORD_ONLY_DEFAULTS);

    String invocation() {
      return switch (this) {
        case POSITIONAL -> "fn(1, 2, 3)";
        case KEYWORDS -> "fn(c=3, a=1, b=2)";
        case MIXED -> "fn(1, c=3, b=2)";
        case POSITIONAL_ONLY -> "fn(1, 2, c=3)";
        case KEYWORD_ONLY -> "fn(1, c=3, b=2)";
        case MIXED_BOUNDARIES -> "fn(1, 2, 50, c=3)";
        case KEYWORD_ONLY_DEFAULTS -> "fn(1, c=3)";
      };
    }

    String invocationWithCallee(String callee) {
      return invocation().replace("fn(", callee + "(");
    }

    String parameters(int i) {
      return switch (this) {
        case POSITIONAL -> "a, b, c";
        case KEYWORDS -> switch (i % 6) {
          case 0 -> "a, b, c";
          case 1 -> "c, a, b";
          case 2 -> "b, c, a";
          case 3 -> "c, b, a";
          case 4 -> "b, a, c";
          default -> "a, c, b";
        };
        // Keep 'a' first because the first argument is positional.
        case MIXED -> i % 2 == 0 ? "a, b, c" : "a, c, b";
        case POSITIONAL_ONLY -> "a, b, /, c";
        case KEYWORD_ONLY -> i % 2 == 0 ? "a, *, b, c" : "a, *, c, b";
        case MIXED_BOUNDARIES -> "a, /, b, *rest, c";
        case KEYWORD_ONLY_DEFAULTS -> "a, *, b=2, c=3";
      };
    }
  }


  private static String keywordDispatchSource(int n, boolean captured, CallShape shape, boolean warm) {
    var builder = new StringBuilder();

    // Create n functions with the same parameter names,
    // but potentially different declaration orders.
    for (var i = 0; i < n; i++) {
      var parameters = shape.parameters(i);

      if (captured) {
        builder.append("def make").append(i).append("(k):\n")
            .append("    def f(").append(parameters).append("):\n")
            .append("        return a * 100 + b * 10 + c + k\n")
            .append("    return f\n")
            .append("c").append(i).append(" = make").append(i).append('(')
            .append(1000 * i).append(")\n");
      } else {
        builder.append("def f").append(i)
            .append("(").append(parameters).append("):\n")
            .append("    return a * 100 + b * 10 + c + ")
            .append(1000 * i).append('\n');
      }
    }

    // One shared call site. This is the important part.
    builder.append("def apply(fn):\n")
        .append("    return ").append(shape.invocation()).append('\n');

    // Warm the function bodies before using the shared call site.
    if (warm) {
      for (var i = 0; i < n; i++) {
        var callee = captured ? "c" + i : "f" + i;
        builder.append("w").append(i).append(" = ")
            .append(shape.invocationWithCallee(callee)).append('\n');
      }
    }

    // Three rounds: forward, backward, forward.
    for (var round = 0; round < 3; round++) {
      for (var j = 0; j < n; j++) {
        var i = round == 1 ? n - 1 - j : j;
        var callee = captured ? "c" + i : "f" + i;

        builder.append('r').append(round).append('_').append(i)
            .append(" = apply(").append(callee).append(")\n");
      }
    }

    return builder.toString();
  }

  private static void checkKeywordDispatch(int n, boolean captured, CallShape shape, boolean warm) {
    var module = run(keywordDispatchSource(n, captured, shape, warm));

    for (var round = 0; round < 3; round++) {
      for (var i = 0; i < n; i++) {
        assertGlobal(module, "r" + round + "_" + i, 123L + 1000L * i);
      }
    }

    if (warm) {
      for (var i = 0; i < n; i++) {
        assertGlobal(module, "w" + i, 123L + 1000L * i);
      }
    }
  }

  private static String builtinKeywordSource(int warmCallees, String builtinCall) {
    var b = new StringBuilder("def apply(fn):\n    return fn(1, x=2)\n");
    for (var i = 0; i < warmCallees; i++) {
      b.append("def f").append(i).append("(a, x):\n    return a + x + ").append(i).append('\n');
      b.append("apply(f").append(i).append(")\n");
    }
    return b.append(builtinCall).toString();
  }

  private static String keywordRestDispatchSource(int n) {
    var builder = new StringBuilder();
    for (var i = 0; i < n; i++) {
      builder.append("def f").append(i).append("(a, **kw):\n    return a + len(kw) * 10 + ")
          .append(i * 100).append('\n');
    }
    builder.append("""
      def apply_kw(fn):
          return fn(1, x=2, y=3)
      def apply_plain(fn):
          return fn(1)
      """);
    for (var round = 0; round < 2; round++) {
      for (var j = 0; j < n; j++) {
        var i = round == 0 ? j : n - 1 - j;
        builder.append("k").append(round).append('_').append(i).append(" = apply_kw(f").append(i).append(")\n");
        builder.append("p").append(round).append('_').append(i).append(" = apply_plain(f").append(i).append(")\n");
      }
    }
    return builder.toString();
  }


  @Nested
  public final class Definition {

    @Test
    public void functionValueExposesItsSignature() {
      var module = run("""
          def f(a, b):
              return a
          """);
      var f = assertInstanceOf(PyFunction.class, module.getGlobal("f"));
      assertEquals("f", f.name());
      assertEquals(List.of("a", "b"), f.parameters());
      assertEquals(2, f.code.arity());
      assertFalse(f.code.isVariadic());
      assertEquals("<function f>", f.toString());
    }

    @Test
    public void restFunctionValueExposesItsSignature() {
      var module = run("""
          def f(a, *r):
              return a
          """);
      var f = assertInstanceOf(PyFunction.class, module.getGlobal("f"));
      assertEquals(List.of("a"), f.parameters());
      assertEquals(1, f.code.arity());
      assertTrue(f.code.isVariadic());
    }

    @Test
    public void functionWithOnlyARestParameter() {
      var module = run("""
          def f(*r):
              return r
          """);
      var f = assertInstanceOf(PyFunction.class, module.getGlobal("f"));
      assertEquals(0, f.code.arity());
      assertTrue(f.parameters().isEmpty());
      assertTrue(f.code.isVariadic());
    }

    @Test
    public void definingAFunctionDoesNotRunItsBody() {
      var module = run("""
          def boom():
              return 1 // 0
          def missing():
              return nowhere
          ok = 1
          """);
      assertGlobal(module, "ok", 1L);
    }

    @Test
    public void nestedNonCapturingDefCreatesAFreshFunctionEachTime() {
      var module = run("""
          def make():
              def inner():
                  return 1
              return inner
          a = make()
          b = make()
          r = a() + b()
          """);
      assertNotSame(module.getGlobal("a"), module.getGlobal("b"));
      assertGlobal(module, "r", 2L);
    }

    @Test
    public void nestedFunctionsWithTheSameNameInDifferentFunctionsDoNotClash() {
      var source = """
          def a():
              def inner():
                  return 1
              return inner()
          def b():
              def inner():
                  return 2
              return inner()
          r = a() * 10 + b()
          """;
      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void defInBothBranchesOfAnIf() {
      var module = run("""
          def pick(c):
              if c:
                  def g():
                      return 1
              else:
                  def g():
                      return 2
              return g()
          a = pick(True)
          b = pick(False)
          """);
      assertGlobal(module, "a", 1L);
      assertGlobal(module, "b", 2L);
    }

    @Test
    public void defInsideAModuleLevelLoop() {
      var source = """
          total = 0
          for c in 'abc':
              def f(x):
                  return x
              total += f(1)
          """;
      assertEquals(3L, eval(source, "total"));
    }

    @Test
    public void aFunctionValueCanBeAliasedAndPassedAround() {
      var source = """
          def f(x):
              return x + 1
          g = f
          h = g
          r = h(1)
          """;
      var module = run(source);
      assertSame(module.getGlobal("f"), module.getGlobal("h"));
      assertGlobal(module, "r", 2L);
    }

    @Test
    public void functionValueExposesItsDefaultValues() {
      var f = assertInstanceOf(PyFunction.class, run("""
          def f(a, b=10, c=20):
              return a
          """).getGlobal("f"));
      assertEquals(List.of(10L, 20L), List.of(f.defaults()));
    }
  }


  @Nested
  public final class Arity {
    @Test
    public void arityIsCheckedBeforeTheCalleeIsCompiled() {
      // 'broken' reads a local before assignment: a semantic error if the body were compiled
      var source = """
      def broken(a):
          return b
          b = 1
      broken(1, 2)
      """;
      assertEquals("broken() takes 1 positional argument but 2 were given", assertTypeErrorMessage(source));
    }

    @Test
    public void defaultsDefineTheAcceptedArityRange() {
      var prefix = """
          def f(a, b=2, c=3):
              return a + b + c
          """;
      assertEquals("f() missing 1 required positional argument: 'a'",
          assertTypeErrorMessage(prefix + "f()\n"));
      assertEquals("f() takes from 1 to 3 positional arguments but 4 were given",
          assertTypeErrorMessage(prefix + "f(1, 2, 3, 4)\n"));
    }
  }

  @Nested
  public final class PositionalOnlyAndKeywordOnly {

    @Test
    public void positionalOnlyParameters() {
      var module = run("""
          def f(a, /, b):
              return a * 10 + b
          r1 = f(1, 2)
          r2 = f(1, b=2)
          """);
      assertGlobal(module, "r1", 12L);
      assertGlobal(module, "r2", 12L);
    }

    @Test
    public void positionalOnlyParameterCanNotBePassedByKeyword() {
      var source = """
          def f(a, /):
              return a
          f(a=1)
          """;
      assertEquals("f() got some positional-only arguments passed as keyword arguments: 'a'",
          assertTypeErrorMessage(source));
    }

    @Test
    public void positionalOnlyParameterAndKeywordRest() {
      var module = run("""
          def f(a, /, **kw):
              return a, kw
          r1 = f(1)
          r2 = f(2, x=3)
          """);
      assertGlobal(module, "r1", tuple(1L, dict()));
      assertGlobal(module, "r2", tuple(2L, dict("x", 3L)));

      var source = """
          def f(a, /, **kw):
              return a, kw
          f(a=1)
          """;
      assertEquals("f() missing 1 required positional argument: 'a'", assertTypeErrorMessage(source));
    }

    @Test
    public void positionalOnlyAcceptsTooManyArgumentsCheck() {
      assertEquals("f() takes 1 positional argument but 2 were given",
          assertTypeErrorMessage("""
              def f(a, /):
                  return a
              f(1, 2)
              """));
    }

    @Test
    public void keywordOnlyParameters() {
      var module = run("""
          def f(a, *, b, c=3):
              return a * 100 + b * 10 + c
          r1 = f(1, b=2)
          r2 = f(a=1, b=2, c=9)
          r3 = f(c=3, b=2, a=1)
          """);
      assertGlobal(module, "r1", 123L);
      assertGlobal(module, "r2", 129L);
      assertGlobal(module, "r3", 123L);
    }

    @Test
    public void keywordOnlyParametersRejectPositionalArguments() {
      assertEquals("f() takes 1 positional argument but 2 were given",
          assertTypeErrorMessage("""
              def f(a, *, b):
                  return a + b
              f(1, 2)
              """));
    }

    @Test
    public void missingKeywordOnlyArgument() {
      assertEquals("f() missing 1 required keyword-only argument: 'b'",
          assertTypeErrorMessage("""
              def f(a, *, b):
                  return a + b
              f(1)
              """));
    }

    @Test
    public void missingArgumentsAreReportedPositionalFirst() {
      var prefix = """
          def f(a, *, b, c=1):
              return a
          """;
      assertEquals("f() missing 1 required positional argument: 'a'",
          assertTypeErrorMessage(prefix + "f()\n"));
      assertEquals("f() missing 1 required keyword-only argument: 'b'",
          assertTypeErrorMessage(prefix + "f(1)\n"));
    }

    @Test
    public void keywordOnlyParametersWithDefaults() {
      var module = run("""
          def f(a, *, b=2, c=3):
              return a + b + c
          r1 = f(1)
          r2 = f(1, b=10)
          r3 = f(1, c=30)
          r4 = f(1, b=10, c=30)
          """);
      assertGlobal(module, "r1", 6L);
      assertGlobal(module, "r2", 14L);
      assertGlobal(module, "r3", 33L);
      assertGlobal(module, "r4", 41L);
    }

    @Test
    public void requiredKeywordOnlyAfterDefaultedOne() {
      var module = run("""
          def f(*, a=1, b):
              return a, b
          r = f(b=2)
          """);
      assertGlobal(module, "r", tuple(1L, 2L));

      assertEquals("f() missing 1 required keyword-only argument: 'b'",
          assertTypeErrorMessage("""
              def f(*, a=1, b):
                  return a, b
              f()
              """));
    }

    @Test
    public void keywordOnlyParametersAfterRest() {
      var module = run("""
          def f(a, *args, k=1):
              return a, args, k
          r1 = f(1, 2, 3)
          r2 = f(1, k=9)
          """);
      assertGlobal(module, "r1", tuple(1L, tuple(2L, 3L), 1L));
      assertGlobal(module, "r2", tuple(1L, tuple(), 9L));

      assertEquals("f() missing 1 required keyword-only argument: 'k'",
          assertTypeErrorMessage("""
              def f(a, *args, k):
                  return args, k
              f(1, 2)
              """));
    }

    @Test
    public void tooManyPositionalArgumentsWithAllDefaults() {
      assertEquals("f() takes from 0 to 1 positional arguments but 2 were given",
          assertTypeErrorMessage("""
              def f(a=1, *, b=2):
                  return a
              f(9, 8)
              """));
    }

    @Test
    public void everyBoundaryTogether() {
      var module = run("""
          def f(a, /, b, *args, c, d=4):
              return a, b, args, c, d
          r1 = f(1, 2, 3, 4, c=5)
          r2 = f(1, 2, c=5)
          r3 = f(1, b=2, c=5, d=6)
          """);
      assertGlobal(module, "r1", tuple(1L, 2L, tuple(3L, 4L), 5L, 4L));
      assertGlobal(module, "r2", tuple(1L, 2L, tuple(), 5L, 4L));
      assertGlobal(module, "r3", tuple(1L, 2L, tuple(), 5L, 6L));
    }

    /// 8 callees and one shared positional call site: the site is megamorphic, so the
    /// keyword-only defaults are filled by the megamorphic `withDefaults`, which has to
    /// move the extra positional arguments after the declared parameter slots.
    @Test
    public void megamorphicPositionalCallFillsKeywordOnlyDefaults() {
      var builder = new StringBuilder();
      for (var i = 0; i < 8; i++) {
        builder.append("def f").append(i).append("(a, *rest, k=")
            .append(10 + i).append("):\n")
            .append("    return a + len(rest) * 100 + k\n");
      }
      builder.append("""
          def apply(fn, v):
              return fn(v, 5)
          """);
      for (var i = 0; i < 8; i++) {
        builder.append("r").append(i).append(" = apply(f").append(i).append(", 1)\n");
      }
      var module = run(builder.toString());
      for (var i = 0; i < 8; i++) {
        assertGlobal(module, "r" + i, 111L + i);
      }
    }

    /// Same idea for keyword arguments: the megamorphic keyword path fills the unsupplied
    /// keyword-only slots from the defaults.
    @Test
    public void megamorphicKeywordCallFillsKeywordOnlyDefaults() {
      var builder = new StringBuilder();
      for (var i = 0; i < 8; i++) {
        builder.append("def f").append(i).append("(a, *, b=")
            .append(2).append(", c=")
            .append(30 + i).append("):\n")
            .append("    return a * 100 + b * 10 + c\n");
      }
      builder.append("""
          def apply(fn):
              return fn(1, b=2)
          """);
      for (var round = 0; round < 2; round++) {
        for (var i = 0; i < 8; i++) {
          builder.append("r").append(round).append('_').append(i)
              .append(" = apply(f").append(i).append(")\n");
        }
      }
      var module = run(builder.toString());
      for (var round = 0; round < 2; round++) {
        for (var i = 0; i < 8; i++) {
          assertGlobal(module, "r" + round + "_" + i, 150L + i);
        }
      }
    }
  }

  @Nested
  public final class DefaultValues {

    @Test
    public void omittedTrailingArgumentsUseTheDefaults() {
      var module = run("""
          def f(a, b=10, c=100):
              return a + b + c
          r1 = f(1)
          r2 = f(1, 2)
          r3 = f(1, 2, 3)
          """);
      assertGlobal(module, "r1", 111L);
      assertGlobal(module, "r2", 103L);
      assertGlobal(module, "r3", 6L);
    }

    @Test
    public void defaultsAreEvaluatedOnceWhenDefIsExecuted() {
      var module = run("""
          x = 1
          def f(a=x, acc=[]):
              acc.append(a)
              return len(acc)
          x = 2
          r1 = f()
          r2 = f()
          """);
      assertGlobal(module, "r1", 1L);
      assertGlobal(module, "r2", 2L);   // the same list: the default is shared between calls
    }

    @Test
    public void keywordsAndDefaults() {
      var module = run("""
          def f(a, b=2, c=3):
              return a * 100 + b * 10 + c
          r1 = f(1, c=9)
          r2 = f(c=9, a=1)
          r3 = f(1, b=5)
          r4 = f(a=7)
          """);
      assertGlobal(module, "r1", 129L);
      assertGlobal(module, "r2", 129L);
      assertGlobal(module, "r3", 153L);
      assertGlobal(module, "r4", 723L);
    }

    @Test
    public void defaultsWithRestParameter() {
      var module = run("""
          def f(a, b=2, *r):
              return r
          t1 = f(1)
          t2 = f(1, 5)
          t3 = f(1, 5, 6, 7)
          """);
      assertGlobal(module, "t1", tuple());
      assertGlobal(module, "t2", tuple());
      assertGlobal(module, "t3", tuple(6L, 7L));
    }

    @Test
    public void defaultReadsAVariableOfTheEnclosingFunction() {
      var module = run("""
          def outer(x):
              def mid():
                  def inner(a=x):
                      return a
                  return inner()
              return mid()
          r = outer(42)
          """);
      assertGlobal(module, "r", 42L);
    }

    @Test
    public void closuresOfOneDefHaveTheirOwnDefaultsAtOneSite() {
      var module = run("""
          def make(k):
              def f(a, b=k):
                  return a + b
              return f
          def apply(fn):
              return fn(1)
          c0 = make(10)
          c1 = make(20)
          r0 = apply(c0)
          r1 = apply(c1)
          r2 = apply(c0)
          """);
      assertGlobal(module, "r0", 11L);
      assertGlobal(module, "r1", 21L);
      assertGlobal(module, "r2", 11L);
    }

    @Test
    public void sameCodeSiteWithDefaultsAndKeywords() {
      var module = run("""
          def make(k):
              def f(a, b=k, c=k * 2):
                  return a * 10000 + b * 100 + c
              return f
          def positional(fn):
              return fn(1)
          def keyword(fn):
              return fn(1, c=9)
          def keyword_only_required(fn):
              return fn(a=1)
          c1 = make(1)
          c2 = make(2)
          c3 = make(3)
          p = [positional(c1), positional(c2), positional(c3), positional(c1)]
          k = [keyword(c1), keyword(c2), keyword(c3), keyword(c2)]
          r = [keyword_only_required(c1), keyword_only_required(c2), keyword_only_required(c3)]
          """);
      assertGlobal(module, "p", new PyList<>(10102L, 10204L, 10306L, 10102L));
      assertGlobal(module, "k", new PyList<>(10109L, 10209L, 10309L, 10209L));
      assertGlobal(module, "r", new PyList<>(10102L, 10204L, 10306L));
    }

    @Test
    public void sameCodeSiteWithDefaultsAndRest() {
      var module = run("""
          def make(k):
              def f(a, b=k, *r):
                  return b
              return f
          def apply1(fn):
              return fn(0)
          def apply3(fn):
              return fn(0, 5, 6, 7)
          c1 = make(1)
          c2 = make(2)
          c3 = make(3)
          r1 = [apply1(c1), apply1(c2), apply1(c3)]
          r2 = [apply3(c1), apply3(c2), apply3(c3)]
          """);
      assertGlobal(module, "r1", new PyList<>(1L, 2L, 3L));
      assertGlobal(module, "r2", new PyList<>(5L, 5L, 5L));
    }

    @ParameterizedTest(name = "{0} closures of one def, rest and keyword-only defaults")
    @ValueSource(ints = {2, 3, 5})
    public void closuresOfOneDefWithRestAndKeywordOnlyDefaults(int n) {
      var builder = new StringBuilder("""
          def make(k):
              def f(a, *r, kw=k):
                  return (a, r, kw)
              return f
          def apply3(fn):
              return fn(1, 2, 3)
          def apply1(fn):
              return fn(1)
          """);
      for (var i = 0; i < n; i++) {
        builder.append("c").append(i).append(" = make(").append(10 * i).append(")\n");
      }
      for (var round = 0; round < 2; round++) {
        for (var j = 0; j < n; j++) {
          var i = round == 1 ? n - 1 - j : j;
          builder.append("r").append(round).append('_').append(i)
              .append(" = [apply3(c").append(i).append("), apply1(c").append(i).append(")]\n");
        }
      }
      var module = run(builder.toString());
      for (var round = 0; round < 2; round++) {
        for (var i = 0; i < n; i++) {
          assertGlobal(module, "r" + round + "_" + i, new PyList<>(
              tuple(1L, tuple(2L, 3L), 10L * i),
              tuple(1L, tuple(), 10L * i)));
        }
      }
    }

    @Test
    public void closuresOfOneDefWithKeywordRestAndKeywordOnlyDefaults() {
      var module = run("""
          def make(k):
              def f(a, *r, kw=k, **kwargs):
                  return (a, r, kw, kwargs)
              return f
          def apply(fn):
              return fn(1, 2, 3)
          c1 = make(10)
          c2 = make(20)
          r1 = [apply(c1), apply(c2), apply(c1)]
          """);
      assertGlobal(module, "r1", new PyList<>(
          tuple(1L, tuple(2L, 3L), 10L, new PyDict<>()),
          tuple(1L, tuple(2L, 3L), 20L, new PyDict<>()),
          tuple(1L, tuple(2L, 3L), 10L, new PyDict<>())));
    }

    /// Same idea with positional-only parameters before the rest parameter.
    @Test
    public void closuresOfOneDefWithPositionalOnlyRestAndKeywordOnlyDefaults() {
      var module = run("""
          def make(k):
              def f(a, /, *r, kw=k):
                  return (a, r, kw)
              return f
          def apply(fn):
              return fn(1, 2, 3)
          c1 = make(7)
          c2 = make(8)
          r1 = [apply(c1), apply(c2), apply(c1)]
          """);
      assertGlobal(module, "r1", new PyList<>(
          tuple(1L, tuple(2L, 3L), 7L),
          tuple(1L, tuple(2L, 3L), 8L),
          tuple(1L, tuple(2L, 3L), 7L)));
    }

    @Test
    public void manyClosuresMakeTheSiteMegamorphicButKeepTheirDefaults() {
      var module = run("""
          def make(k):
              def f(a, b=k, c=0):
                  return a + b + c
              return f
          def apply(fn):
              return fn(1)
          def apply_kw(fn):
              return fn(1, c=100)
          total = 0
          total_kw = 0
          for i in range(8):
              total += apply(make(i))
              total_kw += apply_kw(make(i))
          """);
      assertGlobal(module, "total", 36L);       // sum(1 + i)
      assertGlobal(module, "total_kw", 836L);   // sum(1 + i + 100)
    }

    @Test
    public void pyFunctionCallAndDirectMethodHandleUseTheDefaults() throws Throwable {
      var f = (PyFunction) run("""
          def f(a, b=10):
              return a + b
          """).getGlobal("f");
      assertEquals(11L, f.call(1L));
      assertEquals(3L, f.call(1L, 2L));
      assertEquals(List.of(10L), List.of(f.defaults()));

      var one = f.createDirectMethodHandle(MethodType.methodType(Object.class, Object.class));
      assertEquals(11L, (Object) one.invokeExact((Object) 1L));
    }

    @Test
    public void errors() {
      var prefix = "def f(a, b=1):\n    return a\n";
      assertEquals("f() missing 1 required positional argument: 'a'",
          assertTypeErrorMessage(prefix + "f()\n"));
      assertEquals("f() missing 1 required positional argument: 'a'",
          assertTypeErrorMessage(prefix + "f(b=2)\n"));
      assertEquals("f() takes from 1 to 2 positional arguments but 3 were given",
          assertTypeErrorMessage(prefix + "f(1, 2, 3)\n"));
    }
  }


  @Nested
  public final class MonomorphicCalls {

    @Test
    public void repeatedCallsThroughOneSite() {
      var source = """
          def inc(x):
              return x + 1
          def apply(fn, v):
              return fn(v)
          total = 0
          for c in 'abcdefghijklmnopqrstuvwxyz':
              total = apply(inc, total)
          """;
      assertEquals(26L, eval(source, "total"));
    }

    @Test
    public void longLoopThroughOneSite() {
      var source = """
          def inc(x):
              return x + 1
          def apply(fn, v):
              return fn(v)
          i = 0
          total = 0
          while i < 500:
              total = apply(inc, total)
              i += 1
          """;
      assertEquals(500L, eval(source, "total"));
    }

    @ParameterizedTest(name = "arity {0}")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 7, 8, 16, 40, 100})
    public void fixedArity(int n) {
      var params = csv(n, i -> "p" + i);
      var body = n == 0 ? "0" : csv(n, i -> "p" + i + " * " + (i + 1)).replace(", ", " + ");
      var args = csv(n, i -> String.valueOf(i + 1));
      var source = "def f(" + params + "):\n    return " + body + "\nr = f(" + args + ")\n";
      assertEquals(n * (n + 1L) * (2L * n + 1) / 6, eval(source, "r"));
    }

    @Test
    public void calleeIsTheResultOfAnotherCall() {
      var source = """
          def adder(k):
              def add(x):
                  return x + k
              return add
          r = adder(3)(4)
          """;
      assertEquals(7L, eval(source, "r"));
    }

    @Test
    public void callsAsArguments() {
      var source = """
          def f(x):
              return x + 1
          r = f(f(f(f(0))))
          """;
      assertEquals(4L, eval(source, "r"));
    }

    @Test
    public void calleeChosenByAConditionalExpression() {
      var source = """
          def inc(x):
              return x + 1
          def dbl(x):
              return x * 2
          a = (inc if True else dbl)(5)
          b = (inc if False else dbl)(5)
          """;
      var module = run(source);
      assertGlobal(module, "a", 6L);
      assertGlobal(module, "b", 10L);
    }

    @Test
    public void functionWithoutReturnYieldsNone() {
      assertSame(PyNone.INSTANCE, eval("""
          def f():
              pass
          r = f()
          """, "r"));
    }

    @Test
    public void parameterShadowsAGlobalFunction() {
      var source = """
          def f():
              return 1
          def g(f):
              return f()
          def h():
              return 2
          r = g(h)
          """;
      assertEquals(2L, eval(source, "r"));
    }

    @Test
    public void functionCanCallItsArgumentTwice() {
      var source = """
          def twice(fn, x):
              return fn(fn(x))
          def inc(x):
              return x + 1
          r = twice(inc, 10)
          """;
      assertEquals(12L, eval(source, "r"));
    }

    @Test
    public void foldWithOneCallee() {
      var source = """
          def fold(fn, s, acc):
              for c in s:
                  acc = fn(acc, c)
              return acc
          def cat(a, c):
              return a + c
          s = fold(cat, 'hello', '')
          """;
      assertEquals("hello", eval(source, "s"));
    }

    @Test
    public void recursion() {
      var source = """
          def fib(n):
              if n < 2:
                  return n
              return fib(n - 1) + fib(n - 2)
          r = fib(15)
          """;
      assertEquals(610L, eval(source, "r"));
    }

    @Test
    public void mutualRecursionThroughGlobals() {
      var module = run("""
          def is_even(n):
              if n == 0:
                  return True
              return is_odd(n - 1)
          def is_odd(n):
              if n == 0:
                  return False
              return is_even(n - 1)
          a = is_even(40)
          b = is_odd(40)
          c = is_even(7)
          """);
      assertGlobal(module, "a", true);
      assertGlobal(module, "b", false);
      assertGlobal(module, "c", false);
    }

    @Test
    public void recursionPassingExtraArgumentsToARestParameter() {
      var source = """
          def depth(n, *r):
              if n == 0:
                  return 0
              return 1 + depth(n - 1, 7, 8)
          r = depth(5)
          """;
      assertEquals(5L, eval(source, "r"));
    }

    @Test
    public void defaultArgumentsThroughOneMonomorphicSite() {
      var module = run("""
          def add(value, step=10):
              return value + step
          def apply(fn, value):
              return fn(value)
          r1 = apply(add, 1)
          r2 = apply(add, 2)
          r3 = add(3, 100)
          r4 = apply(add, 4)
          """);
      assertGlobal(module, "r1", 11L);
      assertGlobal(module, "r2", 12L);
      assertGlobal(module, "r3", 103L);
      assertGlobal(module, "r4", 14L);
    }
  }


  @Nested
  public final class PolymorphicCalls {

    @ParameterizedTest(name = "{0} distinct callees, warm")
    @ValueSource(ints = {1, 2, 3, 4})
    public void warmDistinctCallees(int n) {
      checkDistinctCallees(n, true);
    }

    @ParameterizedTest(name = "{0} distinct callees, cold")
    @ValueSource(ints = {1, 2, 3, 4})
    public void coldDistinctCallees(int n) {
      checkDistinctCallees(n, false);
    }

    @ParameterizedTest(name = "{0} callees mixed in a loop, warm")
    @ValueSource(ints = {1, 2, 3, 4})
    public void warmPicker(int n) {
      checkPicker(n, 400, true);
    }

    @ParameterizedTest(name = "{0} callees mixed in a loop, cold")
    @ValueSource(ints = {1, 2, 3, 4})
    public void coldPicker(int n) {
      checkPicker(n, 400, false);
    }

    @Test
    public void foldWithSeveralCallees() {
      var source = """
          def fold(fn, s, acc):
              for c in s:
                  acc = fn(acc, c)
              return acc
          def cat(a, c):
              return a + c
          def count(a, c):
              return a + 1
          def last(a, c):
              return c
          s = fold(cat, 'hello', '')
          n = fold(count, 'hello', 0)
          l = fold(last, 'hello', '')
          s2 = fold(cat, 'abc', '')
          """;
      var module = run(source);
      assertGlobal(module, "s", "hello");
      assertGlobal(module, "n", 5L);
      assertGlobal(module, "l", "o");
      assertGlobal(module, "s2", "abc");
    }

    @Test
    public void aCalleeSeenAgainAfterOthersStillWorks() {
      var module = run("""
          def a(x):
              return x + 1
          def b(x):
              return x + 2
          def c(x):
              return x + 3
          def apply(fn, v):
              return fn(v)
          r1 = apply(a, 0)
          r2 = apply(b, 0)
          r3 = apply(a, 0)
          r4 = apply(c, 0)
          r5 = apply(b, 0)
          r6 = apply(a, 0)
          """);
      assertGlobal(module, "r1", 1L);
      assertGlobal(module, "r2", 2L);
      assertGlobal(module, "r3", 1L);
      assertGlobal(module, "r4", 3L);
      assertGlobal(module, "r5", 2L);
      assertGlobal(module, "r6", 1L);
    }

    @Test
    public void distinctCalleesKeepTheirOwnDefaultsAtOneSite() {
      var module = run("""
          def f0(x, offset=10):
              return x + offset
          def f1(x, offset=20):
              return x + offset
          def f2(x, offset=30):
              return x + offset
          def f3(x, offset=40):
              return x + offset
          def apply(fn, value):
              return fn(value)
          r0 = apply(f0, 1)
          r1 = apply(f1, 1)
          r2 = apply(f2, 1)
          r3 = apply(f3, 1)
          r4 = apply(f0, 2)
          """);
      assertGlobal(module, "r0", 11L);
      assertGlobal(module, "r1", 21L);
      assertGlobal(module, "r2", 31L);
      assertGlobal(module, "r3", 41L);
      assertGlobal(module, "r4", 12L);
    }

    @Test
    public void plainAndRestFunctionsAtOneSite() {
      checkKinds(List.of(PLAIN, REST0, REST1, REST2), false);
    }

    @Test
    public void plainAndRestFunctionsAtOneSiteWarm() {
      checkKinds(List.of(PLAIN, REST0, REST1, REST2), true);
    }

    @Test
    public void distinctClosuresWithDistinctCodes() {
      checkDistinctClosures(4, true);
      checkDistinctClosures(4, false);
    }
  }


  /// More than four distinct codes at one site: the site gives up its guard chain.
  @Nested
  public final class MegamorphicCalls {

    @ParameterizedTest(name = "{0} distinct callees, warm")
    @ValueSource(ints = {5, 6, 7, 8, 12, 16, 32})
    public void warmDistinctCallees(int n) {
      checkDistinctCallees(n, true);
    }

    /// The first call of most of these functions is made by the megamorphic site itself.
    @ParameterizedTest(name = "{0} distinct callees, cold")
    @ValueSource(ints = {5, 6, 7, 8, 12, 16, 32})
    public void coldDistinctCallees(int n) {
      checkDistinctCallees(n, false);
    }

    @ParameterizedTest(name = "{0} callees mixed in a loop, warm")
    @ValueSource(ints = {5, 6, 8, 12})
    public void warmPicker(int n) {
      checkPicker(n, 600, true);
    }

    @ParameterizedTest(name = "{0} callees mixed in a loop, cold")
    @ValueSource(ints = {5, 6, 8, 12})
    public void coldPicker(int n) {
      checkPicker(n, 600, false);
    }

    @ParameterizedTest(name = "{0} distinct closures, warm")
    @ValueSource(ints = {5, 6, 9, 16})
    public void warmDistinctClosures(int n) {
      checkDistinctClosures(n, true);
    }

    @ParameterizedTest(name = "{0} distinct closures, cold")
    @ValueSource(ints = {5, 6, 9, 16})
    public void coldDistinctClosures(int n) {
      checkDistinctClosures(n, false);
    }

    @Test
    public void sevenKindsOfPlainAndRestFunctionsWarm() {
      checkKinds(List.of(PLAIN, REVERSED, REST0, REST1, REST2, REST3, HEAD3), true);
    }

    @Test
    public void sevenKindsOfPlainAndRestFunctionsCold() {
      checkKinds(List.of(PLAIN, REVERSED, REST0, REST1, REST2, REST3, HEAD3), false);
    }

    @Test
    public void megamorphicSiteKeepsWorkingForEveryCalleeAfterwards() {
      var ctx = megamorphicSession();
      runIn(ctx, "q = apply(f7, 1) + apply(f0, 1) + apply(f4, 1) + apply(f2, 1)\n");
      assertGlobal(ctx, "q", (1L + 7) + (1L + 0) + (1L + 4) + (1L + 2));
    }

    @Test
    public void megamorphicSiteKeepsEachCalleesDefaults() {
      var builder = new StringBuilder();
      for (var i = 0; i < 8; i++) {
        builder.append("def f").append(i).append("(x, offset=").append(i * 10)
            .append("):\n    return x + offset\n");
      }
      builder.append("""
          def apply(fn, value):
              return fn(value)
          """);
      for (var i = 0; i < 8; i++) {
        builder.append("r").append(i).append(" = apply(f").append(i).append(", 1)\n");
      }
      builder.append("again = apply(f3, 2)\n");
      var source = builder.toString();

      var module = run(source);
      for (var i = 0; i < 8; i++) {
        assertGlobal(module, "r" + i, 1L + 10L * i);
      }
      assertGlobal(module, "again", 32L);
    }

    @Test
    public void megamorphicSiteStillReportsWrongArity() {
      var ctx = megamorphicSession();
      var e = assertThrows(PyTypeError.class,
          () -> runIn(ctx, """
              def two(a, b):
                  return a
              x = apply(two, 1)
              """));
      assertEquals("two() missing 1 required positional argument: 'b'", e.getMessage());

      runIn(ctx, """
          ok = apply(f3, 1)
          """);
      assertGlobal(ctx, "ok", 4L);
    }

    @Test
    public void megamorphicSiteStillReportsNonCallables() {
      var ctx = megamorphicSession();
      var e = assertThrows(PyTypeError.class, () -> runIn(ctx, "x = apply(5, 1)\n"));
      assertEquals("'int' object is not callable", e.getMessage());

      runIn(ctx, """
          ok = apply(f5, 1)
          """);
      assertGlobal(ctx, "ok", 6L);
    }

    @Test
    public void megamorphicSiteWithRestFunctionAndTooFewArguments() {
      var ctx = megamorphicSession();
      var e = assertThrows(PyTypeError.class,
          () -> runIn(ctx, """
              def r(a, b, *rest):
                  return a
              x = apply(r, 1)
              """));
      assertEquals("r() missing 1 required positional argument: 'b'", e.getMessage());
    }

    @Test
    public void bodyExceptionsPropagateFromAMegamorphicSite() {
      var ctx = megamorphicSession();
      runIn(ctx, """
          def inv(x):
              return 100 // x
          w = inv(1)
          """);
      assertThrows(PyZeroDivisionError.class, () -> runIn(ctx, "x = apply(inv, 0)\n"));

      runIn(ctx, """
          ok = apply(inv, 4)
          """);
      assertGlobal(ctx, "ok", 25L);
    }
  }


  @Nested
  public final class RestParameters {

    @ParameterizedTest(name = "{0} extra arguments")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 10, 50})
    public void onlyARestParameter(int n) {
      var source = "def f(*r):\n    return r\nt = f(" + csv(n, i -> String.valueOf(i + 1)) + ")\n";
      var expected = new Object[n];
      for (var i = 0; i < n; i++) {
        expected[i] = i + 1L;
      }
      assertEquals(tuple(expected), eval(source, "t"));
    }

    @ParameterizedTest(name = "{0} extra arguments")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 9, 30})
    public void fixedParametersThenARestParameter(int extras) {
      var args = csv(2 + extras, i -> String.valueOf(i + 1));
      var source = """
          def f(a, b, *r):
              return r
          def head(a, b, *r):
              return a * 100 + b
          """
          + "t = f(" + args + ")\nh = head(" + args + ")\n";
      var module = run(source);
      var expected = new Object[extras];
      for (var i = 0; i < extras; i++) {
        expected[i] = i + 3L;
      }
      assertGlobal(module, "t", tuple(expected));
      assertGlobal(module, "h", 102L);
    }

    @Test
    public void restTupleCanBeIterated() {
      var module = run("""
          def total(*r):
              s = 0
              for x in r:
                  s += x
              return s
          t0 = total()
          t1 = total(5)
          t2 = total(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
          """);
      assertGlobal(module, "t0", 0L);
      assertGlobal(module, "t1", 5L);
      assertGlobal(module, "t2", 55L);
    }

    @Test
    public void sameFunctionCalledFromSitesWithDifferentArgumentCounts() {
      var module = run("""
          def f(a, *r):
              return r
          t1 = f(1)
          t2 = f(1, 2)
          t3 = f(1, 2, 3)
          t4 = f(1, 2, 3, 4)
          t5 = f(1, 2, 3, 4, 5)
          t6 = f(1, 2, 3, 4, 5, 6)
          """);
      assertGlobal(module, "t1", tuple());
      assertGlobal(module, "t2", tuple(2L));
      assertGlobal(module, "t3", tuple(2L, 3L));
      assertGlobal(module, "t4", tuple(2L, 3L, 4L));
      assertGlobal(module, "t5", tuple(2L, 3L, 4L, 5L));
      assertGlobal(module, "t6", tuple(2L, 3L, 4L, 5L, 6L));
    }

    @Test
    public void restTupleIsNewForEveryCall() {
      var module = run("""
          def f(*r):
              return r
          a = f(1, 2)
          b = f(1, 2)
          c = f(3)
          """);
      assertGlobal(module, "a", tuple(1L, 2L));
      assertGlobal(module, "b", tuple(1L, 2L));
      assertGlobal(module, "c", tuple(3L));
    }

    @Test
    public void restValuesKeepTheirTypes() {
      var module = run("""
          def f(*r):
              return r
          t = f(1, 2.5, 'a', True, None, 10 ** 30)
          """);
      assertGlobal(module, "t",
          tuple(1L, 2.5, "a", true, PyNone.INSTANCE, BigInteger.TEN.pow(30)));
    }

    @Test
    public void missingFixedArgumentOfARestFunction() {
      assertEquals("f() missing 1 required positional argument: 'a'",
          assertTypeErrorMessage("""
              def f(a, *r):
                  return a
              f()
              """));
      assertEquals("f() missing 1 required positional argument: 'b'",
          assertTypeErrorMessage("""
              def f(a, b, *r):
                  return a
              f(1)
              """));
      assertEquals("f() missing 2 required positional arguments: 'a' and 'b'",
          assertTypeErrorMessage("""
              def f(a, b, *r):
                  return a
              f()
              """));
    }

    @Test
    public void restFunctionAndPlainFunctionAtOneSiteWithMatchingArity() {
      var module = run("""
          def apply2(fn, a, b):
              return fn(a, b)
          def plain(a, b):
              return a + b
          def with_rest(a, b, *r):
              return a * b
          def only_rest(*r):
              return r
          x = apply2(plain, 3, 4)
          y = apply2(with_rest, 3, 4)
          z = apply2(only_rest, 3, 4)
          x2 = apply2(plain, 5, 6)
          z2 = apply2(only_rest, 5, 6)
          """);
      assertGlobal(module, "x", 7L);
      assertGlobal(module, "y", 12L);
      assertGlobal(module, "z", tuple(3L, 4L));
      assertGlobal(module, "x2", 11L);
      assertGlobal(module, "z2", tuple(5L, 6L));
    }

    @Test
    public void restParameterIsCapturedByANestedFunction() {
      var source = """
          def keep(*r):
              def get():
                  return r
              return get
          t = keep(1, 2, 3)()
          e = keep()()
          """;
      var module = run(source);
      assertGlobal(module, "t", tuple(1L, 2L, 3L));
      assertGlobal(module, "e", tuple());
    }

    @Test
    public void nestedFunctionsWithRestParametersAtEveryLevel() {
      var source = """
          def outer(a, *ra):
              def mid(b, *rb):
                  def inner(c, *rc):
                      return a * 100 + b * 10 + c
                  return inner(3, 9, 9)
              return mid(2, 8)
          r = outer(1, 7)
          """;
      assertEquals(123L, eval(source, "r"));
    }

    @Test
    public void keywordArgumentsWithRestParameter() {
      var module = run("""
          def make(k):
              def collect(a, b, c, *rest):
                  total = k + a * 100 + b * 10 + c
                  for x in rest:
                      total += x
                  return total
              return collect
          
          def apply(fn):
              return fn(1, c=3, b=2)
          
          def plain(a, b, c, *rest):
              total = a * 100 + b * 10 + c
              for x in rest:
                  total += x
              return total
          
          r0 = apply(plain)
          r1 = apply(make(1000))
          """);

      assertGlobal(module, "r0", 123L);
      assertGlobal(module, "r1", 1123L);
    }

    @Test
    public void defaultArgumentBeforeRestParameter() {
      var module = run("""
          def f(a, b=10, *rest):
              total = b
              for value in rest:
                  total += value
              return total
          r0 = f(1)
          r1 = f(1, 2, 3, 4)
          r2 = f(1, b=5)
          """);
      assertGlobal(module, "r0", 10L);
      assertGlobal(module, "r1", 9L);
      assertGlobal(module, "r2", 5L);
    }
  }


  @Nested
  public final class CapturedValues {

    @ParameterizedTest(name = "{0} captured values")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 8, 20, 60, 120})
    public void manyCapturedValues(int k) {
      var params = csv(k, i -> "c" + i);
      var sum = "x" + IntStream.range(0, k).mapToObj(i -> " + c" + i).collect(Collectors.joining());
      var args = csv(k, i -> String.valueOf(i + 1));
      var source = "def make(" + params + "):\n    def get(x):\n        return " + sum + "\n    return get\n"
          + "f = make(" + args + ")\nr1 = f(1000)\nr2 = f(2000)\n";
      var module = run(source);
      var captured = k * (k + 1L) / 2;
      assertGlobal(module, "r1", 1000L + captured);
      assertGlobal(module, "r2", 2000L + captured);
    }

    @Test
    public void tooManyCapturedValuesUseTheDynamicDefaultsWithRestAndKeywordOnly() {
      var params = csv(210, i -> "c" + i);
      var sum = "c0" + IntStream.range(1, 210).mapToObj(i -> " + c" + i).collect(Collectors.joining());
      var args = csv(210, i -> String.valueOf(i + 1));
      var source = "def make(" + params + "):\n"
          + "    def f(a, *r, kw=c5):\n"
          + "        return (a, r, kw, " + sum + ")\n"
          + "    return f\n"
          + "def apply(fn):\n"
          + "    return fn(1, 2, 3)\n"
          + "f = make(" + args + ")\n"
          + "r1 = apply(f)\n";
      var module = run(source);
      assertGlobal(module, "r1", tuple(1L, tuple(2L, 3L), 6L, 22155L));
    }

    @Test
    public void capturedValuesKeepTheirTypes() {
      var module = run("""
          def box(v):
              def get():
                  return v
              return get
          s = box('abc')()
          f = box(2.5)()
          b = box(True)()
          n = box(None)()
          big = box(123456789012345678901234567890)()
          same = box(box)()
          """);
      assertGlobal(module, "s", "abc");
      assertGlobal(module, "f", 2.5);
      assertGlobal(module, "b", true);
      assertSame(PyNone.INSTANCE, module.getGlobal("n"));
      assertGlobal(module, "big", new BigInteger("123456789012345678901234567890"));
      assertSame(module.getGlobal("box"), module.getGlobal("same"));
    }

    @Test
    public void capturedParameterAndCapturedLocalTogether() {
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
    public void captureTravelsThroughSeveralLevels() {
      var source = """
          def outer(a):
              def mid(b):
                  def inner(c):
                      return a * 100 + b * 10 + c
                  return inner
              return mid
          r = outer(1)(2)(3)
          """;
      assertEquals(123L, eval(source, "r"));
    }

    @Test
    public void closuresOfOneDefKeepIndependentCapturesAtSeparateSites() {
      var module = run("""
          def make(k):
              def add(x):
                  return x + k
              return add
          a = make(1)
          b = make(2)
          r1 = a(10)
          r2 = b(10)
          r3 = a(10)
          r4 = b(10)
          """);
      assertGlobal(module, "r1", 11L);
      assertGlobal(module, "r2", 12L);
      assertGlobal(module, "r3", 11L);
      assertGlobal(module, "r4", 12L);
    }

    @Test
    public void closureReceivedAsArgumentIsCalledAtAnInnerSite() {
      var source = """
          def apply_n(fn, n, x):
              i = 0
              while i < n:
                  x = fn(x)
                  i += 1
              return x
          def adder(k):
              def add(x):
                  return x + k
              return add
          r = apply_n(adder(3), 10, 0)
          """;
      assertEquals(30L, eval(source, "r"));
    }

    @Test
    public void closuresCapturingFunctionsAreComposed() {
      var module = run("""
          def inc(x):
              return x + 1
          def dbl(x):
              return x * 2
          def compose(f, g):
              def h(x):
                  return f(g(x))
              return h
          a = compose(inc, dbl)
          b = compose(dbl, inc)
          r1 = a(5)
          r2 = b(5)
          """);
      assertGlobal(module, "r1", 11L);
      assertGlobal(module, "r2", 12L);
    }

    @Test
    public void closureWithRestAndCapture() {
      var module = run("""
          def make(k):
              def total(*r):
                  s = k
                  for x in r:
                      s += x
                  return s
              return total
          a = make(100)
          b = make(1000)
          ra = a(1, 2, 3)
          rb = b()
          rc = b(1, 2, 3, 4, 5, 6)
          """);
      assertGlobal(module, "ra", 106L);
      assertGlobal(module, "rb", 1000L);
      assertGlobal(module, "rc", 1021L);
    }

    @Test
    public void capturedSelfRecursionInASingleClosure() {
      var source = """
          def make(base):
              def fact(n):
                  if n <= 1:
                      return base
                  return n * fact(n - 1)
              return fact
          r = make(2)(5)
          """;
      assertEquals(240L, eval(source, "r"));
    }

    @Test
    public void closureInsideAFunctionCalledManyTimes() {
      var source = """
          def make(k):
              def add(x):
                  return x + k
              return add
          def run(n):
              total = 0
              i = 0
              while i < n:
                  f = make(7)
                  total = f(total)
                  i += 1
              return total
          r = run(50)
          """;
      assertEquals(350L, eval(source, "r"));
    }

    @Test
    public void defaultValueAndCapturedValueAreIndependent() {
      var module = run("""
          def make(base):
              initial = base * 10
              def add(value=initial):
                  return base + value
              return add
          a = make(1)
          b = make(2)
          r0 = a()
          r1 = b()
          r2 = a(5)
          """);
      assertGlobal(module, "r0", 11L);
      assertGlobal(module, "r1", 22L);
      assertGlobal(module, "r2", 6L);
    }
  }

  // ========================================================================================== same code, other captures

  /// Several closures made by one `def` share their code but not their captured values nor their `self`.
  /// They go through one call site, so the site must dispatch on the code but pass the values of the callee.
  @Nested
  public final class SameCodeDifferentCaptures {

    @ParameterizedTest(name = "{0} closures of one def")
    @ValueSource(ints = {2, 3, 4, 5, 6, 9})
    public void closuresOfOneDefAtOneSite(int n) {
      var module = run(sameCode(n));
      for (var round = 0; round < 3; round++) {
        for (var i = 0; i < n; i++) {
          assertGlobal(module, "r" + round + "_" + i, 1L + 1000L * i);
        }
      }
    }

    @Test
    public void twoClosuresAlternatingInALoop() {
      var source = """
          def make(k):
              def add(x):
                  return x + k
              return add

          def apply(fn, v):
              return fn(v)

          a = make(1)
          b = make(100)
          i = 0
          total = 0
          while i < 200:
              total = apply(a, total)
              total = apply(b, total)
              i += 1
          """;
      assertEquals(20200L, eval(source, "total"));
    }

    @Test
    public void twoDefsWithTwoClosuresEach() {
      var module = run("""
          def make1(k):
              def add(x):
                  return x + k
              return add
          def make2(k):
              def mul(x):
                  return x * k
              return mul
          def apply(fn, v):
              return fn(v)
          a = make1(10)
          b = make1(20)
          c = make2(3)
          d = make2(4)
          r1 = apply(a, 1)
          r2 = apply(c, 1)
          r3 = apply(b, 1)
          r4 = apply(d, 1)
          r5 = apply(a, 1)
          r6 = apply(d, 1)
          """);
      assertGlobal(module, "r1", 11L);
      assertGlobal(module, "r2", 3L);
      assertGlobal(module, "r3", 21L);
      assertGlobal(module, "r4", 4L);
      assertGlobal(module, "r5", 11L);
      assertGlobal(module, "r6", 4L);
    }

    @Test
    public void closureCreatedAndCalledAtTheSameSiteInALoop() {
      var source = """
          def make(k):
              def add(x):
                  return x + k
              return add
          i = 0
          total = 0
          while i < 5:
              total += make(i)(10)
              i += 1
          """;
      assertEquals(60L, eval(source, "total"));
    }

    @Test
    public void closureCreatedAndCalledInsideAFunction() {
      var source = """
          def make(k):
              def add(x):
                  return x + k
              return add
          def run():
              total = 0
              i = 0
              while i < 6:
                  total += make(i)(100)
                  i += 1
              return total
          r = run()
          """;
      assertEquals(615L, eval(source, "r"));
    }

    @Test
    public void applyNWithTwoClosures() {
      var module = run("""
          def apply_n(fn, n, x):
              i = 0
              while i < n:
                  x = fn(x)
                  i += 1
              return x
          def adder(k):
              def add(x):
                  return x + k
              return add
          a = apply_n(adder(3), 10, 0)
          b = apply_n(adder(5), 10, 0)
          c = apply_n(adder(3), 10, 0)
          """);
      assertGlobal(module, "a", 30L);
      assertGlobal(module, "b", 50L);
      assertGlobal(module, "c", 30L);
    }

    @Test
    public void applyNWithTwoClosures2() {
      var module = run("""
          def apply_n(fn, n, x):
              i = 0
              while i < n:
                  x = fn(x)
                  i = i + 1
              return x
          def adder(k):
              def add(x):
                  return x + k
              return add
          a = apply_n(adder(3), 10, 0)
          b = apply_n(adder(5), 10, 0)
          c = apply_n(adder(3), 10, 0)
          """);
      assertGlobal(module, "a", 30L);
      assertGlobal(module, "b", 50L);
      assertGlobal(module, "c", 30L);
    }

    @Test
    public void recursiveClosuresWithDifferentCaptures() {
      var module = run("""
          def make(base):
              def fact(n):
                  if n <= 1:
                      return base
                  return n * fact(n - 1)
              return fact
          def apply(fn, v):
              return fn(v)
          a = apply(make(1), 5)
          b = apply(make(2), 5)
          c = apply(make(1), 5)
          """);
      assertGlobal(module, "a", 120L);
      assertGlobal(module, "b", 240L);
      assertGlobal(module, "c", 120L);
    }

    @Test
    public void composedClosuresOfOneDef() {
      var module = run("""
          def inc(x):
              return x + 1
          def dbl(x):
              return x * 2
          def compose(f, g):
              def h(x):
                  return f(g(x))
              return h
          def apply(fn, v):
              return fn(v)
          a = compose(inc, dbl)
          b = compose(dbl, inc)
          c = compose(inc, inc)
          r1 = apply(a, 5)
          r2 = apply(b, 5)
          r3 = apply(c, 5)
          r4 = apply(a, 5)
          """);
      assertGlobal(module, "r1", 11L);
      assertGlobal(module, "r2", 12L);
      assertGlobal(module, "r3", 7L);
      assertGlobal(module, "r4", 11L);
    }

    @Test
    public void curriedClosures() {
      var module = run("""
          def curry(a):
              def f1(b):
                  def f2(c):
                      return a * 100 + b * 10 + c
                  return f2
              return f1
          def apply(fn, v):
              return fn(v)
          x = curry(1)
          y = curry(4)
          rx = apply(apply(x, 2), 3)
          ry = apply(apply(y, 5), 6)
          rx2 = apply(apply(x, 7), 8)
          """);
      assertGlobal(module, "rx", 123L);
      assertGlobal(module, "ry", 456L);
      assertGlobal(module, "rx2", 178L);
    }

    @Test
    public void closuresWithRestParameterAtOneSite() {
      var module = run("""
          def make(k):
              def total(*r):
                  s = k
                  for x in r:
                      s += x
                  return s
              return total
          def apply(fn, v):
            return fn(v)
          a = make(100)
          b = make(1000)
          r1 = apply(a, 5)
          r2 = apply(b, 5)
          r3 = apply(a, 6)
          """);
      assertGlobal(module, "r1", 105L);
      assertGlobal(module, "r2", 1005L);
      assertGlobal(module, "r3", 106L);
    }

    @Test
    public void closuresOfOneDefWithKeywordArguments() {
      var module = run("""
          def make(k):
              def add(a, b, c):
                  return a * 100 + b * 10 + c + k
              return add
          
          def apply(fn):
              return fn(c=3, a=1, b=2)
          
          x0 = make(0)
          x1 = make(1000)
          x2 = make(2000)
          x3 = make(3000)
          x4 = make(4000)
          
          r0 = apply(x0)
          r1 = apply(x1)
          r2 = apply(x2)
          r3 = apply(x3)
          r4 = apply(x4)
          r5 = apply(x0)
          r6 = apply(x3)
          """);

      assertGlobal(module, "r0", 123L);
      assertGlobal(module, "r1", 1123L);
      assertGlobal(module, "r2", 2123L);
      assertGlobal(module, "r3", 3123L);
      assertGlobal(module, "r4", 4123L);
      assertGlobal(module, "r5", 123L);
      assertGlobal(module, "r6", 3123L);
    }

    @Test
    public void closuresOfOneDefKeepTheirDefaultsAndCapturesAtOneSite() {
      var module = run("""
          def make(k):
              def add(value=k * 10):
                  return value + k
              return add
          def apply(fn):
              return fn()
          a = make(1)
          b = make(2)
          r0 = apply(a)
          r1 = apply(b)
          r2 = apply(a)
          """);
      assertGlobal(module, "r0", 11L);
      assertGlobal(module, "r1", 22L);
      assertGlobal(module, "r2", 11L);
    }
  }


  @Nested
  public final class GlobalRebinding {

    @ParameterizedTest(name = "{0} successive definitions, warm")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 10})
    public void warmRebinding(int n) {
      var module = run(rebinding(n, true));
      for (var k = 0; k < n; k++) {
        assertGlobal(module, "r" + k, 100L + k);
      }
    }

    @ParameterizedTest(name = "{0} successive definitions, cold")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 10})
    public void coldRebinding(int n) {
      var module = run(rebinding(n, false));
      for (var k = 0; k < n; k++) {
        assertGlobal(module, "r" + k, 100L + k);
      }
    }

    @Test
    public void globalIsLookedUpAtCallTime() {
      var module = run("""
          def a():
              return b()
          def b():
              return 7
          r = a()
          """);
      assertGlobal(module, "r", 7L);
    }

    @Test
    public void globalReboundToANonFunctionAndBack() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def f(x):
              return x + 1
          def g(v):
              return f(v)
          a = g(1)
          """);

      runIn(ctx, """
          f = 5
          """);
      var e = assertThrows(PyTypeError.class, () -> runIn(ctx, "b = g(1)"));
      assertEquals("'int' object is not callable", e.getMessage());

      runIn(ctx, """
          def f(x):
              return x + 10
          c = g(1)
          """);
      assertGlobal(ctx, "a", 2L);
      assertGlobal(ctx, "c", 11L);
    }

    @Test
    public void undefinedGlobalFunctionIsANameError() {
      assertThrows(PyNameError.class, () -> run("""
          def g():
              return nowhere()
          g()
          """));
    }

    @Test
    public void aliasKeepsTheOldFunctionAfterRebinding() {
      var module = run("""
          def f():
              return 1
          old = f
          def f():
              return 2
          a = old()
          b = f()
          """);
      assertGlobal(module, "a", 1L);
      assertGlobal(module, "b", 2L);
    }

    @Test
    public void reboundGlobalFunctionUsesItsNewDefaults() {
      var module = run("""
          def f(value, offset=1):
              return value + offset
          def apply(value):
              return f(value)
          before = apply(10)
          def f(value, offset=100):
              return value + offset
          after = apply(10)
          """);
      assertGlobal(module, "before", 11L);
      assertGlobal(module, "after", 110L);
    }
  }


  /// A `def` executed several times creates several function values sharing one compiled body.
  @Nested
  public final class FunctionsDefinedInLoops {

    @ParameterizedTest(name = "{0} function values, module level")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 10, 30})
    public void moduleLevelDefInALoop(int n) {
      var source = """
          def apply(fn, v):
              return fn(v)
          total = 0
          for c in '""" + "a".repeat(n) + """
          ':
              def inc(x):
                  return x + 1
              total = apply(inc, total)
          """;
      assertEquals((long) n, eval(source, "total"));
    }

    @ParameterizedTest(name = "{0} function values, inside a function")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 10, 30})
    public void defInALoopInsideAFunction(int n) {
      var source = """
          def apply(fn, v):
              return fn(v)
          def run():
              total = 0
              for c in '""" + "a".repeat(n) + """
          ':
                  def inc(x):
                      return x + 1
                  total = apply(inc, total)
              return total
          r = run()
          """;
      assertEquals((long) n, eval(source, "r"));
    }

    @Test
    public void functionValuesFromOneDefAreCalledThroughTheSameSiteSeveralTimes() {
      var source = """
          def apply(fn, v):
              return fn(v)
          def make():
              def f(x):
                  return x + 1
              return f
          a = make()
          b = make()
          c = make()
          r = apply(a, 0) + apply(b, 0) + apply(c, 0) + apply(a, 0) + apply(c, 0) + apply(b, 0)
          """;
      assertEquals(6L, eval(source, "r"));
    }

    @Test
    public void manyFunctionValuesFromOneDefWithoutCaptures() {
      var source = """
          def apply(fn, v):
              return fn(v)
          def make():
              def f(x):
                  return x + 1
              return f
          def run(n):
              total = 0
              i = 0
              while i < n:
                  total = apply(make(), total)
                  i += 1
              return total
          r = run(20)
          """;
      assertEquals(20L, eval(source, "r"));
    }

    @Test
    public void defaultsAreEvaluatedForEachDefinitionInALoop() {
      var module = run("""
          total = 0
          for i in range(5):
              def current(value=i):
                  return value
              total += current()
          """);
      assertGlobal(module, "total", 10L);
    }
  }


  @Nested
  public final class CallErrors {

    @Test
    public void missingArguments() {
      assertEquals("f() missing 1 required positional argument: 'b'",
          assertTypeErrorMessage("def f(a, b):\n    return a\nf(1)\n"));
      assertEquals("f() missing 2 required positional arguments: 'a' and 'b'",
          assertTypeErrorMessage("def f(a, b):\n    return a\nf()\n"));
      assertEquals("f() missing 3 required positional arguments: 'a', 'b', and 'c'",
          assertTypeErrorMessage("def f(a, b, c):\n    return a\nf()\n"));
      assertEquals("f() missing 2 required positional arguments: 'b' and 'c'",
          assertTypeErrorMessage("def f(a, b, c):\n    return a\nf(1)\n"));
    }

    @Test
    public void tooManyArguments() {
      assertEquals("f() takes 0 positional arguments but 1 was given",
          assertTypeErrorMessage("def f():\n    return 1\nf(1)\n"));
      assertEquals("f() takes 1 positional argument but 2 were given",
          assertTypeErrorMessage("def f(a):\n    return a\nf(1, 2)\n"));
      assertEquals("f() takes 2 positional arguments but 3 were given",
          assertTypeErrorMessage("def f(a, b):\n    return a\nf(1, 2, 3)\n"));
    }

    @Test
    public void wrongArityThroughASharedSite() {
      assertEquals("two() missing 1 required positional argument: 'b'",
          assertTypeErrorMessage("""
              def two(a, b):
                  return a
              def apply(fn, v):
                  return fn(v)
              apply(two, 1)
              """));
      assertEquals("none() takes 0 positional arguments but 1 was given",
          assertTypeErrorMessage("""
              def none():
                  return 1
              def apply(fn, v):
                  return fn(v)
              apply(none, 1)
              """));
    }

    @Test
    public void notCallableValues() {
      var cases = List.of(
          new String[] {"42", "int"},
          new String[] {"10 ** 30", "int"},
          new String[] {"1.5", "float"},
          new String[] {"True", "bool"},
          new String[] {"None", "NoneType"},
          new String[] {"'text'", "str"});
      for (var c : cases) {
        assertEquals("'" + c[1] + "' object is not callable",
            assertTypeErrorMessage("x = " + c[0] + "\nx()\n"), c[0]);
      }
    }

    @Test
    public void notCallableThroughASharedSite() {
      assertEquals("'str' object is not callable",
          assertTypeErrorMessage("""
              def apply(fn, v):
                  return fn(v)
              apply('text', 1)
              """));
    }

    @Test
    public void exceptionsOfTheBodyPropagateThroughSeveralFrames() {
      var source = """
          def inv(x):
              return 100 // x
          def middle(x):
              return inv(x) + 1
          def outer(x):
              return middle(x) + 1
          outer(0)
          """;
      assertThrows(PyZeroDivisionError.class, () -> run(source));
    }

    @Test
    public void exceptionsOfAClosureBodyPropagate() {
      var source = """
          def make(k):
              def div(x):
                  return k // x
              return div
          make(10)(0)
          """;
      assertThrows(PyZeroDivisionError.class, () -> run(source));
    }

    @Test
    public void argumentsAreEvaluatedBeforeTheArityCheck() {
      assertThrows(PyZeroDivisionError.class,
          () -> run("def f(a):\n    return a\nf(1 // 0, 2)\n"));
    }

    @Test
    public void unexpectedKeyword() {
      assertEquals(
          "f() got an unexpected keyword argument 'unknown'",
          assertTypeErrorMessage("""
          def f(a, b):
              return a
          f(unknown=1)
          """));
    }

    @Test
    public void multipleValuesForParameter() {
      assertEquals(
          "f() got multiple values for argument 'a'",
          assertTypeErrorMessage("""
          def f(a, b):
              return a
          f(1, a=2)
          """));
    }

    @Test
    public void missingArgumentWithKeywords() {
      assertEquals(
          "f() missing 1 required positional argument: 'b'",
          assertTypeErrorMessage("""
          def f(a, b):
              return a
          f(a=1)
          """));
    }

    @Test
    public void missingSeveralArgumentsWithKeywords() {
      assertEquals(
          "f() missing 2 required positional arguments: 'b' and 'c'",
          assertTypeErrorMessage("""
          def f(a, b, c):
              return a
          f(a=1)
          """));
    }

    @Test
    public void multipleValuesForDefaultedParameter() {
      assertEquals("f() got multiple values for argument 'b'",
          assertTypeErrorMessage("""
              def f(a, b=2):
                  return a + b
              f(1, 3, b=4)
              """));
    }
  }


  /// A call site that failed must stay usable: the failure must not link anything wrong.
  @Nested
  public final class CallSiteRecovery {

    @Test
    public void siteStaysUsableAfterTheCalleeRaised() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def inv(x):
              return 100 // x
          def apply(fn, v):
              return fn(v)
          a = apply(inv, 5)
          """);
      assertThrows(PyZeroDivisionError.class, () -> runIn(ctx, "b = apply(inv, 0)"));

      runIn(ctx, "c = apply(inv, 20)");
      assertGlobal(ctx, "a", 20L);
      assertGlobal(ctx, "c", 5L);
    }

    @Test
    public void wrongArityIsReportedEveryTimeAndDoesNotBreakTheSite() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def one(x):
              return x
          def two(a, b):
              return a
          def apply(fn, v):
              return fn(v)
          a = apply(one, 1)
          """);
      for (var i = 0; i < 3; i++) {
        var e = assertThrows(PyTypeError.class,
            () -> runIn(ctx, "x = apply(two, 1)"));
        assertEquals("two() missing 1 required positional argument: 'b'", e.getMessage());
      }

      runIn(ctx, "b = apply(one, 2)");
      assertGlobal(ctx, "b", 2L);
    }

    @Test
    public void nonCallableThenCallableAtTheSameSite() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def one(x):
              return x
          def apply(fn, v):
              return fn(v)
          a = apply(one, 1)
          """);
      var e = assertThrows(PyTypeError.class,
          () -> runIn(ctx, "x = apply(None, 1)"));
      assertEquals("'NoneType' object is not callable", e.getMessage());

      runIn(ctx, "b = apply(one, 2)");
      assertGlobal(ctx, "b", 2L);
    }

    @Test
    public void wrongArityAfterTheSiteBecamePolymorphic() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def f0(x):
              return x
          def f1(x):
              return x + 1
          def f2(x):
              return x + 2
          def two(a, b):
              return a
          def apply(fn, v):
              return fn(v)
          a = apply(f0, 0) + apply(f1, 0) + apply(f2, 0)
          """);
      assertThrows(PyTypeError.class, () -> runIn(ctx, "x = apply(two, 1)"));

      runIn(ctx, "b = apply(f2, 0) + apply(f1, 0) + apply(f0, 0)");
      assertGlobal(ctx, "a", 3L);
      assertGlobal(ctx, "b", 3L);
    }

    @Test
    public void exceptionInTheBodyOfOneCalleeDoesNotAffectTheOthers() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def good(x):
              return x + 1
          def bad(x):
              return x // 0
          def other(x):
              return x * 2
          def apply(fn, v):
              return fn(v)
          a = apply(good, 1) + apply(other, 1)
          """);
      assertThrows(PyZeroDivisionError.class, () -> runIn(ctx, "x = apply(bad, 1)"));

      runIn(ctx, "b = apply(good, 1) + apply(other, 1)");
      assertGlobal(ctx, "a", 4L);
      assertGlobal(ctx, "b", 4L);
    }

    @Test
    public void exceptionInsideNestedCallsLeavesInnerSitesUsable() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def inv(x):
              return 100 // x
          def middle(x):
              return inv(x) + 1
          a = middle(10)
          """);
      assertThrows(PyZeroDivisionError.class, () -> runIn(ctx, "x = middle(0)\n"));
      runIn(ctx, "b = middle(50)\n");
      assertGlobal(ctx, "a", 11L);
      assertGlobal(ctx, "b", 3L);
    }

    @Test
    public void megamorphicKeywordCallReportsErrorsAndRecovers() {
      var ctx = new ModuleContext();
      var builder = new StringBuilder();

      for (var i = 0; i < 8; i++) {
        builder.append("def f").append(i).append("(a, b, c):\n")
            .append("    return a * 100 + b * 10 + c + ")
            .append(i * 1000).append('\n');
      }

      builder.append("""
          def apply(fn):
              return fn(c=3, a=1, b=2)
          """);

      for (var i = 0; i < 8; i++) {
        builder.append("r").append(i)
            .append(" = apply(f").append(i).append(")\n");
      }

      runIn(ctx, builder.toString());

      // The site is now megamorphic.
      var e = assertThrows(PyTypeError.class, () ->
          runIn(ctx, """
              def wrong(x, y, z):
                  return x
              bad = apply(wrong)
              """));

      assertEquals(
          "wrong() got an unexpected keyword argument 'c'",
          e.getMessage()
      );

      // A valid callee must still work afterward.
      runIn(ctx, "ok = apply(f7)\n");

      assertGlobal(ctx, "ok", 7123L);
    }

    @Test
    public void defaultedCalleeStillWorksAfterAnotherCalleeThrows() {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def add(x, amount=10):
              return x + amount
          def divide(x, divisor=0):
              return x // divisor
          def apply(fn, value):
              return fn(value)
          before = apply(add, 1)
          """);

      assertThrows(PyZeroDivisionError.class,
          () -> runIn(ctx, "bad = apply(divide, 1)"));

      runIn(ctx, "after = apply(add, 2)");
      assertGlobal(ctx, "before", 11L);
      assertGlobal(ctx, "after", 12L);
    }
  }


  @Nested
  public final class KeywordCalls {

    @Test
    public void monomorphic() {
      for (var captured : List.of(false, true)) {
        for (var shape : CallShape.ALL) {
          checkKeywordDispatch(1, captured, shape, false);
          checkKeywordDispatch(1, captured, shape, true);
        }
      }
    }

    @Test
    public void polymorphic() {
      for (var captured : List.of(false, true)) {
        for (var shape : CallShape.ALL) {
          checkKeywordDispatch(4, captured, shape, false);
          checkKeywordDispatch(4, captured, shape, true);
        }
      }
    }

    @Test
    public void megamorphic() {
      for (var captured : List.of(false, true)) {
        for (var shape : CallShape.ALL) {
          checkKeywordDispatch(8, captured, shape, false);
          checkKeywordDispatch(8, captured, shape, true);
        }
      }
    }

    @ParameterizedTest(name = "{0} callees seen before")
    @ValueSource(ints = {0, 1, 4, 5, 8})
    public void keywordsOnAFixedArityBuiltin(int n) {
      assertEquals("abs() takes no keyword arguments",
          assertTypeErrorMessage(builtinKeywordSource(n, "apply(abs)\n")));
    }

    @ParameterizedTest(name = "{0} callees seen before")
    @ValueSource(ints = {0, 1, 4, 5, 8})
    public void tooManyPositionalWithKeywordsIsTheSameEverywhere(int n) {
      var source = builtinKeywordSource(n, """
      def one(a):
          return a
      apply(one)
      """);
      assertEquals("one() got an unexpected keyword argument 'x'", assertTypeErrorMessage(source));
    }

    @Test
    public void keywordCallUsesDefaultsForOmittedParameters() {
      var module = run("""
          def f(a, b=10, c=100):
              return a * 100 + b * 10 + c
          def apply(fn):
              return fn(c=3, a=1)
          r0 = apply(f)
          r1 = f(2, b=5)
          """);
      assertGlobal(module, "r0", 203L);
      assertGlobal(module, "r1", 350L);
    }
  }


  @Nested
  public final class KeywordRestParameters {

    @Test
    public void collectsEveryKeywordInCallOrder() {
      var module = run("""
          def f(**kw):
              return kw
          def keys(**kw):
              s = ''
              for k in kw:
                  s += k
              return s
          a = f()
          b = f(x=1, y=2)
          order = keys(b=1, a=2, c=3)
          """);
      assertGlobal(module, "a", dict());
      assertGlobal(module, "b", dict("x", 1L, "y", 2L));
      assertGlobal(module, "order", "bac");
    }

    @Test
    public void namedParametersTakeTheirKeywordsAndTheRestGoesToTheDict() {
      var module = run("""
          def f(a, b=2, **kw):
              return a * 100 + b * 10 + len(kw)
          r0 = f(1)
          r1 = f(1, x=5)
          r2 = f(1, b=3, x=5, y=6)
          r3 = f(b=3, x=5, a=1)
          r4 = f(a=1)
          """);
      assertGlobal(module, "r0", 120L);
      assertGlobal(module, "r1", 121L);
      assertGlobal(module, "r2", 132L);
      assertGlobal(module, "r3", 131L);
      assertGlobal(module, "r4", 120L);
    }

    @Test
    public void withRestParameter() {
      var module = run("""
          def f(a, *r, **kw):
              return [a, r, kw]
          r0 = f(1)
          r1 = f(1, 2, 3, x=4)
          """);
      assertGlobal(module, "r0", new PyList<>(1L, tuple(), dict()));
      assertGlobal(module, "r1", new PyList<>(1L, tuple(2L, 3L), dict("x", 4L)));
    }

    @Test
    public void everyCallGetsItsOwnMutableDict() {
      var module = run("""
          def f(**kw):
              kw['n'] = 1
              return kw
          a = f()
          b = f()
          c = f(m=2)
          """);
      assertNotSame(module.getGlobal("a"), module.getGlobal("b"));
      assertGlobal(module, "a", dict("n", 1L));
      assertGlobal(module, "b", dict("n", 1L));
      assertGlobal(module, "c", dict("m", 2L, "n", 1L));
    }

    @Test
    public void errors() {
      var prefix = "def f(a, **kw):\n    return a\n";
      assertEquals("f() got multiple values for argument 'a'",
          assertTypeErrorMessage(prefix + "f(1, a=2)\n"));
      assertEquals("f() missing 1 required positional argument: 'a'",
          assertTypeErrorMessage(prefix + "f(x=1)\n"));
      assertEquals("f() takes 1 positional argument but 2 were given",
          assertTypeErrorMessage(prefix + "f(1, 2, x=3)\n"));
      assertEquals("f() takes 1 positional argument but 2 were given",
          assertTypeErrorMessage(prefix + "f(1, 2)\n"));
    }

    @Test
    public void withoutKeywordRestUnknownKeywordsStillFail() {
      assertEquals("f() got an unexpected keyword argument 'x'",
          assertTypeErrorMessage("def f(a):\n    return a\nf(1, x=2)\n"));
    }

    @ParameterizedTest(name = "{0} callees at one site")
    @ValueSource(ints = {1, 2, 4, 5, 8})
    public void dispatchThroughASharedSite(int n) {
      var module = run(keywordRestDispatchSource(n));
      for (var round = 0; round < 2; round++) {
        for (var i = 0; i < n; i++) {
          assertGlobal(module, "k" + round + "_" + i, 21L + 100L * i);
          assertGlobal(module, "p" + round + "_" + i, 1L + 100L * i);
        }
      }
    }

    @Test
    public void closuresOfOneDefKeepTheirCapturesAndDefaults() {
      var module = run("""
          def make(k):
              def g(a, b=k, **kw):
                  return a * 100 + b * 10 + len(kw)
              return g
          def apply(fn):
              return fn(1, z=0)
          def apply2(fn):
              return fn(1, b=5, z=0, w=1)
          c1 = make(1)
          c2 = make(2)
          c3 = make(3)
          r = [apply(c1), apply(c2), apply(c3), apply(c1)]
          s = [apply2(c1), apply2(c2)]
          """);
      assertGlobal(module, "r", new PyList<Object>(111L, 121L, 131L, 111L));
      assertGlobal(module, "s", new PyList<Object>(152L, 152L));
    }

    @Test
    public void capturedValuesAndKeywordRest() {
      var module = run("""
          def make(k):
              def g(**kw):
                  return k + len(kw)
              return g
          def apply(fn):
              return fn(x=1)
          r = [apply(make(10)), apply(make(20)), make(5)()]
          """);
      assertGlobal(module, "r", new PyList<Object>(11L, 21L, 5L));
    }

    @Test
    public void pyFunctionCallAndDirectMethodHandle() throws Throwable {
      var f = (PyFunction) run("def f(a, **kw):\n    return kw\n").getGlobal("f");
      assertEquals(dict(), f.call(1L));
      var mh = f.createDirectMethodHandle(MethodType.methodType(Object.class, Object.class));
      assertEquals(dict(), (Object) mh.invokeExact((Object) 1L));
    }
  }


  @Nested
  public final class Concurrency {

    @Test
    @Timeout(120)
    public void threadsSharingCallSitesAndFunctions() throws Throwable {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def f0(x):
              return x + 1
          def f1(x):
              return x + 2
          def f2(x):
              return x + 3
          def apply(fn, v):
              return fn(v)
          def work(n):
              total = 0
              i = 0
              while i < n:
                  total = apply(f0, total)
                  total = apply(f1, total)
                  total = apply(f2, total)
                  i += 1
              return total
          """);
      var threads = 8;
      try (var pool = Executors.newFixedThreadPool(threads)) {
        var futures = new ArrayList<Future<Object>>();
        for (var t = 0; t < threads; t++) {
          var name = "result" + t;
          futures.add(pool.submit(() -> {
            runIn(ctx, name + " = work(500)");
            return ctx.getGlobal(name);
          }));
        }
        for (var future : futures) {
          assertEquals(3000L, future.get());
        }
      }
    }

    @Test
    @Timeout(120)
    public void threadsCompilingTheSameFunctionBodyAtTheSameTime() throws Throwable {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def fib(n):
              if n < 2:
                  return n
              return fib(n - 1) + fib(n - 2)
          """);
      var threads = 8;
      try (var pool = Executors.newFixedThreadPool(threads)) {
        var futures = new ArrayList<Future<Object>>();
        for (var t = 0; t < threads; t++) {
          var name = "fib" + t;
          futures.add(pool.submit(() -> {
            runIn(ctx, name + " = fib(15)");
            return ctx.getGlobal(name);
          }));
        }
        for (var future : futures) {
          assertEquals(610L, future.get());
        }
      }
    }

    @Test
    @Timeout(120)
    public void threadsCallingThroughASiteWithDefaultArguments() throws Throwable {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def add(x, amount=1):
              return x + amount
          def apply(fn, value):
              return fn(value)
          """);

      var threads = 8;
      try (var pool = Executors.newFixedThreadPool(threads)) {
        var futures = new ArrayList<Future<Object>>();
        for (var t = 0; t < threads; t++) {
          var name = "defaultResult" + t;
          futures.add(pool.submit(() -> {
            runIn(ctx, name + " = apply(add, 0)");
            return ctx.getGlobal(name);
          }));
        }
        for (var future : futures) {
          assertEquals(1L, future.get());
        }
      }
    }
  }


  @Nested
  public final class Speculation {

    /// Invokes a `(PyFunction self, Object x 1|2) -> Object` handle.
    private static Object invoke(PyFunction function, MethodHandle entry, Object... args) {
      try {
        return switch (args.length) {
          case 1 -> entry.invokeExact(function, (Object) args[0]);
          case 2 -> entry.invokeExact(function, (Object) args[0], (Object) args[1]);
          default -> throw new AssertionError();
        };
      } catch (RuntimeException | Error e) {
        throw e;
      } catch (Throwable e) {
        throw new UndeclaredThrowableException(e);
      }
    }

    /// A fake generic entry of type `(PyFunction self, Object x parameterCount) -> Object`
    /// that only returns its last argument.
    private static MethodHandle genericEntry(int parameterCount) {
      var parameters = new ArrayList<Class<?>>();
      parameters.add(PyFunction.class);
      for (var i = 0; i < parameterCount; i++) {
        parameters.add(Object.class);
      }
      return permuteArguments(identity(Object.class),
          methodType(Object.class, parameters),
          parameterCount);
    }

    /// A speculative call site over a fake generic entry, with the slots of `function`.
    private static FunctionSupport.SpeculativeCallSite newSite(PyFunction function, int parameterCount) {
      var slots = FunctionSupport.SpeculativeCallSite.slots(function.code);
      var genericEntry = genericEntry(parameterCount);
      return new FunctionSupport.SpeculativeCallSite(genericEntry, slots);
    }

    // -- guards

    @Test
    public void longPassesALongGuard() {
      var function = (PyFunction) run("def identity(x: int):\n    return x\n").getGlobal("identity");
      var site = newSite(function, 1);
      var guarded = site.getTarget();

      assertEquals(42L, invoke(function, site.dynamicInvoker(), 42L));  // Long passes the LONG guard
      assertSame(guarded, site.getTarget());                            // still speculative
    }

    @Test
    public void doublePassesADoubleGuardButAnIntegerDoesNot() {
      var function = (PyFunction) run("def identity(x: float):\n    return x\n").getGlobal("identity");
      var site = newSite(function, 1);
      var guarded = site.getTarget();

      assertEquals(2.5, invoke(function, site.dynamicInvoker(), 2.5));  // Double passes the DOUBLE guard
      assertSame(guarded, site.getTarget());

      invoke(function, site.dynamicInvoker(), 42L);                     // an integer does not pass
      assertNotSame(guarded, site.getTarget());                         // permanent fallback
    }

    @Test
    public void bigIntegerAndBooleanDoNotPassALongGuard() {
      var function = (PyFunction) run("def identity(x: int):\n    return x\n").getGlobal("identity");
      var site = newSite(function, 1);
      var guarded = site.getTarget();

      var big = new BigInteger("123456789012345678901234567890");
      assertEquals(big, invoke(function, site.dynamicInvoker(), big));  // BigInteger fails the LONG guard
      assertNotSame(guarded, site.getTarget());

      var generic = site.getTarget();
      assertEquals(Boolean.TRUE, invoke(function, site.dynamicInvoker(), Boolean.TRUE));  // generic identity
      assertSame(generic, site.getTarget());
      assertEquals(42L, invoke(function, site.dynamicInvoker(), 42L));  // the generic entry, forever
      assertSame(generic, site.getTarget());
    }

    @Test
    public void everyAnnotatedParameterMustPassTheGuard() {
      var function = (PyFunction) run("""
          def add(x: int, y: int):
              return x + y
          """).getGlobal("add");

      var site = newSite(function, 2);
      var guarded = site.getTarget();
      invoke(function, site.dynamicInvoker(), 10L, 20L);  // both parameters pass their guard
      assertSame(guarded, site.getTarget());

      var site2 = newSite(function, 2);
      var guarded2 = site2.getTarget();
      invoke(function, site2.dynamicInvoker(), 10L, 20.5);  // y does not pass its LONG guard
      assertNotSame(guarded2, site2.getTarget());

      var site3 = newSite(function, 2);
      var guarded3 = site3.getTarget();
      invoke(function, site3.dynamicInvoker(), 10.5, 20L);  // x does not pass its LONG guard
      assertNotSame(guarded3, site3.getTarget());
    }

    @Test
    public void speculationPreservesTheIdentityOfTheArguments() {
      var module = run("""
          def same(x: int, y):
              return x is y
          a = 1000
          result = same(a, a)
          """);
      assertGlobal(module, "result", true);
    }

    // -- call sites: the transition from speculative to generic execution

    @Test
    public void firstMismatchingCallFallsBackToTheGenericEntryForever() {
      var module = run("""
          def add(x: int, y: int):
              return x + y
          a = add(10, 20)
          b = add("hello", "world")
          c = add(30, 40)
          """);
      assertGlobal(module, "a", 30L);            // speculative path
      assertGlobal(module, "b", "helloworld");   // the guard fails, generic concatenation
      assertGlobal(module, "c", 70L);            // the generic entry, directly
    }

    @Test
    public void identityPreservesNormalPythonBehavior() {
      var module = run("""
          def identity(x: int):
              return x
          a = identity(42)
          b = identity("hello")
          c = identity(1 << 100)
          """);
      assertGlobal(module, "a", 42L);
      assertGlobal(module, "b", "hello");
      assertEquals(new BigInteger("1267650600228229401496703205376"), module.getGlobal("c"));
    }

    @Test
    public void annotationsDoNotSilenceAPythonTypeError() {
      var message = assertTypeErrorMessage("""
          def add(x: int, y: int):
              return x + y
          add(10, 20)
          add("hello", 20)
          """);
      assertTrue(message.contains("can only concatenate str"), message);
    }

    @Test
    public void keywordArgumentsAreSpeculated() {
      var module = run("""
          def add(x: int, y: int):
              return x + y
          r = add(x=10, y=20)
          """);
      assertGlobal(module, "r", 30L);
    }

    @Test
    public void defaultArgumentsAreSpeculated() {
      var module = run("""
          def add(x: int, y: int = 5):
              return x + y
          a = add(1)
          b = add(1, 2)
          """);
      assertGlobal(module, "a", 6L);
      assertGlobal(module, "b", 3L);
    }

    @Test
    public void aMismatchingDefaultValueFallsBackToTheGenericEntry() {
      var module = run("""
          def identity(x: int = "none"):
              return x
          a = identity()
          b = identity(42)
          """);
      assertGlobal(module, "a", "none");
      assertGlobal(module, "b", 42L);
    }

    @Test
    public void positionalOnlyAndKeywordOnlyParametersAreSpeculated() {
      var module = run("""
          def f(x: int, /, y: int, *, z: int):
              return x + y + z
          r = f(1, y=2, z=3)
          """);
      assertGlobal(module, "r", 6L);
    }

    @Test
    public void annotatedRestParameterDoesNotTriggerAScalarSpeculation() {
      var module = run("""
          def f(x: int, *rest: int):
              return rest
          r = f(1, 2, 3)
          """);
      assertGlobal(module, "r", tuple(2L, 3L));
    }

    @Test
    public void closuresWithCapturedValuesAreSpeculated() {
      var module = run("""
          def outer():
              factor = 2
              def scale(x: int):
                  return x * factor
              return scale
          scale = outer()
          a = scale(21)
          b = scale("ab")
          c = scale(10)
          """);
      assertGlobal(module, "a", 42L);        // speculative, the captured values precede self
      assertGlobal(module, "b", "abab");     // the guard fails, generic string repetition
      assertGlobal(module, "c", 20L);        // the generic entry
    }

    @Test
    public void functionInstancesFromTheSameDefHaveIndependentSpeculations() {
      var module = run("""
          def adder(n):
              def add(x: int):
                  return x * n
              return add
          a = adder(100)
          b = adder(200)
          r1 = a(1)
          r2 = b(2)
          r3 = a("ab")
          r4 = a(3)
          r5 = b(4)
          """);
      assertGlobal(module, "r1", 100L);              // speculative
      assertGlobal(module, "r2", 400L);              // speculative
      assertGlobal(module, "r3", "ab".repeat(100));  // a's call site falls back
      assertGlobal(module, "r4", 300L);              // a: the generic entry, forever
      assertGlobal(module, "r5", 800L);              // b: still speculative
    }

    @Test
    public void callsThroughAnotherFunctionUseTheSpeculativeEntry() {
      var module = run("""
          def add(x: int, y: int):
              return x + y
          def apply(fn, a, b):
              return fn(a, b)
          r = apply(add, 1, 2)
          """);
      assertGlobal(module, "r", 3L);
    }

    @Test
    public void directCallsThroughPyFunctionCallUseTheSpeculativeEntry() {
      var function = (PyFunction) run("""
          def add(x: int, y: int):
              return x + y
          """).getGlobal("add");
      assertEquals(30L, function.call(10L, 20L));                  // megamorphic thunk, speculative
      assertEquals("helloworld", function.call("hello", "world"));  // fallback to the generic entry
      assertEquals(70L, function.call(30L, 40L));                  // the generic entry, forever
    }

    // -- concurrency

    @Test
    @Timeout(120)
    public void threadsRacingOnTheFallbackInstallTheSameGenericTarget() throws Throwable {
      var function = (PyFunction) run("""
          def identity(x: int):
              return x
          """).getGlobal("identity");
      var threads = 8;
      var rounds = 100;
      try (var pool = Executors.newFixedThreadPool(threads)) {
        var futures = new ArrayList<Future<List<Object>>>();
        for (var t = 0; t < threads; t++) {
          var mismatch = (t % 2) == 1;
          futures.add(pool.submit(() -> {
            var results = new ArrayList<>(rounds);
            for (var i = 0; i < rounds; i++) {
              // half the threads fail the guard, the other half pass it
              var arg = mismatch ? (Object) ("s" + i) : (Object) (long) i;
              results.add(function.call(arg));
            }
            return results;
          }));
        }
        for (var t = 0; t < threads; t++) {
          var results = futures.get(t).get();
          for (var i = 0; i < rounds; i++) {
            var expected = (t % 2 == 1) ? (Object) ("s" + i) : (Object) (long) i;
            assertEquals(expected, results.get(i), "thread " + t + ", round " + i);
          }
        }
      }
      // after the race, the generic entry is executed forever
      assertEquals(42L, function.call(42L));
    }

    @Test
    @Timeout(120)
    public void threadsCallingAnnotatedFunctionsThroughSharedCallSites() throws Throwable {
      var ctx = new ModuleContext();
      runIn(ctx, """
          def f0(x: int):
              return x + 1
          def f1(x: int):
              return x + 2
          def apply(fn, v):
              return fn(v)
          def work(n):
              total = 0
              i = 0
              while i < n:
                  total = apply(f0, total)
                  total = apply(f1, total)
                  i += 1
              return total
          """);
      var threads = 8;
      try (var pool = Executors.newFixedThreadPool(threads)) {
        var futures = new ArrayList<Future<Object>>();
        for (var t = 0; t < threads; t++) {
          var name = "speculativeResult" + t;
          futures.add(pool.submit(() -> {
            runIn(ctx, name + " = work(500)");
            return ctx.getGlobal(name);
          }));
        }
        for (var future : futures) {
          assertEquals(1500L, future.get());
        }
      }
    }
  }
}