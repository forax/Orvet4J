package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyException;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.intrinsic.DictIntrinsics;
import com.github.forax.orvet.rt.intrinsic.GeneratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import com.github.forax.orvet.rt.intrinsic.IteratorIntrinsics;
import com.github.forax.orvet.rt.intrinsic.ListIntrinsics;
import com.github.forax.orvet.rt.intrinsic.SetIntrinsics;
import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;
import com.github.forax.orvet.rt.intrinsic.TupleIntrinsics;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.MutableCallSite;
import java.util.Arrays;
import java.util.Map;

import static java.lang.invoke.MethodHandles.dropArguments;
import static java.lang.invoke.MethodHandles.exactInvoker;
import static java.lang.invoke.MethodHandles.foldArguments;
import static java.lang.invoke.MethodHandles.guardWithTest;
import static java.lang.invoke.MethodType.methodType;

final class MethodSupport {
  private MethodSupport() { throw new AssertionError(); }

  static final class MethodCallSite extends MutableCallSite {
    private static final MethodHandles.Lookup LOOKUP;
    private static final MethodHandle FALLBACK, TYPE_CHECK, INSTANCE_CHECK;
    static {
      var lookup = MethodHandles.lookup();
      LOOKUP = lookup;
      try {
        FALLBACK = lookup.findVirtual(MethodCallSite.class, "fallback",
            methodType(MethodHandle.class, Object.class));
        TYPE_CHECK = lookup.findStatic(MethodCallSite.class, "typeCheck",
            methodType(boolean.class, Class.class, Object.class));
        INSTANCE_CHECK = lookup.findStatic(MethodCallSite.class, "instanceCheck",
            methodType(boolean.class, Object.class, Object.class));
      } catch (NoSuchMethodException | IllegalAccessException e) {
        throw new AssertionError(e);
      }
    }

    private record MethodTable(Class<?> instrinsicClass,
                               Map<String, PyFunction> methodMap, Map<String, PyFunction> frozenMethodMap) {}
    private record FunctionAndTest(PyFunction function, MethodHandle test, Class<?> intrinsicClass) {}

    private static final ClassValue<MethodTable> METHOD_TABLE_VALUE = new ClassValue<>() {
      @Override
      protected MethodTable computeValue(Class<?> type) {
        if (type == String.class) {
          return new MethodTable(StringIntrinsics.class, StringIntrinsics.methodMap(), null);
        }
        if (PyTuple.class.isAssignableFrom(type)) {
          return new MethodTable(TupleIntrinsics.class, TupleIntrinsics.methodMap(), null);
        }
        if (type == PyList.class) {
          return new MethodTable(ListIntrinsics.class, ListIntrinsics.methodMap(), null);
        }
        if (type == PyDict.class) {
          return new MethodTable(DictIntrinsics.class, DictIntrinsics.methodMap(), null);
        }
        if (type == PySet.class) {
          return new MethodTable(SetIntrinsics.class, SetIntrinsics.methodMap(), SetIntrinsics.frozenMethodMap());
        }
        if (type == PyGenerator.class) {
          return new MethodTable(GeneratorIntrinsics.class, GeneratorIntrinsics.methodMap(), null);
        }
        if (PyIterator.class.isAssignableFrom(type)) {
          return new MethodTable(IteratorIntrinsics.class, IteratorIntrinsics.methodMap(), null);
        }
        throw new AssertionError("invalid class " + type);
      }
    };

    private final String name;
    private final int positionalCount;
    private final String[] keywordNames;

    private MethodCallSite(MethodType type, String name, int positionalCount, String[] keywordNames) {
      this.name = name;
      this.positionalCount = positionalCount;
      this.keywordNames = keywordNames;
      super(type);
      setTarget(foldArguments(exactInvoker(type), FALLBACK.bindTo(this)));
    }

    private MethodHandle fallback(Object receiver) {

      // 1. Check the receiver
      var functionAndTest = findFunction(receiver);
      var function = functionAndTest.function;
      var code = function.code;

      // The receiver of a native intrinsic method is the first declared parameter ("self");
      // the receiver of a foreign method only serves the attribute lookup, the CPython
      // attribute lookup already binds it into the returned callable.
      var foreign = receiver instanceof PyForeignObject;
      var argCount = type().parameterCount() - (foreign ? 1 : 0);

      // 2. Validate the arguments before resolving the function
      int[] reorderPlan;
      if (keywordNames.length == 0) {
        if (foreign) {
          FunctionSupport.checkArity(code, argCount);
        } else {
          checkArity(code, argCount, receiver, functionAndTest.intrinsicClass());
        }
        reorderPlan = null;
      } else {
        // The receiver is the first declared parameter ("self")
        reorderPlan = foreign
            ? FunctionSupport.reorderKeywordArguments(code, positionalCount, keywordNames, 0)
            : FunctionSupport.reorderKeywordArguments(code, positionalCount + 1, keywordNames, 1);
      }

      // 3. Resolve the function
      var target = FunctionSupport.FunctionCallSite.getFunctionMH(function);
      if (foreign) {
        // the foreign callable does not take the receiver as a parameter: insert a
        // placeholder parameter that consumes the receiver of the call site
        target = dropArguments(target, 0, Object.class);
      }

      // 4. Adapt to the call site.
      var defaultValues = function.defaults;
      var firstParam = foreign ? 1 : 0;
      var adapted = reorderPlan == null
          ? FunctionSupport.FunctionCallSite.adaptArguments(code, target, firstParam, defaultValues, argCount).asType(type())
          : FunctionSupport.FunctionCallSite.adaptKeywords(code, target, type(), reorderPlan, defaultValues,
              firstParam, positionalCount + (foreign ? 0 : 1), keywordNames);

      // 5. Install the inlining cache
      var test = functionAndTest.test;
      var guard = guardWithTest(test, adapted, new MethodCallSite(type(), name, positionalCount, keywordNames).dynamicInvoker());
      setTarget(guard);

      return adapted;
    }

    void checkArity(PyFunction.Code code, int argCount, Object receiver, Class<?> intrinsicClass) {
      var kwOnlyStart = code.keywordOnlyStart();
      if (argCount < kwOnlyStart && FunctionSupport.hasMissingSlot(code, argCount, kwOnlyStart)) {
        throw methodNotFound(receiver, intrinsicClass, name);
      }
      if (!code.isVariadic() && argCount > kwOnlyStart) {
        throw methodNotFound(receiver, intrinsicClass, name);
      }
    }

    private static boolean typeCheck(Class<?> expectedClass, Object receiver) {
      return expectedClass == receiver.getClass();
    }
    private static boolean instanceCheck(Object expected, Object receiver) {
      return expected == receiver;
    }

    static MethodHandle resolve(String name, MethodType codeType, PyFunction.MethodContext context) {
      var methodType = codeType.changeParameterType(0, context.receiverClass());
      var intrinsicClass = context.intrinsicClass();
      try {
        return LOOKUP.findStatic(intrinsicClass, "_" + name + "_", methodType);
      } catch (NoSuchMethodException e) {
        throw new PyAttributeError("object has no attribute '" + name + "'");
      } catch (IllegalAccessException e) {
        throw new AssertionError(e);
      }
    }

    static CallSite methodCall(String name, MethodType type, int positionalCount, String... keywordNames) {
      return new MethodCallSite(type, name, positionalCount, keywordNames);
    }

    private PyFunction lookup(MethodTable methodTable, Object receiver) {
      // Some implementation (PySet for now) represent both a mutable
      // `set` and a `frozenset` thus have two method tables
      var methodMap = receiver instanceof PySet<?> set && set.isFrozen() ?
          methodTable.frozenMethodMap() : methodTable.methodMap();
      var function = methodMap.get(name);
      if (function == null) {
        throw attributeError(receiver);
      }
      return function;
    }

    private FunctionAndTest findInIntrinsicClass(Object receiver) {
      var receiverClass = receiver.getClass();
      var methodTable = METHOD_TABLE_VALUE.get(receiverClass);
      var function = lookup(methodTable, receiver);
      var test = TYPE_CHECK.bindTo(receiverClass);
      return new FunctionAndTest(function, test, methodTable.instrinsicClass);
    }
    private FunctionAndTest findIntrinsicClassWithPyType(PyType pyType, Object receiver) {
      var receiverClass = switch (pyType) {
        case PyType.DICT -> PyDict.class;
        default -> throw new PyAttributeError("'" + pyType.function().name() + "' has no attribute '" + name + "'");
      };
      var methodTable = METHOD_TABLE_VALUE.get(receiverClass);
      var function = lookup(methodTable, receiver);
      var test = INSTANCE_CHECK.bindTo(pyType);
      return new FunctionAndTest(function, test, methodTable.instrinsicClass);
    }

    private FunctionAndTest findFunction(Object receiver) {
      return switch (receiver) {
        case PyForeignObject foreign -> findForeignMethod(foreign);
        case PyTuple _ -> findInIntrinsicClass(receiver);
        case String _ -> findInIntrinsicClass(receiver);
        case PyList<?> _ -> findInIntrinsicClass(receiver);
        case PyDict<?, ?> _ -> findInIntrinsicClass(receiver);
        case PySet<?> _ -> findInIntrinsicClass(receiver);
        case PyIterator _ -> findInIntrinsicClass(receiver);
        case PyType type -> findIntrinsicClassWithPyType(type, receiver);
        default -> throw attributeError(receiver);
      };
    }

    /// A foreign method call uses Python attribute lookup to obtain the bound method as a
    /// foreign object, followed by the ordinary Orvet call mechanism: the attribute is
    /// adapted into a `PyFunction` (raising `PyTypeError` if it is not callable) and the
    /// existing argument collection and dispatch machinery is reused as is.
    private FunctionAndTest findForeignMethod(PyForeignObject foreign) {
      var attribute = foreign.getAttribute(name);
      var function = FunctionSupport.asFunction(attribute);
      return new FunctionAndTest(function, INSTANCE_CHECK.bindTo(foreign), null);
    }

    private PyAttributeError attributeError(Object receiver) {
      return new PyAttributeError("'" + IntrinsicSupport.typeName(receiver) +
          "' object has no attribute '" + name + "'");
    }

    private PyException methodNotFound(Object receiver, Class<?> intrinsicClass, String name) {
      var stats = Arrays.stream(intrinsicClass.getDeclaredMethods())
          .filter(m -> m.getName().equals("_" + name + "_"))
          .mapToInt(m -> m.getParameterCount() - 1)
          .summaryStatistics();

      if (stats.getCount() == 0) {
        return new PyAttributeError("'" + IntrinsicSupport.typeName(receiver) +
            "' object has no attribute '" + name + "'");
      }
      var actual = type().parameterCount() - 1;
      var minimum = stats.getMin();
      var maximum = stats.getMax();

      if (maximum == 0) {
        return new PyTypeError(IntrinsicSupport.typeName(receiver) + "." + name +
            "() takes no arguments (" + actual + " given)");
      }
      if (actual < minimum) {
        return new PyTypeError(name + " expected at least " + minimum +
            (minimum == 1 ? " argument" : " arguments") + ", got " + actual);
      }
      return new PyTypeError(name + " expected at most " + maximum +
          (maximum == 1 ? " argument" : " arguments") + ", got " + actual);
    }
  }
}