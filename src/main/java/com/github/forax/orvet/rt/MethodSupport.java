package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyException;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.intrinsic.DictIntrinsics;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import com.github.forax.orvet.rt.intrinsic.ListIntrinsics;
import com.github.forax.orvet.rt.intrinsic.StringIntrinsics;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.MutableCallSite;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static java.lang.invoke.MethodHandles.dropArguments;
import static java.lang.invoke.MethodHandles.exactInvoker;
import static java.lang.invoke.MethodHandles.foldArguments;
import static java.lang.invoke.MethodHandles.guardWithTest;
import static java.lang.invoke.MethodHandles.throwException;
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

    private record MethodKey(String name, MethodType type) {}

    private static final ClassValue<ConcurrentHashMap<MethodKey, MethodHandle>> METHOD_CACHE = new ClassValue<>() {
      @Override
      protected ConcurrentHashMap<MethodKey, MethodHandle> computeValue(Class<?> type) {
        return new ConcurrentHashMap<>();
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
      var functionAndTest = intrinsicForClass(receiver);
      var argCount = type().parameterCount();
      var function = functionAndTest.function;

      // 2. Check the function exists
      if (function == null) {
        throw new PyAttributeError("'" + IntrinsicSupport.typeName(receiver) + "' object has no attribute '" + name + "'");
      }
      var code = function.code;

      // 3. Validate the arguments before resolving the function
      int[] reorderPlan;
      if (keywordNames.length == 0) {
        FunctionSupport.checkArity(code, argCount);
        reorderPlan = null;
      } else {
        reorderPlan = FunctionSupport.reorderKeywordArguments(code, positionalCount, keywordNames);
      }

      // 4. Resolve the function
      var target = FunctionSupport.FunctionCallSite.getFunctionMH(function);

      // 5. Adapt to the call site.
      var defaultValues = function.defaults;
      var adapted = reorderPlan == null
          ? FunctionSupport.FunctionCallSite.adaptArguments(code, target, 0, defaultValues, argCount).asType(type())
          : FunctionSupport.FunctionCallSite.adaptKeywords(code, target, type(), reorderPlan, defaultValues, positionalCount, keywordNames);

      // 6. Install the inlining cache
      var test = functionAndTest.test;
      var guard = guardWithTest(test, adapted, new MethodCallSite(type(), name, positionalCount, keywordNames).dynamicInvoker());
      setTarget(guard);

      return adapted;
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
        throw new PyAttributeError("object has no attribute '" + name + "'", e);
      } catch (IllegalAccessException e) {
        throw new AssertionError(e);
      }
    }

    private static MethodHandle resolveAndCache(Class<?> intrinsic, String name, MethodType methodType) {
      var methodMap = METHOD_CACHE.get(intrinsic);
      var key = new MethodKey(name, methodType);
      var mh = methodMap.get(key);
      if (mh != null) {
        return mh;
      }
      mh = resolve(intrinsic, name, methodType);
      if (mh == null) {
        return null;
      }
      var existingMH = methodMap.putIfAbsent(key, mh);
      if (existingMH == null) {
        return mh;
      }
      // the methodMap has been updated by another thread
       return existingMH;
    }

    private static MethodHandle lookup(Class<?> intrinsic, String name, MethodType methodType) {
      try {
        return LOOKUP.findStatic(intrinsic, "_" + name + "_", methodType);
      } catch (IllegalAccessException e) {
        throw new AssertionError(e);
      } catch (NoSuchMethodException _) {
        return null;
      }
    }

    private static MethodHandle resolve(Class<?> intrinsic, String name, MethodType methodType) {
      // try with a direct signature
      var mh = lookup(intrinsic, name, methodType);
      if (mh != null) {
        return mh;
      }
      // try with a varargs signature, packing the call site arguments into the array
      var varargs = lookup(intrinsic, name, MethodType.methodType(methodType.returnType(),
          methodType.parameterType(0), Object[].class));
      if (varargs == null) {
        return null;
      }
      var count = methodType.parameterCount() - 1;
      return count == 0 ?
          MethodHandles.insertArguments(varargs.asFixedArity(), 1, (Object) new Object[0]) :
          varargs.asFixedArity().asCollector(Object[].class, count);
    }

    static CallSite methodCall(String name, MethodType type, int positionalCount, String... keywordNames) {
      return new MethodCallSite(type, name, positionalCount, keywordNames);
    }


    private static final ClassValue<Map<String, PyFunction>> METHOD_MAP_VALUE = new ClassValue<>() {
      @Override
      protected Map<String, PyFunction> computeValue(Class<?> type) {
        if (type == String.class) {
          return StringIntrinsics.methodMap();
        }
        if (type == PyList.class) {
          return ListIntrinsics.methodMap();
        }
        if (type == PyDict.class) {
          return DictIntrinsics.methodMap();
        }
        throw new AssertionError("invalid class " + type);
      }
    };

    private record FunctionAndTest(PyFunction function, MethodHandle test) {}

    private FunctionAndTest intrinsicClass(Class<?> receiverClass) {
      var methodMap = METHOD_MAP_VALUE.get(receiverClass);
      var function = methodMap.get(name);
      var test = TYPE_CHECK.bindTo(receiverClass);
      return new FunctionAndTest(function, test);
    }
    private FunctionAndTest intrinsicPyType(PyType pyType) {
      var receiverClass = switch (pyType) {
        case PyType.DICT -> PyDict.class;
        default -> throw new PyAttributeError("'" + pyType.function().name() + "' has no attribute '" + name + "'");
      };
      var methodMap = METHOD_MAP_VALUE.get(receiverClass);
      var function = methodMap.get(name);
      var test = INSTANCE_CHECK.bindTo(pyType);
      return new FunctionAndTest(function, test);
    }

    private FunctionAndTest intrinsicForClass(Object receiver) {
      return switch (receiver) {
        case String _ -> intrinsicClass(String.class);
        case PyList<?> _ -> intrinsicClass(PyList.class);
        case PyDict<?, ?> _ -> intrinsicClass(PyDict.class);
        case PyType type -> intrinsicPyType(type);
        default -> throw new PyAttributeError("'" + IntrinsicSupport.typeName(receiver) + "' object has no attribute '" + name + "'");
      };
    }

    private static MethodHandle throwMH(MethodType type, Throwable throwable) {
      return dropArguments(
          throwException(type.returnType(), throwable.getClass()).bindTo(throwable),
          0, type.parameterArray());
    }

    private PyException methodNotFound(Object receiver, Class<?> intrinsic, String name) {
      var stats = Arrays.stream(intrinsic.getDeclaredMethods())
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