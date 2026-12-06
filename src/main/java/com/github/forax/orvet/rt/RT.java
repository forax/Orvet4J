package com.github.forax.orvet.rt;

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

  public static PyFunction defineMethodFunction(Class<?> intrinsicsClass, Class<?> receiverClass, String name,
                                                 int flags, Object[] defaults, String... parameterNames) {
    List<String> parameters = List.of(parameterNames);
    PyFunction.CodeContext context = new PyFunction.MethodContext(intrinsicsClass, receiverClass);
    var code = PyFunction.Code.builtin(name, parameters, flags, defaults.length, 0, parameters.size(), context);
    return new PyFunction(code, new Object[0], defaults);
  }



  public static CallSite bsmSpecialize(MethodHandles.Lookup unused, String name, MethodType type, Class<?> intrinsicClass) {
    var target = SpecializationSupport.specialize(name, type, intrinsicClass);
    return new ConstantCallSite(target);
  }

  public static CallSite bsmTypeSwitch(MethodHandles.Lookup lookup, String unused, MethodType unused2, Object... bsmArgs) {
    return SpecializationSupport.typeSwitch(lookup, bsmArgs);
  }

  public static Object bsmConst(MethodHandles.Lookup lookup, String name, Class<?> type, Object value) {
    return value;
  }

  public static Object bsmBigInt(MethodHandles.Lookup lookup, String name, Class<?> type, String digits) {
    return new BigInteger(digits);
  }

  public static CallSite bsmDef(MethodHandles.Lookup lookup, String name, MethodType type, int astIndex) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return FunctionSupport.DefCallSite.def(loader.context, loader.dictionary, type, astIndex);
  }

  public static CallSite bsmCall(MethodHandles.Lookup lookup, String name, MethodType type, int positionalCount, String... keywordNames) {
    return FunctionSupport.FunctionCallSite.call(type, positionalCount, keywordNames);
  }

  public static CallSite bsmMethodCall(MethodHandles.Lookup lookup, String name, MethodType type, int positionalCount, String... keywordNames) {
    return MethodSupport.MethodCallSite.methodCall(name, type, positionalCount, keywordNames);
  }

  public static CallSite bsmGetGlobal(MethodHandles.Lookup lookup, String name, MethodType type, String globalName) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return GlobalSupport.getGlobal(loader.context, globalName);
  }

  public static CallSite bsmSetGlobal(MethodHandles.Lookup lookup, String name, MethodType type, String globalName) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return GlobalSupport.setGlobal(loader.context, globalName);
  }

  public static CallSite bsmGetAttribute(MethodHandles.Lookup lookup, String name, MethodType type, String attributeName) {
    return AttributeSupport.attributeCallSite(attributeName);
  }

  public static CallSite bsmImport(MethodHandles.Lookup lookup, String name, MethodType type, String moduleName, String alias) {
    var loader = (RT.FunctionClassLoader) lookup.lookupClass().getClassLoader();
    return ImportSupport.importCallSite(loader.context, moduleName, alias.isEmpty() ? null : alias);
  }
}
