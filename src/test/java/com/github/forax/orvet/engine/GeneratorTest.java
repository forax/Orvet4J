package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.SyntaxErrorException;
import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import com.github.forax.orvet.rt.error.PyStopIteration;
import com.github.forax.orvet.rt.error.PyValueError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.UndeclaredThrowableException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// End-to-end tests of generator functions: a function containing `yield` returns a lazy
/// iterator driven by the OpenJDK Continuation API.
public final class GeneratorTest {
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

  /// The elements of a module-level list, read after the script has run.
  private static List<Object> list(ModuleContext context, String name) {
    @SuppressWarnings("unchecked")
    var list = (PyList<Object>) context.getGlobal(name);
    var values = new ArrayList<Object>(list.size());
    for (var i = 0; i < list.size(); i++) {
      values.add(list.get(i));
    }
    return values;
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    assertThrows(PyStopIteration.class, () -> runIn(new ModuleContext(), """
        def gen():
            yield 1
        g = gen()
        next(g)
        res = next(g)
        """));
  }

  @Test
  public void builtinsConsumingIteratorsWorkOnGenerators() {
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    assertThrows(PyValueError.class, () -> runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    assertThrows(UnsupportedSyntaxException.class, () -> Engine.run(new ModuleContext(), """
        def gen():
            yield from [1, 2]
        """));
  }

  @Test
  public void yieldExpressionIsUnsupported() {
    assertThrows(UnsupportedSyntaxException.class, () -> Engine.run(new ModuleContext(), """
        def gen():
            value = yield 42
        """));
  }

  @Test
  public void yieldOutsideAFunctionIsRejectedAtParseTime() {
    assertThrows(SyntaxErrorException.class, () -> Engine.run(new ModuleContext(), "yield 1\n"));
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
}
