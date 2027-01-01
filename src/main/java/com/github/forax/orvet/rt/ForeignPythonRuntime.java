package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyBaseException;
import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyUnconvertibleError;

import java.io.IOException;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import jep.Interpreter;
import jep.JepConfig;
import jep.JepException;
import jep.MainInterpreter;
import jep.PyConfig;
import jep.PythonException;
import jep.SharedInterpreter;
import jep.python.PyObject;
import jep.python.PyCallable;
import jep.SubInterpreter;

/// Owner of one CPython sub-interpreter, accessed through JEP.
///
/// The process-wide CPython and JEP configuration (the distribution resolution, the native
/// libraries and the interpreter parameters) is done once by the static initializer. Each
/// [ForeignPythonRuntimeContext] creates its own runtime, lazily on the first import that
/// requires CPython; the runtime creates one [SubInterpreter] and becomes unusable when the
/// execution scope ends. The Java thread that creates the runtime is its _owner thread_:
/// every operation involving a foreign Python object must be executed from that thread,
/// otherwise a [PyRuntimeError] is raised immediately. There is no executor, no thread
/// switching and no automatic thread attachment.
///
/// The runtime also owns the lifetime of the foreign Python references: every [PyObject]
/// handed to a [PyForeignObject] is tracked with a weak reference, and the references
/// whose wrapper has become unreachable are closed during owner-thread operations.
/// All the remaining references are closed when the runtime is closed, so no foreign
/// object can outlive the interpreter that owns it.
///
/// The cleanup of the unreachable references is _deferred_ on the fast paths.
final class ForeignPythonRuntime {
  private static final Object[] EMPTY_ARGS = new Object[0];

  // ---------------------------------------------------------------------------------------------
  // process-wide initialization: CPython distribution and JEP native library resolution

  /// CPython distribution coordinates (python-build-standalone);
  /// the libjep native library must be built against the exact same CPython version.
  private static final String PYTHON_VERSION = "3.14.10";
  private static final String PYTHON_RELEASE = "20261110";
  private static final String PYTHON_BASE_URL =
      "https://github.com/astral-sh/python-build-standalone/releases/download";
  private static final String JEP_VERSION = "4.4.0";

  /// System property: directory of a pre-installed CPython distribution (with a shared libpython).
  private static final String PROPERTY_PYTHON_HOME = "orvet.python.home";
  /// System property: path of the libjep native library to use.
  private static final String PROPERTY_JEP_LIBRARY = "orvet.jep.library.path";
  /// System property: extra entries appended to sys.path, separated by the path separator.
  private static final String PROPERTY_PYTHON_PATH = "orvet.python.path";

  private static final String OS = os();
  private static final String ARCH = arch();
  private static final String PLATFORM = OS + "-" + ARCH;

  /// The parent directory of the JEP Python package (its `import jep` support files),
  /// resolved once by the static initializer and added to the import paths of every runtime.
  private static final Path JEP_PYTHON_PACKAGE;

  static {
    try {
      // 1. Resolve the CPython distribution for this OS/architecture (extract/download if needed).
      var pythonHome = resolvePythonHome();
      // 2. Locate the CPython shared library, the JEP native library and the JEP Python package.
      var libPython = locateLibPython(pythonHome);
      var libJep = resolveJepLibrary();
      var jepPythonPackage = resolveJepPythonPackage();

      // 3. Load the CPython shared library.
      //    Loading libpython first satisfies the dynamic dependency of libjep without
      //    requiring LD_LIBRARY_PATH to be configured by the launcher.
      System.load(libPython.toAbsolutePath().toString());

      // 4. Configure the JEP native library and CPython's home and standard library
      //    locations. Both settings are process-wide and can only be applied before the
      //    first interpreter initialization; a configuration that does not match the one
      //    already applied in this JVM fails instead of being silently ignored.
      MainInterpreter.setJepLibraryPath(libJep.toAbsolutePath().toString());
      MainInterpreter.setInitParams(PyConfig.python().setHome(pythonHome.toAbsolutePath().toString()));

      JEP_PYTHON_PACKAGE = jepPythonPackage;
    } catch (IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private static String os() {
    var name = System.getProperty("os.name").toLowerCase();
    if (name.contains("linux")) {
      return "linux";
    }
    if (name.contains("mac") || name.contains("darwin")) {
      return "macos";
    }
    if (name.contains("windows")) {
      return "windows";
    }
    throw new PyRuntimeError("unsupported operating system '" + System.getProperty("os.name") + "'");
  }

  private static String arch() {
    return switch (System.getProperty("os.arch")) {
      case "amd64", "x86_64" -> "x86_64";
      case "aarch64" -> "aarch64";
      default -> throw new PyRuntimeError("unsupported architecture '" + System.getProperty("os.arch") + "'");
    };
  }

  private static Path cacheRoot() {
    var property = System.getProperty("orvet.cache.dir");
    if (property != null && !property.isEmpty()) {
      return Path.of(property);
    }
    return Path.of(System.getProperty("user.home"), ".cache", "orvet4j");
  }

  // ---------------------------------------------------------------------------------------------
  // instance state

  private static final class WrapperReference extends WeakReference<PyForeignObject> {
    private final PyObject object;

    WrapperReference(PyForeignObject referent, ReferenceQueue<? super PyForeignObject> queue, PyObject object) {
      super(referent, queue);
      this.object = object;
    }
  }

  /// The callables the runtime uses: Python builtins retrieved from the interpreter globals
  /// and helpers installed by the [PRELUDE], resolved lazily on first use and cached per
  /// runtime so no callable of one sub-interpreter is ever reused by another.
  enum CallableKind {
    IMPORT("__import__"),
    IMPORT_FROM("_orvet_import_module_from"),
    LIST("list"),
    DICT("dict"),
    TUPLE("tuple"),
    RANGE("range"),
    SLICE("slice"),
    BOOL("bool"),
    LEN("len"),
    HASH("hash"),
    STR("str"),
    REPR("repr"),
    FORMAT("format"),
    INT("int"),
    FLOAT("float"),
    TYPE("type"),
    ITER("iter"),
    GETATTR("getattr"),
    NEXT("_orvet_next"),
    OPEN("open"),
    LOOKUP_SPECIAL("_orvet_lookup_special"),
    EXIT_WITH_EXCEPTION("_orvet_exit_with_exception"),
    CALLBACK_ARGUMENTS("_orvet_callback_arguments"),
    CALLBACK_WRAPPER("_OrvetCallback"),
    RAISE_EXCEPTION("_orvet_raise_exception");

    private final String name;

    CallableKind(String name) {
      this.name = name;
    }
  }

  /// The functions of Python's `operator` module that implement the foreign operations,
  /// resolved lazily on first use and cached per runtime; the `operator` module itself is
  /// imported through the interpreter's own import machinery on the first operator use.
  enum OpKind {
    ADD("add"),
    SUB("sub"),
    MUL("mul"),
    TRUE_DIV("truediv"),
    FLOOR_DIV("floordiv"),
    MOD("mod"),
    POW("pow"),
    LSHIFT("lshift"),
    RSHIFT("rshift"),
    AND("and_"),
    OR("or_"),
    XOR("xor"),

    NEG("neg"),
    POS("pos"),
    INVERT("invert"),

    IADD("iadd"),
    ISUB("isub"),
    IMUL("imul"),
    IDIV("itruediv"),
    IFLOOR_DIV("ifloordiv"),
    IMOD("imod"),
    IPOW("ipow"),
    ILSHIFT("ilshift"),
    IRSHIFT("irshift"),
    IAND("iand"),
    IOR("ior"),
    IXOR("ixor"),

    EQ("eq"),
    NE("ne"),
    LT("lt"),
    LE("le"),
    GT("gt"),
    GE("ge"),

    IS("is_"),
    CONTAINS("contains"),
    GETITEM("getitem"),
    SETITEM("setitem"),
    DELITEM("delitem");

    private final String name;

    OpKind(String name) {
      this.name = name;
    }
  }

  private static SharedInterpreter sharedInterpreter;
  private static Path sharedScriptDirectory;

  private final Thread ownerThread;
  private final Interpreter interpreter;

  /// Lazy per-runtime caches of the callables the runtime needs: Python builtins and prelude
  /// helpers, and the functions of Python's `operator` module. A `ForeignPythonRuntime` is
  /// thread-confined, so no synchronization is needed; a callable or operator function is
  /// retrieved once per runtime, on first use, and is never shared between sub-interpreters.
  private final EnumMap<CallableKind, PyCallable> callables;
  private final EnumMap<OpKind, PyCallable> operators ;
  private PyObject operatorModule;
  private PyObject pyEllipsis;

  // Overridden module
  private PyForeignObject mathModule;
  private PyForeignObject sysModule;

  /// A native replacement for the foreign `sys.exit` callable: raising a Python SystemExit
  /// from the embedded interpreter makes the embedding terminate the whole JVM, so the
  /// attribute is resolved to a builtin function raising a [com.github.forax.orvet.rt.error.PySystemExit].
  private static final PyFunction SYS_EXIT_FUNCTION = new PyFunction(
      PyFunction.Code.builtin("exit", List.of(), PyFunction.VARARGS, 0, 0, 0, null),
      new Object[0], new Object[0]);

  /// Deferred reference management: the weak references whose [PyForeignObject] wrapper has
  /// become unreachable are drained (and their Python reference closed) during owner-thread
  /// operations. The entry holds the JEP object strongly, so it stays closeable until drained.
  private final ReferenceQueue<PyForeignObject> referenceQueue;
  private final Set<WrapperReference> references;

  // Precompute those callable
  private final PyCallable invoke, invoke0, invoke1, invoke2, invokeBool, invokeBool1, invokeBool2;

  private ForeignPythonRuntime(Interpreter interpreter) {
    this.interpreter = interpreter;
    this.ownerThread = Thread.currentThread();
    this.callables = new EnumMap<>(CallableKind.class);
    this.operators = new EnumMap<>(OpKind.class);
    this.referenceQueue = new ReferenceQueue<>();
    this.references = Collections.newSetFromMap(new IdentityHashMap<>());

    this.invoke = resolve(interpreter, "_orvet_invoke");
    this.invoke0 = resolve(interpreter, "_orvet_invoke0");
    this.invoke1 = resolve(interpreter, "_orvet_invoke1");
    this.invoke2 = resolve(interpreter, "_orvet_invoke2");
    this.invokeBool = resolve(interpreter, "_orvet_invoke_bool");
    this.invokeBool1 = resolve(interpreter, "_orvet_invoke_bool1");
    this.invokeBool2 = resolve(interpreter, "_orvet_invoke_bool2");
    super();
  }

  static final String PRELUDE = """
      _ORVET_STOP = object()

      def _orvet_next(iterator):
          return next(iterator, _ORVET_STOP)

      def _orvet_import_module_from(module_name, name):
          return __import__(module_name, fromlist=(name,))

      class _OrvetEnvelope:
          __slots__ = ('value',)
          def __init__(self, value):
              self.value = value

      def _orvet_invoke(callable, /, *args, **kwargs):
          result = callable(*args, **kwargs)
          t = type(result)
          if t is bool:
              return result
          if t is int:
              return result
          if t is float:
              return result
          if isinstance(result, str):
              return result
          if result is None:
              return None
          if result is Ellipsis:
              return ('...',)
          if result is _ORVET_STOP:
              return ('x',)
          return _OrvetEnvelope(result)

      def _orvet_invoke0(callable, /):
          result = callable()
          t = type(result)
          if t is bool:
              return result
          if t is int:
              return result
          if t is float:
              return result
          if isinstance(result, str):
              return result
          if result is None:
              return None
          if result is Ellipsis:
              return ('...',)
          if result is _ORVET_STOP:
              return ('x',)
          return _OrvetEnvelope(result)

      def _orvet_invoke1(callable, /, arg):
          result = callable(arg)
          t = type(result)
          if t is bool:
              return result
          if t is int:
              return result
          if t is float:
              return result
          if isinstance(result, str):
              return result
          if result is None:
              return None
          if result is Ellipsis:
              return ('...',)
          if result is _ORVET_STOP:
              return ('x',)
          return _OrvetEnvelope(result)

      def _orvet_invoke2(callable, /, arg1, arg2):
          result = callable(arg1, arg2)
          t = type(result)
          if t is bool:
              return result
          if t is int:
              return result
          if t is float:
              return result
          if isinstance(result, str):
              return result
          if result is None:
              return None
          if result is Ellipsis:
              return ('...',)
          if result is _ORVET_STOP:
              return ('x',)
          return _OrvetEnvelope(result)

      def _orvet_invoke_bool(callable, /, *args):
          return bool(callable(*args))

      def _orvet_invoke_bool1(callable, /, arg):
          return bool(callable(arg))

      def _orvet_invoke_bool2(callable, /, arg1, arg2):
          return bool(callable(arg1, arg2))

      def _orvet_find_in_mro(cls, name):
          # read the type dictionaries directly: a metaclass must not take part
          for klass in type.__dict__['__mro__'].__get__(cls):
              namespace = type.__dict__['__dict__'].__get__(klass)
              if name in namespace:
                  return namespace[name]
          return None

      def _orvet_lookup_special(obj, name):
          # equivalent of CPython's _PyObject_LookupSpecial
          value = _orvet_find_in_mro(type(obj), name)
          if value is None:
              return None
          getter = _orvet_find_in_mro(type(value), '__get__')
          if getter is None:
              return value
          return getter(value, obj, type(obj))

      def _orvet_exit_with_exception(original, exit, type_name, detail):
          if original is not None:
              exc = original
          else:
              # rebuilt from what the Java side preserves (class name and message)
              import builtins as _orvet_builtins
              cls = getattr(_orvet_builtins, type_name, None)
              if not isinstance(cls, type) or not issubclass(cls, BaseException):
                  cls = RuntimeError
              exc = cls(detail)

          tb = exc.__traceback__
          try:
              raise exc
          except BaseException:
              # `exc` is the active exception (sys.exception())
              # and copy back the traceback so the current fonction frame is not visible
              exc.__traceback__ = tb
              try:
                  return bool(exit(type(exc), exc, tb))
              except BaseException as escaped:
                  if escaped is exc:
                      # re-raised: let Java rethrow its own, unmodified throwable
                      return False
                  raise

      def _orvet_box(value):
          # boxes a value crossing the callback boundary, with the same classification
          # as the _orvet_invoke dispatchers
          t = type(value)
          if t is bool:
              return value
          if t is int:
              return value
          if t is float:
              return value
          if isinstance(value, str):
              return value
          if value is None:
              return None
          if value is Ellipsis:
              return ('...',)
          return _OrvetEnvelope(value)

      class _OrvetCallback:
          __slots__ = ('_function',)
          # the callable CPython that wraps a PyFunction
          def __init__(self, function):
              self._function = function
              
          def __call__(self, *args, **kwargs):
              return self._function.__call__(args, kwargs)

      def _orvet_callback_arguments(args, kwargs):
          # the arguments of a callback, boxed and ready to be processed.
          args_boxed = []
          for value in args:
              args_boxed.append(_orvet_box(value))
          kwargs_keys = []
          kwargs_values = []
          for name, value in kwargs.items():
              kwargs_keys.append(name)
              kwargs_values.append(_orvet_box(value))
          return args_boxed, kwargs_keys, kwargs_values

      def _orvet_raise_exception(type_name, detail):
          # raises the built-in exception `type_name` with `detail`
          import builtins as _orvet_builtins
          cls = getattr(_orvet_builtins, type_name, None)
          if not isinstance(cls, type) or not issubclass(cls, BaseException):
              cls = RuntimeError
          raise cls(detail)
      """;

  /// Creates a runtime with its own sub-interpreter; the creating thread becomes the owner
  /// thread. The process-wide configuration was already done by the static initializer,
  /// so creating a runtime only starts one interpreter.
  /// Every callable (and every operator function) is resolved lazily, on its first use, and cached per runtime.
  public static ForeignPythonRuntime create(Path scriptDirectory, boolean shared) {
    // 1. Compute the Python import paths: the JEP Python package, the directory of the
    //    script, if any, and the entries of the user-provided `orvet.python.path`.
    var includePaths = new ArrayList<String>();
    includePaths.add(JEP_PYTHON_PACKAGE.toString());
    if (scriptDirectory != null) {
      includePaths.add(scriptDirectory.toAbsolutePath().toString());
    }
    var userPaths = System.getProperty(PROPERTY_PYTHON_PATH);
    if (userPaths != null && !userPaths.isEmpty()) {
      for (var entry : userPaths.split(java.io.File.pathSeparator)) {
        if (!entry.isEmpty()) {
          includePaths.add(entry);
        }
      }
    }

    // 2. Create the JEP sub-interpreter on the current thread.
    try {
      var config = new JepConfig().addIncludePaths(includePaths.toArray(String[]::new));
      Interpreter interpreter;
      if (shared) {
        synchronized (ForeignPythonRuntime.class) {
          interpreter = sharedInterpreter;
          if (interpreter == null) {
            SharedInterpreter.setConfig(config);
            ForeignPythonRuntime.sharedScriptDirectory = scriptDirectory;
            interpreter = sharedInterpreter = new SharedInterpreter();
          } else {
            var sharedScriptDirectory = ForeignPythonRuntime.sharedScriptDirectory;
            if (sharedScriptDirectory != null && !sharedScriptDirectory.equals(scriptDirectory)) {
              throw new IllegalArgumentException("Cannot create a shared interpreter with a different script directory");
            }
          }
        }
      } else {
        interpreter = new SubInterpreter(config);
      }

      // 3. Install the conversion prelude
      interpreter.exec(PRELUDE);

      return new ForeignPythonRuntime(interpreter);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }


  // ---------------------------------------------------------------------------------------------
  // initialization helpers (only called from the static initializer)

  /// The CPython distribution directory: either the user-provided one or a versioned
  /// cache directory extracted (and downloaded if necessary) from python-build-standalone.
  private static Path resolvePythonHome() throws IOException {
    var property = System.getProperty(PROPERTY_PYTHON_HOME);
    if (property != null && !property.isEmpty()) {
      var home = Path.of(property);
      if (!Files.isDirectory(home)) {
        throw new PyRuntimeError("orvet.python.home '" + property + "' is not a directory");
      }
      return home;
    }
    var cache = cacheRoot().resolve("cpython").resolve(PYTHON_VERSION + "+" + PYTHON_RELEASE);
    return extractPythonDistribution(cache);
  }

  private static String distributionArchive() {
    return "cpython-" + PYTHON_VERSION + "+" + PYTHON_RELEASE + "-" + platformTag() + "-install_only.tar.gz";
  }

  /// The python-build-standalone platform tag for this OS/architecture.
  private static String platformTag() {
    return switch (PLATFORM) {
      case "linux-x86_64" -> "x86_64-unknown-linux-gnu";
      case "linux-aarch64" -> "aarch64-unknown-linux-gnu";
      case "macos-x86_64" -> "x86_64-apple-darwin";
      case "macos-aarch64" -> "aarch64-apple-darwin";
      default -> throw new PyRuntimeError("no CPython distribution available for '" + PLATFORM + "'");
    };
  }

  /// Extracts the distribution into `cache` (downloading it first if it is not cached),
  /// using a lock file so that concurrent extractions cannot interfere.
  private static Path extractPythonDistribution(Path cache) throws IOException {
    var home = cache.resolve("python");
    if (Files.exists(home.resolve("bin")) && Files.exists(home.resolve("lib"))) {
      return home;  // already extracted
    }
    Files.createDirectories(cache);
    var lockPath = cache.resolve("download.lock");
    try (var channel = FileChannel.open(lockPath,
        StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
      try (var _ = channel.lock()) {
        if (Files.exists(home.resolve("bin")) && Files.exists(home.resolve("lib"))) {
          return home;  // extracted by a concurrent process holding the lock before us
        }
        var archive = cache.resolve(distributionArchive());
        if (!Files.exists(archive)) {
          download(distributionUrl(), archive);
        }
        extractTarGz(archive, cache);
      }
    }
    if (!Files.exists(home.resolve("bin"))) {
      throw new PyRuntimeError("the extracted CPython distribution is incomplete: " + home);
    }
    return home;
  }

  private static String distributionUrl() {
    return PYTHON_BASE_URL + "/" + PYTHON_RELEASE + "/" + distributionArchive();
  }

  private static void download(String url, Path destination) throws IOException {
    var uri = URI.create(url);
    try (var stream = uri.toURL().openStream();
         var output = Files.newOutputStream(destination, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
      stream.transferTo(output);
    } catch (IOException e) {
      Files.deleteIfExists(destination);
      throw new PyRuntimeError("failed to download the CPython distribution from " + url
          + "; alternatively set the system property '" + PROPERTY_PYTHON_HOME + "'", e);
    }
  }

  private static void extractTarGz(Path archive, Path destination) throws IOException {
    var process = new ProcessBuilder("tar", "-xzf", archive.toString(), "-C", destination.toString())
        .redirectErrorStream(true)
        .start();
    try {
      var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      if (process.waitFor() != 0) {
        throw new PyRuntimeError("failed to extract " + archive + ": " + output);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new PyRuntimeError("interrupted while extracting " + archive, e);
    }
  }

  /// Locates the shared CPython library; a distribution without one cannot be used by JEP.
  private static Path locateLibPython(Path pythonHome) {
    var libDir = pythonHome.resolve("lib");
    var candidates = List.of(
        libDir.resolve("libpython" + majorMinor() + "t.so.1.0"),
        libDir.resolve("libpython" + majorMinor() + ".so.1.0"),
        libDir.resolve("libpython" + majorMinor() + ".dylib"),
        libDir.resolve("python" + majorMinor() + ".dll"));
    for (var candidate : candidates) {
      if (Files.exists(candidate)) {
        return candidate;
      }
    }
    throw new PyRuntimeError("the CPython distribution at '" + pythonHome
        + "' does not contain a shared libpython library, it can not be used to run Python code");
  }

  private static String majorMinor() {
    var parts = PYTHON_VERSION.split("\\.");
    return parts[0] + "." + parts[1];
  }

  /// The JEP native library: either the user-provided one or the one shipped in the jar,
  /// extracted into a versioned cache directory.
  private static Path resolveJepLibrary() throws IOException {
    var property = System.getProperty(PROPERTY_JEP_LIBRARY);
    if (property != null && !property.isEmpty()) {
      var library = Path.of(property);
      if (!Files.exists(library)) {
        throw new PyRuntimeError("orvet.jep.library.path '" + property + "' does not exist");
      }
      return library;
    }
    var resource = "/native/" + PLATFORM + "/" + jepLibraryName();
    var cache = cacheRoot().resolve("jep").resolve(JEP_VERSION).resolve(PLATFORM);
    return extractResource(resource, cache.resolve(jepLibraryName()));
  }

  private static String jepLibraryName() {
    return OS.equals("macos") ? "libjep.dylib" : "libjep.so";
  }

  /// The JEP Python package (its `import jep` support files), extracted into a `jep`
  /// package directory; returns the parent directory to add to the Python import paths.
  private static Path resolveJepPythonPackage() throws IOException {
    var parent = cacheRoot().resolve("jep").resolve(JEP_VERSION).resolve(PLATFORM).resolve("pylib");
    var packageDir = parent.resolve("jep");
    if (!Files.exists(packageDir.resolve("__init__.py"))) {
      Files.createDirectories(packageDir);
      for (var name : List.of("__init__.py", "console.py", "java_import_hook.py", "jdbc.py",
          "redirect_streams.py", "shared_modules_hook.py", "version.py")) {
        extractResource("/native/jep-python/" + name, packageDir.resolve(name));
      }
    }
    return parent;
  }

  private static Path extractResource(String resource, Path destination) throws IOException {
    if (Files.exists(destination)) {
      return destination;
    }
    try (var input = ForeignPythonRuntime.class.getResourceAsStream(resource)) {
      if (input == null) {
        throw new UnimplementedFeatureError("the resource '" + resource + "' is missing from the application jar; "
            + "set the system property '" + PROPERTY_JEP_LIBRARY + "' to point to a libjep native library built for " + PLATFORM);
      }
      Files.createDirectories(destination.getParent());
      Files.copy(input, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    return destination;
  }

  // ---------------------------------------------------------------------------------------------
  // thread ownership

  /// Verifies that the current thread owns the interpreter; foreign objects can only be
  /// accessed from the thread that created the runtime.
  void checkOwnerThread() {
    if (Thread.currentThread() != ownerThread) {
      throw new PyRuntimeError("CPython can only be accessed from its owner thread");
    }
  }


  // ---------------------------------------------------------------------------------------------
  // operations, each one verifies the ownership before touching the interpreter

  /// Imports a module through CPython's import machinery and wraps it in a [PyForeignObject].
  public PyForeignObject importModule(String moduleName) {
    checkOwnerThread();
    drainReferences();
    Objects.requireNonNull(moduleName);

    if (moduleName.equals("math") && mathModule != null) {
      return mathModule;
    }
    if (moduleName.equals("sys") && sysModule != null) {
      return sysModule;
    }

    final PyObject module;
    try {
      module = callable(CallableKind.IMPORT).callAs(PyObject.class, moduleName);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }

    var foreign = wrap(module);
    if (moduleName.equals("math")) {
      mathModule = foreign;
    }
    if (moduleName.equals("sys")) {
      sysModule = foreign;
    }
    return foreign;
  }

  /// Imports the module of a `from moduleName import importedName` statement through CPython's
  /// import machinery and wraps it in a [PyForeignObject]; the caller retrieves the imported
  /// member with [getAttribute].
  ///
  /// The module is imported with a one-element from-list containing `importedName`, so CPython
  /// itself imports `moduleName.importedName` as a submodule when the member is not already an
  /// attribute of the package: `from package import submodule` loads the submodule exactly like
  /// CPython does.
  public PyForeignObject importFrom(String moduleName, String importedName) {
    checkOwnerThread();
    drainReferences();
    Objects.requireNonNull(moduleName);
    Objects.requireNonNull(importedName);

    // math and sys are overridden with native wrappers
    if (moduleName.equals("math") || moduleName.equals("sys")) {
      return importModule(moduleName);
    }

    PyObject module;
    try {
      module = callable(CallableKind.IMPORT_FROM).callAs(PyObject.class, moduleName, importedName);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
    return wrap(module);
  }

  // ---------------------------------------------------------------------------------------------
  // lazy callable and operator resolution

  /// The callable `key`, retrieved from the interpreter globals on its first use and cached
  /// per runtime; a callable is never shared between sub-interpreters.
  PyCallable callable(CallableKind key) {
    checkOwnerThread();
    return callables.computeIfAbsent(key, k -> resolve(interpreter, k.name));
  }

  private static PyCallable resolve(Interpreter interpreter, String name) {
    try {
      var resolved = interpreter.getValue(name, PyCallable.class);
      if (resolved == null) {
        throw new PyRuntimeError("the callable '" + name + "' is not defined in the interpreter");
      }
      return resolved;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Python's `Ellipsis` object, retrieved on first use and cached per runtime.
  private PyObject pyEllipsis() {
    checkOwnerThread();
    if (pyEllipsis == null) {
      try {
        pyEllipsis = interpreter.getValue("Ellipsis", PyObject.class);
      } catch (JepException e) {
        throw ForeignSupport.translate(e);
      }
    }
    return pyEllipsis;
  }

  /// The Python `operator` module, imported through the interpreter's own import machinery
  /// on the first operator use and cached per runtime (never shared between sub-interpreters).
  private PyObject operatorModule() {
    checkOwnerThread();
    var operatorModule = this.operatorModule;
    if (operatorModule != null) {
      return operatorModule;
    }
    try {
      var module = callable(CallableKind.IMPORT).callAs(PyObject.class, "operator");
      this.operatorModule = module;
      return module;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// The operator function `key`, retrieved from the `operator` module on its first use and
  /// cached per runtime; a function is never shared between sub-interpreters.
  PyCallable operator(OpKind key) {
    checkOwnerThread();
    return operators.computeIfAbsent(key, k -> {
      try {
        return operatorModule().getAttr(k.name, PyCallable.class);
      } catch (JepException e) {
        throw ForeignSupport.translate(e);
      }
    });
  }

  /// Invokes an already-resolved callable with Orvet values and returns the result.
  ///
  /// All the arguments of one invocation share the same identity memo, so the same Orvet
  /// container (or foreign object) appearing at several argument positions — positional or
  /// keyword — reaches Python as one and the same object. The memo is local to this
  /// invocation: independent invocations use independent memos. CPython performs the actual
  /// argument binding and validation.
  Object invoke(PyCallable callable, Object... arguments) {
    checkOwnerThread();
    drainReferences();
    var memo = new IdentityHashMap<>();
    var pyArguments = new Object[arguments.length];
    for (var i = 0; i < arguments.length; i++) {
      pyArguments[i] = toPython(this, arguments[i], memo);
    }
    return dispatch(this, callable, pyArguments);
  }

  /// Specialized zero-argument path with no argument and returns the result.
  Object invoke0(PyCallable callable) {
    checkOwnerThread();
    // no drain references, they will be released later
    return dispatch(this, callable);
  }

  /// Specialized one-argument path with no argument and returns the result.
  Object invoke1(PyCallable callable, Object argument) {
    checkOwnerThread();
    if (isPrimitiveArgument(argument)) {
      // no drain references, they will be released later
      return dispatch(this, callable, argument);
    }
    return invoke(callable, argument);
  }

  /// Specialized two-argument path with no argument and returns the result.
  Object invoke2(PyCallable callable, Object argument1, Object argument2) {
    checkOwnerThread();
    if (isPrimitiveArgument(argument1) && isPrimitiveArgument(argument2)) {
      // no drain references, they will be released later
      return dispatch(this, callable, argument1, argument2);
    }
    return invoke(callable, argument1, argument2);
  }

  /// The argument types eligible for the primitive fast path of the specialized
  /// invocations since [#toPython] maps them to their Python equivalent without any conversion work.
  ///
  /// The whitelist is deliberately small and closed: every other value, including
  /// Boolean and PyNone, keeps the generic conversion behavior.
  private static boolean isPrimitiveArgument(Object argument) {
    return argument instanceof Long
        || argument instanceof BigInteger
        || argument instanceof Double
        || argument instanceof String;
  }

  private static Object dispatch(ForeignPythonRuntime runtime, PyCallable callable) {
    try {
      var result = runtime.invoke0.callAs(Object.class, callable);
      return fromPythonValue(runtime, result);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static Object dispatch(ForeignPythonRuntime runtime, PyCallable callable, Object pyArgument) {
    try {
      var result = runtime.invoke1.callAs(Object.class, callable, pyArgument);
      return fromPythonValue(runtime, result);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static Object dispatch(ForeignPythonRuntime runtime, PyCallable callable, Object pyArgument1, Object pyArgument2) {
    try {
      var result = runtime.invoke2.callAs(Object.class, callable, pyArgument1, pyArgument2);
      return fromPythonValue(runtime, result);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static boolean dispatchBool(ForeignPythonRuntime runtime, PyCallable callable, Object pyArgument) {
    try {
      return runtime.invokeBool1.callAs(Boolean.class, callable, pyArgument);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static boolean dispatchBool(ForeignPythonRuntime runtime, PyCallable callable, Object pyArgument1, Object pyArgument2) {
    try {
      return runtime.invokeBool2.callAs(Boolean.class, callable, pyArgument1, pyArgument2);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static Object dispatch(ForeignPythonRuntime runtime, PyCallable callable, Object[] pyArguments) {
    try {
      var positional = new Object[pyArguments.length + 1];
      positional[0] = callable;
      System.arraycopy(pyArguments, 0, positional, 1, pyArguments.length);
      var result = runtime.invoke.callAs(Object.class, positional);
      return fromPythonValue(runtime, result);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static Object dispatch(ForeignPythonRuntime runtime, PyCallable callable,
                                 Object[] pyArguments, LinkedHashMap<String, Object> pyKwargs) {
    try {
      var positional = new Object[pyArguments.length + 1];
      positional[0] = callable;
      System.arraycopy(pyArguments, 0, positional, 1, pyArguments.length);
      var result = runtime.invoke.callAs(Object.class, positional, pyKwargs);
      return fromPythonValue(runtime, result);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Invokes an already-resolved callable with Orvet values and returns the truthiness of
  /// its result as a Java boolean.
  boolean invokeBool(PyCallable callable, Object... arguments) {
    checkOwnerThread();
    drainReferences();
    try {
      var memo = new IdentityHashMap<>();
      var pyArguments = new Object[arguments.length + 1];
      pyArguments[0] = callable;
      for (var i = 0; i < arguments.length; i++) {
        pyArguments[i + 1] = toPython(this, arguments[i], memo);
      }
      return invokeBool.callAs(Boolean.class, pyArguments);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Specialized one-argument path of invoke, returns the truthiness of
  /// its result as a Java boolean.
  boolean invokeBool1(PyCallable callable, Object argument) {
    checkOwnerThread();
    if (isPrimitiveArgument(argument)) {
      // no drain references, they will be released later
      return dispatchBool(this, callable, argument);
    }
    return invokeBool(callable, argument);
  }

  /// Specialized two-argument path of invoke, returns the truthiness of
  /// its result as a Java boolean.
  boolean invokeBool2(PyCallable callable, Object argument1, Object argument2) {
    checkOwnerThread();
    if (isPrimitiveArgument(argument1) && isPrimitiveArgument(argument2)) {
      // no drain references, they will be released later
      return dispatchBool(this, callable, argument1, argument2);
    }
    return invokeBool(callable, argument1, argument2);
  }

  /// Python attribute lookup on a foreign object, performed by the `getattr` builtin.
  public Object getAttribute(PyForeignObject receiver, String name) {
    Objects.requireNonNull(name);
    checkOwnerThread();

    // Selected math attributes are native Orvet values; do not cross the Jep boundary.
    if (receiver == mathModule) {
      var attribute = MathSupport.attribute(name);
      if (attribute != null) {
        return attribute;
      }
    }

    // `sys.exit` is a native shim: a foreign sys.exit raises SystemExit inside the embedded
    // interpreter, and the embedding terminates the whole JVM instead of propagating it.
    if (receiver == sysModule && name.equals("exit")) {
      return SYS_EXIT_FUNCTION;
    }

    drainReferences();
    return invoke(callable(CallableKind.GETATTR), receiver, name);
  }


  // -- context-manager protocol

  /// Resolves the special methods `__enter__` and `__exit__` on the type of a foreign manager
  public ResolvedContextManager resolveContextManager(PyForeignObject manager) {
    checkOwnerThread();
    drainReferences();
    var enter = lookupSpecial(manager, "__enter__");
    var exit = lookupSpecial(manager, "__exit__");
    if (enter == null || exit == null) {
      throw new PyTypeError("'" + typeName(manager) + "' object does not support the context manager protocol");
    }
    return new ResolvedContextManager(manager, enter, exit);
  }

  /// The type-level lookup of a special method on a foreign manager, performed by the prelude
  /// helper `_orvet_lookup_special` (search on the type with descriptor binding); `null` when
  /// the type defines no such special method.
  private PyCallable lookupSpecial(PyForeignObject manager, String name) {
    try {
      return callable(CallableKind.LOOKUP_SPECIAL).callAs(PyCallable.class, manager.pyObject(), name);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// The exceptional exit of the foreign context manager.
  boolean exitWithException(PyCallable exit, Throwable throwable) {
    checkOwnerThread();
    drainReferences();
    var original = originalPythonException(throwable);
    String typeName;
    String detail;
    if (original == null) {
      typeName = pythonExceptionTypeName(throwable);
      detail = throwable.getMessage();
    } else {
      typeName = null;
      detail = null;
    }
    try {
      return callable(CallableKind.EXIT_WITH_EXCEPTION)
          .callAs(Boolean.class, original, exit, typeName, detail);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Find the original CPython exception if it exists.
  private static PyObject originalPythonException(Throwable throwable) {
    for (var cause = throwable; cause != null; cause = cause.getCause()) {
      if (cause instanceof PythonException pythonException) {
        return pythonException.getPythonException();
      }
    }
    return null;
  }

  /// The Python name of the exception type of `throwable`: the runtime exception classes are
  /// named `Py` + the Python name, so a `PyTypeError` is a Python `TypeError`; every other
  /// Java exception is reported as a Python `RuntimeError`.
  private static String pythonExceptionTypeName(Throwable throwable) {
    return switch (throwable) {
      case PyBaseException _ -> throwable.getClass().getSimpleName().substring(2);
      default -> "RuntimeError";
    };
  }

  /// Invokes a foreign callable with Orvet values and returns the exposed result.
  /// CPython performs the actual argument binding and validation.
  public Object call(PyCallable callable, Object[] args, PyDict<?,?> kwargs) {
    Objects.requireNonNull(args);
    Objects.requireNonNull(kwargs);
    checkOwnerThread();
    if (kwargs.entryCount() == 0) {
      var length = args.length;
      if (length == 0) {
        // no drain references, they will be released later
        return dispatch(this, callable);
      }
      Object arg;
      if (length == 1 && isPrimitiveArgument(arg = args[0])) {
        // no drain references, they will be released later
        return dispatch(this, callable, arg);
      }
    }
    return callWithArguments(callable, args, kwargs);
  }

  private Object callWithArguments(PyCallable callable, Object[] args, PyDict<?,?> kwargs) {
    drainReferences();
    try {
      var memo = new IdentityHashMap<>();
      var pyArgs = new Object[args.length];
      for (var i = 0; i < args.length; i++) {
        pyArgs[i] = toPython(this, args[i], memo);
      }
      if (kwargs.entryCount() == 0) {
        return dispatch(this, callable, pyArgs);
      }
      return callWithKeywordMap(callable, pyArgs, kwargs, memo);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private Object callWithKeywordMap(PyCallable callable, Object[] pyArgs, PyDict<?,?> kwargs,
                                    IdentityHashMap<Object, Object> memo) {
    var keywordMap = new LinkedHashMap<String, Object>();
    for (var i = 0; i < kwargs.entryCount(); i++) {
      if (!kwargs.isLive(i)) {
        continue;
      }
      var key = kwargs.keyAt(i);
      if (!(key instanceof String name)) {
        throw new PyTypeError("keyword argument names must be strings, got '" +
            kwargs.keyAt(i) + "'");
      }
      keywordMap.put(name, toPython(this, kwargs.valueAt(i), memo));
    }
    return dispatch(this, callable, pyArgs, keywordMap);
  }

  /// Raises inside the interpreter the Python exception matching an Orvet exception.
  PythonException raisePythonException(PyBaseException exception) {
    checkOwnerThread();
    drainReferences();
    var typeName = pythonExceptionTypeName(exception);
    var detail = String.valueOf(exception.getMessage());
    try {
      callable(CallableKind.RAISE_EXCEPTION).callAs(Object.class, typeName, detail);
    } catch (PythonException e) {
      return e;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
    throw new AssertionError("the exception-raising helper must always raise");
  }

  // ---------------------------------------------------------------------------------------------
  // conversion

  /// Wraps a raw Python object; the reference is tracked so it can be closed later on the owner thread.
  PyForeignObject wrap(PyObject object) {
    var foreign = new PyForeignObject(this, object);
    synchronized (references) {
      references.add(new WrapperReference(foreign, referenceQueue, object));
    }
    return foreign;
  }

  /// Closes the Python references whose foreign wrapper has become unreachable.
  /// Only called from the owner thread.
  private void drainReferences() {
    WrapperReference reference;
    while ((reference = (WrapperReference) referenceQueue.poll()) != null) {
      try {
        reference.object.close();
      } catch (JepException e) {
        throw ForeignSupport.translate(e);
      }
      synchronized (references) {
        references.remove(reference);
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // shutdown

  /// Closes the interpreter on the owner thread, releasing every foreign reference first.
  public synchronized void close() {
    checkOwnerThread();
    synchronized (references) {
      for (var reference : references) {
        try {
          reference.object.close();
        } catch (JepException e) {
          // the interpreter is going away anyway, report but keep closing
          System.err.println("orvet: failed to release a Python reference: " + e.getMessage());
        }
      }
      references.clear();
    }
    try {
      interpreter.close();
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // CPython -> Orvet

  /// Converts a value produced inside CPython into its Java/Orvet representation.
  static Object fromPythonValue(ForeignPythonRuntime runtime, Object result) {
    try {
      return switch (result) {
        case null -> PyNone.INSTANCE;                // Python None
        case Boolean b -> b;                         // bool result
        case Long l -> l;                            // int result fitting in a long
        case BigInteger big -> big;                  // int result too large for a long
        case Double d -> d;                          // float result
        case String s -> s;                          // str result (subclasses included)
        case List<?> tag ->                          // tagged tuple
            tag.getFirst().equals("...") ? PyEllipsis.INSTANCE  // Python Ellipsis
                : null;                              // _orvet_next sentinel
        case PyObject envelope -> {
          var value = envelope.getAttr("value", PyObject.class);
          envelope.close();
          yield runtime.wrap(value);
        }
        default -> throw new AssertionError("unexpected dispatcher result of type '" + result.getClass().getName() + "'");
      };
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Orvet -> CPython

  /// Converts an Orvet value into a value passable to CPython through JEP.
  private static Object toPython(ForeignPythonRuntime runtime, Object value,
                                 IdentityHashMap<Object, Object> memo) {
    Objects.requireNonNull(value);
    return switch (value) {
      case PyNone _ -> null;  // JEP converts Java null to Python None
      case PyEllipsis _ -> runtime.pyEllipsis();
      case Boolean b -> b;
      case Long l -> l;
      case BigInteger big -> big;  // JEP converts BigInteger to a Python int
      case Double d -> d;
      case String s -> s;
      case PyForeignObject foreign -> {
        if (foreign.runtime() != runtime) {
          throw new PyRuntimeError("a foreign object can not be passed to another Python runtime");
        }
        yield foreign.pyObject();  // the original Python object, no copy
      }
      case PyList<?> list -> convertList(runtime, list, memo);
      case PyTuple tuple -> convertTuple(runtime, tuple, memo);
      case PyDict<?, ?> dict -> convertDict(runtime, dict, memo);
      case PyRange range -> convertRange(runtime, range, memo);
      case PySlice slice -> convertSlice(runtime, slice, memo);
      case PyFunction function -> runtime.wrapCallback(function);
      default -> throw new PyUnconvertibleError("a value of type '" + IntrinsicSupport.typeName(value)
          + "' can not be passed to Python");
    };
  }

  /// The callable CPython that wrap a PyFunction
  /// As a workaround the way Jep converts arguments
  private PyObject wrapCallback(PyFunction function) {
    try {
      return callable(CallableKind.CALLBACK_WRAPPER).callAs(PyObject.class, function);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Converts one Orvet value into its Python representation for the JEP callback
  /// boundary (`PyFunction.__call__`).
  Object callBackToPythonValue(Object value) {
    // no owner check here, the caller should ensure that
    // no drain references here, will be done later
    return toPython(this, value, new IdentityHashMap<>());
  }

  /// Recursive list conversion; the memo preserves the object identity of containers that
  /// appear several times, and a placeholder registered before the elements are converted
  /// terminates cycles without infinite recursion.
  private static PyObject convertList(ForeignPythonRuntime runtime, PyList<?> list,
                                      IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(list);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      // create the python list first, so cycles can refer to it while it is being filled
      var pyObject = runtime.callable(CallableKind.LIST).callAs(PyObject.class, EMPTY_ARGS);
      memo.put(list, pyObject);
      var append = pyObject.getAttr("append", PyCallable.class);
      for (var i = 0; i < list.size(); i++) {
        append.callAs(PyObject.class, toPython(runtime, list.get(i), memo));
      }
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// A tuple can not participate in a cycle through itself (it is immutable), so its elements
  /// are converted eagerly and the tuple is built in one call; the memo keeps the identity
  /// of tuples appearing several times.
  private static PyObject convertTuple(ForeignPythonRuntime runtime, PyTuple tuple,
                                       IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(tuple);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      var elements = new ArrayList<>(tuple.size());
      for (var i = 0; i < tuple.size(); i++) {
        elements.add(toPython(runtime, tuple.get(i), memo));
      }
      var pyObject = runtime.callable(CallableKind.TUPLE).callAs(PyObject.class, elements );
      memo.put(tuple, pyObject);
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  private static PyObject convertDict(ForeignPythonRuntime runtime, PyDict<?, ?> dict,
                                      IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(dict);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      // create the python dict first, so cycles can refer to it while it is being filled
      var pyObject = runtime.callable(CallableKind.DICT).callAs(PyObject.class, EMPTY_ARGS);
      memo.put(dict, pyObject);
      var setItem = pyObject.getAttr("__setitem__", PyCallable.class);
      for (var i = 0; i < dict.entryCount(); i++) {
        if (!dict.isLive(i)) {
          continue;
        }
        setItem.callAs(PyObject.class,
            toPython(runtime, dict.keyAt(i), memo),
            toPython(runtime, dict.valueAt(i), memo));
      }
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Conversion of a range: a [PyRange] becomes the Python `range(start, stop, step)`
  /// builtin object, its bounds being a long or a BigInteger depending on the
  /// representation. A range can not participate in a cycle through itself, so it is
  /// built in one call; the memo keeps the identity of ranges appearing several times.
  private static PyObject convertRange(ForeignPythonRuntime runtime, PyRange range,
                                       IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(range);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    var bounds = switch (range) {
      case PyRange.PyRangeSmall small -> new Object[] { small.start(), small.stop(), small.step() };
      case PyRange.PyRangeBig big -> new Object[] { big.start(), big.stop(), big.step() };
    };
    try {
      var pyObject = runtime.callable(CallableKind.RANGE).callAs(PyObject.class, bounds);
      memo.put(range, pyObject);
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Conversion of a slice: a [PySlice] becomes the Python `slice(start, stop, step)`
  /// builtin object, its components being canonical values (integers or `None`)
  /// converted with [#toPython]. The memo keeps the identity of slices appearing
  /// several times in the same invocation.
  private static PyObject convertSlice(ForeignPythonRuntime runtime, PySlice slice,
                                       IdentityHashMap<Object, Object> memo) {
    var cached = memo.get(slice);
    if (cached instanceof PyObject pyObject) {
      return pyObject;
    }
    try {
      var pyObject = runtime.callable(CallableKind.SLICE).callAs(PyObject.class,
          toPython(runtime, slice.start(), memo),
          toPython(runtime, slice.stop(), memo),
          toPython(runtime, slice.step(), memo));
      memo.put(slice, pyObject);
      return pyObject;
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// The name of the Python type of a foreign object, for error messages.
  String typeName(PyForeignObject object) {
    checkOwnerThread();
    try {
      var name = object.pyObject().getAttr("__class__", PyObject.class).getAttr("__name__", String.class);
      return name == null ? "object" : name;
    } catch (JepException e) {
      return "object";
    }
  }
}
