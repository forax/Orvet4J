package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyTypeError;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.math.BigInteger;
import java.util.List;

/// Contains all bootstrap methods entry points
public final class RT {
  private static final class FunctionClassLoader extends ClassLoader {
    private final ModuleContext context;
    private final Dictionary dictionary;

    FunctionClassLoader(ModuleContext context, Dictionary dictionary) {
      this.context = context;
      this.dictionary = dictionary;
      super();
    }

    /// `name` is a binary name (dots).
    Class<?> define(String name, byte[] bytes) {
      return defineClass(name, bytes, 0, bytes.length);
    }
  }

  public static Class<?> defineClass(ModuleContext context, Dictionary dictionary, String className, byte[] bytes) {
    var loader = new FunctionClassLoader(context, dictionary);
    return loader.define(className, bytes);
  }

  /// Defines an intrinsic-backed method and the number of leading positional-only parameters.
  /// The receiver is included in {@code positionalOnlyCount}.
  public static PyFunction defineMethodFunction(Class<?> intrinsicsClass, Class<?> receiverClass, String name,
                                                 int flags, Object[] defaults, int positionalOnlyCount,
                                                 String... parameterNames) {
    var parameters = List.of(parameterNames);
    var context = new PyFunction.MethodContext(intrinsicsClass, receiverClass);
    var code = PyFunction.Code.builtin(name, parameters, flags, defaults.length,
        positionalOnlyCount, parameters.size(), context);
    return new PyFunction(code, new Object[0], defaults);
  }

  /// Returns the backing array of a list (a {@code long[]}, a {@code double[]} or an
  /// {@code Object[]}) for representation dispatch.
  ///
  /// This is the entry point used by ListIntrinsics for all backing-array dispatch.
  public static Object backingArray(PyList<?> list) {
    return list.backingArray();
  }

  /// Imports a Python module through the runtime of the running execution: the module is
  /// imported in the sub-interpreter created for the current execution, so the same module
  /// name can resolve to different module objects in two different executions.
  ///
  /// @throws IllegalStateException if no execution scope is active, which happens when a
  ///         script compiled with `Engine.compile()` is invoked outside `Engine.run()` or
  ///         outside `ForeignPythonRuntimeContext.inScope()`
  @SuppressWarnings("unused")
  public static Object importModule(String moduleName, String alias) {
    var runtime = ForeignPythonRuntimeContext.getRuntime();
    return ImportSupport.importModule(runtime, moduleName, alias == null || alias.isEmpty() ? null : alias);
  }

  /// Called by a `raise` statement to convert to a Throwable to propagate.
  @SuppressWarnings("unused")
  public static Throwable toThrowable(Object value) {
    switch (value) {
      case Throwable throwable -> { return throwable; }
      case PyFunction function when function.isBuiltin() && Builtins.isExceptionName(function.name()) -> {
        return (PyBaseException) function.call();
      }
      default -> throw new PyTypeError("exceptions must derive from BaseException");
    }
  }


  public static CallSite bsmSpecialize(MethodHandles.Lookup unused, String name, MethodType type, Class<?> intrinsicClass) {
    var target = SpecializationSupport.specialize(name, type, intrinsicClass);
    return new ConstantCallSite(target);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmUnpack(MethodHandles.Lookup unused, String name, MethodType type, int... constants) {
    return UnpackSupport.unpack(name, type, constants);
  }

  public static CallSite bsmTypeSwitch(MethodHandles.Lookup lookup, String unused, MethodType unused2, Object... bsmArgs) {
    return SpecializationSupport.typeSwitch(lookup, bsmArgs);
  }

  @SuppressWarnings("unused")
  public static Object bsmConst(MethodHandles.Lookup lookup, String name, Class<?> type, Object value) {
    return value;
  }

  @SuppressWarnings("unused")
  public static Object bsmBigInt(MethodHandles.Lookup lookup, String name, Class<?> type, String digits) {
    return new BigInteger(digits);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmDef(MethodHandles.Lookup lookup, String name, MethodType type, int astIndex) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return FunctionSupport.DefCallSite.def(loader.context, loader.dictionary, type, astIndex);
  }

  /// The bootstrap of a comprehension call site: the dictionary argument is the index of the
  /// lowered function of the comprehension; on first execution the hidden class implementing
  /// the loop is generated from the already analyzed function and linked, then the constant
  /// call site is cached.
  @SuppressWarnings("unused")
  public static CallSite bsmComprehension(MethodHandles.Lookup lookup, String name, MethodType type, int astIndex) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return FunctionSupport.ComprehensionCallSite.comprehension(lookup, loader.context, loader.dictionary, type, astIndex);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmCall(MethodHandles.Lookup lookup, String name, MethodType type, int positionalCount, String... keywordNames) {
    return FunctionSupport.FunctionCallSite.call(type, positionalCount, keywordNames);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmMethodCall(MethodHandles.Lookup lookup, String name, MethodType type, int positionalCount, String... keywordNames) {
    return MethodSupport.MethodCallSite.methodCall(name, type, positionalCount, keywordNames);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmGetGlobal(MethodHandles.Lookup lookup, String name, MethodType type, String globalName) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return GlobalSupport.getGlobal(loader.context, globalName);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmSetGlobal(MethodHandles.Lookup lookup, String name, MethodType type, String globalName) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return GlobalSupport.setGlobal(loader.context, globalName);
  }

  @SuppressWarnings("unused")
  public static CallSite bsmGetAttribute(MethodHandles.Lookup lookup, String name, MethodType type, String attributeName) {
    return AttributeSupport.attributeCallSite(attributeName);
  }
}
