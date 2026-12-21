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

// Java 28
//Benchmark                                Mode  Cnt   Score   Error  Units
//SpeculativeCallBenchmark.loop            avgt    5  67,427 ± 0,654  ns/op
//SpeculativeCallBenchmark.loop_annotated  avgt    5  62,739 ± 0,633  ns/op

// Java 28 --enable-preview
//Benchmark                                Mode  Cnt   Score   Error  Units
//SpeculativeCallBenchmark.loop            avgt    5  58,254 ± 0,667  ns/op
//SpeculativeCallBenchmark.loop_annotated  avgt    5  58,153 ± 0,537  ns/op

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

  private static final String LOOP_SOURCE = """
      def loop(limit):
          sum = 0;
          for i in range(0, limit):
              sum = sum + i;
          return sum;
      """;

  private static final String LOOP_ANNOTATED_SOURCE = """
      def loop(limit: int):
          sum = 0;
          for i in range(0, limit):
              sum = sum + i;
          return sum;
      """;


  private static final MethodHandle ADD_MH, ADD_ANNOTATED_MH;
  private static final MethodHandle LOOP_MH, LOOP_ANNOTATED_MH;

  static {
    ADD_MH = function(run(ADD_SOURCE), "add")
        .createDirectMethodHandle(methodType(Object.class, Object.class, Object.class));
    ADD_ANNOTATED_MH = function(run(ADD_ANNOTATED_SOURCE), "add")
        .createDirectMethodHandle(methodType(Object.class, Object.class, Object.class));
    LOOP_MH = function(run(LOOP_SOURCE), "loop")
        .createDirectMethodHandle(methodType(Object.class, Object.class));
    LOOP_ANNOTATED_MH = function(run(LOOP_ANNOTATED_SOURCE), "loop")
        .createDirectMethodHandle(methodType(Object.class, Object.class));
  }

  private List<Object> v1 = List.copyOf(Collections.nCopies(1_000, 41L));
  private List<Object> v2 = List.copyOf(Collections.nCopies(1_000, 12L));;

  //@Benchmark
  public Object add() throws Throwable {
    return ADD_MH.invokeExact(v1.get(41), v2.get(12));
  }

  //@Benchmark
  public Object add_annotated() throws Throwable {
    return ADD_ANNOTATED_MH.invokeExact(v1.get(41), v2.get(12));
  }

  @Benchmark
  public Object loop() throws Throwable {
    return LOOP_MH.invokeExact(v1.get(41));
  }

  @Benchmark
  public Object loop_annotated() throws Throwable {
    return LOOP_ANNOTATED_MH.invokeExact(v1.get(41));
  }

  static void main() throws RunnerException {
    var opt = new OptionsBuilder()
        .include(SpeculativeCallBenchmark.class.getSimpleName())
        .build();
    new Runner(opt).run();
  }
}
