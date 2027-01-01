package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.rt.error.PyBaseException;
import jep.JepException;
import jep.PyMethod;
import jep.python.PyCallable;
import jep.python.PyObject;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/// A Python function (or a native/builtin one, see [Code#isBuiltin()]).
public final class PyFunction {
  private static final Object[] EMPTY = new Object[0];

  /// Common context interface between specializable builtin and Python function
  sealed interface CodeContext permits ModuleContext, SpecializationContext, MethodContext, ForeignContext { }
  record SpecializationContext(Class<?> intrinsicClass, Class<?> returnType) implements CodeContext { }
  record MethodContext(Class<?> intrinsicClass, Class<?> receiverClass) implements CodeContext { }
  record ForeignContext(ForeignPythonRuntime runtime, PyCallable receiver, PyForeignObject owner) implements PyFunction.CodeContext { }

  public static final int VARARGS = 0x1;
  public static final int KWARGS = 0x2;
  public static final int CLINIC_FIXED = 0x4;

  static final class Code {
    private final String name;  //FIXME use real Python qualified name
    private final List<String> parameters;
    private final int flags;  // 0 | VARARGS | KWARGS | CLINIC_FIXED
    private final int captureCount;
    private final int positionalOnlyCount;  // number of leading parameters that can only be passed by position ('/' marker or receiver)
    private final int keywordOnlyStart;  // index of the first parameter that can only be passed by keyword (bare '*' or '*rest')
    private final int[] slotDefault;  // for each parameter slot, the ordinal of its default value in the defaults array, or -1
    private final int firstDefaultSlot;  // or arity if no parameter has a default

    private Map<String, Integer> parameterIndexMap;  // initialized lazily

    private final CodeContext context;            // null | ModuleContext | SpecializationContext
    private final Stmt.FunctionDef functionDef;   // null if native

    // compiled entry (accessed under a lock on this, unless builtin, where the resolution is idempotent)
    volatile MethodHandle compiledEntry;

    // compiled entry adapted to (PyFunction self, Object arg0, Object arg1, ...), used by closures (idempotent)
    // Method handles are immutable data so benign race is fine
    MethodHandle entry;

    // compiled entry adapted to (Object[] captureArgs, PyFunction self, Object[] args), used by megamorphic
    // call sites (idempotent). Method handles are immutable data so benign race is fine
    MethodHandle thunkEntry;

    Code(String name, List<String> parameters, int flags, int captureCount,
         int[] slotDefault, int positionalOnlyCount, int keywordOnlyStart, CodeContext context, Stmt.FunctionDef functionDef) {
      if (positionalOnlyCount < 0 || positionalOnlyCount > parameters.size()) {
        throw new IllegalArgumentException("invalid positional-only parameter count " + positionalOnlyCount);
      }
      if (keywordOnlyStart < 0 || keywordOnlyStart > parameters.size()) {
        throw new IllegalArgumentException("invalid keyword-only parameter start " + keywordOnlyStart);
      }
      if (slotDefault.length != parameters.size()) {
        throw new IllegalArgumentException("the slot defaults must cover every parameter");
      }
      this.name = name;
      this.parameters = parameters;
      this.flags = flags;
      this.captureCount = captureCount;
      this.slotDefault = Arrays.copyOf(slotDefault, slotDefault.length);
      this.firstDefaultSlot = firstDefaultSlot(slotDefault);
      this.positionalOnlyCount = positionalOnlyCount;
      this.keywordOnlyStart = keywordOnlyStart;
      this.context = context;
      this.functionDef = functionDef;
      super();
    }

    private static int firstDefaultSlot(int[] slotDefault) {
      for (var slot = 0; slot < slotDefault.length; slot++) {
        if (slotDefault[slot] >= 0) {
          return slot;
        }
      }
      return slotDefault.length;
    }

    static Code builtin(String name, List<String> parameters, int flags, int defaultCount,
                        int positionalOnlyCount, int keywordOnlyStart, CodeContext context) {
      return new Code(name, parameters, flags,
          0, tailDefaults(parameters.size(), defaultCount),
          positionalOnlyCount, keywordOnlyStart,
          context, null);
    }

    /// The default values of a builtin are always the trailing parameters.
    private static int[] tailDefaults(int arity, int defaultCount) {
      var slots = new int[arity];
      Arrays.fill(slots, -1);
      var firstDefault = arity - defaultCount;
      for (var slot = firstDefault; slot < arity; slot++) {
        slots[slot] = slot - firstDefault;
      }
      return slots;
    }

    String name() { return name; }
    List<String> parameters() { return parameters; }
    int arity() { return parameters.size(); }
    int captureCount() { return captureCount; }

    int positionalOnlyCount() { return positionalOnlyCount; }
    int keywordOnlyStart() { return keywordOnlyStart; }
    boolean hasKeywordOnlyParams() { return keywordOnlyStart < parameters.size(); }
    int defaultOrdinal(int slot) { return slotDefault[slot]; }
    int firstDefaultSlot() { return firstDefaultSlot; }

    CodeContext context() { return context; }
    Stmt.FunctionDef functionDef() { return functionDef; }

    int parameterIndex(String parameter) {
      var parameterIndexMap = this.parameterIndexMap;  // racy read
      if (parameterIndexMap == null) {
        var map = new HashMap<String, Integer>();
        for(var i = 0; i < parameters.size(); i++) {
          map.put(parameters.get(i), i);
        }
        this.parameterIndexMap = parameterIndexMap = Map.copyOf(map);  // racy write
      }
      return parameterIndexMap.getOrDefault(parameter, -1);
    }

    boolean canSpeculate() {
      if (functionDef == null) {
        return false;
      }
      for (var parameter : functionDef.parameters()) {
        if (parameter.speculativeType() != Stmt.FunctionDef.SpeculativeType.OTHER_OR_NONE) {
          return true;
        }
      }
      return false;
    }

    /// A builtin function has no AST. Its rest parameter, if any, is an Object[]
    boolean isBuiltin() { return functionDef == null; }

    /// True if the function has a rest parameter, builtin or not.
    boolean isVariadic() { return (flags & VARARGS) == VARARGS; }

    /// True if the function declares a `**kwargs` parameter.
    boolean hasKeywordRest() { return (flags & KWARGS) == KWARGS; }

    /// True if the function arguments need to be checked by [Builtins.ArgumentClinic]
    boolean isClinicFixed() { return (flags & CLINIC_FIXED) == CLINIC_FIXED; }
  }

  final Code code;
  final Object[] defaults;
  final Object[] capturedArgs;

  PyFunction(Code code, Object[] capturedArgs, Object[] defaults) {
    this.code = code;
    this.capturedArgs = capturedArgs;
    this.defaults = defaults;
    super();
  }

  public String name() { return code.name; }
  public List<String> parameters() { return code.parameters; }

  public boolean isBuiltin() { return code.isBuiltin(); }
  Object[] defaults() { return defaults; }
  Object[] capturedArgs() { return capturedArgs; }

  @Override
  public String toString() {
    return "<function " + code.name + ">";
  }

  /// The native method `function` (its first declared parameter is the receiver) adapted into a
  /// bound method of `receiver`: a new `PyFunction` whose compiled entry pre-binds the receiver,
  /// so a call only requires the arguments after the receiver.
  public PyFunction boundMethod(Object receiver) {
    if (code.captureCount() != 0 || defaults.length != 0 || code.parameters().isEmpty()) {
      throw new AssertionError("'" + code.name() + "' is not a native method without default");
    }
    // the unbound entry: (PyFunction, <receiver>, <declared parameters> [, rest]) -> Object
    var entry = FunctionSupport.FunctionCallSite.getCompiledEntry(code);
    // pre-bind the receiver, then drop it from the declared parameters of the new code
    var bound = MethodHandles.insertArguments(entry, 1, receiver);
    var parameters = code.parameters();
    var boundCode = PyFunction.Code.builtin(code.name(), parameters.subList(1, parameters.size()),
        code.flags,
        0,
        Math.max(0, code.positionalOnlyCount() - 1),
        Math.max(0, code.keywordOnlyStart() - 1),
        code.context());
    boundCode.compiledEntry = bound;
    return new PyFunction(boundCode, EMPTY, EMPTY);
  }

  /// Invokes this function with the given positional arguments.
  ///
  /// Arguments beyond the fixed parameters of a variadic function are packed into an immutable [PyTuple]
  /// (an array for a native function). An argument-count mismatch raises a Python `TypeError`.
  ///
  /// @param args the positional arguments, must not be `null`
  /// @return the value returned by the function, `None` if it returns without a value
  /// @throws NullPointerException if `args` is `null` or array element is `null``
  /// @throws PyBaseException if the function body raises a Python error
  /// @throws UndeclaredThrowableException if the function body raises a Java checked exception
  public Object call(Object... args) {
    Objects.requireNonNull(args);
    for(var arg : args) {
      Objects.requireNonNull(arg);
    }
    try {
      return FunctionSupport.Megamorphic.megamorphic(this, args);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new UndeclaredThrowableException(e);
    }
  }

  /// The entry point through which CPython calls this function when used as a callback
  @PyMethod(varargs = true, kwargs = true)
  public Object __call__(PyObject args, PyObject kwargs) {
    var runtime = ForeignPythonRuntimeContext.getRuntime();

    // 1. the arguments, extracted with a single upcall of the prelude helper:
    List<?> boxedArguments;
    try {
      boxedArguments = runtime.callable(ForeignPythonRuntime.CallableKind.CALLBACK_ARGUMENTS)
          .callAs(List.class, args, kwargs);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
    var boxedPositional = (List<?>) boxedArguments.get(0);
    var keywordNames = (List<?>) boxedArguments.get(1);
    var boxedKeywordValues = (List<?>) boxedArguments.get(2);

    // 2. convert invocation arguments
    var positionalCount = boxedPositional.size();
    var keywordCount = boxedKeywordValues.size();
    var allArgs = new Object[positionalCount + keywordCount];
    for (var i = 0; i < positionalCount; i++) {
      allArgs[i] = ForeignPythonRuntime.fromPythonValue(runtime, boxedPositional.get(i));
    }
    var keywordNamesArray = new String[keywordCount];
    for (var i = 0; i < keywordCount; i++) {
      keywordNamesArray[i] = (String) keywordNames.get(i);
      allArgs[positionalCount + i] = ForeignPythonRuntime.fromPythonValue(runtime, boxedKeywordValues.get(i));
    }

    // 3. dispatch using keyword-aware call path and convert back to the CPython representation
    try {
      var result = FunctionSupport.Megamorphic.megamorphicWithKeywords(
          this, allArgs, positionalCount, keywordNamesArray);
      return runtime.callBackToPythonValue(result);
    } catch (PyBaseException exception) {
      throw runtime.raisePythonException(exception);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new UndeclaredThrowableException(e);
    }
  }

  /// Creates a [MethodHandle] that invokes this function directly, bypassing any dispatch mechanism.
  ///
  /// Captured variables are bound into the handle. The arity of `type` is validated eagerly with
  /// a Python `TypeError` (the same errors as a call). Arguments and return value are adapted with
  /// [MethodHandle#asType(MethodType)].
  ///
  /// In Python, Java null is not a valid value (use [PyNone#INSTANCE] to represent Python None).
  /// Passing null violates the runtime's value invariant and may cause unexpected behavior,
  /// including NullPointerException in unexpected location.
  ///
  /// @param type the method type the returned handle must conform to
  /// @return a method handle that invokes this function
  /// @throws NullPointerException if `type` is `null`
  public MethodHandle createDirectMethodHandle(MethodType type) {
    Objects.requireNonNull(type);

    // 1. Wrong arity?
    var argCount = type.parameterCount();
    var code = this.code;
    FunctionSupport.checkArity(code, argCount);

    // 2. Get the compiled entry
    var compiledEntry = FunctionSupport.FunctionCallSite.getCompiledEntry(code);

    // 3. Bind the captured arguments and this
    var capturedArgs = this.capturedArgs;
    var capturedArgsLength = capturedArgs.length;
    var boundValues = new Object[capturedArgs.length + 1];
    System.arraycopy(capturedArgs, 0, boundValues, 0, capturedArgsLength);
    boundValues[capturedArgsLength] = this;
    var bound = MethodHandles.insertArguments(compiledEntry, 0, boundValues);

    // 4. Adapt to the requested type
    return FunctionSupport.FunctionCallSite.adaptArguments(code, bound, 0, defaults, argCount)
        .asType(type);
  }
}