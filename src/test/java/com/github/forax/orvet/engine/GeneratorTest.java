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

  // -------------------------------------------------------------------
  // generator protocol: type, equality and containment
  // -------------------------------------------------------------------

  @Test
  public void typeOfAGeneratorIsTheGeneratorType() {
    var ctx = new ModuleContext();
    runIn(ctx, """
        def gen():
            yield 1
        res = str(type(gen()))
        """);
    assertEquals("<class 'generator'>", ctx.getGlobal("res"));
  }

  @Test
  public void generatorEqualityIsIdentity() {
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
        def gen():
            yield 1
            yield 2
            return 'done'
        g = gen()
        first = g.send(None)
        second = g.send('ignored')
        value = None
        try:
            g.send('also ignored')
        except StopIteration as e:
            value = e.value
        res = [first, second, value]
        """);
    assertEquals(List.of(1L, 2L, "done"), list(ctx, "res"));
  }

  @Test
  public void sendingANonNoneValueToAJustStartedGeneratorRaisesTypeError() {
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
    var ctx = new ModuleContext();
    runIn(ctx, """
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
