package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"--enable-preview"})
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Benchmark)
public class NBodyBenchmark {

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static final MethodHandle MAIN_MH;
  static {
    String source;
    try(var input = NBodyBenchmark.class.getResourceAsStream("nbody.py")) {
      if (input == null) {
        throw new AssertionError("nbody.py not found");
      }
      source = new String(input.readAllBytes());
    } catch (IOException e) {
      throw new AssertionError(e);
    }
    var main = (PyFunction) run(source).getGlobal("main");
    MAIN_MH = main.createDirectMethodHandle(MethodType.methodType(long.class));
  }

  @Benchmark
  public long lookup_local() throws Throwable {
    return (long) MAIN_MH.invokeExact(50_000_000L);
  }

  static void main() throws RunnerException {
    var opt = new OptionsBuilder()
        .include(NBodyBenchmark.class.getSimpleName())
        .build();
    new Runner(opt).run();
  }
}