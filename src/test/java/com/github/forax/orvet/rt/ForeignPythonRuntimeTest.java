package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyImportError;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyNameError;
import com.github.forax.orvet.rt.error.PyNotImplementedError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import jep.python.PyObject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.invoke.MethodHandle;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import jep.python.PyCallable;

import static com.github.forax.orvet.rt.ForeignPythonRuntime.CallableKind;
import static com.github.forax.orvet.rt.ForeignPythonRuntime.OpKind;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Tests for the per-execution Python runtime: each [Engine] run establishes its own
/// [ForeignPythonRuntimeContext], lazily creates its own runtime with one JEP
/// [jep.SubInterpreter], and closes it when the execution ends.
public final class ForeignPythonRuntimeTest {
  private static Path pythonLib;

  @BeforeAll
  public static void requirePythonRuntime() {
    pythonLib = testPythonLibrary();

    // Exercise the runtime through the public execution API to verify the process-wide
    // configuration (CPython distribution, JEP native library) before the tests run.
    try {
      run("import mymodule\n");
    } catch (RuntimeException e) {
      Assumptions.assumeTrue(false, "Failed to initialize the Python runtime: " + e.getMessage());
    }
  }

  /// Runs a script whose script directory is the test Python library and returns its module context.
  private static ModuleContext run(String source) {
    var moduleContext = new ModuleContext();
    Engine.run(moduleContext, new Engine.Config(pythonLib, false), source);
    return moduleContext;
  }

  /// Establishes an execution scope through the public API; the context is closed afterward,
  /// including when `body` fails.
  private static void inScope(Path scriptDirectory, Runnable body) {
    ForeignPythonRuntimeContext.inScope(scriptDirectory, false, body);
  }

  /// Compiles and runs `source` inside a fresh execution scope (what Engine.run() establishes),
  /// then runs `verification` INSIDE the scope, while the interpreter and its foreign objects
  /// are still alive; the context is closed afterward.
  private static void runInScope(ModuleContext moduleContext, String source, Runnable verification) {
    inScope(pythonLib, () -> {
      invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript(source)));
      verification.run();
    });
  }

  /// Invokes a compiled `__main__` handle, wrapping the checked failures of invokeExact.
  private static void invokeMain(MethodHandle main) {
    try {
      main.invokeExact();
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new AssertionError(e);
    }
  }

  /// Runs `source` and captures what it prints; the process-global output stream is restored
  /// in `finally` so a failure does not leak it.
  private static String runCaptureOutput(String source) throws IOException {
    var originalOut = System.out;
    try (var out = new ByteArrayOutputStream();
         var printStream = new PrintStream(out, false, StandardCharsets.UTF_8)) {
      System.setOut(printStream);
      try {
        run(source);
      } finally {
        System.setOut(originalOut);
      }
      return out.toString();
    }
  }

  /// Runs `source` with `System.in` reading `input` (UTF-8) and the output captured; both
  /// process-global streams are restored in `finally` so a failure does not leak them.
  private static String runWithInput(String input, String source) throws IOException {
    var originalIn = System.in;
    var originalOut = System.out;
    try (var in = new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8));
         var out = new ByteArrayOutputStream();
         var printStream = new PrintStream(out, false, StandardCharsets.UTF_8)) {
      System.setIn(in);
      System.setOut(printStream);
      try {
        run(source);
      } finally {
        System.setIn(originalIn);
        System.setOut(originalOut);
      }
      return out.toString();
    }
  }

  private static void assertRaises(Class<? extends Throwable> expected, String source) {
    assertThrows(expected, () -> run(source), source);
  }

  // ---------------------------------------------------------------------------------------------
  // execution scope and runtime lifecycle

  @Test
  public void firstImportInitializesTheRuntimeWithinTheExecutionScope() {
    var moduleContext = new ModuleContext();
    inScope(pythonLib, () -> {
      invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript("""
          import mymodule
          result = mymodule.add(10, 20)
          """)));
      assertEquals(30L, moduleContext.getGlobal("result"));
    });
  }

  @Test
  public void ellipsisCrossesTheBridgeInBothDirections() {
    run("""
        import ellipsis_probe
        assert ellipsis_probe.get() is ...
        assert ellipsis_probe.get() == ...
        assert ellipsis_probe.is_ellipsis(...)
        assert ellipsis_probe.is_ellipsis(ellipsis_probe.get())
        """);
  }

  @Test
  public void scriptWithoutImportDoesNotRequireAnExplicitScope() {
    var moduleContext = new ModuleContext();
    var main = Engine.compile(moduleContext, ASTBuilder.createScript("""
        x = 1 + 2
        print(x)
        """));
    invokeMain(main);
    assertEquals(3L, moduleContext.getGlobal("x"));
  }

  @Test
  public void twoRunsHaveIndependentInterpreters() {
    run("""
        import mymodule
        mymodule.counter.increment()
        """);
    var second = run("""
        import mymodule
        value = mymodule.counter.value
        """);
    assertEquals(42L, second.getGlobal("value"),
        "each execution imports the module in its own interpreter, so the module state is not shared");
  }


  @Test
  public void selectedMathFunctionsAreNativeAndRemainCallableAfterExecution() {
    var context = run("""
        import math
        sin = math.sin
        tan = math.tan
        asin = math.asin
        acosh = math.acosh
        atan2 = math.atan2
        sqrt = math.sqrt
        log = math.log
        hypot = math.hypot
        frexp = math.frexp
        modf = math.modf
        pi = math.pi
        """);

    // Engine.run() has already closed CPython here. These functions are ordinary native
    // PyFunctions and therefore no longer depend on the imported module or its interpreter.
    assertEquals(StrictMath.PI, context.getGlobal("pi"));
    assertEquals(StrictMath.sin(0.5d), ((PyFunction) context.getGlobal("sin")).call(0.5d));
    assertEquals(StrictMath.sin(1.0d), ((PyFunction) context.getGlobal("sin")).call(1L));
    assertEquals(StrictMath.tan(0.5d), ((PyFunction) context.getGlobal("tan")).call(0.5d));
    assertEquals(StrictMath.asin(0.5d), ((PyFunction) context.getGlobal("asin")).call(0.5d));
    assertEquals(0.0d, ((PyFunction) context.getGlobal("acosh")).call(1.0d));
    assertEquals(StrictMath.atan2(3.0d, 4.0d),
        ((PyFunction) context.getGlobal("atan2")).call(3.0d, 4.0d));
    assertEquals(9.0d, ((PyFunction) context.getGlobal("sqrt")).call(81.0d));
    assertEquals(3.0d, ((PyFunction) context.getGlobal("log")).call(8.0d, 2.0d));
    assertEquals(13.0d, ((PyFunction) context.getGlobal("hypot")).call(3.0d, 4.0d, 12.0d));

    var frexp = (PyTuple) ((PyFunction) context.getGlobal("frexp")).call(8.0d);
    assertEquals(0.5d, frexp.get(0));
    assertEquals(4L, frexp.get(1));
    var modf = (PyTuple) ((PyFunction) context.getGlobal("modf")).call(3.25d);
    assertEquals(0.25d, modf.get(0));
    assertEquals(3.0d, modf.get(1));
  }

  @Test
  public void mathIntrinsicsUseSlowConversionForBigIntegersAndForeignFloatObjects() {
    var context = new ModuleContext();
    runInScope(context, """
        import math
        import protocol
        sin = math.sin
        probe = protocol.Probe(1)
        """, () -> {
      var sin = (PyFunction) context.getGlobal("sin");
      assertEquals(StrictMath.sin(1.0d), sin.call(BigInteger.ONE));
      assertEquals(StrictMath.sin(1.0d), sin.call(context.getGlobal("probe")));
    });
  }

  @Test
  public void runFromAnotherThreadUsesItsOwnOwnerThread() throws Exception {
    var result = new AtomicLong(-1);
    var failure = new AtomicReference<Throwable>();
    var other = new Thread(() -> {
      try {
        var moduleContext = new ModuleContext();
        Engine.run(moduleContext, new Engine.Config(pythonLib, false), """
            import mymodule
            result = mymodule.add(5, 6)
            """);
        result.set((Long) moduleContext.getGlobal("result"));
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    other.start();
    other.join();
    if (failure.get() != null) {
      throw new AssertionError("a run from another thread failed", failure.get());
    }
    assertEquals(11L, result.get(),
        "an execution running on another thread creates its own runtime on its own thread");
  }

  @Test
  public void recursiveRunIsRejected() {
    inScope(pythonLib, () -> {
      // Engine.run() inside an active execution scope is a recursive call.
      assertThrows(IllegalStateException.class,
          () -> run("x = 1\n"));

      // An explicit scope inside an active scope is rejected as well.
      assertThrows(IllegalStateException.class,
          () -> ForeignPythonRuntimeContext.inScope(pythonLib, false, () -> { }));
    });
  }

  // ---------------------------------------------------------------------------------------------
  // runtime cleanup

  @Test
  public void executionScopeClosesForeignObjectsWhenItEnds() {
    var moduleContext = new ModuleContext();
    inScope(pythonLib, () -> {
      invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript("""
          import mymodule
          """)));
      assertInstanceOf(PyForeignObject.class, moduleContext.getGlobal("mymodule"));
    });

    // The scope owns the interpreter; a foreign object cannot be used after the scope ends.
    var module = (PyForeignObject) moduleContext.getGlobal("mymodule");
    assertThrows(PyRuntimeError.class, () -> module.getAttribute("ANSWER"));
  }

  @Test
  public void failedExecutionStillClosesTheRuntime() {
    var moduleContext = new ModuleContext();
    var exception = assertThrows(PyBaseException.class, () ->
        inScope(pythonLib, () -> {
          invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript("""
              import mymodule
              module = mymodule
              result = mymodule.divide(1, 0)
              """)));
        }));
    assertInstanceOf(PyZeroDivisionError.class, exception);

    var module = (PyForeignObject) moduleContext.getGlobal("module");
    assertThrows(PyRuntimeError.class, () -> module.getAttribute("ANSWER"),
        "the interpreter is closed even when the execution fails");
  }

  @Test
  public void failedCompilationStillClosesTheRuntime() {
    var moduleContext = new ModuleContext();
    var module = new AtomicReference<PyForeignObject>();
    assertThrows(UnsupportedSyntaxException.class, () ->
        inScope(pythonLib, () -> {
          invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript("""
              import mymodule
              """)));
          module.set((PyForeignObject) moduleContext.getGlobal("mymodule"));
          Engine.compile(new ModuleContext(), ASTBuilder.createScript("""
              import mymodule
              mymodule.ANSWER = 1
              """));
        }));

    assertThrows(PyRuntimeError.class, () -> module.get().getAttribute("ANSWER"),
        "the interpreter is closed even when compilation fails inside the execution scope");
  }

  // ---------------------------------------------------------------------------------------------
  // script directories

  @Test
  public void eachExecutionUsesItsOwnScriptDirectory(@TempDir Path tempDir) throws IOException {
    Files.writeString(tempDir.resolve("mymodule.py"), """
        VERSION = "temp"

        def add(a, b):
            return a * b
        """);

    var fromLibrary = run("""
        import mymodule
        result = mymodule.add(3, 4)
        """);
    assertEquals(7L, fromLibrary.getGlobal("result"),
        "the execution without a directory override uses the test library directory");

    var fromTemp = new ModuleContext();
    Engine.run(fromTemp, new Engine.Config(tempDir, false), """
        import mymodule
        result = mymodule.add(3, 4)
        """);
    assertEquals(12L, fromTemp.getGlobal("result"),
        "each execution resolves its imports using the script directory of its own run");
  }

  // ---------------------------------------------------------------------------------------------
  // foreign object lifetime

  @Test
  public void foreignAccessFromAnotherThreadFailsImmediately() {
    var moduleContext = new ModuleContext();
    runInScope(moduleContext, """
        import mymodule
        module = mymodule
        """, () -> {
      var module = (PyForeignObject) moduleContext.getGlobal("module");
      var failure = new AtomicReference<Throwable>();
      var other = new Thread(() -> {
        try {
          module.getAttribute("ANSWER");
          module.asFunction();
        } catch (Throwable t) {
          failure.set(t);
        }
      });
      try {
        other.start();
        other.join();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError(e);
      }
      assertInstanceOf(PyRuntimeError.class, failure.get(),
          "attribute access and adaptation from another thread fail");
      assertTrue(failure.get().getMessage().contains("owner thread"));

      // calls from another thread fail too
      var callFailure = new AtomicReference<Throwable>();
      var caller = new Thread(() -> {
        try {
          ((PyForeignObject) module.getAttribute("add")).asFunction().call(1L, 2L);
        } catch (Throwable t) {
          callFailure.set(t);
        }
      });
      try {
        caller.start();
        caller.join();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError(e);
      }
      assertInstanceOf(PyRuntimeError.class, callFailure.get(), "a call from another thread fails");
    });
  }

  @Test
  public void foreignObjectPassedToAnotherRuntimeFails() {
    // Each Engine.run() owns a separate interpreter. A foreign object retained from
    // the first execution must not be passed to Python in the second execution.
    var firstContext = run("""
        import mymodule
        module = mymodule
        """);
    var foreign = firstContext.getGlobal("module");

    var secondContext = new ModuleContext();
    secondContext.setGlobal("foreign", foreign);
    var failure = assertThrows(PyRuntimeError.class, () ->
        Engine.run(secondContext, new Engine.Config(pythonLib, false), """
            import mymodule
            result = mymodule.add(foreign, 1)
            """));
    assertTrue(failure.getMessage().contains("another Python runtime"),
        "a foreign object can not be passed to the interpreter of another runtime");
  }

  // ---------------------------------------------------------------------------------------------
  // compiled scripts and explicit scopes

  @Test
  public void compiledScriptRunsInsideAnExplicitScope() {
    var moduleContext = new ModuleContext();
    var main = Engine.compile(moduleContext, ASTBuilder.createScript("""
        import mymodule
        result = mymodule.add(2, 3)
        """));

    // outside an execution scope, the first import fails with a clear error
    var failure = assertThrows(IllegalStateException.class, () -> invokeMain(main));
    assertTrue(failure.getMessage().contains("scope"),
        "a script with imports documents that it needs an execution scope: " + failure.getMessage());

    // inside an explicit scope, the compiled handle runs
    ForeignPythonRuntimeContext.inScope(pythonLib, false, () -> invokeMain(main));
    assertEquals(5L, moduleContext.getGlobal("result"));
  }

  // ---------------------------------------------------------------------------------------------
  // imports

  @Test
  public void dottedImportsBindTheRightModules() {
    var context = run("""
        import pkg
        import pkg.sub as sub
        import pkg.sub

        a = pkg.PKG_VALUE
        b = sub.SUB_VALUE
        c = pkg.sub.SUB_VALUE
        d = sub.sub_function()
        """);
    assertEquals("package", context.getGlobal("a"));
    assertEquals(1234L, context.getGlobal("b"));
    assertEquals(1234L, context.getGlobal("c"));
    assertEquals("sub_function called", context.getGlobal("d"));
  }

  @Test
  public void nestedAttributeAccess() {
    // each execution has its own interpreter, so a script that reaches `pkg.sub` through
    // an attribute chain must import the submodule itself
    var context = run("""
        import pkg
        import pkg.sub
        import mymodule

        a = pkg.sub.SUB_VALUE
        b = mymodule.make_counter().value
        """);
    assertEquals(1234L, context.getGlobal("a"));
    assertEquals(42L, context.getGlobal("b"));
  }

  @Test
  public void thePlanVerificationProgramWorks() {
    var context = run("""
        import mymodule

        print(mymodule.VERSION)
        print(mymodule.ANSWER)
        print(mymodule.add(10, 20))
        print(mymodule.hello("Orvet"))

        values = mymodule.values()

        print(mymodule.counter.value)
        print(mymodule.counter(10))
        """);
    var module = context.getGlobal("mymodule");
    assertInstanceOf(PyForeignObject.class, module, "the module is a foreign object");
    // `values` is a foreign object (a Python list), never materialized as a Java list
    assertInstanceOf(PyForeignObject.class, context.getGlobal("values"));
  }

  // ---------------------------------------------------------------------------------------------
  // foreign object behavior, preserved from the shared runtime

  @Test
  public void callableAttributesRemainForeignUntilCalled() {
    var moduleContext = new ModuleContext();
    runInScope(moduleContext, """
        import mymodule
        add = mymodule.add
        """, () -> {
      var add = (PyForeignObject) moduleContext.getGlobal("add");
      assertInstanceOf(PyForeignObject.class, add, "a function attribute stays a foreign object");
      assertFalse(add.hasFunctionAdapter(), "no adapter is created by the attribute access");

      var adapter = add.asFunction();
      assertInstanceOf(PyFunction.class, adapter);
      assertTrue(add.hasFunctionAdapter(), "the first call to asFunction creates the adapter");
      assertSame(adapter, add.asFunction(), "subsequent calls reuse the same adapter");
      assertEquals(30L, adapter.call(10L, 20L));
      assertInstanceOf(PyForeignObject.class, moduleContext.getGlobal("add"),
          "the wrapper is not replaced by the adapter");
    });
  }

  @Test
  public void nonCallableForeignObjectRaisesPyTypeError() {
    var moduleContext = new ModuleContext();
    runInScope(moduleContext, "import mymodule\n", () -> {
      var module = (PyForeignObject) moduleContext.getGlobal("mymodule");
      var list = (PyForeignObject) module.getAttribute("SOME_LIST");
      var exception = assertThrows(PyTypeError.class, list::asFunction);
      assertEquals("'list' object is not callable", exception.getMessage());
    });

    // the same through the ordinary call syntax
    var error = assertThrows(PyTypeError.class, () ->
        run("import mymodule\nresult = mymodule.ANSWER(1)\n"));
    assertTrue(error.getMessage().contains("not callable"));
  }

  @Test
  public void keywordArguments() {
    var context = run("""
        import mymodule

        a = mymodule.keywords(1)
        b = mymodule.keywords(1, separator="-")
        c = mymodule.keywords(1, b=2)
        """);
    assertEquals("110", context.getGlobal("a"));
    assertEquals("1-10", context.getGlobal("b"));
    assertEquals("12", context.getGlobal("c"));
  }

  @Test
  public void boundMethods() {
    var context = run("""
        import mymodule

        counter = mymodule.make_counter()
        result = counter.increment()
        """);
    assertEquals(43L, context.getGlobal("result"));
  }

  @Test
  public void callableInstances() {
    var context = run("""
        import mymodule

        counter = mymodule.make_counter()
        result = counter(10)
        """);
    assertEquals(52L, context.getGlobal("result"));
  }

  @Test
  public void callableInstancesKeepTheirAttributes() {
    var context = run("""
        import mymodule

        counter = mymodule.make_counter()
        callable_result = counter(5)
        attribute_result = counter.value
        """);
    assertEquals(47L, context.getGlobal("callable_result"));
    assertEquals(42L, context.getGlobal("attribute_result"));
  }

  @Test
  public void complexContainersRemainForeignObjects() {
    var context = run("""
        import mymodule

        values = mymodule.values()
        pair = mymodule.make_pair(1, "two")
        mapping = mymodule.SOME_DICT
        """);
    assertInstanceOf(PyForeignObject.class, context.getGlobal("values"), "a returned list stays foreign");
    assertInstanceOf(PyForeignObject.class, context.getGlobal("pair"), "a returned tuple stays foreign");
    assertInstanceOf(PyForeignObject.class, context.getGlobal("mapping"), "a returned dict stays foreign");
  }

  @Test
  public void orvetContainersAreConvertedToPython() {
    var context = run("""
        import mymodule

        a = mymodule.sum_list([1, 2, 3])
        b = mymodule.echo([1, "two", None])
        c = mymodule.total({"x": 1, "y": 2})
        d = mymodule.tuple_second((5, 6))
        """);
    assertEquals(6L, context.getGlobal("a"));
    assertEquals(3L, context.getGlobal("c"), "an Orvet dict is converted to a Python dict");
    assertEquals(6L, context.getGlobal("d"), "an Orvet tuple is converted to a Python tuple");
    var echoed = context.getGlobal("b");
    assertInstanceOf(PyForeignObject.class, echoed, "the converted list comes back as a foreign object");
  }

  @Test
  public void bigIntegersRoundTrip() {
    var context = run("""
        import mymodule

        a = mymodule.echo(1267650600228229401496703205376)
        b = mymodule.echo(-1267650600228229401496703205377)
        """);
    assertInstanceOf(BigInteger.class, context.getGlobal("a"));
    assertEquals(new BigInteger("1267650600228229401496703205376"), context.getGlobal("a"));
    assertEquals(new BigInteger("-1267650600228229401496703205377"), context.getGlobal("b"));
  }

  @Test
  public void pythonExceptionsAreTranslated() {
    var context = run("""
        import mymodule

        try_result = None
        """);
    // ZeroDivisionError with the Python traceback preserved
    var division = assertThrows(PyBaseException.class, () ->
        Engine.run(context, new Engine.Config(pythonLib, false), """
            import mymodule
            result = mymodule.divide(1, 0)
            """));
    assertInstanceOf(PyZeroDivisionError.class, division);
    assertEquals("division by zero", division.getMessage());
    var cause = division.getCause();
    assertTrue(cause != null && Arrays.stream(cause.getStackTrace())
        .anyMatch(element -> element.getClassName().contains("mymodule")),
        "the Python traceback is preserved as stack trace elements of the cause");

    // ImportError
    var importError = assertThrows(PyBaseException.class, () ->
        Engine.run(context, new Engine.Config(pythonLib, false), "import no_such_module_anywhere\n"));
    assertInstanceOf(PyImportError.class, importError);

    // AttributeError on a missing module attribute
    var attributeError = assertThrows(PyBaseException.class, () ->
        Engine.run(context, new Engine.Config(pythonLib, false), "import mymodule\nresult = mymodule.does_not_exist\n"));
    assertInstanceOf(PyAttributeError.class, attributeError);

    // a TypeError from CPython argument binding
    var typeError = assertThrows(PyBaseException.class, () ->
        Engine.run(context, new Engine.Config(pythonLib, false), "import mymodule\nresult = mymodule.add(1)\n"));
    assertInstanceOf(PyTypeError.class, typeError);
    assertTrue(typeError.getMessage().contains("missing 1 required positional argument"));
  }

  @Test
  public void jepObjectsNeverEscapeThePublicApi() {
    var context = run("""
        import mymodule

        module = mymodule
        string_value = mymodule.VERSION
        int_value = mymodule.ANSWER
        none_value = mymodule.no_args()
        """);
    for (var name : List.of("module", "string_value", "int_value", "none_value")) {
      var value = context.getGlobal(name);
      assertFalse(value instanceof PyObject, name + " leaks a JEP object");
    }
    assertInstanceOf(String.class, context.getGlobal("string_value"));
    assertEquals(42L, context.getGlobal("int_value"));
    assertEquals("no_args called", context.getGlobal("none_value"));
  }

  @Test
  public void attributeStoreAndDeletionRemainUnsupported() {
    assertThrows(UnsupportedSyntaxException.class, () ->
        run("import mymodule\nmymodule.ANSWER = 1\n"));
    assertThrows(UnsupportedSyntaxException.class, () ->
        run("import mymodule\ndel mymodule.ANSWER\n"));
  }

  // ---------------------------------------------------------------------------------------------
  // argument conversion identity

  @Test
  public void argumentsOfOneCallShareOneIdentityMemo() {
    var context = run("""
        import protocol
        shared = [1, 2]
        probe = protocol.Probe(21)
        a = protocol.same_identity(shared, shared, first=shared)
        b = protocol.same_identity(probe, probe, first=probe)
        c = protocol.same_identity([1], [1], first=[1])
        """);
    assertEquals(Boolean.TRUE, context.getGlobal("a"),
        "a native container passed positionally twice and as a keyword value reaches Python as one object");
    assertEquals(Boolean.TRUE, context.getGlobal("b"));
    assertEquals(Boolean.FALSE, context.getGlobal("c"), "three distinct lists stay distinct");
  }

  @Test
  public void cyclicNativeContainersKeepTheirIdentityAcrossArguments() {
    var context = run("""
        import protocol
        shared = []
        shared.append(shared)
        a = protocol.same_identity(shared, shared, first=shared)
        b = protocol.same_elements((shared, shared))
        """);
    assertEquals(Boolean.TRUE, context.getGlobal("a"),
        "the cyclic list converts to a single self-referencing Python list");
    assertEquals(Boolean.TRUE, context.getGlobal("b"),
        "the two elements of the pair are the same converted object");
  }

  @Test
  public void foreignObjectsNestedInNativeContainersKeepTheirIdentity() {
    var context = run("""
        import protocol
        probe = protocol.Probe(21)
        other = protocol.Probe(21)
        a = protocol.same_elements((probe, probe))
        b = protocol.same_elements((probe, other))
        """);
    assertEquals(Boolean.TRUE, context.getGlobal("a"),
        "the same foreign object appearing twice in one invocation reaches Python once");
    assertEquals(Boolean.FALSE, context.getGlobal("b"), "two distinct foreign objects stay distinct");
  }

  @Test
  public void independentInvocationsUseIndependentIdentityMemos() {
    var context = run("""
        import protocol
        shared = [1, 2]
        first = protocol.remember(shared)
        second = protocol.remember(shared)
        """);
    assertEquals(Boolean.FALSE, context.getGlobal("first"), "the first call has nothing to compare with");
    assertEquals(Boolean.FALSE, context.getGlobal("second"),
        "each invocation converts its arguments again: the memo is local to one invocation");
  }

  // ---------------------------------------------------------------------------------------------
  // from ... import ...

  @Test
  public void fromImportBindsTheImportedMember() {
    var context = run("""
        from mymodule import add
        result = add(10, 20)
        """);
    assertEquals(30L, context.getGlobal("result"));
  }

  @Test
  public void fromImportWithAliasBindsTheAlias() {
    var context = run("""
        from mymodule import add as plus
        result = plus(10, 20)
        """);
    assertEquals(30L, context.getGlobal("result"));
    // the imported name is not bound
    assertThrows(PyNameError.class, () -> context.getGlobal("add"));
  }

  @Test
  public void fromImportWithSeveralNamesBindsEachMember() {
    var context = run("""
        from mymodule import add, ANSWER, hello as greet
        a = add(ANSWER, 1)
        b = greet("Bob")
        """);
    assertEquals(43L, context.getGlobal("a"));
    assertEquals("Hello Bob", context.getGlobal("b"));
  }

  @Test
  public void fromImportWithParenthesizedListAndTrailingComma() {
    var context = run("""
        from mymodule import (
            add,
            ANSWER,
        )
        result = add(ANSWER, 0)
        """);
    assertEquals(42L, context.getGlobal("result"));
  }

  @Test
  public void fromImportOfASubmoduleImportsTheSubmodule() {
    var context = run("""
        from pkg import sub
        result = sub.sub_function()
        """);
    // the package `pkg` does not import `sub` itself: the member is only available because
    // the from-list machinery of CPython imported `pkg.sub` when the attribute was missing
    assertEquals("sub_function called", context.getGlobal("result"));
  }

  @Test
  public void fromImportOfAPackageMemberReadsThePackageAttribute() {
    var context = run("""
        from pkg import PKG_VALUE
        result = PKG_VALUE
        """);
    assertEquals("package", context.getGlobal("result"));
  }

  @Test
  public void fromImportOfAMissingModuleRaisesAnImportError() {
    var error = assertThrows(PyBaseException.class, () ->
        run("from no_such_module_anywhere import member\n"));
    assertInstanceOf(PyImportError.class, error);
  }

  @Test
  public void fromImportOfAMissingMemberRaisesAnImportError() {
    var error = assertThrows(PyBaseException.class, () ->
        run("from mymodule import does_not_exist\n"));
    assertInstanceOf(PyImportError.class, error);
    assertTrue(error.getMessage().contains("cannot import name 'does_not_exist' from 'mymodule'"),
        () -> "unexpected message: " + error.getMessage());
    // nothing is bound when the import fails
    var context = new ModuleContext();
    assertThrows(PyBaseException.class, () ->
        Engine.run(context, new Engine.Config(pythonLib, false), "from mymodule import does_not_exist\n"));
    assertThrows(PyNameError.class, () -> context.getGlobal("does_not_exist"));
  }

  @Test
  public void fromImportInsideAFunctionBindsALocal() {
    var context = run("""
        def f():
            from mymodule import add
            return add(3, 4)

        result = f()
        """);
    assertEquals(7L, context.getGlobal("result"));
  }

  @Test
  public void fromImportBoundNameDeclaredGlobalBindsTheModuleGlobal() {
    var context = run("""
        def f():
            global answer
            from mymodule import ANSWER as answer

        f()
        result = answer
        """);
    assertEquals(42L, context.getGlobal("result"));
  }

  @Test
  public void fromImportKeepsTheMathOverride() {
    var context = run("""
        from math import sin, pi
        result = sin(0)
        """);
    assertEquals(0.0, ((Number) context.getGlobal("result")).doubleValue(),
        "sin comes from the native math wrapper, like with `import math`");
    assertEquals(StrictMath.PI, (double) context.getGlobal("pi"), 1e-12,
        "pi is the native constant, like with `import math`");
  }

  @Test
  public void fromImportKeepsTheSysOverride() {
    var context = run("from sys import exit\n");
    assertInstanceOf(PyFunction.class, context.getGlobal("exit"),
        "sys.exit is the native shim raising PySystemExit, like with `import sys`");
  }

  @Test
  public void twoExecutionsGetIndependentForeignObjects() {
    var first = run("""
        from mymodule import add
        result = add(1, 2)
        """);
    var second = run("""
        from mymodule import add
        result = add(3, 4)
        """);
    assertEquals(3L, first.getGlobal("result"));
    assertEquals(7L, second.getGlobal("result"));
    assertNotSame(first.getGlobal("add"), second.getGlobal("add"),
        "the foreign objects of one execution do not leak into the other");
  }


  @Nested
  public final class DispatcherConversions {
    @Test
    public void invokeExposesEveryClassifiedKind() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, """
          import protocol
          probe = protocol.Probe(21)
          """, () -> {
        var probe = (PyForeignObject) moduleContext.getGlobal("probe");
        var runtime = probe.runtime();
        var module = (PyForeignObject) moduleContext.getGlobal("protocol");
        var identity = ((PyForeignObject) module.getAttribute("identity")).pyObject().as(PyCallable.class);

        // Python None
        assertSame(PyNone.INSTANCE, runtime.invoke(identity, PyNone.INSTANCE));
        // Boolean
        assertEquals(Boolean.TRUE, runtime.invoke(identity, Boolean.TRUE));
        // a small int and an int larger than a long
        assertEquals(42L, runtime.invoke(identity, 42L));
        var big = new BigInteger("1267650600228229401496703205376");
        assertEquals(big, runtime.invoke(identity, big));
        // a float
        assertEquals(2.5d, runtime.invoke(identity, 2.5d));
        // a String argument; a Python str SUBCLASS result is covered by the repr test of
        // ForeignIntrinsicsTest, which goes through the same dispatcher raw-str path
        assertEquals("hello", runtime.invoke(identity, "hello"));
        // an opaque object stays foreign, its identity preserved through the envelope
        var returned = runtime.invoke(identity, probe);
        assertInstanceOf(PyForeignObject.class, returned, "a foreign object stays foreign");
        assertTrue(ForeignIntrinsics.sameOrEqual(probe, returned, probe),
            "the envelope returns the same Python object");
      });
    }

    @Test
    public void invokeExposesNativeContainersAsForeignObjectsWithTheirIdentity() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, """
          import protocol
          """, () -> {
        var module = (PyForeignObject) moduleContext.getGlobal("protocol");
        var runtime = module.runtime();
        var identity = ((PyForeignObject) module.getAttribute("identity")).pyObject().as(PyCallable.class);

        // a native list converted as an argument comes back as a foreign object
        var nativeList = new PyList<>(1L, 2L);
        var returned = runtime.invoke(identity, nativeList);
        assertInstanceOf(PyForeignObject.class, returned, "the converted list stays foreign");
        assertEquals(2L, runtime.invoke(runtime.callable(CallableKind.LEN), returned));

        // the same foreign object appearing twice in an invocation is the same Python object
        assertTrue(runtime.invokeBool(runtime.operator(OpKind.IS), returned, returned),
            "the same wrapper converts to the same Python object");
      });
    }

    @Test
    public void invokeSharesOneIdentityMemoAcrossItsArguments() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, """
          import protocol
          """, () -> {
        var module = (PyForeignObject) moduleContext.getGlobal("protocol");
        var runtime = module.runtime();

        // the same native container at two argument positions converts to ONE Python list
        var shared = new PyList<>(1L, 2L);
        assertEquals(Boolean.TRUE, runtime.invoke(runtime.operator(ForeignPythonRuntime.OpKind.IS), shared, shared),
            "one memo for the whole invocation: the same object reaches Python once");
        var other = new PyList<>(1L, 2L);
        assertEquals(Boolean.FALSE, runtime.invoke(runtime.operator(OpKind.IS), shared, other),
            "distinct native containers stay distinct");
      });
    }

    @Test
    public void invokeBoolAppliesPythonTruthinessInsideTheDispatcher() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, """
          import protocol
          weird_a = protocol.WeirdEq(1)
          weird_b = protocol.WeirdEq(2)
          zero = protocol.Probe(0)
          """, () -> {
        var weirdA = (PyForeignObject) moduleContext.getGlobal("weird_a");
        var weirdB = (PyForeignObject) moduleContext.getGlobal("weird_b");
        var zero = (PyForeignObject) moduleContext.getGlobal("zero");
        var runtime = weirdA.runtime();

        // WeirdEq.__eq__ returns a BoolResult decided by __bool__, WeirdEq.__lt__ a
        // LenResult decided by __len__: the truthiness is applied inside the dispatcher
        assertEquals(Boolean.FALSE, runtime.invokeBool(runtime.operator(OpKind.EQ), weirdA, weirdB));
        assertEquals(Boolean.TRUE, runtime.invokeBool(runtime.operator(OpKind.LT), weirdA, weirdB));
        // the bool builtin itself through the boolean dispatcher
        assertEquals(Boolean.FALSE, runtime.invokeBool(runtime.callable(CallableKind.BOOL), zero));
      });
    }

    @Test
    public void foreignReferencesOfUnreachableWrappersAreClosedDuringInvocations() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, """
          import protocol
          probe = protocol.Probe(21)
          """, () -> {
        var probe = (PyForeignObject) moduleContext.getGlobal("probe");
        var runtime = probe.runtime();
        var module = (PyForeignObject) moduleContext.getGlobal("protocol");
        var identity = ((PyForeignObject) module.getAttribute("identity")).pyObject().as(PyCallable.class);

        // a fresh wrapper around the same Python object, then the only strong reference
        // to the wrapper is dropped
        var holder = new AtomicReference<PyForeignObject>();
        holder.set((PyForeignObject) runtime.invoke(identity, probe));
        var pyObject = holder.get().pyObject();
        holder.set(null);

        // the next owner-thread invocation drains the reference queue and closes the
        // Python reference of the unreachable wrapper
        var closed = false;
        for (var attempt = 0; attempt < 10 && !closed; attempt++) {
          System.gc();
          try {
            Thread.sleep(20);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
          }
          runtime.invoke(runtime.operator(OpKind.IS), 1L, 1L);
          try {
            pyObject.getAttr("value", Object.class);
          } catch (Exception e) {
            closed = true;  // a closed JEP object can not be used anymore
          }
        }
        assertTrue(closed, "the reference of the unreachable wrapper was closed");
      });
    }
  }


  @Nested
  public final class SpecializedInvocations {
    /// The foreign `protocol` module of the current verification scope.
    private static PyForeignObject module(ModuleContext context) {
      return (PyForeignObject) context.getGlobal("protocol");
    }

    /// The runtime owning the foreign objects of the current verification scope.
    private static ForeignPythonRuntime runtimeOf(ModuleContext context) {
      return module(context).runtime();
    }

    /// A Python callable of the current scope, retrieved through its module attribute.
    private static PyCallable callableOf(PyForeignObject module, String name) {
      return ((PyForeignObject) module.getAttribute(name)).pyObject().as(PyCallable.class);
    }

    @Test
    public void invoke0CallsACallableWithoutArguments() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var module = module(moduleContext);

        assertEquals(1L, runtime.invoke0(callableOf(module, "opaque_function")));
        // identity requires one argument: CPython raises, the error is translated as usual
        assertThrows(PyTypeError.class, () -> runtime.invoke0(callableOf(module, "identity")));
      });
    }

    @Test
    public void invoke1PassesEachEligiblePrimitiveTypeToPython() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var identity = callableOf(module(moduleContext), "identity");

        // exactly the four types of the primitive fast path
        assertEquals(42L, runtime.invoke1(identity, 42L));
        var big = new BigInteger("1267650600228229401496703205376");
        assertEquals(big, runtime.invoke1(identity, big));
        assertEquals(2.5d, runtime.invoke1(identity, 2.5d));
        assertEquals("hello", runtime.invoke1(identity, "hello"));
      });
    }

    @Test
    public void invoke2PassesEligiblePrimitivesToPython() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var echo2 = callableOf(module(moduleContext), "echo2");
        var big = new BigInteger("1267650600228229401496703205376");

        // mixed eligible arguments still take the primitive fast path
        assertEquals(21L, runtime.invoke2(echo2, 21L, 42L));
        assertEquals("hello", runtime.invoke2(echo2, "hello", 21L));
        assertEquals(2.5d, runtime.invoke2(echo2, 2.5d, 21L));
        assertEquals(big, runtime.invoke2(echo2, big, "hello"));

        // the results keep being classified by the `_orvet_invoke` dispatcher
        assertEquals(43L, runtime.invoke2(runtime.operator(OpKind.ADD), 20L, 23L));
        assertEquals("ab", runtime.invoke2(runtime.operator(OpKind.ADD), "a", "b"));
        assertEquals(3.5d, runtime.invoke2(runtime.operator(OpKind.TRUE_DIV), 7L, 2L));
      });
    }

    @Test
    public void invoke1UsesTheGenericPathForIneligibleArguments() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\nprobe = protocol.Probe(21)\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var identity = callableOf(module(moduleContext), "identity");
        var probe = (PyForeignObject) moduleContext.getGlobal("probe");

        // Boolean and PyNone are deliberately not eligible for the primitive fast path
        assertEquals(Boolean.TRUE, runtime.invoke1(identity, Boolean.TRUE));
        assertSame(PyNone.INSTANCE, runtime.invoke1(identity, PyNone.INSTANCE));

        // a foreign object keeps the generic conversion and its Python identity
        var returned = runtime.invoke1(identity, probe);
        assertInstanceOf(PyForeignObject.class, returned);
        assertTrue(ForeignIntrinsics.sameOrEqual(probe, returned, probe),
            "the envelope returns the same Python object");

        // the native containers are converted recursively by the generic path
        var list = runtime.invoke1(identity, new PyList<>(1L, 2L));
        assertInstanceOf(PyForeignObject.class, list);
        assertEquals(2L, runtime.invoke1(runtime.callable(CallableKind.LEN), list));

        var tuple = runtime.invoke1(identity, new PyTuple.PyTuple2(1L, 2L));
        assertInstanceOf(PyForeignObject.class, tuple);
        assertEquals(2L, runtime.invoke1(runtime.callable(CallableKind.LEN), tuple));

        var dict = new PyDict<Object, Object>();
        dict.put("x", 1L);
        var dictResult = runtime.invoke1(identity, dict);
        assertInstanceOf(PyForeignObject.class, dictResult);
        assertEquals(1L, runtime.invoke1(runtime.callable(CallableKind.LEN), dictResult));

        var range = runtime.invoke1(identity, PyRange.of(0L, 3L, 1L));
        assertInstanceOf(PyForeignObject.class, range);
        assertEquals(3L, runtime.invoke1(runtime.callable(CallableKind.LEN), range));

        var slice = runtime.invoke1(identity, PySlice.of(1L, 3L, PyNone.INSTANCE));
        assertInstanceOf(PyForeignObject.class, slice);
        assertEquals("slice(1, 3, None)", runtime.invoke1(runtime.callable(CallableKind.STR), slice));
      });
    }

    @Test
    public void invoke2FallsBackToTheGenericPathWhenOneArgumentIsNotEligible() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\nprobe = protocol.Probe(21)\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var echo2 = callableOf(module(moduleContext), "echo2");
        var probe = (PyForeignObject) moduleContext.getGlobal("probe");
        var list = new PyList<>(1L, 2L);

        // Long + Boolean, Long + PyNone, foreign + Long, Long + PyList: one ineligible
        // argument is enough for the whole invocation to take the generic path
        assertEquals(Boolean.TRUE, runtime.invoke2(echo2, Boolean.TRUE, 21L));
        assertEquals(21L, runtime.invoke2(echo2, 21L, PyNone.INSTANCE));
        var returned = runtime.invoke2(echo2, probe, 21L);
        assertInstanceOf(PyForeignObject.class, returned);
        assertTrue(ForeignIntrinsics.sameOrEqual(probe, returned, probe),
            "the foreign object comes back as the same Python object");
        assertEquals(21L, runtime.invoke2(echo2, 21L, list));
      });
    }

    @Test
    public void theGenericFallbackOfInvoke2SharesOneIdentityMemo() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\nprobe = protocol.Probe(21)\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var isOperator = runtime.operator(OpKind.IS);
        var probe = (PyForeignObject) moduleContext.getGlobal("probe");

        // aliasing between positional arguments: one memo for the whole invocation
        var shared = new PyList<>(1L, 2L);
        assertEquals(Boolean.TRUE, runtime.invoke2(isOperator, shared, shared),
            "the same container at two argument positions reaches Python as one object");
        assertEquals(Boolean.FALSE, runtime.invoke2(isOperator, shared, new PyList<>(1L, 2L)),
            "distinct native containers stay distinct");

        // the same wrapper at two argument positions is the same Python object
        assertEquals(Boolean.TRUE, runtime.invoke2(isOperator, probe, probe));
      });
    }

    @Test
    public void nestedAndCyclicContainersConvertThroughTheGenericFallback() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var module = module(moduleContext);
        var identity = callableOf(module, "identity");
        var sameElements = callableOf(module, "same_elements");

        // a cyclic list converts to one self-referencing Python list
        var cyclic = new PyList<Object>();
        cyclic.append(cyclic);
        var pair = new PyTuple.PyTuple2(cyclic, cyclic);
        assertEquals(Boolean.TRUE, runtime.invoke1(sameElements, pair),
            "the cyclic list converts once, so both elements of the pair are the same object");

        // nested containers convert recursively
        var dict = new PyDict<Object, Object>();
        dict.put("x", 1L);
        var nested = new PyList<Object>(new PyTuple.PyTuple2(1L, "two"), dict);
        var returned = runtime.invoke1(identity, nested);
        assertInstanceOf(PyForeignObject.class, returned);
        assertEquals(2L, runtime.invoke1(runtime.callable(CallableKind.LEN), returned));
        assertInstanceOf(PyForeignObject.class, runtime.invoke2(runtime.operator(OpKind.GETITEM), returned, 0L));
      });
    }

    @Test
    public void aForeignObjectOfAnotherRuntimeIsRejectedByTheSpecializedInvocations() {
      // a foreign object retained from a previous execution: its runtime is closed but
      // still distinct from the runtime of the current scope
      var firstContext = run("import protocol\nprobe = protocol.Probe(21)\n");
      var foreign = firstContext.getGlobal("probe");

      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var isOperator = runtime.operator(OpKind.IS);

        // the generic fallback of invoke1 and invoke2 rejects it before reaching CPython
        var failure = assertThrows(PyRuntimeError.class, () -> runtime.invoke1(isOperator, foreign));
        assertTrue(failure.getMessage().contains("another Python runtime"));
        var failure2 = assertThrows(PyRuntimeError.class, () -> runtime.invoke2(isOperator, foreign, 21L));
        assertTrue(failure2.getMessage().contains("another Python runtime"));
      });
    }

    @Test
    public void invokeBoolAppliesPythonTruthinessThroughTheSpecializedPaths() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, """
          import protocol
          weird_a = protocol.WeirdEq(1)
          weird_b = protocol.WeirdEq(2)
          zero = protocol.Probe(0)
          """, () -> {
        var runtime = runtimeOf(moduleContext);
        var module = module(moduleContext);
        var weirdA = (PyForeignObject) moduleContext.getGlobal("weird_a");
        var weirdB = (PyForeignObject) moduleContext.getGlobal("weird_b");
        var zero = (PyForeignObject) moduleContext.getGlobal("zero");

        // primitive fast path: eligible arguments, the truthiness decided in Python by
        // `_orvet_invoke_bool`
        assertTrue(runtime.invokeBool2(runtime.operator(OpKind.EQ), 1L, 1L));
        assertFalse(runtime.invokeBool2(runtime.operator(OpKind.EQ), "a", "b"));
        assertTrue(runtime.invokeBool1(runtime.callable(CallableKind.BOOL), "hello"));
        assertFalse(runtime.invokeBool1(runtime.callable(CallableKind.BOOL), ""));

        // generic fallback: a rich comparison returning a LenResult, decided by __len__,
        // and a Probe(0) whose __bool__ returns False
        assertTrue(runtime.invokeBool2(runtime.operator(OpKind.LT), weirdA, weirdB),
            "WeirdEq.__lt__ returns a LenResult(1), truthy through __len__");
        assertFalse(runtime.invokeBool1(runtime.callable(CallableKind.BOOL), zero),
            "the truthiness comes from Probe.__bool__, not from the non-empty store");
      });
    }

    @Test
    public void theSpecializedPathsTranslateExceptionsLikeTheGenericPath() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);

        // primitive fast path: a Python TypeError between two eligible primitives
        var typeError = assertThrows(PyTypeError.class,
            () -> runtime.invoke2(runtime.operator(OpKind.ADD), 1L, "a"));
        assertTrue(typeError.getMessage().contains("unsupported operand type"));
        // primitive fast path: a missing argument raises the CPython TypeError
        // (operator.add is a C function: the message comes from the argument clinic)
        assertTrue(assertThrows(PyTypeError.class,
            () -> runtime.invoke1(runtime.operator(OpKind.ADD), 1L)).getMessage()
            .contains("expected 2 arguments"));
        // primitive fast path: a ZeroDivisionError keeps its translation
        assertThrows(PyZeroDivisionError.class,
            () -> runtime.invoke2(runtime.operator(OpKind.TRUE_DIV), 1L, 0L));
        // generic fallback: an ineligible argument (a Boolean) with a missing argument
        // raises the same CPython TypeError
        assertThrows(PyTypeError.class,
            () -> runtime.invoke1(runtime.operator(OpKind.ADD), Boolean.TRUE));
      });
    }

    @Test
    public void theSpecializedInvocationsCheckTheOwnerThread() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var identity = callableOf(module(moduleContext), "identity");
        var failure = new AtomicReference<Throwable>();
        var other = new Thread(() -> {
          try {
            runtime.invoke0(identity);
            runtime.invoke1(identity, 21L);
            runtime.invoke2(identity, 21L, 42L);
            runtime.invokeBool1(runtime.callable(CallableKind.BOOL), "hello");
          } catch (Throwable t) {
            failure.set(t);
          }
        });
        try {
          other.start();
          other.join();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new AssertionError(e);
        }
        assertInstanceOf(PyRuntimeError.class, failure.get(),
            "a specialized invocation from a non-owner thread fails immediately");
        assertTrue(failure.get().getMessage().contains("owner thread"));
      });
    }

    @Test
    public void fastPathInvocationsDeferTheReferenceCleanupToAGenericInvocation() {
      var moduleContext = new ModuleContext();
      runInScope(moduleContext, "import protocol\nprobe = protocol.Probe(21)\n", () -> {
        var runtime = runtimeOf(moduleContext);
        var probeType = callableOf(module(moduleContext), "Probe");

        // a fresh wrapper created by a fast-path invocation (a Long argument); the only
        // strong reference to the wrapper is dropped
        var holder = new AtomicReference<PyForeignObject>();
        holder.set((PyForeignObject) runtime.invoke1(probeType, 21L));
        var pyObject = holder.get().pyObject();
        assertEquals(21L, pyObject.getAttr("value", Long.class));
        holder.set(null);

        // fast-path invocations do not drain the reference queue: the Python reference of
        // the unreachable wrapper is still open
        System.gc();
        assertEquals(42L, runtime.invoke2(runtime.operator(OpKind.ADD), 20L, 22L));
        assertEquals(21L, pyObject.getAttr("value", Long.class),
            "a fast-path invocation does not close the reference of an unreachable wrapper");

        // a generic (converting) invocation drains the queue and closes it
        var closed = false;
        for (var attempt = 0; attempt < 10 && !closed; attempt++) {
          System.gc();
          try {
            Thread.sleep(20);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
          }
          runtime.invoke(runtime.operator(OpKind.IS), 1L, 1L);
          try {
            pyObject.getAttr("value", Long.class);
          } catch (Exception e) {
            closed = true;  // a closed JEP object can not be used anymore
          }
        }
        assertTrue(closed, "the next generic invocation closed the deferred reference");
      });
    }

    @Test
    public void shutdownClosesEveryRemainingTrackedReference() {
      // a standalone runtime, outside an execution scope: close() releases every tracked
      // reference, including the one created by a fast-path invocation and never drained
      var runtime = ForeignPythonRuntime.create(pythonLib, false);
      var module = runtime.importModule("protocol");
      var probeType = ((PyForeignObject) module.getAttribute("Probe")).pyObject().as(PyCallable.class);
      var instance = (PyForeignObject) runtime.invoke1(probeType, 33L);
      var pyObject = instance.pyObject();
      assertEquals(33L, pyObject.getAttr("value", Long.class));

      runtime.close();
      assertThrows(RuntimeException.class, () -> pyObject.getAttr("value", Long.class),
          "the Python reference is closed by the shutdown");
    }
  }


  @Nested
  public final class Callbacks {

    @Test
    public void passedFunctionIsCallableFromCPython() {
      var context = run("""
          import callbacks

          def multiply(value, factor=1):
              return value * factor

          def five():
              return 5

          a = callbacks.is_callable(multiply)
          b = callbacks.apply(multiply)
          c = callbacks.call_with_no_arguments(five)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("a"),
          "a PyFunction passed to CPython is a callable");
      assertEquals(42L, context.getGlobal("b"),
          "CPython calls the callback with normal syntax, with positional and keyword arguments");
      assertEquals(5L, context.getGlobal("c"),
          "the callback works with zero positional arguments and no keyword arguments");
    }

    @Test
    public void callbackArgumentsFollowOrvetBindingSemantics() {
      var context = run("""
          import callbacks

          def bounded(a, b=10, /, c=20, *rest, d=30, **kwargs):
              return (a, b, c, rest, d, kwargs)

          result = callbacks.check_binding(bounded, (1, 2, 3, (4,), 40, {"e": 50}))
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "positional-only parameters, defaults, keyword-only parameters, *args and"
          + " **kwargs bind exactly like an ordinary Orvet call");
    }

    @Test
    public void keywordOrderIsPreservedThroughTheCallback() {
      var context = run("""
          import callbacks

          def gather(**kwargs):
              return kwargs

          result = callbacks.check_keyword_order(gather)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "the keyword names and values preserve the insertion order of the Python dictionary");
    }

    @Test
    public void scalarValuesRoundTripThroughTheCallback() {
      var context = run("""
          import callbacks

          def echo(value):
              return value

          result = callbacks.pass_scalars(echo)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "None, booleans, floats, strings, integers larger than a long and Ellipsis"
          + " round-trip correctly");
    }

    @Test
    public void containersPassedToACallbackRemainForeignObjects() {
      var context = run("""
          import callbacks

          def first(value, *rest):
              return value

          result = callbacks.pass_containers(first)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "a Python list, tuple or dictionary passed to a callback keeps its CPython identity");
    }

    @Test
    public void singleTupleArgumentIsUnpackedAsDocumented() {
      var context = run("""
          import callbacks

          def spread(a, b):
              return ("unpacked", a, b)

          result = callbacks.spread_single_tuple(spread)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "JEP 4.4.0 delivers a call with exactly one positional argument raw, so an"
          + " exact tuple as the single positional argument is unpacked (documented"
          + " in PyFunction.__call__)");
    }

    @Test
    public void returnedContainersAreRealCPythonContainers() {
      var context = run("""
          import callbacks

          def native_list():
              return [1, 2, 3]

          def native_dict():
              return {"x": 1}

          list_ok = callbacks.check_returned_container(native_list, "list", [1, 2, 3])
          dict_ok = callbacks.check_returned_container(native_dict, "dict", {"x": 1})
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("list_ok"),
          "an Orvet list returned by a callback is a real CPython list");
      assertEquals(Boolean.TRUE, context.getGlobal("dict_ok"),
          "an Orvet dictionary returned by a callback is a real CPython dictionary");
    }

    @Test
    public void returnedForeignObjectIsTheOriginalCPythonObject() {
      var context = run("""
          import callbacks
          import protocol

          probe = protocol.Probe(21)

          def echo(value):
              return value

          result = callbacks.check_returned_foreign(echo, probe)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "a PyForeignObject returned by a callback is the original CPython object");
    }

    @Test
    public void callbackCanReturnAnotherFunction() {
      var context = run("""
          import callbacks

          def make_multiplier():
              def multiply(value, factor=1):
                  return value * factor
              return multiply

          result = callbacks.call_returned_function(make_multiplier)
          """);
      assertEquals(18L, context.getGlobal("result"),
          "the returned PyFunction is itself callable from CPython through its `__call__`");
    }

    @Test
    public void storedCallbackIsCallableLaterInTheSameExecution() {
      var context = run("""
          import callbacks

          def triple(value):
              return value * 3

          callbacks.remember(triple)
          result = callbacks.call_stored(5)
          """);
      assertEquals(15L, context.getGlobal("result"),
          "a callback stored by CPython stays callable during the whole execution");
    }

    @Test
    public void bindingErrorsSurfaceAsPythonTypeErrors() {
      var context = run("""
          import callbacks

          def strict(a, b):
              return a + b

          def duplicating(a):
              return a

          missing = callbacks.call_without_required_arguments(strict)
          duplicate = callbacks.call_with_duplicate(duplicating)
          unknown = callbacks.call_with_unexpected_keyword(strict)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("missing"),
          "missing required arguments are reported as a Python TypeError");
      assertEquals(Boolean.TRUE, context.getGlobal("duplicate"),
          "a duplicate argument assignment is reported as a Python TypeError");
      assertEquals(Boolean.TRUE, context.getGlobal("unknown"),
          "an unexpected keyword is reported as a Python TypeError");
    }

    @Test
    public void callbackExceptionsPreserveTheirPythonType() {
      var context = run("""
          import callbacks

          def raise_value_error():
              raise ValueError("boom")

          result = callbacks.catch_value_error(raise_value_error)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "a PyValueError raised by a callback emerges in CPython as a ValueError");
    }

    @Test
    public void systemExitRaisedByACallbackIsACPythonSystemExit() {
      var context = run("""
          import callbacks

          def raise_system_exit():
              raise SystemExit(2)

          result = callbacks.catch_system_exit(raise_system_exit)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("result"),
          "a PySystemExit raised by a callback is caught by `except SystemExit` in CPython"
          + " without terminating the embedding");
    }

    @Test
    public void callbackFromAPythonThreadIsRejected() {
      var context = run("""
          import callbacks

          def multiply(value, factor=1):
              return value * factor

          rejected = callbacks.call_in_thread(multiply)
          after = multiply(6, factor=7)
          """);
      assertEquals(Boolean.TRUE, context.getGlobal("rejected"),
          "a callback invoked from a Python thread is rejected: no execution scope is"
          + " active on that thread, so the runtime never accesses CPython from it");
      assertEquals(42L, context.getGlobal("after"),
          "the callback still works from the owner thread after the rejected call");
    }
  }


  @Nested
  public final class Open {

    @Test
    public void writeAndReadRoundTrip(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("data.txt");
      assertEquals("hello\n", runCaptureOutput("""
          with open('%s', 'w') as f:
              f.write('hello')
          with open('%s') as f:
              print(f.read())
          """.formatted(file, file)));
    }

    @Test
    public void keywordOptionsAreForwardedToCPython(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("encoded.txt");
      assertEquals("hé\n", runCaptureOutput("""
          with open('%s', mode='w', encoding='utf-8') as f:
              f.write('hé')
          with open('%s', encoding='utf-8') as f:
              print(f.read())
          """.formatted(file, file)));
    }

    @Test
    public void flushAndCloseAreCallable(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("flushed.txt");
      assertEquals("x\n", runCaptureOutput("""
          f = open('%s', 'w')
          f.write('x')
          f.flush()
          f.close()
          print(open('%s').read())
          """.formatted(file, file)));
    }

    @Test
    public void cpythonArgumentErrorsArePreserved(@TempDir Path tempDir) {
      var file = tempDir.resolve("s.txt");
      assertRaises(PyTypeError.class, "open()");
      assertRaises(PyValueError.class, "open('%s', 'invalid mode')" .formatted(file));
    }

    @Test
    public void resultRemainsAForeignObject(@TempDir Path tempDir) {
      var file = tempDir.resolve("a.txt");
      var context = new ModuleContext();
      runInScope(context, """
        f = open('%s', 'w')
        """.formatted(file), () -> {
        var f = context.getGlobal("f");
        assertInstanceOf(PyForeignObject.class, f);
      });
    }

    @Test
    public void inputPrintOpenAndWithTogether(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("data.txt");
      assertEquals("What is your name? Hello Bob!\nBob\n", runWithInput("Bob\n", """
          name = input("What is your name? ")
          print(f"Hello {name}!")

          with open('%s', "w") as file:
              file.write(name)

          with open('%s') as file:
              print(file.read())
          """.formatted(file, file)));
    }
  }


  @Nested
  public final class PrintToFile {

    @Test
    public void printWritesTheFormattedTextThroughWrite(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("printed.txt");
      assertEquals("a bc\nd\n\n", runCaptureOutput("""
          with open('%s', 'w') as f:
              print('a', 'b', file=f, end='')
              print('c', file=f)
              print('d', file=f, sep='-')
          print(open('%s').read())
          """.formatted(file, file)));
    }

    @Test
    public void flushIsForwardedToTheFileObject(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("flushed.txt");
      assertEquals("x\n\n", runCaptureOutput("""
          with open('%s', 'w') as f:
              print('x', file=f, flush=True)
          print(open('%s').read())
          """.formatted(file, file)));
    }

    @Test
    public void writeAndReadThroughTheSameObject(@TempDir Path tempDir) throws IOException {
      var file = tempDir.resolve("same.txt");
      assertEquals("hello\n\n", runCaptureOutput("""
          f = open('%s', 'w+')
          print('hello', file=f)
          f.flush()
          f.seek(0)
          print(f.read())
          f.close()
          """.formatted(file)));
    }
  }


  @Nested
  public final class With {
    @Test
    public void exitSeesTheActiveException() throws IOException {
      assertEquals("('active True',)\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.ActiveException(log):
                  1 // 0
          except ZeroDivisionError:
              pass
          print(log.entries())
          """));
    }

    @Test
    public void bareRaiseInExitKeepsTheOriginalException() throws IOException {
      assertEquals("caught 'k'\n", runCaptureOutput("""
          import context_managers
          d = {}
          try:
              with context_managers.Reraising():
                  d['k']
          except KeyError as e:
              print('caught', e)
          """));
    }

    @Test
    public void exceptionRaisedByExitHasTheOriginalAsContext() throws IOException {
      assertEquals("('KeyError from ZeroDivisionError',)\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.ContextRecording(log):
                  with context_managers.Replacing():
                      1 // 0
          except KeyError:
              pass
          print(log.entries())
          """));
    }

    @Test
    public void specialMethodsAreInheritedAndBound() throws IOException {
      assertEquals("static-value\n", runCaptureOutput("""
          import context_managers
          with context_managers.InheritedStatic() as v:
              print(v)
          """));
    }

    @Test
    public void metaclassMethodsDoNotMakeAContextManager() {
      assertRaises(PyTypeError.class, """
          import context_managers
          with context_managers.OnlyMetaclassMethods():
              pass
          """);
    }

    @Test
    public void normalExitCallsExitWithNoneTriple() throws IOException {
      assertEquals("body\n('enter a', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          with context_managers.Manager('a', log):
              print('body')
          print(log.entries())
          """));
    }

    @Test
    public void enterResultIsBoundToTheAsTarget() throws IOException {
      assertEquals("a-value\n('enter a', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          with context_managers.Manager('a', log) as value:
              print(value)
          print(log.entries())
          """));
    }

    @Test
    public void exceptionalExitReceivesTheExceptionTriple() throws IOException {
      assertEquals("caught boom\n('enter a', 'exit a TypeError')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.Manager('a', log):
                  raise TypeError('boom')
          except TypeError as e:
              print('caught', e)
          print(log.entries())
          """));
    }

    @Test
    public void exceptionPropagatesWhenExitDoesNotSuppress() {
      assertRaises(PyTypeError.class, """
          import context_managers
          log = context_managers.Log()
          with context_managers.Manager('a', log):
              raise TypeError('boom')
          """);
    }

    @Test
    public void assignmentInWithBodyIsVisibleAfterwards() throws IOException {
      assertEquals("1\n('enter a', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          def f():
              with context_managers.Manager('a', log) as n:
                  v = 1
              return v
          print(f())
          print(log.entries())
          """));
    }

    @Test
    public void truthyExitRequestsUnsupportedSuppression() throws IOException {
      assertEquals("caught unsupported\n('enter', 'exit ValueError')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.Suppressing(log):
                  raise ValueError('suppressed')
          except NotImplementedError as e:
              print('caught unsupported')
          print(log.entries())
          """));

      assertRaises(PyNotImplementedError.class, """
          import context_managers
          with context_managers.Suppressing(context_managers.Log()):
              raise ValueError('suppressed')
          print('unreachable')
          """);
    }

    @Test
    public void selectiveSuppressionByExceptionClass() throws IOException {
      assertEquals("caught unsupported\n", runCaptureOutput("""
          import context_managers
          try:
              with context_managers.ValueErrorSuppressor():
                  raise ValueError('gone')
          except NotImplementedError:
              print('caught unsupported')
          """));

      assertRaises(PyTypeError.class, """
          import context_managers
          with context_managers.ValueErrorSuppressor():
              raise TypeError('kept')
          """);
    }

    @Test
    public void nonBooleanExitResultsAreDecidedByTruthiness() throws IOException {
      assertRaises(PyNotImplementedError.class, """
          import context_managers
          with context_managers.TruthyExit():
              raise ValueError('x')
          print('unreachable')
          """);

      assertRaises(PyValueError.class, """
          import context_managers
          with context_managers.FalsyExit():
              raise ValueError('x')
          """);
    }

    @Test
    public void customBoolExitResultDecidesSuppression() throws IOException {
      assertEquals("caught unsupported\n", runCaptureOutput("""
          import context_managers
          try:
              with context_managers.BoolExit(True):
                  raise ValueError('x')
          except NotImplementedError:
              print('caught unsupported')
          """));

      assertRaises(PyValueError.class, """
          import context_managers
          with context_managers.BoolExit(False):
              raise ValueError('x')
          """);
    }

    @Test
    public void customLenExitResultDecidesSuppression() throws IOException {
      assertEquals("caught unsupported\n", runCaptureOutput("""
          import context_managers
          try:
              with context_managers.LenExit(3):
                  raise ValueError('x')
          except NotImplementedError:
              print('caught unsupported')
          """));

      assertRaises(PyValueError.class, """
          import context_managers
          with context_managers.LenExit(0):
              raise ValueError('x')
          """);
    }

    @Test
    public void javaSideErrorReachesExitAsRuntimeError() throws IOException {
      // `(-2.0) ** 0.5` raises a plain Java error, not a translated Python exception: the
      // fallback of the exceptional exit reports it to __exit__ as a RuntimeError.
      assertEquals("caught unsupported\n('enter', 'exit RuntimeError')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.Suppressing(log):
                  (-2.0) ** 0.5
          except NotImplementedError:
              print('caught unsupported')
          print(log.entries())
          """));

      assertRaises(UnimplementedFeatureError.class, """
          import context_managers
          with context_managers.Manager('a', context_managers.Log()):
              (-2.0) ** 0.5
          """);
    }

    @Test
    public void pythonSideErrorReachesExitAsTheOriginalException() throws IOException {
      assertEquals("caught context_managers.CustomError: boom\n"
          + "('enter', 'exit CustomError str=boom tb=True identical=True code=42')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              try:
                  with context_managers.Recording(log):
                      context_managers.raise_custom_error()
              except Exception as e:
                  print('caught', e)
              print(log.entries())
              """));
    }

    @Test
    public void nestedManagersReceiveTheSameExceptionInstance() throws IOException {
      assertEquals("caught boom\n"
          + "('enter', 'enter',"
          + " 'exit ValueError str=boom tb=True identical=True code=-',"
          + " 'exit ValueError str=boom tb=True identical=True code=-')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              try:
                  with context_managers.Recording(log):
                      with context_managers.Recording(log):
                          context_managers.raise_value_error()
              except ValueError as e:
                  print('caught', e)
              print(log.entries())
              """));
    }

    @Test
    public void builtinPythonErrorReachesExitAsTheOriginalException() throws IOException {
      assertEquals("caught boom\n"
          + "('enter', 'exit ValueError str=boom tb=True identical=True code=-')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              try:
                  with context_managers.Recording(log):
                      context_managers.raise_value_error()
              except ValueError as e:
                  print('caught', e)
              print(log.entries())
              """));
    }

    @Test
    public void javaSideErrorFollowsTheReconstructionFallback() throws IOException {
      // a Java-side exception has no original CPython exception,
      // it fallbacks to reconstruction
      var out = runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.Recording(log, True):
                  (-2.0) ** 0.5
          except NotImplementedError:
              print('caught unsupported')
          print(log.entries())
          """);
      assertTrue(out.contains("caught unsupported"), out);
      assertTrue(out.contains("'exit RuntimeError"), out);
      assertTrue(out.contains("tb=False identical=False code=-"), out);
    }

    @Test
    public void truthyNormalExitResultIsIgnored() throws IOException {
      assertEquals("after\n", runCaptureOutput("""
          import context_managers
          with context_managers.TruthyExit():
              pass
          print('after')
          """));
    }

    @Test
    public void failingEnterDoesNotCallExit() throws IOException {
      assertEquals("caught enter failed\n('enter',)\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.FailingEnter(log):
                  print('unreachable')
          except ValueError as e:
              print('caught', e)
          print(log.entries())
          """));
    }

    @Test
    public void failingEnterOfALaterItemExitsTheEarlierManagers() throws IOException {
      assertEquals("caught enter failed\n('enter a', 'enter', 'exit a ValueError')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              try:
                  with context_managers.Manager('a', log), context_managers.FailingEnter(log):
                      print('unreachable')
              except ValueError as e:
                  print('caught', e)
              print(log.entries())
              """));
    }

    @Test
    public void failingExitReplacesTheInFlightException() {
      // on the exceptional path
      assertRaises(PyKeyError.class, """
          import context_managers
          with context_managers.FailingExit():
              raise ValueError('x')
          """);
      // and on the normal path
      assertRaises(PyKeyError.class, """
          import context_managers
          with context_managers.FailingExit():
              pass
          """);
    }

    @Test
    public void failingInnerExitIsVisibleToTheOuterManager() throws IOException {
      assertEquals("caught exit failed\n('enter outer', 'exit outer KeyError')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              try:
                  with context_managers.Manager('outer', log):
                      with context_managers.FailingExit():
                          raise ValueError('inner')
              except KeyError as e:
                  print('caught', e)
              print(log.entries())
              """));
    }

    @Test
    public void failingAsTargetAssignmentCallsExit() throws IOException {
      var out = runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          try:
              with context_managers.Manager('a', log) as (one, two):
                  print('unreachable')
          except ValueError as e:
              print('caught', e)
          print(log.entries())
          """);
      assertTrue(out.contains("'enter a', 'exit a ValueError'"), out);
      assertFalse(out.contains("unreachable"), out);
    }

    @Test
    public void returnExitsTheManager() throws IOException {
      assertEquals("returned\n('enter a', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          def f():
              with context_managers.Manager('a', log):
                  return 'returned'
          print(f())
          print(log.entries())
          """));
    }

    @Test
    public void returnFromNestedManagersExitsInReverseOrder() throws IOException {
      assertEquals("returned\n('enter a', 'enter b', 'exit b -', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          def f():
              with context_managers.Manager('a', log):
                  with context_managers.Manager('b', log):
                      return 'returned'
          print(f())
          print(log.entries())
          """));
    }

    @Test
    public void breakInsideWithExitsTheManagerAndLeavesTheLoop() throws IOException {
      assertEquals("('enter a', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          while True:
              with context_managers.Manager('a', log):
                  break
              log.record('unreachable')
          print(log.entries())
          """));
    }

    @Test
    public void breakInsideALoopInsideWithDoesNotExitTheManager() throws IOException {
      assertEquals("('enter a', 'still-inside', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          with context_managers.Manager('a', log):
              for i in range(3):
                  break
              log.record('still-inside')
          print(log.entries())
          """));
    }

    @Test
    public void continueExitsTheInnerManagersOnly() throws IOException {
      assertEquals("('enter a', 'enter b', 'exit b -', 'exit a -', 'enter a', 'exit a -')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              for i in range(3):
                  with context_managers.Manager('a', log):
                      if i == 1:
                          break
                      with context_managers.Manager('b', log):
                          continue
              print(log.entries())
              """));
    }

    @Test
    public void multipleItemsExitInReverseEntryOrder() throws IOException {
      assertEquals("a-value b-value\n('enter a', 'enter b', 'exit b -', 'exit a -')\n",
          runCaptureOutput("""
              import context_managers
              log = context_managers.Log()
              with context_managers.Manager('a', log) as a, context_managers.Manager('b', log) as b:
                  print(a, b)
              print(log.entries())
              """));
    }

    @Test
    public void parenthesizedItemsHaveTheNestedSemantics() throws IOException {
      assertEquals("('enter a', 'enter b', 'exit b -', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          with (context_managers.Manager('a', log), context_managers.Manager('b', log)):
              pass
          print(log.entries())
          """));
    }

    @Test
    public void typeLevelLookupIgnoresInstanceShadowing() throws IOException {
      assertEquals("from-type\n", runCaptureOutput("""
          import context_managers
          with context_managers.shadowing_instance as value:
              print(value)
          """));
    }

    @Test
    public void managerWithOnlyInstanceMethodsIsRejected() {
      var exception = assertThrows(PyTypeError.class, () -> run("""
          import context_managers
          with context_managers.only_instance_methods as value:
              pass
          """));
      assertTrue(exception.getMessage().contains("does not support the context manager protocol"),
          exception.getMessage());
    }

    @Test
    public void exitResolvedBeforeEnterIsInvokedAfterwards() throws IOException {
      assertEquals("('enter', 'original-exit')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          with context_managers.Mutating(log):
              pass
          print(log.entries())
          """));
    }

    @Test
    public void nativeManagerIsRejected() {
      var exception = assertThrows(PyTypeError.class, () -> run("""
          with [1, 2]:
              pass
          """));
      assertTrue(exception.getMessage().contains("does not support the context manager protocol"),
          exception.getMessage());
    }

    @Test
    public void finallyInsideWithRunsBeforeTheManagerExit() throws IOException {
      assertEquals("('enter a', 'finally', 'exit a -')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          with context_managers.Manager('a', log):
              try:
                  pass
              finally:
                  log.record('finally')
          print(log.entries())
          """));
    }

    @Test
    public void returnFromWithInsideTryFinallyRunsTheExitThenTheFinalizer()
        throws IOException {
      assertEquals("returned\n('enter a', 'exit a -', 'finally')\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          def f():
              try:
                  with context_managers.Manager('a', log):
                      return 'returned'
              finally:
                  log.record('finally')
          print(f())
          print(log.entries())
          """));
    }

    @Test
    public void exceptionFromTheExitOfWithInsideTryFinallyRunsTheFinalizer()
        throws IOException {
      assertEquals("caught exit failed\n('finally',)\n", runCaptureOutput("""
          import context_managers
          log = context_managers.Log()
          def f():
              try:
                  with context_managers.FailingExit():
                      return 'value'
              finally:
                  log.record('finally')
          try:
              f()
          except KeyError as e:
              print('caught', e)
          print(log.entries())
          """));
    }
  }


  /// Locates the test Python library, `src/test/resources/foreign`, walking up from the
  /// working directory so the tests work from the project root or a submodule directory.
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
}
