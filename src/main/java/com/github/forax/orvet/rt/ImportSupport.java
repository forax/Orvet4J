package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyAttributeError;
import com.github.forax.orvet.rt.error.PyImportError;

final class ImportSupport {
  private ImportSupport() {
    throw new AssertionError();
  }

  /// Imports `moduleName` in `runtime` and returns the module to bind: the top-level
  /// package for `import package` and `import package.submodule` (bound to the first
  /// segment of the dotted name), the leaf module for `import package.submodule as alias`.
  static Object importModule(ForeignPythonRuntime runtime, String moduleName, String alias) {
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
  }

  /// Implements `from moduleName import importedName`: imports the module through CPython's
  /// from-list machinery (see [ForeignPythonRuntime#importFrom]), which already imports
  /// `moduleName.importedName` as a submodule when the member is not an attribute of the
  /// package, then retrieves the requested member through the foreign attribute access.
  ///
  /// A member that no import has made available raises an import error, like the
  /// `ImportError` of CPython; nothing is bound when the import fails.
  static Object importFrom(ForeignPythonRuntime runtime, String moduleName, String importedName) {
    var module = runtime.importFrom(moduleName, importedName);
    try {
      return runtime.getAttribute(module, importedName);
    } catch (PyAttributeError error) {
      throw new PyImportError("cannot import name '" + importedName + "' from '" + moduleName + "'", error);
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
