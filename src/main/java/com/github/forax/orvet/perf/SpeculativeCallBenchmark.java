package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.lang.invoke.MethodHandle;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static java.lang.invoke.MethodType.methodType;

// Benchmarks the speculative call sites created from the parameter annotations `int` and
// `float` (see FunctionSupport.SpeculativeCallSite) against the generic function call path.
//
// The main question is whether HotSpot can inline through the MutableCallSite dynamic
// invoker, the guardWithTest, the Class.isInstance guards and the asType adaptations, to
// eliminate the boxing/unboxing of the speculated parameters. Inspect the generated
// assembly (``orvet --jmh SpeculativeCallBenchmark`` with -XX:+PrintCompilation
// -XX:+UnlockDiagnosticVMOptions -XX:+PrintInlining) before adding any specialization.
//
// The optimization is successful if a function called with stable, matching arguments
// behaves like the annotated primitive path, while a mismatching argument pays the guard
// cost only once (generic_after_fallback).
//
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"--enable-preview"})
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Benchmark)
public class SpeculativeCallBenchmark {
  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static PyFunction function(ModuleContext context, String name) {
    return (PyFunction) context.getGlobal(name);
  }

  private static final String ADD_SOURCE = """
      def id1(x):
          return x
      def id2(x):
          return x
      def add(a, b):
          return id1(a) + id2(b)
      """;

  private static final String ADD_ANNOTATED_SOURCE = """
      def id1(x: int):
          return x
      def id2(x: int):
          return x
      def add(a, b):
          return id1(a) + id2(b)
      """;


  private static final MethodHandle ADD_MH;
  private static final MethodHandle ADD_ANNOTATED_MH;

  static {
    ADD_MH = function(run(ADD_SOURCE), "add")
        .createDirectMethodHandle(methodType(Object.class, Object.class, Object.class));
    ADD_ANNOTATED_MH = function(run(ADD_ANNOTATED_SOURCE), "add")
        .createDirectMethodHandle(methodType(Object.class, Object.class, Object.class));
  }

  private List<Object> v1 = List.copyOf(Collections.nCopies(1_000, 41L));
  private List<Object> v2 = List.copyOf(Collections.nCopies(1_000, 12L));;

  @Benchmark
  public Object add() throws Throwable {
    return ADD_MH.invokeExact(v1.get(41), v2.get(12));
  }

  @Benchmark
  public Object add_annotated() throws Throwable {
    return ADD_ANNOTATED_MH.invokeExact(v1.get(41), v2.get(12));
  }

  static void main() throws RunnerException {
    var opt = new OptionsBuilder()
        .include(SpeculativeCallBenchmark.class.getSimpleName())
        .build();
    new Runner(opt).run();
  }
}
