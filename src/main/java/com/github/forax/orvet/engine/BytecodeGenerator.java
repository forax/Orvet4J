package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.Block;
import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.ast.Target;
import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.engine.ScopeAnalyzer.FunctionAnalysis;
import com.github.forax.orvet.engine.ScopeAnalyzer.FunctionScope;
import com.github.forax.orvet.rt.RT.Dictionary;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyFunction;
import com.github.forax.orvet.rt.PyTuple;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodTooLargeException;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

import java.lang.invoke.MethodType;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import static org.objectweb.asm.Opcodes.*;

/// Turns the AST into class files: Script (static __main__()) and Fn_<name>
/// (static body(captures..., PyFunction self, params... [, PyTuple rest])).
///
/// Everything dynamic is an invokedynamic. Intrinsics are linked with RT.bsmSpecialize using the
/// descriptor of the intrinsic itself. A comparison returns a primitive boolean consumed directly
/// by branch instructions.
public final class BytecodeGenerator {
  private BytecodeGenerator() { throw new AssertionError(); }

  private static final int MAX_PARAMETERS = 253;           // JVM and MethodHandle limit
  private static final int MAX_CALL_ARGUMENTS = MAX_PARAMETERS - 1;
  private static final int MAX_TUPLE_UNPACK_OPTIMIZATION_SIZE = 4;
  private static final int LDC_CHUNK = 20_000;             // 3 bytes per char at most, 65535 bytes per constant
  private static final int MAX_CONCAT_DYNAMIC_ARGUMENTS = 200;  // max dynamic String arguments per concatenation

  private static final String GEN_PACKAGE = "com/github/forax/orvet/gen/";
  private static final String RT = "com/github/forax/orvet/rt/RT";
  private static final String PY_NONE = "com/github/forax/orvet/rt/PyNone";
  private static final String PY_CELL = "com/github/forax/orvet/rt/PyCell";
  private static final String PY_GENERATOR = "com/github/forax/orvet/rt/PyGenerator";
  private static final String PY_ELLIPSIS = "com/github/forax/orvet/rt/PyEllipsis";
  private static final String PY_DICT = "com/github/forax/orvet/rt/PyDict";
  private static final String PY_TUPLE = "com/github/forax/orvet/rt/PyTuple";
  private static final String PY_LIST = "com/github/forax/orvet/rt/PyList";
  private static final String PY_SET = "com/github/forax/orvet/rt/PySet";
  private static final String PY_SLICE = "com/github/forax/orvet/rt/PySlice";
  private static final String INTRINSICS = "com/github/forax/orvet/rt/intrinsic/";
  private static final String ARITHMETIC = INTRINSICS + "ArithmeticIntrinsics";
  private static final String COMPARISON = INTRINSICS + "ComparisonIntrinsics";
  private static final String TRUTHINESS = INTRINSICS + "TruthinessIntrinsics";
  private static final String CONTAINMENT = INTRINSICS + "ContainmentIntrinsics";
  private static final String ITERATION = INTRINSICS + "IteratorIntrinsics";
  private static final String DICT = INTRINSICS + "DictIntrinsics";
  private static final String LIST = INTRINSICS + "ListIntrinsics";
  private static final String SET = INTRINSICS + "SetIntrinsics";
  private static final String TUPLE = INTRINSICS + "TupleIntrinsics";
  private static final String ITEM = INTRINSICS + "ItemIntrinsics";
  private static final String STRING = INTRINSICS + "StringIntrinsics";
  private static final String FORMATTING = INTRINSICS + "FormattingIntrinsics";
  private static final String CONTEXT_MANAGER = INTRINSICS + "ContextManagerIntrinsics";

  private static final String O = "Ljava/lang/Object;";
  private static final String UNARY = "(" + O + ")" + O;
  private static final String BINARY = "(" + O + O + ")" + O;
  private static final String TRINARY = "(" + O + O + O + ")" + O;
  private static final String QUATERNARY = "(" + O + O + O + O + ")" + O;
  private static final String UNARY_BOOL = "(" + O + ")Z";
  private static final String BINARY_BOOL = "(" + O + O + ")Z";
  private static final String UNARY_STRING = "(" + O + ")Ljava/lang/String;";

  private static final String BSM_PREFIX =
      "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;";
  private static final String CALL_SITE = ")Ljava/lang/invoke/CallSite;";
  private static final String CONDY_PREFIX =
      "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;";

  private static Handle bsm(String name, String descriptor) {
    return new Handle(H_INVOKESTATIC, RT, name, descriptor, false);
  }

  private static final Handle BSM_SPECIALIZE = bsm("bsmSpecialize", BSM_PREFIX + "Ljava/lang/Class;" + CALL_SITE);
  private static final Handle BSM_UNPACK = bsm("bsmUnpack", BSM_PREFIX + "[I" + CALL_SITE);
  private static final Handle BSM_DEF = bsm("bsmDef", BSM_PREFIX + "I" + CALL_SITE);
  private static final Handle BSM_CALL = bsm("bsmCall", BSM_PREFIX + "I[Ljava/lang/String;" + CALL_SITE);
  private static final Handle BSM_METHOD_CALL = bsm("bsmMethodCall", BSM_PREFIX + "I[Ljava/lang/String;" + CALL_SITE);
  private static final Handle BSM_GET_GLOBAL = bsm("bsmGetGlobal", BSM_PREFIX + "Ljava/lang/String;" + CALL_SITE);
  private static final Handle BSM_SET_GLOBAL = bsm("bsmSetGlobal", BSM_PREFIX + "Ljava/lang/String;" + CALL_SITE);
  private static final Handle BSM_GET_ATTRIBUTE = bsm("bsmGetAttribute", BSM_PREFIX + "Ljava/lang/String;" + CALL_SITE);
  private static final Handle BSM_CONST = bsm("bsmConst", CONDY_PREFIX + O + ")" + O);
  private static final Handle BSM_BIG_INT = bsm("bsmBigInt", CONDY_PREFIX + "Ljava/lang/String;)" + O);

  /// Assembles the f-string concatenations; the recipe and the constant placeholders are the
  /// last bootstrap arguments. Every dynamic argument is already a Java String.
  private static final Handle BSM_STRING_CONCAT = new Handle(H_INVOKESTATIC,
      "java/lang/invoke/StringConcatFactory", "makeConcatWithConstants",
      BSM_PREFIX + "Ljava/lang/String;[Ljava/lang/Object;" + CALL_SITE, false);

  // ---------------------------------------------------------------------------------------------
  // exceptions

  private static final String ERROR_PACKAGE = "com/github/forax/orvet/rt/error/";

  /// Every runtime class is named `Py` + the Python name.
  private static final Set<String> NAMES = Set.of(
      "ArithmeticError",
      "AssertionError",
      "AttributeError",
      "BaseException",
      "EOFError",
      "Exception",
      "GeneratorExit",
      "IndentationError",
      "IndexError",
      "ImportError",
      "KeyError",
      "LookupError",
      "MemoryError",
      "ModuleNotFoundError",
      "NameError",
      "NotImplementedError",
      "OverflowError",
      "RecursionError",
      "RuntimeError",
      "StopIteration",
      "SyntaxError",
      "SystemExit",
      "TypeError",
      "ValueError",
      "ZeroDivisionError");

  /// `true` if `name` is a statically recognized builtin exception.
  private static boolean isException(String name) {
    return NAMES.contains(name);
  }

  /// The JVM internal name of the runtime class of a recognized builtin exception.
  private static String exceptionInternalName(Expr.Name expr) {
    var name = expr.id();
    if (!isException(name)) {
      throw new SemanticErrorException("not a builtin exception: " + name, expr.line(), expr.column());
    }
    return exceptionInternalName(name);
  }

  private static String exceptionInternalName(String name) {
    return ERROR_PACKAGE + "Py" + name;
  }


  // ---------------------------------------------------------------------------------------------
  // naming and types, shared with the runtime

  public static String functionClassName(Stmt.FunctionDef def) {
    var sanitized = new StringBuilder();
    for (var c : def.name().toCharArray()) {
      sanitized.append(Character.isLetterOrDigit(c) && c < 128 || c == '_' ? c : '_');
    }
    return GEN_PACKAGE + "Fn_" + sanitized;
  }

  /// Variables a function receives through `insertArguments`, in `freeVariables` order.
  /// A nested function reaches its own name through `self`, so that name is not captured,
  /// unless its binding in the enclosing function is a cell.
  public static List<String> captureNames(Stmt.FunctionDef def, FunctionAnalysis analysis) {
    var captureNames = new ArrayList<String>();
    for (var name : analysis.freeVariables()) {
      if (!name.equals(def.name()) || analysis.cellFrees().contains(name)) {
        captureNames.add(name);
      }
    }
    return captureNames;
  }

  /// (Object x captures, PyFunction self, Object x arity [, PyTuple rest] [, PyDict kwargs]) -> Object
  public static MethodType bodyType(int captures, int arity, boolean varargs, boolean keywordRest) {
    var types = new ArrayList<Class<?>>();
    for (var i = 0; i < captures; i++) {
      types.add(Object.class);
    }
    types.add(PyFunction.class);
    for (var i = 0; i < arity; i++) {
      types.add(Object.class);
    }
    if (varargs) {
      types.add(PyTuple.class);
    }
    if (keywordRest) {
      types.add(PyDict.class);
    }
    return MethodType.methodType(Object.class, types);
  }

  // ---------------------------------------------------------------------------------------------
  // entry points

  public static byte[] generateScript(FunctionScopeContext context, Dictionary dictionary, Script script, String internalName) {
    var cw = newClassWriter(internalName);
    var mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "__main__", "()V", null, null);
    mv.visitCode();
    var emitter = new Emitter(mv, context, dictionary, null, Set.of(), Set.of(), Set.of());
    emitter.block(script.body());
    mv.visitInsn(RETURN);
    mv.visitMaxs(0, 0);
    mv.visitEnd();
    cw.visitEnd();
    return cw.toByteArray();
  }

  public static byte[] generateFunction(FunctionScopeContext context, Dictionary dictionary,
                                        Stmt.FunctionDef def, FunctionScope scope) {
    var analysis = scope.analysis();
    var captures = captureNames(def, analysis);
    var arity = def.parameters().size();
    var varargs = def.rest().isPresent();
    var keywordRest = def.keywordRest().isPresent();
    var parameterCount = captures.size() + 1 + arity + (varargs ? 1 : 0) + (keywordRest ? 1 : 0);
    if (parameterCount > MAX_PARAMETERS) {
      throw new SemanticErrorException("function '" + def.name() + "' has too many parameters and captured variables ("
          + parameterCount + ", at most " + MAX_PARAMETERS + " are supported)", def.line(), def.column());
    }

    var cw = newClassWriter(functionClassName(def));
    var descriptor = bodyType(captures.size(), arity, varargs, keywordRest).toMethodDescriptorString();
    var mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, def.name(), descriptor, null, null);
    mv.visitCode();

    var cellNames = new LinkedHashSet<>(analysis.cells());
    cellNames.addAll(analysis.cellFrees());
    var emitter = new Emitter(mv, context, dictionary, def, analysis.freeVariables(), scope.globals(), cellNames);
    for (var capture : captures) {
      emitter.declare(capture);
    }
    emitter.selfSlot = emitter.allocate();
    var parameters = new LinkedHashSet<String>();
    for (var parameter : def.parameters()) {
      emitter.declare(parameter.name());
      parameters.add(parameter.name());
    }
    if (varargs) {
      emitter.declare(def.rest().get().name());
      parameters.add(def.rest().get().name());
    }
    if (keywordRest) {
      emitter.declare(def.keywordRest().get().name());
      parameters.add(def.keywordRest().get().name());
    }
    for (var local : analysis.locals()) {
      if (!emitter.slots.containsKey(local)) {
        emitter.declare(local);
      }
    }
    // the cells owned by this function are created before the body runs; the cells of
    // `cellFrees` are not initialized here, their slot already contains the cell of the owner
    emitter.initializeCells(analysis.cells(), parameters);

    scope.childByDef().forEach(context::registerScope);

    emitter.block(def.body());
    pushNone(mv);
    mv.visitFieldInsn(GETSTATIC, PY_NONE, "INSTANCE", "L" + PY_NONE + ";");
    mv.visitInsn(ARETURN);
    mv.visitMaxs(0, 0);
    mv.visitEnd();
    cw.visitEnd();

    try {
      return cw.toByteArray();
    } catch (MethodTooLargeException _) {
      throw new SemanticErrorException("method bytecode limit", def.line(), def.column());
    }
  }

  private static ClassWriter newClassWriter(String internalName) {
    var cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
      @Override
      protected String getCommonSuperClass(String type1, String type2) {
        return "java/lang/Object";  // never load a class, every merged value is used as an Object
      }
    };
    cw.visit(ClassFileVersion.CLASS_FILE_VERSION, ACC_PUBLIC | ACC_FINAL | ACC_SUPER,
        internalName, null, "java/lang/Object", null);
    cw.visitSource("script", null);
    return cw;
  }

  private static void pushNone(MethodVisitor mv) {
    mv.visitFieldInsn(GETSTATIC, PY_NONE, "INSTANCE", "L" + PY_NONE + ";");
  }

  private static UnsupportedSyntaxException unsupported(String construct, int line, int column) {
    return new UnsupportedSyntaxException(construct, line, column);
  }

  private static SemanticErrorException semanticError(String message, int line, int column) {
    return new SemanticErrorException(message, line, column);
  }

  // ---------------------------------------------------------------------------------------------
  // operator tables

  private static String binaryName(Expr.BinaryOperator op) {
    return switch (op) {
      case ADD -> "$add$";
      case SUB -> "$sub$";
      case MUL -> "$mul$";
      case DIV -> "$div$";
      case FLOOR_DIV -> "$floorDiv$";
      case MOD -> "$mod$";
      case POW -> "$pow$";
      case LSHIFT -> "$lshift$";
      case RSHIFT -> "$rshift$";
      case BIT_AND -> "$bitAnd$";
      case BIT_OR -> "$bitOr$";
      case BIT_XOR -> "$bitXor$";
    };
  }

  private static String augmentedName(Expr.BinaryOperator op) {
    return switch (op) {
      case ADD -> "$iadd$";
      case SUB -> "$isub$";
      case MUL -> "$imul$";
      case DIV -> "$idiv$";
      case FLOOR_DIV -> "$ifloorDiv$";
      case MOD -> "$imod$";
      case POW -> "$ipow$";
      case LSHIFT -> "$ilshift$";
      case RSHIFT -> "$irshift$";
      case BIT_AND -> "$iand$";
      case BIT_OR -> "$ior$";
      case BIT_XOR -> "$ixor$";
    };
  }

  private static String unaryName(Expr.UnaryOperator op) {
    return switch (op) {
      case POS -> "$pos$";
      case NEG -> "$neg$";
      case INVERT -> "$invert$";
    };
  }

  private static int utf8Length(String s) {
    var length = 0;
    for (var i = 0; i < s.length(); i++) {
      var c = s.charAt(i);
      length += (c >= 0x0001 && c <= 0x007F) ? 1 : (c <= 0x07FF ? 2 : 3);
    }
    return length;
  }

  // ---------------------------------------------------------------------------------------------
  // the emitter: one per generated method

  private static final class Emitter {
    private final MethodVisitor mv;
    private final FunctionScopeContext context;
    private final Dictionary dictionary;
    private final Stmt.FunctionDef function;  // null in __main__
    private final Set<String> frees;
    private final Set<String> globals;
    private final Set<String> cellNames;
    private final HashMap<String, Integer> slots;
    /// The frames of the comprehensions being generated
    private final ArrayDeque<ComprehensionFrame> comprehensionFrames;
    private int nextSlot;
    private int selfSlot = -1;
    private Label breakTarget;
    private Label continueTarget;
    /// The exit actions of the protected regions (`try/finally` or __exit__ of `with`).
    private final ArrayList<Consumer<Emitter>> finalizers;
    /// In lockstep with [#finalizers]: the protected range of each open region, used to
    /// split its own ranges around the copies of its own exit action.
    private final ArrayList<OpenRegion> openRegions;
    /// The size of {@link #finalizers} at the entry of the loop owning the current
    /// break/continue target; the finalizers pushed after that point are exited by the transfer.
    private int breakFinallyDepth;
    private int continueFinallyDepth;

    Emitter(MethodVisitor mv, FunctionScopeContext context, Dictionary dictionary,
            Stmt.FunctionDef function, Set<String> frees, Set<String> globals, Set<String> cellNames) {
      this.mv = mv;
      this.context = context;
      this.dictionary = dictionary;
      this.function = function;
      this.frees = frees;
      this.globals = globals;
      this.cellNames = cellNames;
      this.slots = new HashMap<>();
      this.comprehensionFrames = new ArrayDeque<>();
      this.finalizers = new ArrayList<>();
      this.openRegions = new ArrayList<>();
      super();
    }

    /// One JVM local of a comprehension target: either the value itself or, when the binding
    /// is captured by a nested function, a `PyCell` holding the value.
    private record ComprehensionSlot(int slot, boolean cellBacked) { }

    /// The state of one comprehension being generated. `allocated` holds every target of every
    /// clause, `visible` only the targets of the clauses lexically active at the point of
    /// generation: a preallocated slot must not shadow an enclosing name before the clause
    /// that installs its target is entered, so the lookups only search `visible`.
    private static final class ComprehensionFrame {
      final HashMap<String, ComprehensionSlot> allocated = new HashMap<>();
      final HashMap<String, ComprehensionSlot> visible = new HashMap<>();
    }

    /// A try/finally being generated: its protected range, its catch-all handler and the
    /// intervals of the copies of its own finalizer, which must be excluded from its ranges.
    private static final class OpenRegion {
      final Label start;        // start of the protected range
      final Label end;          // end of the protected range
      final ArrayList<Label[]> excluded = new ArrayList<>();  // [from, to] intervals, in order

      OpenRegion(Label start, Label end) {
        this.start = start;
        this.end = end;
      }
    }

    int allocate() { return nextSlot++; }

    void declare(String name) { slots.put(name, allocate()); }

    // ------------------------------------------------------------------ small helpers

    private void intrinsic(String owner, String name, String descriptor) {
      mv.visitInvokeDynamicInsn(name, descriptor, BSM_SPECIALIZE, Type.getObjectType(owner));
    }

    private void truthy() { intrinsic(TRUTHINESS, "$truthy$", UNARY_BOOL); }

    private void boxBoolean() {
      mv.visitMethodInsn(INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
    }

    private void pushBoolean(boolean value) {
      mv.visitFieldInsn(GETSTATIC, "java/lang/Boolean", value ? "TRUE" : "FALSE", "Ljava/lang/Boolean;");
    }

    private void line(int line) {
      var label = new Label();
      mv.visitLabel(label);
      mv.visitLineNumber(line, label);
    }

    private void loadName(String name) {
      var comprehensionSlot = comprehensionSlot(name);
      if (comprehensionSlot != null) {
        mv.visitVarInsn(ALOAD, comprehensionSlot.slot());
        if (comprehensionSlot.cellBacked()) {
          loadPyCellContent();
        }
        return;
      }
      var slot = slots.get(name);
      if (slot != null) {
        mv.visitVarInsn(ALOAD, slot);
        mayLoadCellContent(name);
        return;
      }
      if (function != null && name.equals(function.name()) && frees.contains(name)) {
        mv.visitVarInsn(ALOAD, selfSlot);  // a nested function refers to itself through self
        return;
      }
      mv.visitInvokeDynamicInsn("getGlobal", "()" + O, BSM_GET_GLOBAL, name);
    }

    /// If `name` is represented by a PyCell replaces by the cell value.
    private void mayLoadCellContent(String name) {
      if (cellNames.contains(name)) {
        loadPyCellContent();
      }
    }

    /// Replaces the PyCell on top of the stack by its value.
    private void loadPyCellContent() {
      mv.visitTypeInsn(CHECKCAST, PY_CELL);
      mv.visitMethodInsn(INVOKEVIRTUAL, PY_CELL, "get", "()" + O, false);
    }

    /// Loads the binding representation of a name captured by a nested function,
    /// It can be the direct value or a `PyCell`.
    private void loadCapture(String name) {
      var comprehensionSlot = comprehensionSlot(name);
      if (comprehensionSlot != null) {
        mv.visitVarInsn(ALOAD, comprehensionSlot.slot());
        return;
      }
      var slot = slots.get(name);
      if (slot != null) {
        mv.visitVarInsn(ALOAD, slot);
        return;
      }
      if (function != null && name.equals(function.name()) && frees.contains(name)) {
        mv.visitVarInsn(ALOAD, selfSlot);  // the self-recursion optimization, no capture slot
        return;
      }
      throw new AssertionError("capture '" + name + "' has no slot in '" + functionName() + "'");
    }

    /// Creates the cells owned by this function, reuse the same variable slot.
    void initializeCells(Set<String> cells, Set<String> parameters) {
      for (var name : cells) {
        var slot = slots.get(name);
        if (slot == null) {
          throw new AssertionError("cell '" + name + "' has no slot in '" + functionName() + "'");
        }
        mv.visitTypeInsn(NEW, PY_CELL);
        mv.visitInsn(DUP);
        if (parameters.contains(name)) {
          mv.visitVarInsn(ALOAD, slot);
          mv.visitMethodInsn(INVOKESPECIAL, PY_CELL, "<init>", "(" + O + ")V", false);
        } else {
          mv.visitMethodInsn(INVOKESPECIAL, PY_CELL, "<init>", "()V", false);
        }
        mv.visitVarInsn(ASTORE, slot);
      }
    }

    /// Stores the value on top of the stack.
    private void storeName(String name) {
      var comprehensionSlot = comprehensionSlot(name);
      if (comprehensionSlot != null) {
        if (comprehensionSlot.cellBacked()) {
          // the value stays on the stack
          mv.visitVarInsn(ALOAD, comprehensionSlot.slot());
          mv.visitInsn(SWAP);
          mv.visitMethodInsn(INVOKEVIRTUAL, PY_CELL, "set", "(" + O + ")V", false);
          return;
        }
        mv.visitVarInsn(ASTORE, comprehensionSlot.slot());
        return;
      }
      storeEnclosingName(name);
    }

    /// Stores the value on top of the stack into `name` (direct value of `PyCell`).
    private void storeEnclosingName(String name) {
      var slot = slots.get(name);
      if (slot != null) {
        if (cellNames.contains(name)) {
          // value already on top of the stack
          mv.visitVarInsn(ALOAD, slot);
          mv.visitInsn(SWAP);
          mv.visitMethodInsn(INVOKEVIRTUAL, PY_CELL, "set", "(" + O + ")V", false);
          return;
        }
        mv.visitVarInsn(ASTORE, slot);
        return;
      }
      if (function == null || globals.contains(name)) {
        mv.visitInvokeDynamicInsn("setGlobal", "(" + O + ")V", BSM_SET_GLOBAL, name);
        return;
      }
      throw new AssertionError("'" + name + "' is not a local of '" + function.name() + "'");
    }

    private String functionName() {
      return function == null ? "<module>" : function.name();
    }

    /// The representation of `name` in the visible comprehension frames.
    private ComprehensionSlot comprehensionSlot(String name) {
      for (var frame : comprehensionFrames) {
        var slot = frame.visible.get(name);
        if (slot != null) {
          return slot;
        }
      }
      return null;
    }


    private void storeTarget(Target target) {
      switch (target) {
        case Target.NameTarget n -> storeName(n.id());
        case Target.SubscriptTarget t -> storeSubscriptTarget(t);
        case Target.SequenceTarget t -> storeSequenceTarget(t);
        case Target.StarTarget t -> throw unsupported("star-unpacking outside a sequence target", t.line(), t.column());
      }
    }

    /// A chained assignment has already evaluated the RHS. Spill it while evaluating the target.
    private void storeSubscriptTarget(Target.SubscriptTarget target) {
      var value = allocate();
      mv.visitVarInsn(ASTORE, value);
      expr(target.value());
      expr(target.index());
      mv.visitVarInsn(ALOAD, value);
      intrinsic(ITEM, "$setItem$", TRINARY);
      mv.visitInsn(POP);
    }

    // ------------------------------------------------------------------ sequence unpacking

    /// A sequence target: the value on the stack is unpacked into JVM locals, one per immediate
    /// element, then the targets are assigned left to right from those locals. A nested sequence
    /// is unpacked only when its turn in that assignment is reached, never eagerly, and the
    /// values are never staged in an array or a collection.
    private void storeSequenceTarget(Target.SequenceTarget target) {
      var elements = target.elements();
      var starIndex = starIndex(elements);
      if (starIndex == -1) {
        storeFixedSequence(elements);
      } else {
        storeStarredSequence(elements, starIndex);
      }
    }

    /// The position of the starred element of a sequence target, or -1 if the sequence has none.
    private static int starIndex(List<Target> elements) {
      for (var i = 0; i < elements.size(); i++) {
        if (elements.get(i) instanceof Target.StarTarget) {
          return i;
        }
      }
      return -1;
    }

    /// Fixed-size unpacking, {@code a, (b, c) = value}: one UNPACK call site validates the size
    /// and selects the native sequence or the iterator, one UNPACK_GET call site per element
    /// extracts it into its own local, then UNPACK_POST_CHECK consumes one extra iterator step
    /// to detect too many values. Only then are the targets assigned, left to right.
    private void storeFixedSequence(List<Target> elements) {
      var expectedSize = elements.size();
      mv.visitInvokeDynamicInsn("UNPACK", UNARY, BSM_UNPACK, expectedSize);
      var sequence = allocate();
      mv.visitVarInsn(ASTORE, sequence);

      var slots = new int[expectedSize];
      for (var i = 0; i < expectedSize; i++) {
        mv.visitVarInsn(ALOAD, sequence);
        mv.visitInvokeDynamicInsn("UNPACK_GET", UNARY, BSM_UNPACK, i, expectedSize);
        slots[i] = allocate();
        mv.visitVarInsn(ASTORE, slots[i]);
      }
      mv.visitVarInsn(ALOAD, sequence);
      mv.visitInvokeDynamicInsn("UNPACK_POST_CHECK", "(" + O + ")V", BSM_UNPACK, expectedSize);

      for (var i = 0; i < expectedSize; i++) {
        mv.visitVarInsn(ALOAD, slots[i]);
        storeTarget(elements.get(i));
      }
    }

    /// Starred unpacking, {@code first, *middle, last = value}: the prefix values are extracted
    /// one by one, then UNPACK_STAR_REST builds the one fresh result list of the starred target,
    /// then the suffix values are extracted from the last one to the first, and only then are
    /// the targets assigned left to right, the starred one receiving the result list.
    private void storeStarredSequence(List<Target> elements, int starIndex) {
      var after = elements.size() - starIndex - 1;
      var minimum = starIndex + after;

      mv.visitInvokeDynamicInsn("UNPACK_STAR", UNARY, BSM_UNPACK, starIndex, after);
      var sequence = allocate();
      mv.visitVarInsn(ASTORE, sequence);

      var slots = new int[elements.size()];
      for (var i = 0; i < starIndex; i++) {
        mv.visitVarInsn(ALOAD, sequence);
        mv.visitInvokeDynamicInsn("UNPACK_STAR_GET", UNARY, BSM_UNPACK, i, minimum);
        slots[i] = allocate();
        mv.visitVarInsn(ASTORE, slots[i]);
      }

      mv.visitVarInsn(ALOAD, sequence);
      mv.visitInvokeDynamicInsn("UNPACK_STAR_REST", UNARY, BSM_UNPACK, starIndex, after);
      var rest = allocate();
      mv.visitVarInsn(ASTORE, rest);

      for (var i = after - 1; i >= 0; i--) {
        mv.visitVarInsn(ALOAD, sequence);
        mv.visitVarInsn(ALOAD, rest);
        mv.visitInvokeDynamicInsn("UNPACK_STAR_SUFFIX", BINARY, BSM_UNPACK, after, i);
        slots[starIndex + 1 + i] = allocate();
        mv.visitVarInsn(ASTORE, slots[starIndex + 1 + i]);
      }

      slots[starIndex] = rest;  // the remainder list is the value of the starred target
      for (var i = 0; i < elements.size(); i++) {
        mv.visitVarInsn(ALOAD, slots[i]);
        var element = elements.get(i);
        storeTarget(element instanceof Target.StarTarget star ? star.target() : element);
      }
    }

    // ------------------------------------------------------------------ statements

    void block(Block block) {
      for (var stmt : block.stmts()) {
        stmt(stmt);
      }
    }

    private void stmt(Stmt stmt) {
      switch (stmt) {
        case Stmt.ExprStmt s -> {
          line(s.line());
          expr(s.expr());
          mv.visitInsn(POP);
        }
        case Stmt.Assign s -> {
          line(s.line());
          assign(s);
        }
        case Stmt.AugAssign s -> {
          line(s.line());
          augAssign(s);
        }
        case Stmt.Del s -> {
          line(s.line());
          delete(s);
        }
        case Stmt.Return s -> {
          line(s.line());
          expr(s.value());
          // an abrupt return exits every enclosing finalizer, innermost first.
          // The value is saved and reloaded around the finalizer copies
          if (!finalizers.isEmpty()) {
            var result = allocate();
            mv.visitVarInsn(ASTORE, result);
            emitFinalizers(0);
            mv.visitVarInsn(ALOAD, result);
          }
          mv.visitInsn(ARETURN);
        }
        case Stmt.Yield s -> {
          line(s.line());
          expr(s.value());
          mv.visitMethodInsn(INVOKESTATIC, PY_GENERATOR, "yieldValue", "(" + O + ")" + O, false);
          mv.visitInsn(POP);
        }
        case Stmt.Break s -> {
          line(s.line());
          emitFinalizers(breakFinallyDepth);
          mv.visitJumpInsn(GOTO, breakTarget);
        }
        case Stmt.Continue s -> {
          line(s.line());
          emitFinalizers(continueFinallyDepth);
          mv.visitJumpInsn(GOTO, continueTarget);
        }
        case Stmt.If s -> {
          line(s.line());
          ifStmt(s);
        }
        case Stmt.While s -> {
          line(s.line());
          whileStmt(s);
        }
        case Stmt.For s -> {
          line(s.line());
          forStmt(s);
        }
        case Stmt.Collect s -> {
          line(s.line());
          collectStmt(s);
        }
        case Stmt.FunctionDef s -> {
          line(s.line());
          functionDef(s);
        }
        case Stmt.Import s -> {
          line(s.line());
          importStmt(s);
        }
        case Stmt.ImportFrom s -> {
          line(s.line());
          importFromStmt(s);
        }
        case Stmt.Global _ -> { }
        case Stmt.Assert s -> {
          line(s.line());
          assertStmt(s);
        }
        case Stmt.Raise s -> {
          line(s.line());
          expr(s.exception());
          mv.visitMethodInsn(INVOKESTATIC, RT, "toThrowable", "(Ljava/lang/Object;)Ljava/lang/Throwable;", false);
          mv.visitInsn(ATHROW);
        }
        case Stmt.Try s -> {
          line(s.line());
          tryStmt(s);
        }
        case Stmt.With s -> {
          line(s.line());
          withStmt(s);
        }
      }
    }

    /// Evaluate the test once; on failure, construct and throw AssertionError. The message
    /// expression is deliberately emitted only on the failure path.
    private void assertStmt(Stmt.Assert s) {
      var success = new Label();
      branch(s.test(), success, true);
      var message = allocate();
      if (s.message().isPresent()) {
        expr(s.message().get());
        intrinsic(STRING, "$str$", UNARY_STRING);
      } else {
        mv.visitLdcInsn("");
      }
      mv.visitVarInsn(ASTORE, message);
      var error = ERROR_PACKAGE + "PyAssertionError";
      mv.visitTypeInsn(NEW, error);
      mv.visitInsn(DUP);
      mv.visitVarInsn(ALOAD, message);
      mv.visitMethodInsn(INVOKESPECIAL, error, "<init>", "(Ljava/lang/String;)V", false);
      mv.visitInsn(ATHROW);
      mv.visitLabel(success);
    }

    /// `import a.b as alias`: each item imports a module through RT.importModule, using the
    /// runtime of the running execution, and stores it into the bound name (the alias, or
    /// the first segment of the dotted name)
    private void importStmt(Stmt.Import s) {
      for (var item : s.items()) {
        mv.visitLdcInsn(item.moduleName());
        var alias = item.alias();
        if (alias == null) {
          mv.visitInsn(ACONST_NULL);
        } else {
          mv.visitLdcInsn(alias);
        }
        mv.visitMethodInsn(INVOKESTATIC, RT, "importModule", "(Ljava/lang/String;Ljava/lang/String;)" + O, false);
        storeName(item.boundName());
      }
    }

    /// `from module import name`: each item imports a member through RT.importFrom.
    private void importFromStmt(Stmt.ImportFrom s) {
      for (var item : s.items()) {
        mv.visitLdcInsn(s.moduleName());
        mv.visitLdcInsn(item.name());
        mv.visitMethodInsn(INVOKESTATIC, RT, "importFrom", "(Ljava/lang/String;Ljava/lang/String;)" + O, false);
        storeName(item.boundName());
      }
    }

    // ------------------------------------------------------------------ try / except / finally

    /// A {@code try} statement. The typed handlers are JVM exception table entries catching
    /// the runtime class of the Python exception.
    /// A finally is has the finalizer emitted inline on the normal completion path and
    /// in a catch-all handler that preserves and rethrows the throwable.
    private void tryStmt(Stmt.Try s) {
      var tryStart = new Label();
      var tryEnd = new Label();    // end of the range protected by the typed handlers
      var normalEnd = new Label(); // end of the range protected by the catch-all of the finally

      var finallyBody = s.finallyBody().orElse(null);
      var openFinally = finallyBody == null ? null : new OpenRegion(tryStart, normalEnd);
      if (finallyBody != null) {
        finalizers.add(emitter -> emitter.block(finallyBody));
        openRegions.add(openFinally);
      }

      // protected body
      mv.visitLabel(tryStart);
      if (s.body().stmts().isEmpty()) {
        mv.visitInsn(NOP);  // an exception table range can never be empty
      }
      block(s.body());
      mv.visitLabel(tryEnd);

      var elseLabel = s.orElse().isPresent() ? new Label() : null;
      if (!s.handlers().isEmpty()) {
        // the typed entries are registered before any handler body is emitted: a
        // return/break/continue inside a handler body adds an excluded interval that lies
        // after tryEnd, and a segment built from it would be an illegal range
        var handlerLabels = new ArrayList<Label>();
        for (var handler : s.handlers()) {
          var handlerLabel = new Label();
          handlerLabels.add(handlerLabel);
          var names = handler.names();
          if (names.isEmpty()) {
            registerRanges(tryStart, tryEnd, openFinally, handlerLabel, exceptionInternalName("BaseException"));
          } else {
            for(var name : names) {
              var exceptionInternalName = exceptionInternalName(name);
              registerRanges(tryStart, tryEnd, openFinally, handlerLabel, exceptionInternalName);
            }
          }
        }
        // normal completion of the body skips the handler code
        mv.visitJumpInsn(GOTO, elseLabel != null ? elseLabel : normalEnd);
        for (var i = 0; i < s.handlers().size(); i++) {
          var handler = s.handlers().get(i);
          mv.visitLabel(handlerLabels.get(i));
          var exception = allocate();   // the exception received by the handler
          mv.visitVarInsn(ASTORE, exception);
          // the alias is bound to the exception received by the handler
          var alias = handler.alias();
          if (alias.isPresent()) {
            mv.visitVarInsn(ALOAD, exception);
            storeName(alias.get());
          }
          block(handler.body());
          mv.visitJumpInsn(GOTO, normalEnd);
        }
      }

      // the else block runs only when the body completes normally; exceptions raised by the
      // else are not caught by the handlers of this try, but stay protected by the finalizer
      // of this try and by the enclosing tries
      if (elseLabel != null) {
        mv.visitLabel(elseLabel);
        block(s.orElse().orElseThrow());
      }
      mv.visitLabel(normalEnd);

      if (finallyBody != null) {
        // the finalizer of this try is no longer active inside its own copies
        finalizers.removeLast();
        openRegions.removeLast();

        var afterFinally = new Label();
        var exceptionHandler = new Label();

        // normal completion: the finalizer runs inline
        block(finallyBody);
        mv.visitJumpInsn(GOTO, afterFinally);

        // exceptional completion: the finalizer runs, then the throwable is rethrown
        mv.visitLabel(exceptionHandler);
        var throwable = allocate();
        mv.visitVarInsn(ASTORE, throwable);
        block(finallyBody);
        mv.visitVarInsn(ALOAD, throwable);
        mv.visitInsn(ATHROW);

        mv.visitLabel(afterFinally);
        registerRanges(tryStart, normalEnd, openFinally, exceptionHandler, null);
      }
    }

    // ------------------------------------------------------------------ with

    /// A `with` statement: every item is lowered as a nested single-item `with`, so
    /// `with A() as a, B() as b: body` evaluates and enters A before evaluating and entering
    /// B, and exits B before A. If entering B fails, the exceptional exit of A receives that
    /// failure, like the nested form.
    private void withStmt(Stmt.With s) {
      emitWithItems(s.items(), 0, () -> block(s.body()));
    }

    private void emitWithItems(List<Stmt.WithItem> items, int index, Runnable body) {
      if (index == items.size()) {
        body.run();
        return;
      }
      emitWithItem(items.get(index), () -> emitWithItems(items, index + 1, body));
    }

    /// One context manager, lowered as an exception-table range and explicit normal/exceptional
    /// exit paths.
    private void emitWithItem(Stmt.WithItem item, Runnable body) {
      var resolved = allocate();

      line(item.line());
      expr(item.contextExpr());
      intrinsic(CONTEXT_MANAGER, "$resolve$", UNARY);
      mv.visitVarInsn(ASTORE, resolved);

      mv.visitVarInsn(ALOAD, resolved);
      intrinsic(CONTEXT_MANAGER, "$enter$", UNARY);

      var tryStart = new Label();
      var tryEnd = new Label();
      var handler = new Label();
      var withEnd = new Label();
      var openWith = new OpenRegion(tryStart, tryEnd);
      finalizers.add(emitter -> emitter.emitWithExitNormal(resolved));
      openRegions.add(openWith);

      // protected range: the optional `as` target and the suite
      mv.visitLabel(tryStart);
      var target = item.target().orElse(null);
      if (target == null) {
        mv.visitInsn(POP);  // the value of __enter__ is discarded
      } else {
        storeTarget(target);
      }
      body.run();
      mv.visitLabel(tryEnd);

      // the exit action of this manager is no longer active after its own protected range
      finalizers.removeLast();
      openRegions.removeLast();

      // normal completion: __exit__(None, None, None), its result is ignored
      emitWithExitNormal(resolved);
      mv.visitJumpInsn(GOTO, withEnd);

      // exceptional completion: __exit__(type, value, traceback) receives the exception of the
      // protected range; a truthy result suppresses it, otherwise it is rethrown unchanged
      mv.visitLabel(handler);
      var throwable = allocate();
      mv.visitVarInsn(ASTORE, throwable);
      mv.visitVarInsn(ALOAD, resolved);
      mv.visitVarInsn(ALOAD, throwable);
      intrinsic(CONTEXT_MANAGER, "$exceptionTriple$", BINARY);
      var triple = allocate();
      mv.visitVarInsn(ASTORE, triple);
      mv.visitVarInsn(ALOAD, resolved);
      loadTripleElement(triple, 0);
      loadTripleElement(triple, 1);
      loadTripleElement(triple, 2);
      intrinsic(CONTEXT_MANAGER, "$exit$", QUATERNARY);
      truthy();
      mv.visitJumpInsn(IFNE, withEnd);  // truthy __exit__: the exception is suppressed
      mv.visitVarInsn(ALOAD, throwable);
      mv.visitInsn(ATHROW);

      mv.visitLabel(withEnd);
      registerRanges(tryStart, tryEnd, openWith, handler, null);
    }

    /// The bytecode of the normal exit of the manager prepared in the local {@code prepared}:
    /// {@code __exit__(None, None, None)}, its result ignored. This is both the inline call of
    /// the normal completion path and the copy the finalizers mechanism emits at a
    /// return/break/continue.
    private void emitWithExitNormal(int prepared) {
      mv.visitVarInsn(ALOAD, prepared);
      pushNone(mv);
      pushNone(mv);
      pushNone(mv);
      intrinsic(CONTEXT_MANAGER, "$exit$", QUATERNARY);
      mv.visitInsn(POP);
    }

    /// Loads the element {@code index} of the Python exception triple held in local
    /// {@code triple}: a foreign tuple unpacked with the item intrinsic, which dispatches to
    /// `operator.getitem` for a foreign container.
    private void loadTripleElement(int triple, int index) {
      mv.visitVarInsn(ALOAD, triple);
      condy("Ljava/lang/Long;", BSM_CONST, (long) index);
      intrinsic(ITEM, "$getItem$", BINARY);
    }

    /// The copies of every exit action from {@code depth} (inclusive) to the innermost one, in
    /// innermost-to-outermost order; each copy is delimited by two labels excluded from the
    /// protected ranges of the region that owns the action. A NOP before each copy keeps the
    /// segments in front of the excluded intervals non-empty.
    private void emitFinalizers(int depth) {
      for (var i = finalizers.size() - 1; i >= depth; i--) {
        mv.visitInsn(NOP);
        var from = new Label();
        mv.visitLabel(from);
        finalizers.get(i).accept(this);
        var to = new Label();
        mv.visitLabel(to);
        openRegions.get(i).excluded.add(new Label[] { from, to });
      }
    }

    /// Registers one exception table entry per segment of `[start, end]` that is not
    /// inside one of the excluded intervals of the region; a null {@code internalName} is a
    /// catch-all entry. The excluded intervals are appended in emission order, so they are
    /// already sorted and disjoint.
    private void registerRanges(Label start, Label end, OpenRegion openRegion,
                                Label handler, String internalName) {
      var cursor = start;
      if (openRegion != null) {
        for (var interval : openRegion.excluded) {
          mv.visitTryCatchBlock(cursor, interval[0], handler, internalName);
          cursor = interval[1];
        }
      }
      mv.visitTryCatchBlock(cursor, end, handler, internalName);
    }

    /// Assigns a tuple display directly to its sequence target without creating a PyTuple.
    /// All RHS expressions are evaluated before any target is assigned.
    private void assignFused(Expr.TupleDisplay display, Target.SequenceTarget sequence) {
      var values = display.elements();
      var targets = sequence.elements();
      var size = targets.size();

      switch (size) {
        case 0 -> { }
        case 1 -> {
          expr(values.getFirst());
          storeTarget(targets.getFirst());
        }
        case 2 -> {
          expr(values.get(0));
          expr(values.get(1));
          mv.visitInsn(SWAP);
          storeTarget(targets.get(0));
          storeTarget(targets.get(1));
        }
        default -> {
          // Stage every RHS value before evaluating or storing any target.
          var slots = new int[size];
          for (var i = 0; i < size; i++) {
            expr(values.get(i));
            slots[i] = allocate();
            mv.visitVarInsn(ASTORE, slots[i]);
          }
          for (var i = 0; i < size; i++) {
            mv.visitVarInsn(ALOAD, slots[i]);
            storeTarget(targets.get(i));
          }
        }
      }
    }

    /// a = b = value: evaluate the value once, then assign left to right.
    private void assign(Stmt.Assign s) {
      var value = s.value();
      var targets = s.targets();
      int sequenceSize;
      if (targets.size() == 1
          && targets.getFirst() instanceof Target.SequenceTarget sequence
          && value instanceof Expr.TupleDisplay display
          && (sequenceSize = sequence.elements().size()) == display.elements().size()
          && sequenceSize <= MAX_TUPLE_UNPACK_OPTIMIZATION_SIZE
          && starIndex(sequence.elements()) == -1) {
        assignFused(display, sequence);
        return;
      }

      expr(value);
      for (var i = 0; i < targets.size(); i++) {
        if (i < targets.size() - 1) {
          mv.visitInsn(DUP);
        }
        storeTarget(targets.get(i));
      }
    }

    private void delete(Stmt.Del s) {
      for (var target : s.targets()) {
        expr(target.value());
        expr(target.index());
        intrinsic(ITEM, "$deleteItem$", BINARY);
        mv.visitInsn(POP);
      }
    }

    private void augAssign(Stmt.AugAssign s) {
      switch (s.target()) {
        case Target.NameTarget n -> {
          loadName(n.id());
          expr(s.value());
          intrinsic(ARITHMETIC, augmentedName(s.op()), BINARY);
          storeName(n.id());
        }
        case Target.SubscriptTarget t -> augAssignSubscript(t, s);
        case Target.SequenceTarget _, Target.StarTarget _ ->
            throw new AssertionError("augmented assign sequence target");
      }
    }

    /// Evaluate container and index once, then perform get, operation and set in Python order.
    private void augAssignSubscript(Target.SubscriptTarget target, Stmt.AugAssign statement) {
      var container = allocate();
      var index = allocate();
      var value = allocate();

      expr(target.value());
      mv.visitVarInsn(ASTORE, container);
      expr(target.index());
      mv.visitVarInsn(ASTORE, index);

      mv.visitVarInsn(ALOAD, container);
      mv.visitVarInsn(ALOAD, index);
      intrinsic(ITEM, "$getItem$", BINARY);
      expr(statement.value());
      intrinsic(ARITHMETIC, augmentedName(statement.op()), BINARY);
      mv.visitVarInsn(ASTORE, value);

      mv.visitVarInsn(ALOAD, container);
      mv.visitVarInsn(ALOAD, index);
      mv.visitVarInsn(ALOAD, value);
      intrinsic(ITEM, "$setItem$", TRINARY);
      mv.visitInsn(POP);
    }

    private void ifStmt(Stmt.If s) {
      var orElse = new Label();
      branch(s.test(), orElse, false);
      block(s.body());
      if (s.orElse().stmts().isEmpty()) {
        mv.visitLabel(orElse);
        return;
      }
      var end = new Label();
      mv.visitJumpInsn(GOTO, end);
      mv.visitLabel(orElse);
      block(s.orElse());
      mv.visitLabel(end);
    }

    /// break skips the else clause; else belongs to the enclosing context.
    private void whileStmt(Stmt.While s) {
      var top = new Label();
      var orElse = new Label();
      var end = new Label();
      var savedBreak = breakTarget;
      var savedContinue = continueTarget;
      var savedBreakDepth = breakFinallyDepth;
      var savedContinueDepth = continueFinallyDepth;

      mv.visitLabel(top);
      branch(s.test(), orElse, false);
      breakTarget = end;
      continueTarget = top;
      breakFinallyDepth = finalizers.size();
      continueFinallyDepth = finalizers.size();
      block(s.body());
      breakTarget = savedBreak;
      continueTarget = savedContinue;
      breakFinallyDepth = savedBreakDepth;
      continueFinallyDepth = savedContinueDepth;
      mv.visitJumpInsn(GOTO, top);

      mv.visitLabel(orElse);
      block(s.orElse());
      mv.visitLabel(end);
    }

    private void forStmt(Stmt.For s) {
      var iterator = allocate();
      expr(s.iter());
      intrinsic(ITERATION, "$iterator$", UNARY);
      mv.visitVarInsn(ASTORE, iterator);

      var top = new Label();
      var exhausted = new Label();
      var end = new Label();
      var savedBreak = breakTarget;
      var savedContinue = continueTarget;
      var savedBreakDepth = breakFinallyDepth;
      var savedContinueDepth = continueFinallyDepth;

      mv.visitLabel(top);
      mv.visitVarInsn(ALOAD, iterator);
      intrinsic(ITERATION, "$next$", UNARY);  // Java null when exhausted
      mv.visitInsn(DUP);
      mv.visitJumpInsn(IFNULL, exhausted);
      storeTarget(s.target());
      breakTarget = end;
      continueTarget = top;
      breakFinallyDepth = finalizers.size();
      continueFinallyDepth = finalizers.size();
      block(s.body());
      breakTarget = savedBreak;
      continueTarget = savedContinue;
      breakFinallyDepth = savedBreakDepth;
      continueFinallyDepth = savedContinueDepth;
      mv.visitJumpInsn(GOTO, top);

      mv.visitLabel(exhausted);
      mv.visitInsn(POP);  // the null
      block(s.orElse());
      mv.visitLabel(end);
    }

    private void comprehension(Expr.Comprehension comprehension) {
      line(comprehension.line());
      var accumulator = allocate();
      switch (comprehension.kind()) {
        case LIST -> mv.visitMethodInsn(INVOKESTATIC, LIST, "newList", "()L" + PY_LIST + ";", false);
        case SET -> mv.visitMethodInsn(INVOKESTATIC, SET, "newSet", "()L" + PY_SET + ";", false);
        case DICT -> mv.visitMethodInsn(INVOKESTATIC, DICT, "newDict", "()L" + PY_DICT + ";", false);
      }
      mv.visitVarInsn(ASTORE, accumulator);

      // every distinct target name of every clause gets one JVM local for the whole
      // comprehension; the PyCell of a captured target is created here, once per comprehension
      // evaluation, before any loop is emitted, so a closure created by an inner clause always
      // observes the same cell and not a new one per iteration of an enclosing clause
      var scope = context.comprehensionScope(comprehension);
      var frame = new ComprehensionFrame();
      for (var name : scope.targetNames()) {
        var slot = allocate();
        var cellBacked = scope.cellNames().contains(name);
        if (cellBacked) {
          newPyCell(slot);
        }
        frame.allocated.put(name, new ComprehensionSlot(slot, cellBacked));
      }
      comprehensionFrames.push(frame);
      try {
        comprehensionClause(comprehension, 0, accumulator, frame, scope);
      } finally {
        comprehensionFrames.pop();
      }
      mv.visitVarInsn(ALOAD, accumulator);
    }

    private void comprehensionClause(Expr.Comprehension comprehension, int clauseIndex, int accumulator,
                                     ComprehensionFrame frame, ScopeAnalyzer.ComprehensionScope scope) {
      if (clauseIndex == comprehension.clauses().size()) {
        collectComprehensionElement(comprehension, accumulator);
        return;
      }

      var clause = comprehension.clauses().get(clauseIndex);
      // The iterable is emitted before this clause's target names are activated. For later
      // clauses, the targets of the earlier clauses are already visible.
      expr(clause.iterable());
      intrinsic(ITERATION, "$iterator$", UNARY);
      var iterator = allocate();
      mv.visitVarInsn(ASTORE, iterator);

      var activated = activateComprehensionTargets(scope.newlyVisibleNamesByClause().get(clauseIndex), frame);
      try {
        var top = new Label();
        var exhausted = new Label();
        var next = new Label();
        mv.visitLabel(top);
        mv.visitVarInsn(ALOAD, iterator);
        intrinsic(ITERATION, "$next$", UNARY);
        mv.visitInsn(DUP);
        mv.visitJumpInsn(IFNULL, exhausted);
        storeTarget(clause.target());

        for (var filter : clause.filters()) {
          branch(filter, next, false);
        }
        comprehensionClause(comprehension, clauseIndex + 1, accumulator, frame, scope);
        mv.visitLabel(next);
        mv.visitJumpInsn(GOTO, top);
        mv.visitLabel(exhausted);
        mv.visitInsn(POP);
      } finally {
        // only the names activated by this clause are removed, a target repeated by a later
        // clause stays visible after that clause is left
        for (var name : activated) {
          frame.visible.remove(name);
        }
      }
    }

    /// Creates an empty PyCell and stores it into the JVM local {@code slot}.
    private void newPyCell(int slot) {
      mv.visitTypeInsn(NEW, PY_CELL);
      mv.visitInsn(DUP);
      mv.visitMethodInsn(INVOKESPECIAL, PY_CELL, "<init>", "()V", false);
      mv.visitVarInsn(ASTORE, slot);
    }

    /// Maps the names the analysis reports as first introduced by a clause from `allocated`
    /// into `visible` and returns them; the analysis guarantees that they are not visible yet.
    private static List<String> activateComprehensionTargets(Set<String> newlyVisibleNames, ComprehensionFrame frame) {
      var activated = new ArrayList<String>();
      for (var name : newlyVisibleNames) {
        var slot = frame.allocated.get(name);
        if (slot == null) {
          throw new AssertionError("comprehension target '" + name + "' was not allocated");
        }
        frame.visible.put(name, slot);
        activated.add(name);
      }
      return activated;
    }

    private void collectComprehensionElement(Expr.Comprehension comprehension, int accumulator) {
      mv.visitVarInsn(ALOAD, accumulator);
      switch (comprehension.kind()) {
        case LIST -> {
          mv.visitTypeInsn(CHECKCAST, PY_LIST);
          expr(comprehension.element());
          mv.visitMethodInsn(INVOKESTATIC, LIST, "$append$", "(L" + PY_LIST + ";" + O + ")V", false);
        }
        case SET -> {
          mv.visitTypeInsn(CHECKCAST, PY_SET);
          expr(comprehension.element());
          mv.visitMethodInsn(INVOKEVIRTUAL, PY_SET, "add", "(" + O + ")Z", false);
          mv.visitInsn(POP);
        }
        case DICT -> {
          mv.visitTypeInsn(CHECKCAST, PY_DICT);
          expr(comprehension.key().orElseThrow());
          expr(comprehension.element());
          mv.visitMethodInsn(INVOKEVIRTUAL, PY_DICT, "put", "(" + O + O + ")" + O, false);
          mv.visitInsn(POP);
        }
      }
    }

    /// Adds one element to the accumulator of the enclosing block expression, with the same
    /// runtime calls the displays use; the accumulator stays on the operand stack while the
    /// element is evaluated, and for a dictionary the key is evaluated before the value.
    private void collectStmt(Stmt.Collect s) {
      loadName(s.accumulator());
      switch (s.kind()) {
        case LIST -> {
          mv.visitTypeInsn(CHECKCAST, PY_LIST);
          expr(s.value());
          mv.visitMethodInsn(INVOKESTATIC, LIST, "$append$", "(L" + PY_LIST + ";" + O + ")V", false);
        }
        case SET -> {
          mv.visitTypeInsn(CHECKCAST, PY_SET);
          expr(s.value());
          mv.visitMethodInsn(INVOKEVIRTUAL, PY_SET, "add", "(" + O + ")Z", false);
          mv.visitInsn(POP);
        }
        case DICT -> {
          mv.visitTypeInsn(CHECKCAST, PY_DICT);
          expr(s.key().orElseThrow());
          expr(s.value());
          mv.visitMethodInsn(INVOKEVIRTUAL, PY_DICT, "put", "(" + O + O + ")" + O, false);
          mv.visitInsn(POP);
        }
      }
    }

    private void functionDef(Stmt.FunctionDef def) {
      functionValue(def);
      storeName(def.name());
    }

    /// Captured values are pushed in `freeVariables` order, the order `insertArguments` binds them.
    /// A function defined at module level captures nothing from the module globals, but a
    /// lambda created inside a module-level comprehension captures the cells of the targets.
    private void functionValue(Stmt.FunctionDef def) {
      // capture values
      var captures = captureNames(def, context.resolveScope(def).analysis());
      for (var capture : captures) {
        loadCapture(capture);
      }
      // default values
      var defaultCount = 0;
      for (var parameter : def.parameters()) {
        var defaultExpr = parameter.defaultExpr();
        if (defaultExpr.isPresent()) {
          expr(defaultExpr.get());
          defaultCount++;
        }
      }
      var argumentCount = captures.size() + defaultCount;
      mv.visitInvokeDynamicInsn(def.name(), "(" + O.repeat(argumentCount) + ")" + O,
          BSM_DEF, dictionary.register(def));
    }

    // ------------------------------------------------------------------ conditions

    /// Evaluate e as a condition and jump when its truthiness equals jumpIf.
    private void branch(Expr e, Label target, boolean jumpIf) {
      switch (e) {
        case Expr.Not n -> branch(n.operand(), target, !jumpIf);
        case Expr.And a -> {
          if (!jumpIf) {
            branch(a.left(), target, false);
            branch(a.right(), target, false);
          } else {
            var skip = new Label();
            branch(a.left(), skip, false);
            branch(a.right(), target, true);
            mv.visitLabel(skip);
          }
        }
        case Expr.Or o -> {
          if (jumpIf) {
            branch(o.left(), target, true);
            branch(o.right(), target, true);
          } else {
            var skip = new Label();
            branch(o.left(), skip, true);
            branch(o.right(), target, false);
            mv.visitLabel(skip);
          }
        }
        case Expr.Compare c -> compareBranch(c, target, jumpIf);
        default -> {
          expr(e);
          truthy();
          mv.visitJumpInsn(jumpIf ? IFNE : IFEQ, target);
        }
      }
    }

    /// Leaves the primitive boolean returned by the comparison intrinsic on the stack.
    private void compareOp(Expr.CompareOperator op) {
      switch (op) {
        case EQ -> intrinsic(COMPARISON, "$eq$", BINARY_BOOL);
        case NE -> intrinsic(COMPARISON, "$ne$", BINARY_BOOL);
        case LT -> intrinsic(COMPARISON, "$lt$", BINARY_BOOL);
        case LE -> intrinsic(COMPARISON, "$le$", BINARY_BOOL);
        case GT -> intrinsic(COMPARISON, "$gt$", BINARY_BOOL);
        case GE -> intrinsic(COMPARISON, "$ge$", BINARY_BOOL);
        case IN -> intrinsic(CONTAINMENT, "$in$", BINARY_BOOL);
        case NOT_IN -> {
          intrinsic(CONTAINMENT, "$in$", BINARY_BOOL);
          mv.visitInsn(ICONST_1);
          mv.visitInsn(IXOR);
        }
        case IS -> intrinsic(COMPARISON, "$is$", BINARY_BOOL);
        case IS_NOT -> {
          intrinsic(COMPARISON, "$is$", BINARY_BOOL);
          mv.visitInsn(ICONST_1);
          mv.visitInsn(IXOR);
        }
      }
    }

    private void compareBranch(Expr.Compare c, Label target, boolean jumpIf) {
      var ops = c.ops();
      if (ops.size() == 1) {
        expr(c.first());
        expr(c.rest().getFirst());
        compareOp(ops.getFirst());
        mv.visitJumpInsn(jumpIf ? IFNE : IFEQ, target);
        return;
      }
      var current = allocate();
      expr(c.first());
      mv.visitVarInsn(ASTORE, current);
      var skip = new Label();
      var onFalse = jumpIf ? skip : target;
      for (var i = 0; i < ops.size(); i++) {
        var last = i == ops.size() - 1;
        mv.visitVarInsn(ALOAD, current);
        expr(c.rest().get(i));
        if (!last) {
          mv.visitInsn(DUP);
          mv.visitVarInsn(ASTORE, current);
        }
        compareOp(ops.get(i));
        if (!last) {
          mv.visitJumpInsn(IFEQ, onFalse);
        } else {
          mv.visitJumpInsn(jumpIf ? IFNE : IFEQ, target);
        }
      }
      if (jumpIf) {
        mv.visitLabel(skip);
      }
    }

    private void compareValue(Expr.Compare c) {
      if (c.ops().size() == 1) {
        expr(c.first());
        expr(c.rest().getFirst());
        compareOp(c.ops().getFirst());
        boxBoolean();
        return;
      }
      var onFalse = new Label();
      var end = new Label();
      compareBranch(c, onFalse, false);
      pushBoolean(true);
      mv.visitJumpInsn(GOTO, end);
      mv.visitLabel(onFalse);
      pushBoolean(false);
      mv.visitLabel(end);
    }

    /// and/or return one of their operands.
    private void shortCircuit(Expr left, Expr right, int jumpOpcode) {
      var end = new Label();
      expr(left);
      mv.visitInsn(DUP);
      truthy();
      mv.visitJumpInsn(jumpOpcode, end);
      mv.visitInsn(POP);
      expr(right);
      mv.visitLabel(end);
    }

    // ------------------------------------------------------------------ expressions

    /// Every expression leaves exactly one Object on the stack.
    private void expr(Expr e) {
      switch (e) {
        case Expr.Name n -> loadName(n.id());
        case Expr.Literal l -> literal(l.value());
        case Expr.NoneLiteral _ -> pushNone(mv);
        case Expr.EllipsisLiteral _ ->
            mv.visitFieldInsn(GETSTATIC, PY_ELLIPSIS, "INSTANCE", "L" + PY_ELLIPSIS + ";");
        case Expr.BinOp b -> {
          expr(b.left());
          expr(b.right());
          intrinsic(ARITHMETIC, binaryName(b.op()), BINARY);
        }
        case Expr.UnaryOp u -> {
          expr(u.operand());
          intrinsic(ARITHMETIC, unaryName(u.op()), UNARY);
        }
        case Expr.Not n -> {
          expr(n.operand());
          intrinsic(TRUTHINESS, "$not$", UNARY_BOOL);
          boxBoolean();
        }
        case Expr.And a -> shortCircuit(a.left(), a.right(), IFEQ);
        case Expr.Or o -> shortCircuit(o.left(), o.right(), IFNE);
        case Expr.NamedAssignment a -> {
          expr(a.value());
          mv.visitInsn(DUP);
          storeEnclosingName(a.name());
        }
        case Expr.Lambda l -> functionValue(l.function());
        case Expr.Yield y -> {
          expr(y.value());
          mv.visitMethodInsn(INVOKESTATIC, PY_GENERATOR, "yieldValue", "(" + O + ")" + O, false);
        }
        case Expr.Compare c -> compareValue(c);
        case Expr.Conditional c -> {
          var orElse = new Label();
          var end = new Label();
          branch(c.test(), orElse, false);
          expr(c.then());
          mv.visitJumpInsn(GOTO, end);
          mv.visitLabel(orElse);
          expr(c.orElse());
          mv.visitLabel(end);
        }
        case Expr.Call c -> {
          expr(c.func());
          var bsmArgs = pushArguments(c.args(), c.line(), c.column());
          var callName = c.func() instanceof Expr.Name name ? name.id() : "call";
          mv.visitInvokeDynamicInsn(callName, callDescriptor(c.args()), BSM_CALL, bsmArgs);
        }
        case Expr.MethodCall m -> {
          expr(m.receiver());
          var bsmArgs = pushArguments(m.args(), m.line(), m.column());
          mv.visitInvokeDynamicInsn(m.name(), callDescriptor(m.args()), BSM_METHOD_CALL, bsmArgs);
        }
        case Expr.Attribute a -> {
          expr(a.receiver());
          mv.visitInvokeDynamicInsn("getAttribute", "(" + O + ")" + O, BSM_GET_ATTRIBUTE, a.name());
        }
        case Expr.Subscript s -> {
          expr(s.value());
          expr(s.index());
          intrinsic(ITEM, "$getItem$", BINARY);
        }
        case Expr.Slice s -> {
          expr(s.lower());                           // omitted parts are NoneLiteral
          expr(s.upper());
          expr(s.step());
          mv.visitMethodInsn(INVOKESTATIC, PY_SLICE, "of", "(" + O + O + O + ")L" + PY_SLICE + ';', false);
        }
        case Expr.ListDisplay d -> listDisplay(d);
        case Expr.TupleDisplay d -> tupleDisplay(d);
        case Expr.SetDisplay d -> setDisplay(d);
        case Expr.DictDisplay d -> dictDisplay(d);
        case Expr.JoinedString j -> concat(j.parts(), j.line(), j.column());
        case Expr.Comprehension c -> comprehension(c);
        case Expr.GeneratorExpr g -> generatorExpr(g);
      }
    }

    private void generatorExpr(Expr.GeneratorExpr generatorExpr) {
      line(generatorExpr.line());
      expr(generatorExpr.iterable());
      intrinsic(ITERATION, "$iterator$", UNARY);  // the iterator is acquired eagerly
      var iterator = allocate();
      mv.visitVarInsn(ASTORE, iterator);
      functionValue(generatorExpr.function());
      mv.visitVarInsn(ALOAD, iterator);
      mv.visitInvokeDynamicInsn("call", "(" + O + O + ")" + O, BSM_CALL, 1);
    }

    /// Pushes positional then keyword values and returns the bootstrap static arguments
    /// (positionalCount, keywordNames...). `leading` is 1 for the callee / the receiver.
    private Object[] pushArguments(Expr.CallArguments args, int line, int column) {
      var positional = args.positional();
      var keywords = args.keywords();
      if (positional.size() + keywords.size() > MAX_CALL_ARGUMENTS) {
        throw semanticError("call with more than " + MAX_CALL_ARGUMENTS + " arguments", line, column);
      }
      for (var arg : positional) {
        expr(arg);
      }
      for (var keyword : keywords) {
        expr(keyword.value());
      }
      var bsmArgs = new Object[1 + keywords.size()];
      bsmArgs[0] = positional.size();
      for (var i = 0; i < keywords.size(); i++) {
        bsmArgs[i + 1] = keywords.get(i).name();
      }
      return bsmArgs;
    }

    private static String callDescriptor(Expr.CallArguments args) {
      return "(" + O.repeat(1 + args.positional().size() + args.keywords().size()) + ")" + O;
    }

    /// Create a fresh dictionary, then insert its entries from left to right.
    private void dictDisplay(Expr.DictDisplay display) {
      mv.visitMethodInsn(INVOKESTATIC, DICT, "newDict", "()L" + PY_DICT + ";", false);
      for (var entry : display.entries()) {
        mv.visitInsn(DUP);
        expr(entry.key());
        expr(entry.value());
        mv.visitMethodInsn(INVOKEVIRTUAL, PY_DICT, "put", "(" + O + O + ")" + O, false);
        mv.visitInsn(POP);
      }
    }

    /// Create a fresh list, then insert its items from left to right, letting $append$ select
    /// the backing-array representation of the list from the values.
    private void listDisplay(Expr.ListDisplay display) {
      mv.visitMethodInsn(INVOKESTATIC, LIST, "newList", "()L" + PY_LIST + ";", false);
      for (var element : display.elements()) {
        mv.visitInsn(DUP);
        expr(element);
        mv.visitMethodInsn(INVOKESTATIC, LIST, "$append$", "(L" + PY_LIST + ";" + O + ")V", false);
      }
    }

    /// Create a set, then insert its elements from left to right.
    private void setDisplay(Expr.SetDisplay display) {
      mv.visitMethodInsn(INVOKESTATIC, SET, "newSet", "()L" + PY_SET + ";", false);
      for (var element : display.elements()) {
        mv.visitInsn(DUP);
        expr(element);
        mv.visitMethodInsn(INVOKEVIRTUAL, PY_SET, "add", "(" + O + ")Z", false);
        mv.visitInsn(POP);
      }
    }

    /// Create a tuple, using specialized representations for small tuples.
    private void tupleDisplay(Expr.TupleDisplay display) {
      var elements = display.elements();
      var size = elements.size();
      switch (size) {
        case 0 -> mv.visitMethodInsn(INVOKESTATIC, TUPLE, "empty",
            "()L" + PY_TUPLE + ";", false);
        case 1, 2, 3, 4 -> {
          var owner = PY_TUPLE + "$PyTuple" + size;
          mv.visitTypeInsn(NEW, owner);
          mv.visitInsn(DUP);
          for (var element : elements) {
            expr(element);
          }
          mv.visitMethodInsn(INVOKESPECIAL, owner, "<init>",
              "(" + O.repeat(size) + ")V", false);
        }
        default -> {
          // PyTupleN: create an array and let fromArray() make a defensive copy.
          mv.visitLdcInsn(size);
          mv.visitTypeInsn(ANEWARRAY, "java/lang/Object");
          for (var i = 0; i < size; i++) {
            mv.visitInsn(DUP);
            mv.visitLdcInsn(i);
            expr(elements.get(i));
            mv.visitInsn(AASTORE);
          }
          mv.visitMethodInsn(INVOKESTATIC, TUPLE, "fromArray",
              "([Ljava/lang/Object;)L" + PY_TUPLE + ";", false);
        }
      }
    }

    // --  f-strings

    /// A StringConcatFactory recipe and the String constants referenced by its
    /// constant tags, in the order the tags occur in the recipe.
    private record Recipe(String recipe, List<String> constants) {
      /// The tags of a StringConcatFactory recipe: one stands for a dynamic String argument,
      /// the other for a String constant passed as a bootstrap argument.
      private static final char RECIPE_ARGUMENT = '\u0001';
      private static final char RECIPE_CONSTANT = '\u0002';

      Recipe {
        Objects.requireNonNull(recipe);
        constants = List.copyOf(constants);
      }

      /// Builds the concatenation recipe of a sequence of parts: the text of the [Expr.FStringPart.Text] parts and
      /// of the debug prefixes becomes literal recipe text, every [Expr.FStringPart.Field] contributes an argument
      /// tag. A literal occurrence of a recipe tag in the text is represented by a constant tag
      /// whose value is returned in the recipe constants.
      ///
      /// Shared by the front-end validation and the bytecode generation, so both agree on the
      /// same recipe.
      static Recipe concatRecipe(List<Expr.FStringPart> parts) {
        var sb = new StringBuilder();
        var constants = new ArrayList<String>();
        for (var part : parts) {
          switch (part) {
            case Expr.FStringPart.Text(var text) -> appendRecipeText(sb, constants, text);
            case Expr.FStringPart.Field(var _, var _, var _, var _, var debugPrefix, var _, var _) -> {
              if (debugPrefix != null) {
                appendRecipeText(sb, constants, debugPrefix);
              }
              sb.append(Recipe.RECIPE_ARGUMENT);
            }
          }
        }
        return new Recipe(sb.toString(), constants);
      }

      private static void appendRecipeText(StringBuilder sb, List<String> constants, String text) {
        for (var i = 0; i < text.length(); i++) {
          var c = text.charAt(i);
          if (c == Recipe.RECIPE_ARGUMENT || c == Recipe.RECIPE_CONSTANT) {
            sb.append(Recipe.RECIPE_CONSTANT);
            constants.add(String.valueOf(c));
          } else {
            sb.append(c);
          }
        }
      }
    }

    /// Emits one concatenation call site for a sequence of parts with at least one
    /// replacement field; the parts are evaluated from left to right.
    private void concat(List<Expr.FStringPart> parts, int line, int column) {
      var recipe = Recipe.concatRecipe(parts);
      var argumentCount = 0;
      for (var part : parts) {
        switch (part) {
          case Expr.FStringPart.Field field -> {
            emitField(field);
            argumentCount++;
          }
          case Expr.FStringPart.Text _ -> { }  // the text is in the recipe
        }
      }
      if (argumentCount > MAX_CONCAT_DYNAMIC_ARGUMENTS) {
        throw new SemanticErrorException(
            "f-string has more than " + MAX_CONCAT_DYNAMIC_ARGUMENTS + " replacement fields",
            line, column);
      }
      mv.visitInvokeDynamicInsn("makeConcatWithConstants",
          "(" + "Ljava/lang/String;".repeat(argumentCount) + ")Ljava/lang/String;",
          BSM_STRING_CONCAT, bootstrapArguments(recipe));
    }

    /// Emits one replacement field: the expression, then the optional conversion, then the
    /// optional format specification, leaving one Java String on the stack.
    private void emitField(Expr.FStringPart.Field field) {
      expr(field.expression());
      switch (field.conversion()) {
        case NONE -> {
          if (!field.hasFormatSpec()) {
            intrinsic(STRING, "$str$", UNARY_STRING);  // the default conversion of a field
          }
        }
        case STR -> intrinsic(STRING, "$str$", UNARY_STRING);
        case REPR -> intrinsic(STRING, "$repr$", UNARY_STRING);
        case ASCII -> mv.visitMethodInsn(INVOKESTATIC, STRING, "ascii", UNARY_STRING, false);
      }
      if (field.hasFormatSpec()) {
        formatSpec(field.formatSpec(), field.line(), field.column());
        mv.visitMethodInsn(INVOKESTATIC, FORMATTING, "formatValue",
            "(" + O + "Ljava/lang/String;)Ljava/lang/String;", false);
      }
    }

    /// A format specification is a String: a constant when it has no replacement field,
    /// otherwise its own concatenation call site.
    private void formatSpec(List<Expr.FStringPart> parts, int line, int column) {
      if (!hasField(parts)) {
        var sb = new StringBuilder();
        for (var part : parts) {
          if (part instanceof Expr.FStringPart.Text(String text)) {
            sb.append(text);
          }
        }
        pushString(sb.toString());
        return;
      }
      concat(parts, line, column);
    }

    private static boolean hasField(List<Expr.FStringPart> parts) {
      for (var part : parts) {
        if (part instanceof Expr.FStringPart.Field) {
          return true;
        }
      }
      return false;
    }

    private static Object[] bootstrapArguments(Recipe recipe) {
      var constants = recipe.constants();
      var arguments = new Object[1 + constants.size()];
      arguments[0] = recipe.recipe();
      for (var i = 0; i < constants.size(); i++) {
        arguments[i + 1] = constants.get(i);
      }
      return arguments;
    }

    private void literal(Object value) {
      switch (value) {
        case Long l -> condy("Ljava/lang/Long;", BSM_CONST, l);
        case Double d -> condy("Ljava/lang/Double;", BSM_CONST, d);
        case String s -> pushString(s);
        case Boolean b -> pushBoolean(b);
        case BigInteger b -> condy("Ljava/math/BigInteger;", BSM_BIG_INT, b.toString());
        default -> throw new AssertionError("not a canonical literal: " + value);
      }
    }

    private void condy(String descriptor, Handle bootstrap, Object argument) {
      mv.visitLdcInsn(new ConstantDynamic("literal", descriptor, bootstrap, argument));
    }

    /// Supplementary characters are fine in a constant; long constants must be split.
    private void pushString(String s) {
      if (utf8Length(s) <= 65535) {
        mv.visitLdcInsn(s);
        return;
      }
      for (var start = 0; start < s.length(); start += LDC_CHUNK) {
        mv.visitLdcInsn(s.substring(start, Math.min(s.length(), start + LDC_CHUNK)));
        if (start > 0) {
          mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "concat",
              "(Ljava/lang/String;)Ljava/lang/String;", false);
        }
      }
    }
  }
}