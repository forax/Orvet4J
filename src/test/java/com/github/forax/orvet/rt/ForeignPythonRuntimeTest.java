package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyImportError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public final class ForeignPythonRuntimeTest {
  private static Path pythonLib;

  @BeforeAll
  public static void requirePythonRuntime() {
    pythonLib = testPythonLibrary();
    try {
      ForeignPythonRuntime.getInstance(pythonLib);
    } catch (Exception e) {
      Assumptions.assumeTrue(false, "Failed to initialize ForeignPythonRuntime " + e.getMessage());
    }
  }

  /// Runs a script whose module directory contains the test Python library.
  private static ModuleContext run(String source) {
    var moduleContext = new ModuleContext(pythonLib);
    Engine.run(moduleContext, source);
    return moduleContext;
  }

  @Test
  @Order(2)
  public void firstImportInitializesCPythonOnTheImportingThread() {
    var context = run("""
        import mymodule

        result = mymodule.add(10, 20)
        """);
    assertTrue(ForeignPythonRuntime.isInitialized(), "the first import initializes CPython");
    assertSame(Thread.currentThread(), ForeignPythonRuntime.ownerThreadOrNull(),
        "the interpreter is created on the importing thread");
    assertEquals(30L, context.getGlobal("result"));
  }

  @Test
  @Order(3)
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

  @Test
  @Order(4)
  public void moduleCachingSharesTheModuleState() {
    // importing the same module twice must go through CPython's sys.modules cache,
    // so the two module objects share their state
    run("""
        import mymodule
        mymodule.counter.increment()
        """);
    var context = run("""
        import mymodule
        value = mymodule.counter.value
        """);
    assertEquals(43L, context.getGlobal("value"),
        "the module state is shared, both imports resolved to the same module object");
  }

  @Test
  @Order(5)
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
  @Order(6)
  public void nestedAttributeAccess() {
    var context = run("""
        import pkg
        import mymodule

        a = pkg.sub.SUB_VALUE
        b = mymodule.make_counter().value
        """);
    assertEquals(1234L, context.getGlobal("a"));
    assertEquals(42L, context.getGlobal("b"));
  }

  @Test
  @Order(7)
  public void callableAttributesRemainForeignUntilCalled() {
    var context = run("""
        import mymodule
        add = mymodule.add
        """);
    var add = (PyForeignObject) context.getGlobal("add");
    assertInstanceOf(PyForeignObject.class, add, "a function attribute stays a foreign object");
    assertFalse(add.hasFunctionAdapter(), "no adapter is created by the attribute access");

    var adapter = add.asFunction();
    assertInstanceOf(PyFunction.class, adapter);
    assertTrue(add.hasFunctionAdapter(), "the first call to asFunction creates the adapter");
    assertSame(adapter, add.asFunction(), "subsequent calls reuse the same adapter");
    assertEquals(30L, adapter.call(10L, 20L));
    assertInstanceOf(PyForeignObject.class, context.getGlobal("add"), "the wrapper is not replaced by the adapter");
  }

  @Test
  @Order(8)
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
  @Order(9)
  public void boundMethods() {
    var context = run("""
        import mymodule

        counter = mymodule.make_counter()
        result = counter.increment()
        """);
    assertEquals(43L, context.getGlobal("result"));
  }

  @Test
  @Order(10)
  public void callableInstances() {
    var context = run("""
        import mymodule

        counter = mymodule.make_counter()
        result = counter(10)
        """);
    assertEquals(52L, context.getGlobal("result"));
  }

  @Test
  @Order(11)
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
  @Order(12)
  public void nonCallableForeignObjectRaisesPyTypeError() {
    var context = run("import mymodule\n");
    var module2 = (PyForeignObject) context.getGlobal("mymodule");
    var list = (PyForeignObject) module2.getAttribute("SOME_LIST");
    var exception = assertThrows(PyTypeError.class, list::asFunction);
    assertEquals("'list' object is not callable", exception.getMessage());

    // the same through the ordinary call syntax
    var error = assertThrows(PyTypeError.class, () ->
        Engine.run(context, "import mymodule\nresult = mymodule.ANSWER(1)\n"));
    assertTrue(error.getMessage().contains("not callable"));
  }

  @Test
  @Order(13)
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
  @Order(14)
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
  @Order(15)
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
  @Order(16)
  public void pythonExceptionsAreTranslated() {
    var context = run("""
        import mymodule

        try_result = None
        """);
    // ZeroDivisionError with the Python traceback preserved
    var division = assertThrows(PyBaseException.class, () ->
        Engine.run(context, """
            import mymodule
            result = mymodule.divide(1, 0)
            """));
    assertInstanceOf(PyZeroDivisionError.class, division);
    assertEquals("division by zero", division.getMessage());
    var cause = division.getCause();
    assertTrue(cause != null && List.of(cause.getStackTrace()).stream()
        .anyMatch(element -> element.getClassName().contains("mymodule")),
        "the Python traceback is preserved as stack trace elements of the cause");

    // ImportError
    var importError = assertThrows(PyBaseException.class, () ->
        Engine.run(context, "import no_such_module_anywhere\n"));
    assertInstanceOf(PyImportError.class, importError);

    // AttributeError on a missing module attribute
    var attributeError = assertThrows(PyBaseException.class, () ->
        Engine.run(context, "import mymodule\nresult = mymodule.does_not_exist\n"));
    assertInstanceOf(PyAttributeError.class, attributeError);

    // a TypeError from CPython argument binding
    var typeError = assertThrows(PyBaseException.class, () ->
        Engine.run(context, "import mymodule\nresult = mymodule.add(1)\n"));
    assertInstanceOf(PyTypeError.class, typeError);
    assertTrue(typeError.getMessage().contains("missing 1 required positional argument"));
  }

  @Test
  @Order(17)
  public void foreignAccessFromAnotherThreadFailsImmediately() throws Exception {
    var context = run("import mymodule\nmodule = mymodule\n");
    var module = (PyForeignObject) context.getGlobal("module");
    var failure = new AtomicReference<Throwable>();
    var other = new Thread(() -> {
      try {
        module.getAttribute("ANSWER");
        module.asFunction();
        ForeignPythonRuntime.getInstance(null);
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    other.start();
    other.join();
    assertInstanceOf(PyRuntimeError.class, failure.get(),
        "attribute access, adaptation and import from another thread fail");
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
    caller.start();
    caller.join();
    assertInstanceOf(PyRuntimeError.class, callFailure.get(), "a call from another thread fails");
  }

  @Test
  @Order(18)
  public void importFromAnotherThreadFailsImmediately() throws Exception {
    var failure = new AtomicReference<Throwable>();
    var other = new Thread(() -> {
      try {
        Engine.run(new ModuleContext(pythonLib), "import mymodule\n");
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    other.start();
    other.join();
    assertInstanceOf(PyRuntimeError.class, failure.get(), "an import from another thread fails");
  }

  @Test
  @Order(19)
  public void foreignReferenceCleanup() {
    var context = run("import mymodule\n");
    var before = runtime().trackedReferenceCount();
    createGarbage(context);
    var deadline = System.currentTimeMillis() + 10_000;
    var after = before;
    while (System.currentTimeMillis() < deadline) {
      System.gc();
      after = runtime().trackedReferenceCount();
      if (after <= before) {
        break;
      }
    }
    assertTrue(after <= before, "the references of unreachable foreign objects are closed");
  }

  private static void createGarbage(ModuleContext unused) {
    for (var i = 0; i < 100; i++) {
      Object ignored = runtime().importModule("mymodule");
      assert ignored != null;
    }
  }

  @Test
  @Order(20)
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
      assertFalse(value instanceof jep.python.PyObject, name + " leaks a JEP object");
      assertFalse(value instanceof jep.python.PyCallable, name + " leaks a JEP object");
    }
    assertTrue(context.getGlobal("string_value") instanceof String);
    assertEquals(42L, context.getGlobal("int_value"));
    assertEquals("no_args called", context.getGlobal("none_value"));
  }

  @Test
  @Order(21)
  public void runtimeShutdownOnTheOwnerThread() throws Exception {
    // the runtime is closed by the owner thread, then the singleton is reset so another
    // runtime can be created
    var runtime = runtime();
    runtime.close();
    ForeignPythonRuntime.forgetClosedInstance(runtime);
    assertFalse(ForeignPythonRuntime.isInitialized(), "the closed runtime is forgotten");

    // a non-owner thread can not close the runtime
    var fresh = ForeignPythonRuntime.getInstance(pythonLib);
    var failure = new AtomicReference<Throwable>();
    var other = new Thread(() -> {
      try {
        fresh.close();
      } catch (Throwable t) {
        failure.set(t);
      }
    });
    other.start();
    other.join();
    assertInstanceOf(PyRuntimeError.class, failure.get());
    fresh.close();
    ForeignPythonRuntime.forgetClosedInstance(fresh);

    // leave a runtime initialized with the test library for any remaining test
    ForeignPythonRuntime.getInstance(pythonLib);
  }

  @Test
  @Order(22)
  public void attributeStoreAndDeletionRemainUnsupported() {
    assertThrows(UnsupportedSyntaxException.class, () ->
        run("import mymodule\nmymodule.ANSWER = 1\n"));
    assertThrows(UnsupportedSyntaxException.class, () ->
        run("import mymodule\ndel mymodule.ANSWER\n"));
  }

  private static ForeignPythonRuntime runtime() {
    return ForeignPythonRuntime.getInstance(pythonLib);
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
