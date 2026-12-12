package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.PyTuple.PyTuple2;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.concurrent.TimeUnit;

// Java 28 --enable-preview
//Benchmark                           (size)  Mode  Cnt     Score     Error  Units
//UnpackingBenchmark.fixed_list4         N/A  avgt   15     3,588 ±   0,140  ns/op
//UnpackingBenchmark.fixed_range4        N/A  avgt   15     4,054 ±   0,010  ns/op
//UnpackingBenchmark.fixed_tuple2        N/A  avgt   15     1,336 ±   0,003  ns/op
//UnpackingBenchmark.fixed_tuple4        N/A  avgt   15     2,597 ±   0,002  ns/op
//UnpackingBenchmark.fixed_tuple8        N/A  avgt   15     5,813 ±   0,015  ns/op
//UnpackingBenchmark.java_loop_tuple     N/A  avgt   15     1,090 ±   0,005  ns/op
//UnpackingBenchmark.loop_index          N/A  avgt   15     1,891 ±   0,020  ns/op
//UnpackingBenchmark.loop_unpack         N/A  avgt   15     1,905 ±   0,006  ns/op
//UnpackingBenchmark.starred_list          3  avgt   15    18,006 ±   0,172  ns/op
//UnpackingBenchmark.starred_list          8  avgt   15    17,442 ±   0,942  ns/op
//UnpackingBenchmark.starred_list         32  avgt   15    65,328 ±   0,207  ns/op
//UnpackingBenchmark.starred_list        128  avgt   15   276,201 ±   1,001  ns/op
//UnpackingBenchmark.starred_range         3  avgt   15    29,113 ±   3,806  ns/op
//UnpackingBenchmark.starred_range         8  avgt   15    50,734 ±   0,779  ns/op
//UnpackingBenchmark.starred_range        32  avgt   15   161,368 ±   0,958  ns/op
//UnpackingBenchmark.starred_range       128  avgt   15   453,689 ±   1,065  ns/op
//UnpackingBenchmark.starred_tuple         3  avgt   15     3,194 ±   0,023  ns/op
//UnpackingBenchmark.starred_tuple         8  avgt   15    13,854 ±   0,061  ns/op
//UnpackingBenchmark.starred_tuple        32  avgt   15    61,711 ±   0,242  ns/op
//UnpackingBenchmark.starred_tuple       128  avgt   15   277,806 ±  10,931  ns/op

/// JMH benchmarks for fixed, starred, and loop-target unpacking paths.
/// All Python functions are compiled once in trial setup. Benchmark invocations call their
/// direct method handles, excluding parsing, compilation, and Python function dispatch.
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"--enable-preview"})
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class UnpackingBenchmark {
  private static final MethodType OBJECT_TO_LONG =
      MethodType.methodType(long.class, Object.class);
  private static final MethodType OBJECT_TO_OBJECT =
      MethodType.methodType(Object.class, Object.class);

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, source);
    return context;
  }

  private static MethodHandle function(ModuleContext context, String name, MethodType type) {
    var function = (PyFunction) context.getGlobal(name);
    return function.createDirectMethodHandle(type);
  }

  private static PyList<Object> pyList(Object... values) {
    var list = new PyList<Object>();
    for (var value : values) {
      list.append(value);
    }
    return list;
  }

  private static Object[] values(int size) {
    var values = new Object[size];
    for (var i = 0; i < size; i++) {
      values[i] = (long) (i + 1);
    }
    return values;
  }

  /// Fixed-size unpacking: canonical small tuple, general tuple, list, and iterator fallback.
  private static final MethodHandle TUPLE2_MH, TUPLE4_MH, TUPLE8_MH, LIST4_MH, RANGE4_MH;
  static {
    var context = run("""
          def unpack_tuple2(value):
              a, b = value
              return a + b

          def unpack_tuple4(value):
              a, b, c, d = value
              return a + b + c + d

          def unpack_tuple8(value):
              a, b, c, d, e, f, g, h = value
              return a + b + c + d + e + f + g + h

          def unpack_list4(value):
              a, b, c, d = value
              return a + b + c + d

          def unpack_range4(value):
              a, b, c, d = value
              return a + b + c + d
          """);

    TUPLE2_MH = function(context, "unpack_tuple2", OBJECT_TO_LONG);
    TUPLE4_MH = function(context, "unpack_tuple4", OBJECT_TO_LONG);
    TUPLE8_MH = function(context, "unpack_tuple8", OBJECT_TO_LONG);
    LIST4_MH = function(context, "unpack_list4", OBJECT_TO_LONG);
    RANGE4_MH = function(context, "unpack_range4", OBJECT_TO_LONG);
  }

  @State(Scope.Thread)
  public static class FixedState {
    private PyTuple tuple2;
    private PyTuple tuple4;
    private PyTuple tuple8;
    private PyList<Object> list4;
    private PyRange range4;

    @Setup(Level.Trial)
    public void setup() {
      tuple2 = TupleIntrinsics.fromArray(values(2));
      tuple4 = TupleIntrinsics.fromArray(values(4));
      tuple8 = TupleIntrinsics.fromArray(values(8));
      list4 = pyList(values(4));
      range4 = PyRange.of(1L, 5L, 1L);
    }
  }

  @Benchmark
  public long fixed_tuple2(FixedState state) throws Throwable {
    return (long) TUPLE2_MH.invokeExact((Object) state.tuple2);
  }

  @Benchmark
  public long fixed_tuple4(FixedState state) throws Throwable {
    return (long) TUPLE4_MH.invokeExact((Object) state.tuple4);
  }

  @Benchmark
  public long fixed_tuple8(FixedState state) throws Throwable {
    return (long) TUPLE8_MH.invokeExact((Object) state.tuple8);
  }

  @Benchmark
  public long fixed_list4(FixedState state) throws Throwable {
    return (long) LIST4_MH.invokeExact((Object) state.list4);
  }

  @Benchmark
  public long fixed_range4(FixedState state) throws Throwable {
    return (long) RANGE4_MH.invokeExact((Object) state.range4);
  }


  /// Starred unpacking: the starred list escapes the function so its allocation is observable.
  private static final MethodHandle TUPLE_MH, LIST_MH, RANGE_MH;
  static {
    var context = run("""
          def star_tuple(value):
              first, *middle, last = value
              return middle

          def star_list(value):
              first, *middle, last = value
              return middle

          def star_range(value):
              first, *middle, last = value
              return middle
          """);

    TUPLE_MH = function(context, "star_tuple", OBJECT_TO_OBJECT);
    LIST_MH = function(context, "star_list", OBJECT_TO_OBJECT);
    RANGE_MH = function(context, "star_range", OBJECT_TO_OBJECT);
  }

  @State(Scope.Thread)
  public static class StarredState {
    @Param({"3", "8", "32", "128"})
    public int size;

    private PyTuple tuple;
    private PyList<Object> list;
    private PyRange range;

    @Setup(Level.Trial)
    public void setup() {
      var items = values(size);
      tuple = TupleIntrinsics.fromArray(items);
      list = pyList(items);
      range = PyRange.of(1L, size + 1L, 1L);
    }
  }

  @Benchmark
  public Object starred_tuple(StarredState state) throws Throwable {
    return TUPLE_MH.invokeExact((Object) state.tuple);
  }

  @Benchmark
  public Object starred_list(StarredState state) throws Throwable {
    return LIST_MH.invokeExact((Object) state.list);
  }

  @Benchmark
  public Object starred_range(StarredState state) throws Throwable {
    return RANGE_MH.invokeExact((Object) state.range);
  }


  /// Repeated loop-target unpacking versus Python indexing and a direct Java lower bound.
  private static final MethodHandle UNPACK_MH, INDEX_MH;
  static {
    var context = run("""
          def loop_unpack(rows):
              total = 0
              for a, b in rows:
                  total += a + b
              return total

          def loop_index(rows):
              total = 0
              for pair in rows:
                  total += pair[0] + pair[1]
              return total
          """);

    UNPACK_MH = function(context, "loop_unpack", OBJECT_TO_LONG);
    INDEX_MH = function(context, "loop_index", OBJECT_TO_LONG);
  }

  @State(Scope.Thread)
  public static class LoopState {
    static final int ROWS = 1_024;

    private PyList<Object> rows;
    private PyTuple2[] javaRows;

    @Setup(Level.Trial)
    public void setup() {
      rows = new PyList<>(ROWS);
      javaRows = new PyTuple2[ROWS];
      for (var i = 0; i < ROWS; i++) {
        var pair = new PyTuple2((long) i, (long) (i + 1));
        rows.append(pair);
        javaRows[i] = pair;
      }
    }
  }

  @Benchmark
  @OperationsPerInvocation(LoopState.ROWS)
  public long loop_unpack(LoopState state) throws Throwable {
    return (long) UNPACK_MH.invokeExact((Object) state.rows);
  }

  @Benchmark
  @OperationsPerInvocation(LoopState.ROWS)
  public long loop_index(LoopState state) throws Throwable {
    return (long) INDEX_MH.invokeExact((Object) state.rows);
  }

  @Benchmark
  @OperationsPerInvocation(LoopState.ROWS)
  public long java_loop_tuple(LoopState state) {
    var total = 0L;
    for (var pair : state.javaRows) {
      total += (long) pair.item0() + (long) pair.item1();
    }
    return total;
  }

  static void main() throws RunnerException {
    var options = new OptionsBuilder()
        .include(UnpackingBenchmark.class.getSimpleName())
        .build();
    new Runner(options).run();
  }
}
