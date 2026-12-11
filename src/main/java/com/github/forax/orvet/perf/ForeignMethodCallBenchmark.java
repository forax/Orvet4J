package com.github.forax.orvet.perf;

import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyForeignObject;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import jep.Interpreter;
import jep.python.PyCallable;
import jep.python.PyObject;

//Benchmark                                                Mode  Cnt  Score   Error  Units
//ForeignMethodCallBenchmark.call_0_arg                    avgt    5  0,556 ± 0,028  us/op
//ForeignMethodCallBenchmark.call_1_double                 avgt    5  0,809 ± 0,004  us/op
//ForeignMethodCallBenchmark.call_1_foreign                avgt    5  0,793 ± 0,005  us/op
//ForeignMethodCallBenchmark.call_1_long                   avgt    5  0,788 ± 0,005  us/op
//ForeignMethodCallBenchmark.call_1_string                 avgt    5  0,695 ± 0,007  us/op
//ForeignMethodCallBenchmark.call_2_long_1_kwarg           avgt    5  5,661 ± 0,075  us/op
//ForeignMethodCallBenchmark.call_3_long                   avgt    5  1,315 ± 0,019  us/op
//ForeignMethodCallBenchmark.call_8_long                   avgt    5  2,598 ± 0,057  us/op
//ForeignMethodCallBenchmark.invoke_bool                   avgt    5  0,768 ± 0,008  us/op
//ForeignMethodCallBenchmark.lookup_get_attribute          avgt    5  3,196 ± 1,408  us/op
//ForeignMethodCallBenchmark.method_call_cold              avgt    5  4,820 ± 5,067  us/op
//ForeignMethodCallBenchmark.method_call_kwargs            avgt    5  5,570 ± 0,028  us/op
//ForeignMethodCallBenchmark.method_call_warm_monomorphic  avgt    5  0,784 ± 0,012  us/op
//ForeignMethodCallBenchmark.method_call_warm_polymorphic  avgt    5  0,800 ± 0,015  us/op

// Measures the cost of one method call round trip Java -> CPython -> Java, for every
// dispatch path that a foreign method call can take. T
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"--enable-native-access=ALL-UNNAMED"})
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class ForeignMethodCallBenchmark {
  private static final Long LONG_21 = 21L;
  private static final Long LONG_13 = 13L;
  private static final Long LONG_5 = 5L;

  private Object runtime;
  private PyForeignObject receiverA;
  private PyForeignObject receiverB;

  // ForeignPythonRuntime.call and invokeBool, package-private, adapted once into method
  // handles typed (Object, Object[], Object)Object and (Object, Object[])boolean so the
  // benchmark loop does no reflection
  private MethodHandle callHandle;
  private MethodHandle boolHandle;

  // the invokedynamic call sites of a compiled `obj.method(args)`, bootstrapped like
  // BytecodeGenerator does for Expr.MethodCall
  private MethodHandle monomorphicInvoker;
  private MethodHandle polymorphicInvoker;
  private MethodHandle methodKwargsInvoker;
  private int flip;

  // the resolved bound methods (JEP callables) and the reused argument bundles
  private PyCallable callableNoArg, callableOneLong, callableOneDouble, callableOneStr,
      callableOneForeign, callableThreeLong, callableEightLong, callableTwoLongOneKw, callableIsEven;
  private Object[] argsEmpty, args1Long, args1Double, args1String, args1Foreign, args3Long,
      args8Long, args2Long, args1EvenLong;
  private PyDict<Object, Object> emptyKwargs, kwargsC5;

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
        import methods
        receiver_a = methods.Methods()
        receiver_b = methods.Methods()
        m_no_arg = receiver_a.no_arg
        m_one_long = receiver_a.one_long
        m_one_double = receiver_a.one_double
        m_one_str = receiver_a.one_str
        m_one_foreign = receiver_a.one_foreign
        m_three_long = receiver_a.three_long
        m_eight_long = receiver_a.eight_long
        m_two_long_one_kw = receiver_a.two_long_one_kw
        m_is_even = receiver_a.is_even
        """);

    var lookup = MethodHandles.lookup();

    // Object call(PyCallable, Object[], PyDict): the dispatch entry with the fastpaths
    // (0-arg, 1 common arg) and the slowpaths (conversion, kwargs); the runtime receiver
    // is bound once, so the handle is (callable, args, kwargs)
    var callMethod = runtimeClass.getDeclaredMethod("call", PyCallable.class, Object[].class, PyDict.class);
    callMethod.setAccessible(true);
    callHandle = lookup.unreflect(callMethod).bindTo(runtime)
        .asType(MethodType.methodType(Object.class, Object.class, Object[].class, Object.class));

    // boolean invokeBool(PyCallable, Object[]): the boolean dispatcher
    var invokeBoolMethod = runtimeClass.getDeclaredMethod("invokeBool", PyCallable.class, Object[].class);
    invokeBoolMethod.setAccessible(true);
    boolHandle = lookup.unreflect(invokeBoolMethod).bindTo(runtime)
        .asType(MethodType.methodType(boolean.class, Object.class, Object[].class));

    // CallSite methodCall(String, MethodType, int, String...): the bootstrap of the
    // invokedynamic site a compiled `obj.method(args)` uses; the call site type is
    // (receiver, arg0, ..., argN) -> Object, everything Object, like callDescriptor()
    var methodCall = Class.forName("com.github.forax.orvet.rt.MethodSupport$MethodCallSite")
        .getDeclaredMethod("methodCall", String.class, MethodType.class, int.class, String[].class);
    methodCall.setAccessible(true);

    var wrap = runtimeClass.getDeclaredMethod("wrap", PyObject.class);
    wrap.setAccessible(true);
    receiverA = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("receiver_a", PyObject.class));
    receiverB = (PyForeignObject) wrap.invoke(runtime, interpreter.getValue("receiver_b", PyObject.class));

    callableNoArg = interpreter.getValue("m_no_arg", PyCallable.class);
    callableOneLong = interpreter.getValue("m_one_long", PyCallable.class);
    callableOneDouble = interpreter.getValue("m_one_double", PyCallable.class);
    callableOneStr = interpreter.getValue("m_one_str", PyCallable.class);
    callableOneForeign = interpreter.getValue("m_one_foreign", PyCallable.class);
    callableThreeLong = interpreter.getValue("m_three_long", PyCallable.class);
    callableEightLong = interpreter.getValue("m_eight_long", PyCallable.class);
    callableTwoLongOneKw = interpreter.getValue("m_two_long_one_kw", PyCallable.class);
    callableIsEven = interpreter.getValue("m_is_even", PyCallable.class);

    argsEmpty = new Object[0];
    args1Long = new Object[]{21L};
    args1Double = new Object[]{21.5};
    args1String = new Object[]{"x"};
    args1Foreign = new Object[]{receiverB};
    args3Long = new Object[]{1L, 2L, 3L};
    args8Long = new Object[]{1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L};
    args2Long = new Object[]{21L, 13L};
    args1EvenLong = new Object[]{20L};
    emptyKwargs = new PyDict<>();
    kwargsC5 = new PyDict<>();
    kwargsC5.put("c", 5L);

    // one call site warmed on receiver_a only: stays monomorphic
    var monomorphic = (CallSite) methodCall.invoke(null, new Object[]{
        "one_long", MethodType.genericMethodType(2), 1, new String[0]});
    monomorphicInvoker = monomorphic.dynamicInvoker();

    // another call site warmed on both receivers: two identity guards chained
    var polymorphic = (CallSite) methodCall.invoke(null, new Object[]{
        "one_long", MethodType.genericMethodType(2), 1, new String[0]});
    polymorphicInvoker = polymorphic.dynamicInvoker();

    // a call site with a keyword argument: (receiver, a, b, c) with c passed by name
    var kwargsSite = (CallSite) methodCall.invoke(null, new Object[]{
        "two_long_one_kw", MethodType.genericMethodType(4), 2, new String[]{"c"}});
    methodKwargsInvoker = kwargsSite.dynamicInvoker();

    // smoke tests: every measured operation, with its expected result; the method handle
    // invocations throw Throwable, which is rethrown as a runtime failure
    try {
      if (!(receiverA.getAttribute("no_arg") instanceof PyForeignObject)) {
        throw new IllegalStateException("lookup: expected a PyForeignObject bound method");
      }
      check("call_0_arg", callHandle.invokeExact((Object) callableNoArg, argsEmpty, (Object) emptyKwargs), 7L);
      check("call_1_long", callHandle.invokeExact((Object) callableOneLong, args1Long, (Object) emptyKwargs), 22L);
      check("call_1_double", callHandle.invokeExact((Object) callableOneDouble, args1Double, (Object) emptyKwargs), 22.0);
      check("call_1_string", callHandle.invokeExact((Object) callableOneStr, args1String, (Object) emptyKwargs), "x!");
      check("call_1_foreign", callHandle.invokeExact((Object) callableOneForeign, args1Foreign, (Object) emptyKwargs), 5L);
      check("call_3_long", callHandle.invokeExact((Object) callableThreeLong, args3Long, (Object) emptyKwargs), 6L);
      check("call_8_long", callHandle.invokeExact((Object) callableEightLong, args8Long, (Object) emptyKwargs), 36L);
      check("call_2_long_1_kwarg", callHandle.invokeExact((Object) callableTwoLongOneKw, args2Long, (Object) kwargsC5), 39L);
      check("invoke_bool", (boolean) boolHandle.invokeExact((Object) callableIsEven, args1EvenLong), true);
      check("method_call_warm_monomorphic", monomorphicInvoker.invokeExact((Object) receiverA, (Object) LONG_21), 22L);
      check("method_call_warm_polymorphic a", polymorphicInvoker.invokeExact((Object) receiverA, (Object) LONG_21), 22L);
      check("method_call_warm_polymorphic b", polymorphicInvoker.invokeExact((Object) receiverB, (Object) LONG_21), 22L);
      check("method_call_kwargs",
          methodKwargsInvoker.invokeExact((Object) receiverA, (Object) LONG_21, (Object) LONG_13, (Object) LONG_5), 39L);
      check("method_call_cold", coldCall(receiverA), 22L);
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

  /// The work of the first call of `obj.one_long(21)` at a site that has never seen this
  /// receiver: the Python attribute lookup, the adaptation of the bound method and the
  /// call itself, through the public API only.
  private Object coldCall(PyForeignObject receiver) {
    var method = (PyForeignObject) receiver.getAttribute("one_long");
    return method.asFunction().call(LONG_21);
  }

  private static void check(String label, Object actual, Object expected) {
    if (actual == null ? expected != null : !actual.equals(expected)) {
      throw new IllegalStateException(label + ": expected " + expected + ", got " + actual);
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

  // -- attribute lookup: the getattr round trip every cold `obj.method` site performs

  @Benchmark
  public Object lookup_get_attribute() {
    return receiverA.getAttribute("no_arg");
  }

  // -- ForeignPythonRuntime.call fastpaths: no conversion, direct `_orvet_invoke` call

  @Benchmark
  public Object call_0_arg() throws Throwable {
    return callHandle.invokeExact((Object) callableNoArg, argsEmpty, (Object) emptyKwargs);
  }

  @Benchmark
  public Object call_1_long() throws Throwable {
    return callHandle.invokeExact((Object) callableOneLong, args1Long, (Object) emptyKwargs);
  }

  @Benchmark
  public Object call_1_double() throws Throwable {
    return callHandle.invokeExact((Object) callableOneDouble, args1Double, (Object) emptyKwargs);
  }

  @Benchmark
  public Object call_1_string() throws Throwable {
    return callHandle.invokeExact((Object) callableOneStr, args1String, (Object) emptyKwargs);
  }

  // -- ForeignPythonRuntime.call slowpaths: identity memo, conversion, packing, kwargs

  @Benchmark
  public Object call_1_foreign() throws Throwable {
    return callHandle.invokeExact((Object) callableOneForeign, args1Foreign, (Object) emptyKwargs);
  }

  @Benchmark
  public Object call_3_long() throws Throwable {
    return callHandle.invokeExact((Object) callableThreeLong, args3Long, (Object) emptyKwargs);
  }

  @Benchmark
  public Object call_8_long() throws Throwable {
    return callHandle.invokeExact((Object) callableEightLong, args8Long, (Object) emptyKwargs);
  }

  @Benchmark
  public Object call_2_long_1_kwarg() throws Throwable {
    return callHandle.invokeExact((Object) callableTwoLongOneKw, args2Long, (Object) kwargsC5);
  }

  // -- boolean dispatcher: Python truthiness applied inside the same invocation

  @Benchmark
  public boolean invoke_bool() throws Throwable {
    return (boolean) boolHandle.invokeExact((Object) callableIsEven, args1EvenLong);
  }

  // -- compiled-shape method calls through a MethodCallSite invokedynamic call site

  @Benchmark
  public Object method_call_warm_monomorphic() throws Throwable {
    return monomorphicInvoker.invokeExact((Object) receiverA, (Object) LONG_21);
  }

  @Benchmark
  public Object method_call_warm_polymorphic() throws Throwable {
    var receiver = (flip++ & 1) == 0 ? receiverA : receiverB;
    return polymorphicInvoker.invokeExact((Object) receiver, (Object) LONG_21);
  }

  @Benchmark
  public Object method_call_kwargs() throws Throwable {
    return methodKwargsInvoker.invokeExact((Object) receiverA, (Object) LONG_21, (Object) LONG_13, (Object) LONG_5);
  }

  @Benchmark
  public Object method_call_cold() {
    return coldCall(receiverA);
  }


  static void main() throws RunnerException {
    var options = new OptionsBuilder()
        .include(ForeignMethodCallBenchmark.class.getSimpleName())
        //.addProfiler("gc")
        .build();
    new Runner(options).run();
  }
}
