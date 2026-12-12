package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.intrinsic.UnpackIntrinsics;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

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

  public static PyFunction defineMethodFunction(Class<?> intrinsicsClass, Class<?> receiverClass, String name,
                                                 int flags, Object[] defaults, String... parameterNames) {
    List<String> parameters = List.of(parameterNames);
    PyFunction.CodeContext context = new PyFunction.MethodContext(intrinsicsClass, receiverClass);
    var code = PyFunction.Code.builtin(name, parameters, flags, defaults.length, 0, parameters.size(), context);
    return new PyFunction(code, new Object[0], defaults);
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


  public static CallSite bsmSpecialize(MethodHandles.Lookup unused, String name, MethodType type, Class<?> intrinsicClass) {
    var target = SpecializationSupport.specialize(name, type, intrinsicClass);
    return new ConstantCallSite(target);
  }

  /// The unpacking call sites of [UnpackIntrinsics]: the sizes and the indexes are bootstrap
  /// arguments, so they are folded as constants into the specialized intrinsic and never
  /// travel on the operand stack of the compiled code.
  private static final Map<String, String> UNPACK_INTRINSICS = Map.of(
      "UNPACK", "$unpack$",
      "UNPACK_GET", "$unpackGet$",
      "UNPACK_POST_CHECK", "$unpackPostCheck$",
      "UNPACK_STAR", "$unpackStar$",
      "UNPACK_STAR_GET", "$unpackStarGet$",
      "UNPACK_STAR_REST", "$unpackStarRest$",
      "UNPACK_STAR_SUFFIX", "$unpackStarSuffix$");

  public static CallSite bsmUnpack(MethodHandles.Lookup unused, String name, MethodType type, int... constants) {
    var intrinsicName = UNPACK_INTRINSICS.get(name);
    if (intrinsicName == null) {
      throw new BootstrapMethodError("unknown unpacking operation " + name);
    }
    var extraTypes = new Class<?>[constants.length];
    Arrays.fill(extraTypes, int.class);
    var intrinsicType = type.appendParameterTypes(extraTypes);
    var target = SpecializationSupport.specialize(intrinsicName, intrinsicType, UnpackIntrinsics.class);
    var values = new Object[constants.length];
    for (var i = 0; i < constants.length; i++) {
      values[i] = constants[i];
    }
    return new ConstantCallSite(MethodHandles.insertArguments(target, type.parameterCount(), values));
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
