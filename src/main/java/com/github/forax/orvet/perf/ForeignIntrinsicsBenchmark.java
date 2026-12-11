package com.github.forax.orvet.perf;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PySlice;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import jep.Interpreter;
import jep.python.PyCallable;
import jep.python.PyObject;

//Benchmark                                            Mode  Cnt    Score      Error  Units
//ForeignIntrinsicsBenchmark.add_opaque                avgt    5    3,743 ±    1,230  us/op
//ForeignIntrinsicsBenchmark.add_primitive             avgt    5    1,112 ±    0,006  us/op
//ForeignIntrinsicsBenchmark.equal_bool                avgt    5    1,078 ±    0,009  us/op
//ForeignIntrinsicsBenchmark.get_item_list             avgt    5  211,238 ± 1018,061  us/op
//ForeignIntrinsicsBenchmark.invoke1_bigInteger        avgt    5    1,650 ±    0,027  us/op
//ForeignIntrinsicsBenchmark.invoke1_double            avgt    5    0,798 ±    0,004  us/op
//ForeignIntrinsicsBenchmark.invoke1_long              avgt    5    0,773 ±    0,008  us/op
//ForeignIntrinsicsBenchmark.invoke1_string            avgt    5    0,662 ±    0,009  us/op
//ForeignIntrinsicsBenchmark.invoke2_fallback_boolean  avgt    5    0,973 ±    0,011  us/op
//ForeignIntrinsicsBenchmark.invoke2_fallback_foreign  avgt    5    2,793 ±    0,706  us/op
//ForeignIntrinsicsBenchmark.invoke2_primitive         avgt    5    1,050 ±    0,013  us/op
//ForeignIntrinsicsBenchmark.invokeBool2               avgt    5    0,995 ±    0,019  us/op
//ForeignIntrinsicsBenchmark.invokeBool_varargs        avgt    5    1,009 ±    0,023  us/op
//ForeignIntrinsicsBenchmark.invoke_varargs_long       avgt    5    0,774 ±    0,004  us/op

@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"--enable-native-access=ALL-UNNAMED"})
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class ForeignIntrinsicsBenchmark {
  private static final Long LONG_20 = 20L;
  private static final Long LONG_21 = 21L;
  private static final Long LONG_42 = 42L;
  private static final Double DOUBLE_2_5 = 2.5d;

  private Object runtime;
  private PyForeignObject intBox;
  private PyForeignObject probe;
  private PyForeignObject weirdA;
  private PyForeignObject weirdB;
  private PyForeignObject sharedList;
  private PySlice slice;

  // the resolved Python callables and the reused arguments of the specialized invocations
  private PyCallable identityCallable;
  private PyCallable echo2Callable;
  private PyCallable eqOperator;
  private BigInteger bigInteger;
  private Object[] args1Long, args2Long;

  // ForeignPythonRuntime.invoke1/invoke2/invokeBool2 and the generic invoke/invokeBool,
  // package-private, adapted once into method handles typed (Object, ...)Object/boolean
  // so the benchmark loop does no reflection
  private MethodHandle invoke1Handle;
  private MethodHandle invoke2Handle;
  private MethodHandle invokeBool2Handle;
  private MethodHandle invokeVarargsHandle;
  private MethodHandle invokeBoolVarargsHandle;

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
        import operator
        import protocol
        int_box = protocol.IntBox(21)
        probe = protocol.Probe(21)
        weird_a = protocol.WeirdEq(1)
        weird_b = protocol.WeirdEq(2)
        shared_list = protocol.shared_list
        identity_callable = protocol.identity
        echo2_callable = protocol.echo2
        eq_operator = operator.eq
        """);

    var wrap = runtimeClass.getDeclaredMethod("wrap", PyObject.class);
    wrap.setAccessible(true);
    intBox = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("int_box", PyObject.class));
    probe = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("probe", PyObject.class));
    weirdA = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("weird_a", PyObject.class));
    weirdB = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("weird_b", PyObject.class));
    sharedList = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("shared_list", PyObject.class));
    slice = PySlice.of(0L, 2L, PyNone.INSTANCE);

    identityCallable = interpreter.getValue("identity_callable", PyCallable.class);
    echo2Callable = interpreter.getValue("echo2_callable", PyCallable.class);
    eqOperator = interpreter.getValue("eq_operator", PyCallable.class);
    bigInteger = new BigInteger("1267650600228229401496703205376");
    args1Long = new Object[]{LONG_21};
    args2Long = new Object[]{LONG_20, LONG_20};

    var lookup = MethodHandles.lookup();

    // Object invoke1(PyCallable, Object): the specialized one-argument invocation
    var invoke1Method = runtimeClass.getDeclaredMethod("invoke1", PyCallable.class, Object.class);
    invoke1Method.setAccessible(true);
    invoke1Handle = lookup.unreflect(invoke1Method).bindTo(runtime)
        .asType(MethodType.methodType(Object.class, Object.class, Object.class));

    // Object invoke2(PyCallable, Object, Object): the specialized two-argument invocation
    var invoke2Method = runtimeClass.getDeclaredMethod("invoke2", PyCallable.class, Object.class, Object.class);
    invoke2Method.setAccessible(true);
    invoke2Handle = lookup.unreflect(invoke2Method).bindTo(runtime)
        .asType(MethodType.methodType(Object.class, Object.class, Object.class, Object.class));

    // boolean invokeBool2(PyCallable, Object, Object): the specialized boolean dispatcher
    var invokeBool2Method = runtimeClass.getDeclaredMethod("invokeBool2", PyCallable.class, Object.class, Object.class);
    invokeBool2Method.setAccessible(true);
    invokeBool2Handle = lookup.unreflect(invokeBool2Method).bindTo(runtime)
        .asType(MethodType.methodType(boolean.class, Object.class, Object.class, Object.class));

    // Object invoke(PyCallable, Object...): the generic varargs implementation
    var invokeMethod = runtimeClass.getDeclaredMethod("invoke", PyCallable.class, Object[].class);
    invokeMethod.setAccessible(true);
    invokeVarargsHandle = lookup.unreflect(invokeMethod).bindTo(runtime)
        .asType(MethodType.methodType(Object.class, Object.class, Object[].class));

    // boolean invokeBool(PyCallable, Object...): the generic boolean dispatcher
    var invokeBoolMethod = runtimeClass.getDeclaredMethod("invokeBool", PyCallable.class, Object[].class);
    invokeBoolMethod.setAccessible(true);
    invokeBoolVarargsHandle = lookup.unreflect(invokeBoolMethod).bindTo(runtime)
        .asType(MethodType.methodType(boolean.class, Object.class, Object[].class));

    // smoke tests: every measured invocation, with its expected result
    try {
      check("invoke1_long", invoke1Handle.invokeExact((Object) identityCallable, (Object) LONG_21), LONG_21);
      check("invoke1_bigInteger", invoke1Handle.invokeExact((Object) identityCallable, (Object) bigInteger), (Object) bigInteger);
      check("invoke1_double", invoke1Handle.invokeExact((Object) identityCallable, (Object) DOUBLE_2_5), DOUBLE_2_5);
      check("invoke1_string", invoke1Handle.invokeExact((Object) identityCallable, (Object) "hello"), "hello");
      check("invoke2_primitive", invoke2Handle.invokeExact((Object) echo2Callable, (Object) LONG_21, (Object) LONG_42), LONG_21);
      check("invoke2_fallback_boolean",
          invoke2Handle.invokeExact((Object) echo2Callable, (Object) Boolean.TRUE, (Object) LONG_21), (Object) Boolean.TRUE);
      var fallbackForeign = invoke2Handle.invokeExact((Object) echo2Callable, (Object) probe, (Object) LONG_21);
      if (!ForeignIntrinsics.sameOrEqual(probe, fallbackForeign, probe)) {
        throw new IllegalStateException("invoke2_fallback_foreign: expected the same Python object");
      }
      if (!((boolean) invokeBool2Handle.invokeExact((Object) eqOperator, (Object) LONG_20, (Object) LONG_20))) {
        throw new IllegalStateException("invokeBool2: expected true");
      }
      check("invoke_varargs_long", invokeVarargsHandle.invokeExact((Object) identityCallable, args1Long), LONG_21);
      if (!((boolean) invokeBoolVarargsHandle.invokeExact((Object) eqOperator, args2Long))) {
        throw new IllegalStateException("invokeBool_varargs: expected true");
      }
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new IllegalStateException("smoke test failed", t);
    }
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

  private static void check(String label, Object actual, Object expected) {
    if (actual == null ? expected != null : !actual.equals(expected)) {
      throw new IllegalStateException(label + ": expected " + expected + ", got " + actual);
    }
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

  // -- specialized fixed-arity invocations, primitive fast path (Long, BigInteger,
  //    Double, String): one dispatch, no identity memo, no intermediate argument array

  @Benchmark
  public Object invoke1_long() throws Throwable {
    return invoke1Handle.invokeExact((Object) identityCallable, (Object) LONG_21);
  }

  @Benchmark
  public Object invoke1_bigInteger() throws Throwable {
    return invoke1Handle.invokeExact((Object) identityCallable, (Object) bigInteger);
  }

  @Benchmark
  public Object invoke1_double() throws Throwable {
    return invoke1Handle.invokeExact((Object) identityCallable, (Object) DOUBLE_2_5);
  }

  @Benchmark
  public Object invoke1_string() throws Throwable {
    return invoke1Handle.invokeExact((Object) identityCallable, (Object) "hello");
  }

  @Benchmark
  public Object invoke2_primitive() throws Throwable {
    return invoke2Handle.invokeExact((Object) echo2Callable, (Object) LONG_21, (Object) LONG_42);
  }

  // -- specialized fixed-arity invocations, generic fallback (one ineligible argument is
  //    enough for the whole invocation)

  @Benchmark
  public Object invoke2_fallback_boolean() throws Throwable {
    return invoke2Handle.invokeExact((Object) echo2Callable, (Object) Boolean.TRUE, (Object) LONG_21);
  }

  @Benchmark
  public Object invoke2_fallback_foreign() throws Throwable {
    return invoke2Handle.invokeExact((Object) echo2Callable, (Object) probe, (Object) LONG_21);
  }

  // -- specialized boolean dispatcher, primitive fast path

  @Benchmark
  public boolean invokeBool2() throws Throwable {
    return (boolean) invokeBool2Handle.invokeExact((Object) eqOperator, (Object) LONG_20, (Object) LONG_20);
  }

  // -- the generic varargs implementations, the baseline the specialized paths compare to

  @Benchmark
  public Object invoke_varargs_long() throws Throwable {
    return invokeVarargsHandle.invokeExact((Object) identityCallable, args1Long);
  }

  @Benchmark
  public boolean invokeBool_varargs() throws Throwable {
    return (boolean) invokeBoolVarargsHandle.invokeExact((Object) eqOperator, args2Long);
  }


  static void main() throws RunnerException {
    var options = new OptionsBuilder()
        .include(ForeignIntrinsicsBenchmark.class.getSimpleName())
        //.addProfiler("gc")
        .build();
    new Runner(options).run();
  }
}
