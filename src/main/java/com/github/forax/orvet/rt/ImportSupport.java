package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyImportError;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;

import jep.JepException;

final class ImportSupport {
  private ImportSupport() {
    throw new AssertionError();
  }

  private static final MethodHandle IMPORT_MODULE;
  static {
    var lookup = MethodHandles.lookup();
    try {
      IMPORT_MODULE = lookup.findStatic(ImportSupport.class, "importModule",
          MethodType.methodType(Object.class, Path.class, String.class, String.class));
    } catch (NoSuchMethodException | IllegalAccessException e) {
      throw new AssertionError(e);
    }
  }

  static CallSite importCallSite(ModuleContext context, String moduleName, String alias) {
    var target = MethodHandles.insertArguments(IMPORT_MODULE, 0,
          context.scriptDirectory(), moduleName, alias);
    return new ConstantCallSite(target.asType(MethodType.methodType(Object.class)));
  }

  private static Object importModule(Path scriptDirectory, String moduleName, String alias) {
    var runtime = ForeignPythonRuntime.getInstance(scriptDirectory);
    runtime.checkOwnerThread();  // the importing thread becomes or must already be the owner
    try {
      // `__import__(name)` returns the top-level package for a dotted name
      var top = runtime.importModule(moduleName);
      if (alias == null) {
        return top;
      }
      // for `import a.b.c as alias`, CPython binds the leaf module; the attribute chain
      // below follows the package structure (the submodules are already imported by
      // __import__, so the lookups can not fail)
      var leaf = top;
      var segments = moduleName.split("\\.");
      for (var i = 1; i < segments.length; i++) {
        var attribute = runtime.getAttribute(leaf, segments[i]);
        leaf = requireModule(attribute, moduleName);
      }
      return leaf;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// The attribute chain of a dotted import must go through modules.
  private static PyForeignObject requireModule(Object object, String moduleName) {
    if (!(object instanceof PyForeignObject module)) {
      throw new PyImportError("no module named '" + moduleName + "'");
    }
    return module;
  }
}
