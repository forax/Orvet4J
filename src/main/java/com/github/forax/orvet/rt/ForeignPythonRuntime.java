package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;
import com.github.forax.orvet.rt.error.PyTypeError;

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
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import com.github.forax.orvet.rt.intrinsic.IntrinsicSupport;
import jep.JepConfig;
import jep.JepException;
import jep.MainInterpreter;
import jep.PyConfig;
import jep.python.PyObject;
import jep.python.PyCallable;
import jep.SharedInterpreter;

/// Owner of the lazily initialized CPython interpreter, accessed through JEP.
///
/// The runtime is initialized on the first import that requires CPython. The Java thread
/// that performs the initialization becomes the _owner thread_: every operation
/// involving a foreign Python object must be executed from that thread, otherwise a
/// [PyRuntimeError] is raised immediately. There is no executor, no thread switching
/// and no automatic thread attachment.
///
/// For the initial implementation, one runtime is shared by all the Orvet executions
/// running in the JVM. A future implementation may support one runtime per owner thread.
///
/// The runtime also owns the lifetime of the foreign Python references: every [PyObject]
/// handed to a [PyForeignObject] is tracked with a weak reference, and the references
/// whose wrapper has become unreachable are closed during owner-thread operations.
/// All the remaining references are closed when the runtime is closed, so no foreign
/// object can outlive the interpreter that owns it.
final class ForeignPythonRuntime implements AutoCloseable {
  private static final Object[] EMPTY_ARGS = new Object[0];

  private static final Object LOCK = new Object();
  private static volatile ForeignPythonRuntime instance;

  /// Returns the shared runtime, initializing CPython if this is the first use.
  /// The thread that wins the initialization becomes the owner thread; subsequent
  /// operations from other threads fail the ownership check.
  static ForeignPythonRuntime getInstance(Path scriptDirectory) {
    var runtime = instance;
    if (runtime != null) {
      runtime.checkOwnerThread();
      return runtime;
    }
    synchronized (LOCK) {
      runtime = instance;
      if (runtime == null) {
        instance = runtime = ForeignPythonRuntime.create(scriptDirectory);
      }
      return runtime;
    }
  }

  /// True if the runtime has been initialized; does not initialize CPython.
  static boolean isInitialized() {
    return instance != null;
  }

  /// For tests only: drops the shared runtime if it was closed, so another one can be created.
  static void forgetClosedInstance(ForeignPythonRuntime closed) {
    synchronized (LOCK) {
      if (instance == closed) {
        instance = null;
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // configuration: CPython distribution and JEP native library resolution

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

  private final Thread ownerThread;
  private final SharedInterpreter interpreter;
  private final PyCallable importCallable;
  private final PyCallable listCallable;
  private final PyCallable dictCallable;
  private final PyCallable tupleCallable;

  /// Deferred reference management: the weak references whose [PyForeignObject] wrapper has
  /// become unreachable are drained (and their Python reference closed) during owner-thread
  /// operations. The entry holds the JEP object strongly, so it stays closeable until drained.
  private final ReferenceQueue<PyForeignObject> referenceQueue;
  private final ArrayList<WrapperReference> references;

  private ForeignPythonRuntime(SharedInterpreter interpreter, PyCallable importCallable, PyCallable listCallable, PyCallable dictCallable, PyCallable tupleCallable) {
    this.interpreter = interpreter;
    this.importCallable = importCallable;
    this.listCallable = listCallable;
    this.dictCallable = dictCallable;
    this.tupleCallable = tupleCallable;
    this.ownerThread = Thread.currentThread();
    this.referenceQueue = new ReferenceQueue<>();
    this.references = new ArrayList<>();
    super();
  }

  static final String PRELUDE = """
      def _orvet_classify(o):
          t = type(o)
          if t is bool:
              return ('b', o)
          if t is int:
              if -9223372036854775808 <= o < 9223372036854775808:
                  return ('i', o)
              return ('I', str(o))
          if t is float:
              return ('d', o)
          if t is str:
              return ('s', o)
          if o is None:
              return ('n', None)
          return ('o', o)

      def _orvet_callable(o):
          return callable(o)
      """;

  private static ForeignPythonRuntime create(Path scriptDirectory) {
    try {
      // 1. Resolve the CPython distribution for this OS/architecture (extract/download if needed).
      var pythonHome = resolvePythonHome();

      // 2. Locate the CPython shared library and the JEP native library.
      var libPython = locateLibPython(pythonHome);
      var libJep = resolveJepLibrary();

      // 3. Load the CPython shared library and the JEP native library.
      //    Loading libpython first satisfies the dynamic dependency of libjep without
      //    requiring LD_LIBRARY_PATH to be configured by the launcher.
      System.load(libPython.toAbsolutePath().toString());

      // 4. Configure CPython's home and standard library locations.
      configureNative(libJep, PyConfig.python().setHome(pythonHome.toAbsolutePath().toString()));

      // 5. Create the JEP interpreter on the current thread, with the Python import paths.
      var jepPythonPackage = resolveJepPythonPackage();
      var includePaths = new ArrayList<String>();
      includePaths.add(jepPythonPackage.toString());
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
      SharedInterpreter interpreter;
      try {
        SharedInterpreter.setConfig(new JepConfig().addIncludePaths(includePaths.toArray(String[]::new)));
        interpreter = new SharedInterpreter();
      } catch (JepException e) {
        // a SharedInterpreter already exists in this JVM: the config can not be applied
        // anymore, so create a fresh interpreter and configure its import paths directly
        interpreter = new SharedInterpreter();
        for (var includePath : includePaths) {
          interpreter.set("__orvet_path_entry", includePath);
          interpreter.exec("import sys\nif __orvet_path_entry not in sys.path:\n    sys.path.append(__orvet_path_entry)\ndel __orvet_path_entry");
        }
      }

      // 6. Install the conversion prelude and cache the builtins used by the runtime.
      interpreter.exec(PRELUDE);
      var importCallable = interpreter.getValue("__import__", PyCallable.class);
      var listCallable = interpreter.getValue("list", PyCallable.class);
      var dictCallable = interpreter.getValue("dict", PyCallable.class);
      var tupleCallable = interpreter.getValue("tuple", PyCallable.class);

      return new ForeignPythonRuntime(interpreter,
          importCallable, listCallable, dictCallable, tupleCallable);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    } catch (IOException e) {
      throw new PyRuntimeError("failed to initialize the Python runtime: " + e.getMessage(), e);
    }
  }

  /// Configures the JEP native library and the CPython home. Both settings are process-wide
  /// and can only be applied before the first interpreter initialization; a second runtime
  /// created in the same JVM (after the previous one was closed) reuses the existing
  /// configuration: the native library and the CPython main interpreter stay loaded.
  private static void configureNative(Path libJep, PyConfig pyConfig) {
    try {
      MainInterpreter.setJepLibraryPath(libJep.toAbsolutePath().toString());
    } catch (IllegalStateException e) {
      // the JEP native library is already loaded, keep the previous configuration
    }
    try {
      MainInterpreter.setInitParams(pyConfig);
    } catch (IllegalStateException e) {
      // CPython is already initialized, keep the previous configuration
    }
  }

  // ---------------------------------------------------------------------------------------------
  // initialization helpers (only called from the constructor, on the owner thread)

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

  /// The thread that owns the interpreter, or null if the runtime was not initialized yet.
  static Thread ownerThreadOrNull() {
    var runtime = instance;
    return runtime == null ? null : runtime.ownerThread;
  }


  // ---------------------------------------------------------------------------------------------
  // operations, each one verifies the ownership before touching the interpreter

  /// Imports a module through CPython's import machinery and wraps it in a [PyForeignObject].
  PyForeignObject importModule(String moduleName) {
    checkOwnerThread();
    drainReferences();
    Objects.requireNonNull(moduleName);
    try {
      var module = importCallable.callAs(PyObject.class, moduleName);
      return wrap(module);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Python attribute lookup on a foreign object.
  Object getAttribute(PyForeignObject receiver, String name) {
    checkOwnerThread();
    drainReferences();
    Objects.requireNonNull(name);
    try {
      var value = receiver.pyObject().getAttr(name, PyObject.class);
      return expose(this, value);
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// True if the underlying Python object is callable; the check itself is a Python `callable()`.
  boolean isCallable(PyForeignObject object) {
    checkOwnerThread();
    drainReferences();
    try {
      return (boolean) interpreter.invoke("_orvet_callable", object.pyObject());
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  /// Invokes a foreign callable with Orvet values and returns the exposed result.
  /// CPython performs the actual argument binding and validation.
  Object call(PyForeignObject callable, Object[] args, PyDict<?,?> kwargs) {
    Objects.requireNonNull(args);
    checkOwnerThread();
    drainReferences();
    try {
      var pyCallable = callable.pyObject().as(PyCallable.class);
      var pyArgs = new Object[args.length];
      for (var i = 0; i < args.length; i++) {
        pyArgs[i] = toPython(this, args[i]);
      }
      if (kwargs == null || kwargs.entryCount() == 0) {
        return expose(this, pyCallable.callAs(PyObject.class, pyArgs));
      }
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
        keywordMap.put(name, toPython(this, kwargs.valueAt(i)));
      }
      return expose(this, pyCallable.callAs(PyObject.class, pyArgs, keywordMap));
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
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

  /// The number of tracked foreign references; only meaningful on the owner thread.
  int trackedReferenceCount() {
    synchronized (references) {
      drainReferences();
      return references.size();
    }
  }

  // ---------------------------------------------------------------------------------------------
  // shutdown

  /// Closes the interpreter on the owner thread, releasing every foreign reference first.
  @Override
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

  /// Converts a raw Python object into its Orvet representation.
  /// see [ForeignPythonRuntime#PRELUDE]
  private static Object expose(ForeignPythonRuntime runtime, PyObject object) {
    runtime.checkOwnerThread();
    try {
      // `_orvet_classify` returns a (tag, value) tuple; JEP materializes the tuple
      // as an unmodifiable list. The tag selects the conversion, and the value is
      // already converted for the primitive tags. For the complex tag the element of
      // the tuple is NOT used: JEP's default conversions would have materialized
      // containers as Java collections, so the raw `object` received by this method
      // is wrapped instead, preserving the reference identity.
      var tagged = (java.util.List<?>) runtime.interpreter.invoke("_orvet_classify", object);
      var kind = (String) tagged.get(0);
      var value = tagged.get(1);
      return switch (kind) {
        case "b" -> value;                           // Boolean
        case "i" -> value;                           // Long
        case "I" -> new BigInteger((String) value);  // int too large for a long
        case "d" -> value;                           // Double
        case "s" -> value;                           // String
        case "n" -> PyNone.INSTANCE;                 // Python None
        default -> runtime.wrap(object);             // complex objects stay foreign
      };
    } catch (JepException e) {
      throw ForeignSupport.translate(e);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Orvet -> CPython

  /// Converts an Orvet value into a value passable to CPython through JEP.
  ///
  /// Primitives map to their Python equivalents, [PyNone#INSTANCE] maps to Java `null`
  /// (which JEP converts to Python `None`), containers are converted recursively and a
  /// [PyForeignObject] is passed back as the original Python object, without copying.
  private static Object toPython(ForeignPythonRuntime runtime, Object value) {
    return toPython(runtime, value, new IdentityHashMap<>());
  }

  private static Object toPython(ForeignPythonRuntime runtime, Object value,
                                 IdentityHashMap<Object, Object> memo) {
    Objects.requireNonNull(value);
    return switch (value) {
      case PyNone _ -> null;  // JEP converts Java null to Python None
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
      case PyFunction _, PyType _, PyRange _, PySlice _, PyIterator _ ->
          throw new PyTypeError("passing an Orvet '" + value.getClass().getSimpleName()
              + "' to Python is not supported yet");
      default -> throw new PyTypeError("a value of type '" + IntrinsicSupport.typeName(value)
          + "' can not be passed to Python");
    };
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
      var pyObject = runtime.listCallable.callAs(PyObject.class, EMPTY_ARGS);
      memo.put(list, pyObject);
      var append = pyObject.getAttr("append", PyCallable.class);
      for (var i = 0; i < list.size(); i++) {
        append.callAs(PyObject.class, new Object[] { toPython(runtime, list.get(i), memo) });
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
      var elements = new ArrayList<Object>(tuple.size());
      for (var i = 0; i < tuple.size(); i++) {
        elements.add(toPython(runtime, tuple.get(i), memo));
      }
      var pyObject = runtime.tupleCallable.callAs(PyObject.class, new Object[] { elements });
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
      var pyObject = runtime.dictCallable.callAs(PyObject.class, EMPTY_ARGS);
      memo.put(dict, pyObject);
      var setItem = pyObject.getAttr("__setitem__", PyCallable.class);
      for (var i = 0; i < dict.entryCount(); i++) {
        if (!dict.isLive(i)) {
          continue;
        }
        setItem.callAs(PyObject.class, new Object[] {
            toPython(runtime, dict.keyAt(i), memo),
            toPython(runtime, dict.valueAt(i), memo) });
      }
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
