package com.github.forax.orvet.perf;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySlice;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import jep.Interpreter;
import jep.python.PyObject;

//Benchmark                                                    Mode  Cnt    Score     Error   Units
//ForeignIntrinsicsBenchmark.add_opaque                        avgt    5    4,297 ±   3,492   us/op
//ForeignIntrinsicsBenchmark.add_primitive                     avgt    5    1,099 ±   0,005   us/op
//ForeignIntrinsicsBenchmark.equal_bool                        avgt    5    1,090 ±   0,013   us/op
//ForeignIntrinsicsBenchmark.get_item_list                     avgt    5   19,375 ± 114,204   us/op

//Benchmark                                                    Mode  Cnt    Score     Error   Units
//ForeignIntrinsicsBenchmark.add_opaque                        avgt    5    4,297 ±   3,492   us/op
//ForeignIntrinsicsBenchmark.add_opaque:gc.alloc.rate          avgt    5   53,668 ±  60,766  MB/sec
//ForeignIntrinsicsBenchmark.add_opaque:gc.alloc.rate.norm     avgt    5  264,074 ±   0,407    B/op
//ForeignIntrinsicsBenchmark.add_opaque:gc.count               avgt    5    2,000            counts
//ForeignIntrinsicsBenchmark.add_opaque:gc.time                avgt    5   69,000                ms
//ForeignIntrinsicsBenchmark.add_primitive                     avgt    5    1,099 ±   0,005   us/op
//ForeignIntrinsicsBenchmark.add_primitive:gc.alloc.rate       avgt    5   55,526 ±   0,327  MB/sec
//ForeignIntrinsicsBenchmark.add_primitive:gc.alloc.rate.norm  avgt    5   64,022 ±   0,129    B/op
//ForeignIntrinsicsBenchmark.add_primitive:gc.count            avgt    5   12,000            counts
//ForeignIntrinsicsBenchmark.add_primitive:gc.time             avgt    5    5,000                ms
//ForeignIntrinsicsBenchmark.equal_bool                        avgt    5    1,090 ±   0,013   us/op
//ForeignIntrinsicsBenchmark.equal_bool:gc.alloc.rate          avgt    5   34,992 ±   0,422  MB/sec
//ForeignIntrinsicsBenchmark.equal_bool:gc.alloc.rate.norm     avgt    5   40,022 ±   0,127    B/op
//ForeignIntrinsicsBenchmark.equal_bool:gc.count               avgt    5    7,000            counts
//ForeignIntrinsicsBenchmark.equal_bool:gc.time                avgt    5    7,000                ms
//ForeignIntrinsicsBenchmark.get_item_list                     avgt    5   19,375 ± 114,204   us/op
//ForeignIntrinsicsBenchmark.get_item_list:gc.alloc.rate       avgt    5   90,806 ± 197,243  MB/sec
//ForeignIntrinsicsBenchmark.get_item_list:gc.alloc.rate.norm  avgt    5  740,322 ± 271,921    B/op
//ForeignIntrinsicsBenchmark.get_item_list:gc.count            avgt    5    5,000            counts
//ForeignIntrinsicsBenchmark.get_item_list:gc.time             avgt    5  105,000                ms

@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"--enable-native-access=ALL-UNNAMED"})
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class ForeignIntrinsicsBenchmark {
  private Object runtime;
  private PyForeignObject intBox;
  private PyForeignObject probe;
  private PyForeignObject weirdA;
  private PyForeignObject weirdB;
  private PyForeignObject sharedList;
  private PySlice slice;

  @Setup
  public void setup() throws Exception {
    // ForeignPythonRuntime is package-private: it can not be named from this package, so
    // create(), the interpreter field and wrap() are accessed reflectively, once, before
    // the measured iterations
    var runtimeClass = Class.forName("com.github.forax.orvet.rt.ForeignPythonRuntime");
    var create = runtimeClass.getDeclaredMethod("create", Path.class, boolean.class);
    create.setAccessible(true);
    runtime = create.invoke(null, testPythonLibrary(), false);
    var interpreterField = runtimeClass.getDeclaredField("interpreter");
    interpreterField.setAccessible(true);
    var interpreter = (Interpreter) interpreterField.get(runtime);

    interpreter.exec("""
        import protocol
        int_box = protocol.IntBox(21)
        probe = protocol.Probe(21)
        weird_a = protocol.WeirdEq(1)
        weird_b = protocol.WeirdEq(2)
        shared_list = protocol.shared_list
        """);

    var wrap = runtimeClass.getDeclaredMethod("wrap", PyObject.class);
    wrap.setAccessible(true);
    intBox = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("int_box", PyObject.class));
    probe = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("probe", PyObject.class));
    weirdA = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("weird_a", PyObject.class));
    weirdB = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("weird_b", PyObject.class));
    sharedList = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("shared_list", PyObject.class));
    slice = PySlice.of(0L, 2L, PyNone.INSTANCE);
  }

  @TearDown
  public void tearDown() throws Exception {
    if (runtime != null) {
      var close = runtime.getClass().getMethod("close");
      close.setAccessible(true);
      close.invoke(runtime);
      runtime = null;
    }
  }

  /// Locates the test Python library, `src/test/resources/foreign`, walking up from the
  /// working directory so the benchmarks run from the project root.
  private static Path testPythonLibrary() {
    var dir = Path.of("").toAbsolutePath();
    for (var current = dir; current != null; current = current.getParent()) {
      var candidate = current.resolve("src/test/resources/foreign");
      if (Files.isDirectory(candidate)) {
        return candidate;
      }
    }
    throw new IllegalStateException("test Python library not found from " + dir);
  }

  // foreign arithmetic returning an integer (primitive result)
  @Benchmark
  public Object add_primitive() {
    return ForeignIntrinsics.add(intBox, intBox, 21L);
  }

  // foreign arithmetic returning a custom object (opaque result)
  @Benchmark
  public Object add_opaque() {
    return ForeignIntrinsics.add(probe, probe, 21L);
  }

  // foreign operation returning a list (opaque container result)
  @Benchmark
  public Object get_item_list() {
    return ForeignIntrinsics.getItem(sharedList, slice);
  }

  // foreign rich comparison returning a custom truthy object (boolean result)
  @Benchmark
  public boolean equal_bool() {
    return ForeignIntrinsics.equal(weirdA, weirdA, weirdB);
  }


  static void main() throws RunnerException {
    var options = new OptionsBuilder()
        .include(ForeignIntrinsicsBenchmark.class.getSimpleName())
        //.addProfiler("gc")
        .build();
    new Runner(options).run();
  }
}
