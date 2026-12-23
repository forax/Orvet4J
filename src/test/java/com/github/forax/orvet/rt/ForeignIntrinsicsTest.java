package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.PyZeroDivisionError;
import com.github.forax.orvet.rt.intrinsic.ArithmeticIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ComparisonIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ContainmentIntrinsics;
import com.github.forax.orvet.rt.intrinsic.DictIntrinsics;
import com.github.forax.orvet.rt.intrinsic.FormattingIntrinsics;
import com.github.forax.orvet.rt.intrinsic.HashingIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ItemIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ListIntrinsics;
import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TruthinessIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TypeIntrinsics;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Operation-level tests of the Python operations on [PyForeignObject]: every supported
/// protocol goes through [ForeignIntrinsics], is executed by CPython in the sub-interpreter
/// of the owning runtime and comes back through the exposure path. The runtime lifecycle,
/// conversion and isolation aspects are covered by [ForeignPythonRuntimeTest].
public final class ForeignIntrinsicsTest {
  private static Path pythonLib;

  @BeforeAll
  public static void requirePythonRuntime() {
    pythonLib = testPythonLibrary();

    try {
      run("import protocol\n");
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

  /// Compiles and runs `source` inside a fresh execution scope, then runs `verification`
  /// INSIDE the scope, while the interpreter and its foreign objects are still alive.
  /// The module context of the scope is remembered, so `runInCurrentScope` and the
  /// global lookups work from the verification body.
  private static void runInScope(ModuleContext moduleContext, String source, Consumer<? super ModuleContext>  verification) {
    ForeignPythonRuntimeContext.inScope(pythonLib, false, () -> {
      invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript(source)));
      verification.accept(moduleContext);
    });
  }

  private static void runInScope(String source, Consumer<? super ModuleContext> verification) {
    runInScope(new ModuleContext(), source, verification);
  }

  /// Compiles and runs an additional script inside the SAME execution scope as the
  /// verification body currently running (the runtime of the scope is reused); a fresh
  /// scope would be rejected, since `ForeignPythonRuntimeContext.inScope` does not nest.
  private static void runInCurrentScope(ModuleContext moduleContext, String source) {
    invokeMain(Engine.compile(moduleContext, ASTBuilder.createScript(source)));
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

  /// A foreign object stored in a global of the current verification scope.
  private static PyForeignObject foreignOf(ModuleContext context, String globalName) {
    return (PyForeignObject) context.getGlobal(globalName);
  }

  /// The `value` attribute of a Probe fixture instance.
  private static long value(PyForeignObject probe) {
    return (Long) probe.getAttribute("value");
  }




  @Nested
  public final class Arithmetic {
    @Test
    public void arithmeticOperationsDelegateToPython() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        // foreign on the left, native on the right
        assertEquals(42L, value((PyForeignObject) ArithmeticIntrinsics.$add$(probe, 21L)));
        assertEquals(0L, value((PyForeignObject) ArithmeticIntrinsics.$sub$(probe, 21L)));
        assertEquals(42L, value((PyForeignObject) ArithmeticIntrinsics.$mul$(probe, 2L)));

        // native on the left, foreign on the right: the reflected methods are used
        assertEquals(42L, value((PyForeignObject) ArithmeticIntrinsics.$add$(21L, probe)));
        assertEquals(21L, value((PyForeignObject) ArithmeticIntrinsics.$sub$(42L, probe)));
        assertEquals(42L, value((PyForeignObject) ArithmeticIntrinsics.$mul$(2L, probe)));

        // division results (Probe.__truediv__ wraps the quotient in a new Probe)
        var quotient = (PyForeignObject) ArithmeticIntrinsics.$div$(probe, 4L);
        assertEquals(5.25d, quotient.getAttribute("value"));
        assertEquals(5L, value((PyForeignObject) ArithmeticIntrinsics.$floorDiv$(probe, 4L)));
        assertEquals(1L, value((PyForeignObject) ArithmeticIntrinsics.$mod$(probe, 4L)));
        assertEquals(21L, value((PyForeignObject) ArithmeticIntrinsics.$pow$(probe, 1L)));

        // shifts and bitwise
        assertEquals(42L, value((PyForeignObject) ArithmeticIntrinsics.$lshift$(probe, 1L)));
        assertEquals(10L, value((PyForeignObject) ArithmeticIntrinsics.$rshift$(probe, 1L)));
        assertEquals(21L, value((PyForeignObject) ArithmeticIntrinsics.$bitAnd$(probe, 21L)));
        assertEquals(21L, value((PyForeignObject) ArithmeticIntrinsics.$bitOr$(probe, 0L)));
        assertEquals(0L, value((PyForeignObject) ArithmeticIntrinsics.$bitXor$(probe, 21L)));
      });
    }

    @Test
    public void reflectedArithmeticRaisingNotImplementedBecomesATypeError() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        // str + probe: str.__add__ raises its own TypeError without returning NotImplemented
        var reflected = assertThrows(PyTypeError.class, () -> ArithmeticIntrinsics.$add$("str", probe));
        assertTrue(reflected.getMessage().contains("can only concatenate str"));

        // probe + str: Probe.__add__ returns NotImplemented, then str.__radd__ is missing
        var direct = assertThrows(PyTypeError.class, () -> ArithmeticIntrinsics.$add$(probe, "str"));
        assertTrue(direct.getMessage().contains("unsupported operand type"));
      });
    }

    @Test
    public void unaryOperationsReturnThePythonResultUnchanged() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        // arithmetic negation is NOT passed through truthiness: it returns the Python result
        var negated = ArithmeticIntrinsics.$neg$(probe);
        assertInstanceOf(PyForeignObject.class, negated);
        assertEquals(-21L, value((PyForeignObject) negated));
        assertTrue(TruthinessIntrinsics.$truthy$(negated),
            "the result is a Probe(-21): its truthiness comes from __bool__, not from `neg`");

        assertEquals(21L, value((PyForeignObject) ArithmeticIntrinsics.$pos$(probe)));
        assertEquals(-22L, value((PyForeignObject) ArithmeticIntrinsics.$invert$(probe)));
      });
    }

    @Test
    public void inPlaceOperationsDelegateToPython() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        // Probe.__iadd__ mutates the instance and returns it; the exposure path may
        // wrap the returned Python object in a fresh wrapper, so the identity is
        // checked with the Python `is` of the identity-aware comparison
        var augmented = ArithmeticIntrinsics.$iadd$(probe, 21L);
        assertTrue(ComparisonIntrinsics.$sameOrEq$(probe, augmented),
            "__iadd__ returned the same Python object");
        assertEquals(42L, value(probe));

        // Probe.__itruediv__ stores a float value
        ArithmeticIntrinsics.$idiv$(probe, 2L);
        assertEquals(21.0d, probe.getAttribute("value"));
      });
    }

    @Test
    public void inPlaceOperationFallsBackToThePlainOperation() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          no_iadd = protocol.NoIadd(21)
          """, context -> {
        var noIadd = foreignOf(context, "no_iadd");

        // NoIadd has no __iadd__: operator.iadd falls back to __add__ and creates a new object
        var result = ForeignIntrinsics.inplaceAdd(noIadd, noIadd, 21L);
        assertEquals(42L, value((PyForeignObject) result));
        assertEquals(21L, value(noIadd), "the original object is unchanged");

        // native on the left: += falls back to the full binary protocol, including __radd__
        var probe = foreignOf(context, "probe");
        var sum = ArithmeticIntrinsics.$iadd$(21L, probe);
        assertEquals(42L, value((PyForeignObject) sum));
      });
    }
  }


  @Nested
  public final class Comparisons {
    @Test
    public void comparisonsUseTheTruthinessOfTheirResult() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          weird_a = protocol.WeirdEq(1)
          weird_b = protocol.WeirdEq(2)
          """, context -> {
        var probe = foreignOf(context, "probe");

        assertTrue(ComparisonIntrinsics.$eq$(probe, 21L));
        assertTrue(ComparisonIntrinsics.$ne$(probe, 20L));
        assertFalse(ComparisonIntrinsics.$lt$(probe, 21L));
        assertTrue(ComparisonIntrinsics.$le$(probe, 21L));
        assertFalse(ComparisonIntrinsics.$gt$(probe, 21L));
        assertTrue(ComparisonIntrinsics.$ge$(probe, 21L));

        // foreign on the right: Probe.__eq__ is used through the native left dispatch
        assertTrue(ComparisonIntrinsics.$eq$(21L, probe));
        assertFalse(ComparisonIntrinsics.$eq$("str", probe));

        // WeirdEq returns non-boolean comparison results
        var weirdA = foreignOf(context, "weird_a");
        var weirdB = foreignOf(context, "weird_b");

        // __eq__ and __ne__ return BoolResults, decided by their __bool__
        assertFalse(ComparisonIntrinsics.$eq$(weirdA, weirdB));
        assertTrue(ComparisonIntrinsics.$ne$(weirdA, weirdB));

        // __lt__ returns a LenResult, decided by its __len__
        assertTrue(ComparisonIntrinsics.$lt$(weirdA, weirdB),
            "WeirdEq.__lt__ returns a LenResult(1), truthy through __len__");
        // __gt__ returns a BoolResult, decided by its __bool__
        assertTrue(ComparisonIntrinsics.$gt$(weirdB, weirdA));
      });
    }

    @Test
    public void notEqualUsesPythonNeIndependentlyOfEqual() {
      runInScope("""
          import protocol
          divergent_a = protocol.DivergentEq()
          divergent_b = protocol.DivergentEq()
          """, context -> {
        var divergentA = foreignOf(context, "divergent_a");
        var divergentB = foreignOf(context, "divergent_b");

        // DivergentEq.__eq__ and DivergentEq.__ne__ both return BoolResult(True):
        // `ne` can not be the negation of `eq`
        assertTrue(ComparisonIntrinsics.$eq$(divergentA, divergentB));
        assertTrue(ComparisonIntrinsics.$ne$(divergentA, divergentB),
            "__ne__ is implemented independently of __eq__");
      });
    }

    @Test
    public void sameOrEqualUsesPythonIdentityThenEquality() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          other = protocol.Probe(21)
          shared_a = protocol.shared_a
          shared_b = protocol.shared_b
          """, context -> {
        var sharedA = foreignOf(context, "shared_a");
        var sharedB = foreignOf(context, "shared_b");
        var probe = foreignOf(context, "probe");
        var other = foreignOf(context, "other");

        // two different wrappers around the same underlying Python object
        assertNotSame(sharedA, sharedB, "the two wrappers are distinct Java objects");
        assertTrue(ComparisonIntrinsics.$is$(sharedA, sharedB),
            "is must use Python identity, not Java wrapper identity");
        assertFalse(ComparisonIntrinsics.$is$(probe, other), "equal values are not identical");
        assertTrue(ComparisonIntrinsics.$sameOrEq$(sharedA, sharedB),
            "the identity must come from Python `is`, not Java ==");
        assertTrue(ComparisonIntrinsics.$eq$(sharedA, sharedB));

        // distinct objects that are not equal: both identity and equality fail
        assertFalse(ComparisonIntrinsics.$eq$(sharedA, probe));
        assertFalse(ComparisonIntrinsics.$sameOrEq$(sharedA, probe));

        // distinct objects with equal values: identity fails, equality succeeds
        assertTrue(ComparisonIntrinsics.$sameOrEq$(probe, other));
        assertFalse(ComparisonIntrinsics.$sameOrEq$(probe, sharedA));
      });
    }

    @Test
    public void nativeStringAndNoneOnTheLeftDelegateToForeignEqAndNe() {
      runInScope("""
        import protocol
        permissive = protocol.PermissiveComparison()
        """, context -> {
        var permissive = foreignOf(context, "permissive");

        // str.__eq__/__ne__ return NotImplemented for a non-str operand, so the
        // foreign operand's corresponding rich-comparison method gets a chance.
        assertTrue(ComparisonIntrinsics.$eq$("text", permissive));
        assertFalse(ComparisonIntrinsics.$ne$("text", permissive));

        // None has the same rich-comparison fallback behavior for an unrelated type.
        assertTrue(ComparisonIntrinsics.$eq$(PyNone.INSTANCE, permissive));
        assertFalse(ComparisonIntrinsics.$ne$(PyNone.INSTANCE, permissive));
      });
    }
  }


  @Nested
  public final class Repr {
    @Test
    public void reprAcceptsAStringSubclassReturnedByTheForeignObject() {
      runInScope("import protocol\nvalue = protocol.ReprWithStringSubclass()\n", context -> {
        var value = foreignOf(context, "value");
        assertEquals("<repr from str subclass>", StringIntrinsics.$repr$(value));
      });
    }
  }

  @Nested
  public final class UnconvertibleOperandTest {

    @Test
    public void equalityWithAnUnconvertibleOperandIsFalse() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          """, context -> {
        var probe = foreignOf(context, "probe");
        var function = Builtins.CodeInitialization.CONSTRUCTOR_FUNCTIONS.get("range");
        var iterator = (PyIterator) IteratorIntrinsics.$iterator$(new PyList<>(1L, 2L, 3L));

        // ==, != and the identity-or-equality check with an unconvertible operand
        assertFalse(ComparisonIntrinsics.$eq$(probe, PyType.INT));
        assertTrue(ComparisonIntrinsics.$ne$(probe, PyType.INT));
        assertFalse(ComparisonIntrinsics.$sameOrEq$(probe, PyType.INT));
        assertFalse(ComparisonIntrinsics.$eq$(probe, function));
        assertTrue(ComparisonIntrinsics.$ne$(probe, function));
        assertFalse(ComparisonIntrinsics.$sameOrEq$(probe, function));
        assertFalse(ComparisonIntrinsics.$eq$(probe, iterator));
        assertTrue(ComparisonIntrinsics.$ne$(probe, iterator));
        assertFalse(ComparisonIntrinsics.$sameOrEq$(probe, iterator));

        // an unconvertible value as the LEFT operand
        assertFalse(ComparisonIntrinsics.$eq$(iterator, probe));
        assertTrue(ComparisonIntrinsics.$ne$(iterator, probe));
        assertFalse(ComparisonIntrinsics.$sameOrEq$(iterator, probe));
      });
    }

    @Test
    public void membershipWithAnUnconvertibleOperandIsFalse() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          """, context -> {
        var probe = foreignOf(context, "probe");
        var function = Builtins.CodeInitialization.CONSTRUCTOR_FUNCTIONS.get("range");
        var iterator = (PyIterator) IteratorIntrinsics.$iterator$(new PyList<>(1L, 2L, 3L));

        // a native list containing a foreign object, searched with an unconvertible value
        var withForeign = new PyList<Object>(probe);
        assertFalse(ListIntrinsics.$in$(withForeign, PyType.INT));
        assertFalse(ListIntrinsics.$in$(withForeign, function));
        assertFalse(ListIntrinsics.$in$(withForeign, iterator));
        assertFalse(ListIntrinsics.$in$(withForeign, PyRange.of(0L, 3L, 1L)));

        // a foreign item searched in a native list containing an unconvertible element
        var withFunction = new PyList<Object>(function);
        assertFalse(ListIntrinsics.$in$(withFunction, probe));

        // count/index/remove answer "not found" instead of raising
        assertEquals(0L, ListIntrinsics._count_(withForeign, function));
        assertThrows(PyValueError.class, () -> ListIntrinsics._index_(withForeign, function));
        assertThrows(PyValueError.class, () -> ListIntrinsics._remove_(withForeign, PyType.INT));

        // a dict whose value is a foreign object compared with an unconvertible value
        var foreignDict = new PyDict<>();
        foreignDict.put("a", probe);
        var functionDict = new PyDict<>();
        functionDict.put("a", function);
        assertFalse(DictIntrinsics.equals(foreignDict, functionDict));

        // membership of an unconvertible item in a foreign container
        assertFalse(ContainmentIntrinsics.$in$(PyType.INT, probe));
        assertFalse(ContainmentIntrinsics.$in$(function, probe));
      });
    }

    @Test
    public void typeErrorRaisedByPythonStillPropagates() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          eq_raises = protocol.EqRaises()
          """, context -> {
        var probe = foreignOf(context, "probe");
        var eqRaises = foreignOf(context, "eq_raises");

        // a TypeError raised by CPython itself (here `EqRaises.__eq__`) is not an
        // unconvertible value error and still propagates
        assertThrows(PyTypeError.class, () -> ComparisonIntrinsics.$eq$(probe, eqRaises));
        assertThrows(PyTypeError.class, () -> ComparisonIntrinsics.$sameOrEq$(probe, eqRaises));
      });
    }

    @Test
    public void nativeRangeAndSliceAreConvertedToPython() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          shared_list = protocol.shared_list
          """, context -> {
        var probe = foreignOf(context, "probe");
        var sharedList = foreignOf(context, "shared_list");
        var runtime = probe.runtime();

        // a PyRange argument is converted to the Python range builtin
        var list = runtime.invoke(runtime.callable(ForeignPythonRuntime.CallableKind.LIST),
            PyRange.of(0L, 3L, 1L));
        assertInstanceOf(PyForeignObject.class, list);
        assertEquals(3L, ItemIntrinsics.$len$(list), "list(range(0, 3)) has 3 elements");

        // the same PyRange at two argument positions is converted to one Python object
        var range = PyRange.of(0L, 3L, 1L);
        assertEquals(Boolean.TRUE,
            runtime.invoke(runtime.operator(ForeignPythonRuntime.OpKind.IS), range, range));

        // foreign[1:3] is delegated with a Python slice object
        var sliced = ItemIntrinsics.$getItem$(sharedList, PySlice.of(1L, 3L, PyNone.INSTANCE));
        assertInstanceOf(PyForeignObject.class, sliced);
        assertEquals(2L, ItemIntrinsics.$len$(sliced), "shared_list[1:3] has 2 elements");

        // a comparison with a PyRange or a PySlice is now delegated to CPython
        assertFalse(ComparisonIntrinsics.$eq$(probe, PyRange.of(0L, 3L, 1L)));
        assertFalse(ComparisonIntrinsics.$eq$(probe, PySlice.of(1L, 3L, PyNone.INSTANCE)));
      });
    }
  }


  @Nested
  public final class Truthiness {
    @Test
    public void truthinessUsesBoolAndLogicalNotItsInversion() {
      runInScope("""
          import protocol
          zero = protocol.Probe(0)
          nonzero = protocol.Probe(21)
          empty_len = protocol.LenResult(0)
          full_len = protocol.LenResult(2)
          """, context -> {
        var zero = foreignOf(context, "zero");
        var nonzero = foreignOf(context, "nonzero");
        var emptyLen = foreignOf(context, "empty_len");
        var fullLen = foreignOf(context, "full_len");

        assertFalse(TruthinessIntrinsics.$truthy$(zero), "Probe.__bool__ returns False for 0");
        assertTrue(TruthinessIntrinsics.$truthy$(nonzero));
        assertFalse(TruthinessIntrinsics.$truthy$(emptyLen), "truthiness falls back to __len__");
        assertTrue(TruthinessIntrinsics.$truthy$(fullLen));

        assertTrue(TruthinessIntrinsics.$not$(zero), "`not` inverts the truthiness");
        assertFalse(TruthinessIntrinsics.$not$(nonzero));

        // the bool() builtin goes through the same protocol
        assertEquals(Boolean.FALSE, TypeIntrinsics.$bool$(zero));
        assertEquals(Boolean.TRUE, TypeIntrinsics.$bool$(nonzero));
      });
    }
  }


  @Nested
  public final class Containers {
    @Test
    public void containerOperationsDelegateToPython() {
      runInScope("import protocol\nprobe = protocol.Probe(3)\n", context -> {
        var probe = foreignOf(context, "probe");

        assertEquals(3L, ItemIntrinsics.$len$(probe), "Probe.__len__ returns its value");

        ItemIntrinsics.$setItem$(probe, "a", 1L);
        ItemIntrinsics.$setItem$(probe, "b", 2L);
        assertEquals(1L, ItemIntrinsics.$getItem$(probe, "a"));
        assertEquals(2L, ItemIntrinsics.$getItem$(probe, "b"));

        assertTrue(ContainmentIntrinsics.$in$("a", probe), "Probe.__contains__ looks into the store");
        assertFalse(ContainmentIntrinsics.$in$("z", probe));

        ItemIntrinsics.$deleteItem$(probe, "a");
        var missing = assertThrows(PyKeyError.class, () -> ItemIntrinsics.$getItem$(probe, "a"));
        assertTrue(missing.getMessage().contains("a"));

        // the truthiness comes from __bool__ (value != 0), not from the non-empty store
        assertTrue(TruthinessIntrinsics.$truthy$(probe));
      });
    }

    @Test
    public void nativeListMembershipComparesTheSearchValueToItsForeignElements() {
      runInScope("""
        import protocol
        stored = protocol.AsymmetricEq(False)
        query = protocol.AsymmetricEq(True)
        probe_a = protocol.Probe(21)
        probe_b = protocol.Probe(21)
        """, context -> {
        var stored = foreignOf(context, "stored");
        var query = foreignOf(context, "query");

        // The comparison is intentionally asymmetric: query == stored is true,
        // while stored == query is false.
        assertTrue(ComparisonIntrinsics.$eq$(query, stored));
        assertFalse(ComparisonIntrinsics.$eq$(stored, query));

        var list = new PyList<>();
        list.append(stored);
        assertTrue(ContainmentIntrinsics.$in$(query, list),
            "Python list membership evaluates search_value == element");

        var reverseList = new PyList<>();
        reverseList.append(query);
        assertFalse(ContainmentIntrinsics.$in$(stored, reverseList));

        // Equality of native Orvet lists must also compare distinct foreign elements,
        // not merely pass because the same wrapper occurs at both positions.
        var left = new PyList<>();
        left.append(foreignOf(context, "probe_a"));
        var right = new PyList<>();
        right.append(foreignOf(context, "probe_b"));
        assertTrue(ComparisonIntrinsics.$eq$(left, right));
      });
    }

    @Test
    public void foreignContainerIndexAndSliceBoundsUseTheIndexProtocol() {
      runInScope("""
        import protocol
        sequence = protocol.SliceSequence([10, 20, 30, 40, 50, 60])
        scalar_index = protocol.Index(3)
        slice_start = protocol.Index(1)
        slice_stop = protocol.Index(6)
        slice_step = protocol.Index(2)
        reverse_start = protocol.Index(-1)
        reverse_stop = protocol.Index(-7)
        reverse_step = protocol.Index(-2)
        """, context -> {
        var sequence = foreignOf(context, "sequence");

        assertEquals(40L, ItemIntrinsics.$getItem$(sequence, foreignOf(context, "scalar_index")),
            "a foreign integer-like object is accepted through __index__");

        var slice = PySlice.of(
            foreignOf(context, "slice_start"),
            foreignOf(context, "slice_stop"),
            foreignOf(context, "slice_step"));
        var selected = (PyForeignObject) ItemIntrinsics.$getItem$(sequence, slice);
        assertEquals(3L, ItemIntrinsics.$len$(selected));
        assertEquals(20L, ItemIntrinsics.$getItem$(selected, 0L));
        assertEquals(40L, ItemIntrinsics.$getItem$(selected, 1L));
        assertEquals(60L, ItemIntrinsics.$getItem$(selected, 2L));

        var reverseSlice = PySlice.of(
            foreignOf(context, "reverse_start"),
            foreignOf(context, "reverse_stop"),
            foreignOf(context, "reverse_step"));
        var reversed = (PyForeignObject) ItemIntrinsics.$getItem$(sequence, reverseSlice);
        assertEquals(3L, ItemIntrinsics.$len$(reversed));
        assertEquals(60L, ItemIntrinsics.$getItem$(reversed, 0L));
        assertEquals(40L, ItemIntrinsics.$getItem$(reversed, 1L));
        assertEquals(20L, ItemIntrinsics.$getItem$(reversed, 2L));
      });
    }
  }


  @Nested
  public final class Iteration {
    @Test
    public void iterationYieldsValuesThenJavaNullAtExhaustion() {
      runInScope("import protocol\nprobe = protocol.Probe(21, [None, 1, 'two'])\n", context -> {
        var probe = foreignOf(context, "probe");

        var iterator = IteratorIntrinsics.$iterator$(probe);
        assertInstanceOf(PyIterator.ForeignIterator.class, iterator);

        // a Python None is yielded as PyNone.INSTANCE, not as Java null
        assertSame(PyNone.INSTANCE, IteratorIntrinsics.$next$(iterator));
        assertEquals(1L, IteratorIntrinsics.$next$(iterator));
        assertEquals("two", IteratorIntrinsics.$next$(iterator));
        assertNull(IteratorIntrinsics.$next$(iterator), "the exhaustion is the Java null");
        assertNull(IteratorIntrinsics.$next$(iterator), "the iterator stays exhausted");
      });
    }

    private static void assertNextFromAnotherThreadFails(PyIterator iterator) {
      var failure = new AtomicReference<Throwable>();
      var thread = new Thread(() -> {
        try {
          IteratorIntrinsics.$next$(iterator);
        } catch (Throwable t) {
          failure.set(t);
        }
      });
      thread.start();
      try {
        thread.join();
      } catch (InterruptedException e) {
        throw new AssertionError("interrupted while waiting for the worker thread", e);
      }
      var thrown = failure.get();
      assertInstanceOf(PyRuntimeError.class, thrown);
      assertEquals("iterator is not owned by the current thread", thrown.getMessage());
    }

    @Test
    public void foreignIteratorIsConfinedToItsCreatingThread() throws InterruptedException {
      runInScope("import protocol\nprobe = protocol.Probe(21, [None, 1, 'two'])\n", context -> {
        var probe = foreignOf(context, "probe");

        // a Python-visible iterator is owned by the thread that created it
        var owned = ForeignIntrinsics.iterator(probe, Thread.currentThread());
        assertSame(PyNone.INSTANCE, IteratorIntrinsics.$next$(owned));  // the owner steps it

        assertNextFromAnotherThreadFails(owned);  // another thread is rejected
        assertNextFromAnotherThreadFails(owned);  // ... consistently

        // consume until exhaustion; the ownership check also happens afterward
        assertEquals(1L, IteratorIntrinsics.$next$(owned));
        assertEquals("two", IteratorIntrinsics.$next$(owned));
        assertNull(IteratorIntrinsics.$next$(owned), "the iterator is exhausted");
        assertNextFromAnotherThreadFails(owned);

        // an ownerless foreign iterator, created by the internal iteration protocol,
        // stays consumable from any thread
        var internal = ForeignIntrinsics.iterator(probe, null);
        assertSame(PyNone.INSTANCE, IteratorIntrinsics.$next$(internal));
      });
    }

    @Test
    public void iteratorOnlyYieldingNoneThenStops() {
      runInScope("import protocol\niterator = protocol.none_iterator()\n", context -> {
        var iteratorForeign = foreignOf(context, "iterator");

        var iterator = IteratorIntrinsics.$iterator$(iteratorForeign);
        assertSame(PyNone.INSTANCE, IteratorIntrinsics.$next$(iterator));
        assertSame(PyNone.INSTANCE, IteratorIntrinsics.$next$(iterator));
        assertNull(IteratorIntrinsics.$next$(iterator),
            "StopIteration is not confused with a yielded None");
      });
    }

    @Test
    public void builtinListCollectsAForeignIterable() {
      runInScope("import protocol\nprobe = protocol.Probe(21, [None, 1, 'two'])\nvalues = list(probe)\n", context -> {
        var values = (PyList<?>) context.getGlobal("values");
        assertEquals(3, values.size());
        assertSame(PyNone.INSTANCE, values.get(0));
        assertEquals(1L, values.get(1));
        assertEquals("two", values.get(2));
      });
    }

    @Test
    public void foreignIterableInsideANativeForLoop() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21, [None, 1, 'two'])
          total = 0
          for item in probe:
              total = total + 1
          """, context -> {
        assertEquals(3L, context.getGlobal("total"),
            "the ordinary Orvet for loop iterates the foreign iterable");
      });
    }

    @Test
    public void foreignIteratorUnpackingPreservesPythonNoneValues() {
      runInScope("""
          import protocol
          fixed = protocol.CountingGenerator([None, 42])
          first, second = fixed
          starred = protocol.CountingGenerator([None, 1, None, 2, None])
          head, *middle, tail = starred
          """, context -> {
        assertSame(PyNone.INSTANCE, context.getGlobal("first"));
        assertEquals(42L, context.getGlobal("second"));

        assertSame(PyNone.INSTANCE, context.getGlobal("head"));
        assertEquals(new PyList<>(1L, PyNone.INSTANCE, 2L), context.getGlobal("middle"));
        assertSame(PyNone.INSTANCE, context.getGlobal("tail"));
      });
    }

    /// Unpacks a foreign iterator that counts its own advances, so the number of `next`
    /// steps of the generic unpacking protocol is observable. CPython reads exactly the
    /// values it needs and one extra one for the too-many check.
    @Test
    public void fixedSizeUnpackingOfAForeignIteratorMatchesTheCPythonReadCounts() {
      var context = new ModuleContext();
      ForeignPythonRuntimeContext.inScope(pythonLib, false, () -> {
        // too many values: the two expected reads plus exactly one extra read
        try {
          invokeMain(Engine.compile(context, ASTBuilder.createScript("""
              import protocol
              generator = protocol.CountingGenerator([10, 20, 30, 40])
              a, b = generator
              """)));
          throw new AssertionError("the unpacking should have raised a PyValueError");
        } catch (PyValueError e) {
          assertEquals("too many values to unpack (expected 2)", e.getMessage());
        }
        runInCurrentScope(context, "reads = generator.reads");
        assertEquals(3L, context.getGlobal("reads"), "one extra read, no more");

        // too few values: only the values actually obtained are read
        var context2 = new ModuleContext();
        try {
          invokeMain(Engine.compile(context2, ASTBuilder.createScript("""
              import protocol
              generator = protocol.CountingGenerator([1, 2])
              a, b, c = generator
              """)));
          throw new AssertionError("the unpacking should have raised a PyValueError");
        } catch (PyValueError e) {
          assertEquals("not enough values to unpack (expected 3, got 2)", e.getMessage());
        }
        runInCurrentScope(context2, "reads = generator.reads");
        assertEquals(2L, context2.getGlobal("reads"));
      });
    }

    @Test
    public void starredUnpackingOfAForeignIteratorReadsEveryValueExactlyOnce() {
      runInScope("""
          import protocol
          generator = protocol.CountingGenerator([1, 2, 3, 4, 5])
          first, *rest, last = generator
          """, context -> {
        assertEquals(1L, context.getGlobal("first"));
        assertEquals(new PyList<>(2L, 3L, 4L), context.getGlobal("rest"));
        assertEquals(5L, context.getGlobal("last"));

        runInCurrentScope(context, "reads = generator.reads");
        assertEquals(5L, context.getGlobal("reads"), "every value is read exactly once");
      });
    }

    @Test
    public void forLoopUnpackingOfAForeignIterator() {
      runInScope("""
          import protocol
          out = []
          for a, b in [protocol.CountingGenerator([1, 2]), protocol.CountingGenerator([3, 4])]:
              out.append(a + b)
          """, context -> {
        assertEquals(new PyList<>(3L, 7L), context.getGlobal("out"),
            "each iteration item is unpacked, whatever iterable produced it");
      });
    }
  }


  @Nested
  public final class Range {

    @Test
    public void opaquePythonRangeFunctionsAndTypesUseTheirNativeProtocols() {
      runInScope("""
          import protocol
          range_a = protocol.opaque_range
          range_b = protocol.equivalent_range
          range_other = protocol.different_range
          function_a = protocol.opaque_function
          function_alias = protocol.opaque_function_alias
          function_other = protocol.other_opaque_function
          type_a = protocol.OpaqueType
          type_alias = protocol.OpaqueTypeAlias
          type_other = protocol.OtherOpaqueType
          opaque_values = protocol.opaque_values
          """, context -> {
        var rangeA = foreignOf(context, "range_a");
        var rangeB = foreignOf(context, "range_b");
        var rangeOther = foreignOf(context, "range_other");
        var functionA = foreignOf(context, "function_a");
        var functionAlias = foreignOf(context, "function_alias");
        var functionOther = foreignOf(context, "function_other");
        var typeA = foreignOf(context, "type_a");
        var typeAlias = foreignOf(context, "type_alias");
        var typeOther = foreignOf(context, "type_other");
        var opaqueValues = foreignOf(context, "opaque_values");

        // These Python objects have no native Orvet representation and stay opaque.
        assertInstanceOf(PyForeignObject.class, rangeA);
        assertInstanceOf(PyForeignObject.class, functionA);
        assertInstanceOf(PyForeignObject.class, typeA);

        // range equality is value-based: ranges with different stop values can
        // still describe the same sequence.
        assertTrue(ComparisonIntrinsics.$eq$(rangeA, rangeB));
        assertFalse(ComparisonIntrinsics.$ne$(rangeA, rangeB));
        assertFalse(ComparisonIntrinsics.$eq$(rangeA, rangeOther));
        assertTrue(ComparisonIntrinsics.$ne$(rangeA, rangeOther));

        // Function and class objects use identity equality.
        assertTrue(ComparisonIntrinsics.$eq$(functionA, functionAlias));
        assertFalse(ComparisonIntrinsics.$ne$(functionA, functionAlias));
        assertFalse(ComparisonIntrinsics.$eq$(functionA, functionOther));
        assertTrue(ComparisonIntrinsics.$ne$(functionA, functionOther));
        assertTrue(ComparisonIntrinsics.$eq$(typeA, typeAlias));
        assertFalse(ComparisonIntrinsics.$ne$(typeA, typeAlias));
        assertFalse(ComparisonIntrinsics.$eq$(typeA, typeOther));
        assertTrue(ComparisonIntrinsics.$ne$(typeA, typeOther));

        // Membership of opaque objects in a foreign Python list uses the same
        // equality rules as ordinary Python list membership.
        assertTrue(ContainmentIntrinsics.$in$(rangeB, opaqueValues));
        assertTrue(ContainmentIntrinsics.$in$(functionA, opaqueValues));
        assertTrue(ContainmentIntrinsics.$in$(typeA, opaqueValues));
        assertFalse(ContainmentIntrinsics.$in$(rangeOther, opaqueValues));
        assertFalse(ContainmentIntrinsics.$in$(functionOther, opaqueValues));
        assertFalse(ContainmentIntrinsics.$in$(typeOther, opaqueValues));

        // A foreign range is also a container; functions and classes are not.
        assertTrue(ContainmentIntrinsics.$in$(4L, rangeA));
        assertFalse(ContainmentIntrinsics.$in$(5L, rangeA));
        assertThrows(PyTypeError.class, () -> ContainmentIntrinsics.$in$(1L, functionA));
        assertThrows(PyTypeError.class, () -> ContainmentIntrinsics.$in$(1L, typeA));
      });
    }

    @Test
    @Disabled
    public void nativeRangeFunctionAndTypeOperandsFollowPythonComparisonAndMembershipRules() {
      runInScope("""
          import protocol
          def native_function():
              return 42
          permissive = protocol.PermissiveComparison()
          native_kinds = protocol.NativeKindsContainer()
          """, context -> {
        var permissive = foreignOf(context, "permissive");
        var nativeKinds = foreignOf(context, "native_kinds");
        var nativeValues = new Object[]{
            PyRange.of(0, 3, 1),
            context.getGlobal("native_function"),
            PyType.INT
        };

        for (var value : nativeValues) {
          // CPython's rich-comparison fallback gives the other operand a chance
          // when range/function/type do not implement equality for this type.
          assertTrue(ComparisonIntrinsics.$eq$(value, permissive));
          assertTrue(ComparisonIntrinsics.$eq$(permissive, value));
          assertFalse(ComparisonIntrinsics.$ne$(value, permissive));
          assertFalse(ComparisonIntrinsics.$ne$(permissive, value));

          // A foreign container receives the actual Python range, callable, or type.
          assertTrue(ContainmentIntrinsics.$in$(value, nativeKinds));

          // The native list path must also handle a foreign element and a native query.
          var nativeList = new PyList<>();
          nativeList.append(permissive);
          assertTrue(ContainmentIntrinsics.$in$(value, nativeList));
        }
      });
    }
  }


  @Nested
  public final class Hashing {
    @Test
    public void hashStrAndReprDelegateToPython() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        assertEquals(21L, HashingIntrinsics.$hash$(probe), "Probe.__hash__ hashes its value");
        assertEquals("Probe(21)", StringIntrinsics.$str$(probe));
        assertEquals("<Probe value=21>", StringIntrinsics.$repr$(probe));
      });
    }

    @Test
    public void unhashableForeignObjectRaisesPythonTypeError() {
      runInScope("import protocol\nunhashable = protocol.Unhashable()\n", context -> {
        var unhashable = foreignOf(context, "unhashable");

        var hashError = assertThrows(PyTypeError.class, () -> HashingIntrinsics.$hash$(unhashable));
        assertTrue(hashError.getMessage().contains("unhashable type"));

        // using the unhashable object as a key of a native dict fails the same way
        context.setGlobal("unhashable_key", unhashable);
        var keyError = assertThrows(PyBaseException.class, () ->
            runInCurrentScope(context, "dictionary = {}\ndictionary[unhashable_key] = 1\n"));
        assertTrue(keyError.getMessage().contains("unhashable type"));
      });
    }

    @Test
    public void formatGoesThroughThePythonProtocol() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        assertEquals("Probe(21)", FormattingIntrinsics.formatValue(probe, ""),
            "an empty spec formats like str()");
        assertEquals("PROBE!", FormattingIntrinsics.formatValue(probe, "custom"),
            "a custom spec is handled by Probe.__format__");
        assertEquals("00021", FormattingIntrinsics.formatValue(probe, "05d"),
            "the mini-language is evaluated by CPython");

        // through the str.format method and an f-string
        runInCurrentScope(context, """
            formatted = '{}'.format(probe)
            fstring = f'{probe:custom}'
            """);
        assertEquals("Probe(21)", context.getGlobal("formatted"));
        assertEquals("PROBE!", context.getGlobal("fstring"));
      });
    }

    @Test
    public void typeOfAForeignObjectIsAForeignTypeObject() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        var type = TypeIntrinsics.$type$(probe);
        assertInstanceOf(PyForeignObject.class, type,
            "an arbitrary Python class is represented by a foreign object");

        var typeObject = (PyForeignObject) type;
        assertEquals("Probe", typeObject.getAttribute("__name__"));

        // the foreign type stays callable through the existing foreign-object mechanisms
        var instance = typeObject.asFunction().call(7L);
        assertEquals(7L, value((PyForeignObject) instance));

        // native values keep their PyType representations
        assertEquals(PyType.STR, TypeIntrinsics.$type$("hello"));
        assertEquals(PyType.INT, TypeIntrinsics.$type$(42L));
      });
    }

    @Test
    public void intAndFloatConversionsUseThePythonProtocols() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        assertEquals(21L, TypeIntrinsics.$int_oneArg$(probe), "Probe.__int__ returns its value");
        assertEquals(21.0d, (Double) TypeIntrinsics.$float_oneArg$(probe),
            "Probe.__float__ returns its value");

        // a protocol returning a non-int raises the Python TypeError
        runInCurrentScope(context, "broken = protocol.Probe('nope')\n");
        var broken = foreignOf(context, "broken");
        var error = assertThrows(PyTypeError.class, () -> TypeIntrinsics.$int_oneArg$(broken));
        assertTrue(error.getMessage().contains("returned non-int"));
      });
    }
  }

  @Nested
  public final class Errors {
    @Test
    public void pythonExceptionsInsideSpecialMethodsAreTranslated() {
      runInScope("""
          import protocol
          negative = protocol.Probe(-1)
          probe = protocol.Probe(21)
          """, context -> {
        var negative = foreignOf(context, "negative");
        var probe = foreignOf(context, "probe");

        // Probe.__len__ raises TypeError for a negative value
        var lengthError = assertThrows(PyTypeError.class, () -> ItemIntrinsics.$len$(negative));
        assertTrue(lengthError.getMessage().contains("negative len"));

        // Probe.__truediv__ raises ZeroDivisionError
        var divisionError = assertThrows(PyZeroDivisionError.class,
            () -> ArithmeticIntrinsics.$div$(probe, 0L));
        assertEquals("division by zero", divisionError.getMessage());
      });
    }

    @Test
    public void operationsFromAnotherThreadFail() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          """, context -> {
        var probe = foreignOf(context, "probe");
        var failure = new AtomicReference<Throwable>();
        var other = new Thread(() -> {
          try {
            ArithmeticIntrinsics.$add$(probe, 21L);
            ComparisonIntrinsics.$eq$(probe, 21L);
          } catch (Throwable t) {
            failure.set(t);
          }
        });
        other.start();
        try {
          other.join();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new AssertionError(e);
        }
        assertInstanceOf(PyRuntimeError.class, failure.get(),
            "a foreign operation from a non-owner thread fails immediately");
        assertTrue(failure.get().getMessage().contains("owner thread"));
      });
    }

    @Test
    public void foreignObjectFromAnotherRuntimeIsRejectedByOperations() {
      var firstContext = run("import protocol\nprobe = protocol.Probe(21)\n");
      var foreign = firstContext.getGlobal("probe");

      var secondContext = new ModuleContext();
      secondContext.setGlobal("foreign", foreign);
      var failure = assertThrows(PyRuntimeError.class, () ->
          Engine.run(secondContext, new Engine.Config(pythonLib, false), """
              import protocol
              result = protocol.Probe(1) == foreign
              """));
      assertTrue(failure.getMessage().contains("another Python runtime"),
          "a foreign object can not take part in an operation of another runtime");
    }

    @Test
    public void mixedForeignAndNativeOperandsAndContainers() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          other = protocol.Probe(22)
          """, context -> {
        var probe = foreignOf(context, "probe");
        var other = foreignOf(context, "other");

        // a foreign object inside a native list: membership and equality go through
        // the element comparison, which dispatches the foreign case
        var list = new PyList<>();
        list.append(probe);
        assertTrue(ContainmentIntrinsics.$in$(probe, list));
        assertFalse(ContainmentIntrinsics.$in$(other, list));

        var equalList = new PyList<>();
        equalList.append(probe);
        assertTrue(ComparisonIntrinsics.$eq$(list, equalList),
            "native containers compare their foreign elements with the Python semantics");
        var otherList = new PyList<>();
        otherList.append(other);
        assertFalse(ComparisonIntrinsics.$eq$(list, otherList));

        // a native item inside a foreign container
        assertTrue(ComparisonIntrinsics.$eq$(probe, 21L));
        assertFalse(ContainmentIntrinsics.$in$(21L, probe), "Probe.__contains__ looks into its store");
      });
    }
  }


  @Nested
  public final class DispatcherResults {
    @Test
    public void itemOperationsReturnPyNoneForTheNonePythonResult() {
      runInScope("import protocol\nprobe = protocol.Probe(3)\n", context -> {
        var probe = foreignOf(context, "probe");

        // __setitem__ and __delitem__ return Python None: the dispatcher classifies it
        // without a second Python invocation, and the exposure returns PyNone.INSTANCE
        assertSame(PyNone.INSTANCE, ItemIntrinsics.$setItem$(probe, "a", 1L));
        assertEquals(1L, ItemIntrinsics.$getItem$(probe, "a"));
        assertSame(PyNone.INSTANCE, ItemIntrinsics.$deleteItem$(probe, "a"));
        var missing = assertThrows(PyKeyError.class, () -> ItemIntrinsics.$getItem$(probe, "a"));
        assertTrue(missing.getMessage().contains("a"));
      });
    }

    @Test
    public void anIntResultTooLargeForALongIsExposedAsABigInteger() {
      runInScope("""
          import protocol
          big = protocol.Probe(1267650600228229401496703205376)
          """, context -> {
        var big = foreignOf(context, "big");

        // Probe.__int__ returns a Python int too large for a long: the dispatcher
        // transports it as a ('I', str) tuple and the runtime parses the BigInteger
        var converted = TypeIntrinsics.$int_oneArg$(big);
        assertInstanceOf(BigInteger.class, converted);
        assertEquals(new BigInteger("1267650600228229401496703205376"), converted);
      });
    }

    @Test
    public void arithmeticResultsKeepTheirPrimitiveKinds() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");
        var runtime = probe.runtime();

        // the raw result of an operation between natives is classified by the dispatcher:
        // an int fitting in a long arrives as a Long, a float as a Double, a bool as a
        // Boolean and a str as a String, without a second Python invocation
        assertEquals(42L, runtime.invoke(runtime.operator(ForeignPythonRuntime.OpKind.ADD), 20L, 22L));
        assertEquals(3.5d, runtime.invoke(runtime.operator(ForeignPythonRuntime.OpKind.TRUE_DIV), 7L, 2L));
        assertEquals(Boolean.TRUE, runtime.invoke(runtime.operator(ForeignPythonRuntime.OpKind.EQ), 1L, 1L));
        assertEquals("ab", runtime.invoke(runtime.operator(ForeignPythonRuntime.OpKind.ADD), "a", "b"));
      });
    }
  }


  @Nested
  public final class FixedArityInvocations {
    @Test
    public void comparisonsWithEligiblePrimitivesUseThePrimitiveFastPath() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        // the foreign receiver only supplies the runtime: with two eligible primitives,
        // the comparison goes through invokeBool2 and its primitive fast path
        assertTrue(ForeignIntrinsics.equal(probe, 21L, 21L));
        assertFalse(ForeignIntrinsics.equal(probe, 21L, 42L));
        assertTrue(ForeignIntrinsics.notEqual(probe, "a", "b"));
        assertTrue(ForeignIntrinsics.equal(probe, 1.5d, 1.5d));
        assertTrue(ForeignIntrinsics.equal(probe, BigInteger.valueOf(42), 42L),
            "a BigInteger argument is eligible for the primitive fast path");
        assertTrue(ForeignIntrinsics.lessThan(probe, 1L, 2L));
        assertFalse(ForeignIntrinsics.greaterOrEqual(probe, 1L, 2L));
        assertTrue(ForeignIntrinsics.equal(probe, "hello", "hello"));
      });
    }

    @Test
    public void sameOrEqualAndTruthinessWorkWithPrimitiveValues() {
      runInScope("import protocol\nprobe = protocol.Probe(21)\n", context -> {
        var probe = foreignOf(context, "probe");

        // identity `is` between two primitives decided in Python, through the fast path
        assertTrue(ForeignIntrinsics.sameOrEqual(probe, 21L, 21L));
        assertFalse(ForeignIntrinsics.sameOrEqual(probe, 21L, 42L),
            "neither `is` nor `==` holds between 21 and 42");
        // the equality result (a Boolean) is decided by truthiness through invokeBool1:
        // the Python identity fails between two distinct int objects, the equality holds
        assertTrue(ForeignIntrinsics.sameOrEqual(probe, BigInteger.valueOf(1000), 1000L));

        // truthiness of eligible primitives through the boolean dispatcher fast path
        assertTrue(ForeignIntrinsics.truthy(probe, 21L));
        assertFalse(ForeignIntrinsics.truthy(probe, 0L));
        assertTrue(ForeignIntrinsics.truthy(probe, "hello"));
        assertFalse(ForeignIntrinsics.truthy(probe, ""));
        assertFalse(ForeignIntrinsics.logicalNot(probe, 21L));
        assertTrue(ForeignIntrinsics.logicalNot(probe, 0L));

        // a Boolean value is NOT eligible: the generic conversion path is used
        assertTrue(ForeignIntrinsics.truthy(probe, Boolean.TRUE));
        assertFalse(ForeignIntrinsics.truthy(probe, Boolean.FALSE));
        assertFalse(ForeignIntrinsics.truthy(probe, PyNone.INSTANCE));
      });
    }

    @Test
    public void comparisonsWithAForeignOperandKeepTheGenericConversion() {
      runInScope("""
          import protocol
          probe = protocol.Probe(21)
          other = protocol.Probe(42)
          weird_a = protocol.WeirdEq(1)
          weird_b = protocol.WeirdEq(2)
          """, context -> {
        var probe = foreignOf(context, "probe");
        var other = foreignOf(context, "other");
        var weirdA = foreignOf(context, "weird_a");
        var weirdB = foreignOf(context, "weird_b");

        // one foreign operand: the generic conversion path with the shared identity memo
        assertTrue(ForeignIntrinsics.equal(probe, probe, 21L), "Probe.__eq__ compares its value");
        assertFalse(ForeignIntrinsics.equal(probe, probe, other));
        assertTrue(ForeignIntrinsics.sameOrEqual(probe, probe, probe),
            "the same wrapper at two positions is the same Python object");

        // a comparison returning a custom object: the truthiness is still decided by
        // Python inside the boolean dispatcher
        assertTrue(ForeignIntrinsics.lessThan(weirdA, weirdA, weirdB),
            "WeirdEq.__lt__ returns a LenResult(1), truthy through __len__");
        assertFalse(ForeignIntrinsics.equal(weirdA, weirdA, weirdB),
            "WeirdEq.__eq__ returns a BoolResult(false)");
      });
    }
  }

}