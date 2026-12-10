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
  public Object add_primitive_dispatcher() {
    return ForeignIntrinsics.add(intBox, intBox, 21L);
  }

  // foreign arithmetic returning a custom object (opaque result)
  @Benchmark
  public Object add_opaque_dispatcher() {
    return ForeignIntrinsics.add(probe, probe, 21L);
  }

  // foreign operation returning a list (opaque container result)
  @Benchmark
  public Object get_item_list_dispatcher() {
    return ForeignIntrinsics.getItem(sharedList, slice);
  }

  // foreign rich comparison returning a custom truthy object (boolean result)
  @Benchmark
  public boolean equal_bool_dispatcher() {
    return ForeignIntrinsics.equal(weirdA, weirdA, weirdB);
  }


  static void main(String[] args) throws RunnerException {
    var options = new OptionsBuilder()
        .include(ForeignIntrinsicsBenchmark.class.getSimpleName())
        .addProfiler("gc")
        .build();
    new Runner(options).run();
  }
}
