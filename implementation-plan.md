# Orvet4J — Implementation Status and Forward Plan

## 0. Status vocabulary and semantic target

Use these labels consistently:

- **[IMPLEMENTED]** — the source/runtime path exists and has focused tests.
- **[PARTIAL]** — a defined subset works; its boundaries are stated.
- **[NOT IMPLEMENTED]** — the feature is currently unavailable.
- **[KNOWN DIVERGENCE]** — observable behavior differs from the reference implementation.
- **[DEFECT]** — implementation or tests appear internally inconsistent or incorrect.

CPython 3.14 is the semantic reference for the supported subset. Parsing a construct does
not imply that it can be compiled or executed. Unit tests cover selected runtime and compiler
behavior; `ConformanceTestIT` is the Maven Failsafe integration gate, and corpus regeneration
is performed through the separate `update-corpus` profile.

### 0.1 Architectural principles

1. Python values are represented by ordinary JVM objects; there is no universal `PyValue` hierarchy.
2. Generic runtime intrinsic methods are the readable source of truth. Specialized intrinsic bodies are generated from them and should preserve their behavior.
3. `invokedynamic` links dynamic operators, comparisons, item operations, iteration, global access, function definitions, function calls and method calls.
4. Lists and dictionaries are mutable, owner-thread-confined runtime objects. Tuples, ranges and slices are immutable value objects.
5. Python equality and hashing are implemented by runtime intrinsics, not by substituting Java `equals`/`hashCode` for Python semantics.
6. Unsupported syntax is rejected with located diagnostics where the relevant compiler path detects it. Some unsupported AST forms are rejected later by bytecode generation.
7. Runtime failures do not yet follow one uniform policy: Python exception classes, `UnimplementedFeatureError`, `NotCanonicalException` and some raw JVM failures are present.

## 1. Architecture [IMPLEMENTED, with lazy function-body compilation]

```text
Python source
  └─ ANTLR lexer/parser
       └─ ASTBuilder
            └─ AST: Script / Block / Stmt / Expr / Target
                 └─ Engine.compile / BytecodeGenerator
                      └─ generated Script.__main__()
                           └─ RT.defineClass / FunctionClassLoader
                                └─ invokedynamic bootstraps in RT
                                     ├─ globals: GlobalSupport
                                     ├─ function calls: FunctionSupport
                                     ├─ method calls: MethodSupport
                                     └─ intrinsic/type-switch dispatch: SpecializationSupport
                                          └─ engine.Specializer (ASM)
```

### 1.1 Source packages

| Package | Current contents |
|---|---|
| `grammar.antlr` | ANTLR lexer/parser sources and `PythonLexerBase` |
| `ast` | AST records, `ASTBuilder`, `ASTPrinter`, literal decoding and syntax exceptions |
| `engine` | `Engine`, `BytecodeGenerator`, `ScopeAnalyzer`, `Specializer`, class-file version and semantic diagnostics |
| `rt` | `RT`, `ModuleContext`, `Dictionary`, function/global/method/specialization support, runtime values, iterators and builtins |
| `rt.intrinsic` | `@Intrinsic` entry points and helpers for arithmetic, comparisons, containers, items, iteration, ranges, strings, formatting, truthiness and types |
| `rt.error` | Python exception classes and `UnimplementedFeatureError` |
| `perf` | JMH benchmarks and benchmark Python programs |

### 1.2 Compilation and generated code

- `Engine.compile` generates a `Script` class with a static `__main__` method; `Engine.run` is the Java API for running source or an AST.
- `RT.defineClass` creates a private `FunctionClassLoader` for generated classes. The loader carries its `ModuleContext` and the `Dictionary` mapping function-definition sites to AST nodes.
- Module-level code and the script class are generated eagerly. Function bodies are generated on first call and cached in shared `PyFunction.Code` state.
- Dynamic operations are linked through bootstraps in `RT`; list/dict display construction and some tuple construction are emitted as direct JVM operations.
- Function-call sites use a bounded polymorphic inline cache and degrade to an array-based megamorphic path. Method-call sites resolve intrinsic-backed methods and cache successful resolutions behind receiver guards.
- Return-type specialization exists for selected builtins, including `hash`, `len`, `repr`, `str`, `type`, `bool`, `int` and `float`.

## 2. Runtime values and representation [IMPLEMENTED / PARTIAL]

| Python concept | Current representation | Status and notes |
|---|---|---|
| `None` | `PyNone.INSTANCE` | [IMPLEMENTED] singleton |
| `bool` | `Boolean` | [IMPLEMENTED] |
| `int` | `Long` when it fits, otherwise `BigInteger` | [IMPLEMENTED] normalized arithmetic values |
| `float` | `Double` | [IMPLEMENTED] arithmetic and supported conversion subset |
| `str` | `String` | [PARTIAL] code-point-aware length, iteration, indexing, slicing, conversion, formatting and selected methods |
| `tuple` | sealed `PyTuple` (`PyTuple1..4`, `PyTupleN`) | [IMPLEMENTED] core immutable operations, including slicing |
| `list` | final `PyList<E>` | [IMPLEMENTED] core mutable operations and selected Python methods |
| `dict` | final `PyDict<K,V>` | [IMPLEMENTED] core mapping operations and selected Python methods |
| Python function | `PyFunction` / shared `PyFunction.Code` | [IMPLEMENTED] lazy compilation, captures, defaults and keyword binding |
| `range` | sealed `PyRange`: `PyRangeSmall` or `PyRangeBig` | [PARTIAL] dedicated immutable sequence; see §2.4 |
| `slice` | immutable `PySlice` | [IMPLEMENTED] start/stop/step resolution against supported sequence lengths |
| type object | `PyType` enum | [PARTIAL] built-in type objects only; no user-defined classes or general metaclass model |
| iterators | nested `PyIterator` implementations | [IMPLEMENTED] internal iteration for tuple, string, list, dict and range |

### 2.1 Representation invariants

- `BigInteger` arithmetic results are normalized to `Long` whenever the value fits.
- `PyTuple` uses fixed records for one to four elements and `PyTupleN` for the empty tuple and larger tuples. The empty tuple is shared.
- `PyRangeSmall` stores start/stop/step/length as `long`; `PyRangeBig` stores them as `BigInteger`.
- `PySlice` stores start/stop/step as runtime values; omitted components are represented by `PyNone.INSTANCE`.
- Runtime values and container contents reject Java `null`. `null` is reserved for internal states such as an unbound global, absent dictionary lookup result or exhausted iterator.
- `PyDict.get` returns Java `null` for an absent key; stored values cannot be Java `null`.
- `PyList` and `PyDict` record the creating thread and reject access from another thread with `PyRuntimeError`. They are not synchronized concurrent collections.
- `ModuleContext` globals use a separate concurrency mechanism: the global map is a `ConcurrentHashMap`, and cell values have volatile visibility with switch-point invalidation on rebinding.

### 2.2 Java interop views

- `PyList` does not implement `java.util.List`; it exposes an `asJavaList()` adapter/view.
- `PyDict` does not implement `java.util.Map`; it exposes an `asJavaMap()` adapter/view.
- `PyTuple` exposes `asJavaList()`.
- Python-visible equality is routed through `ComparisonIntrinsics`, not storage-class Java equality.
- [NOT IMPLEMENTED] There is no general Java-to-Python normalization boundary. Entry points null-check values but do not normalize arbitrary Java wrappers such as `Integer`, `Short`, `Byte`, `Float` or `Character` into canonical Python representations.

### 2.3 Lists, dictionaries and tuples [IMPLEMENTED core operations; selected methods]

**Lists.** `PyList` is array-backed and grows by approximately 1.5×. Python-facing operations include length, integer indexing with negative indices, assignment/deletion, slicing, slice assignment/deletion, concatenation, repetition, in-place `+=`/`*=`, membership, equality/ordering, truthiness and repr. The exposed methods are `append`, `clear`, `copy`, `count`, `extend`, `index`, `insert`, `pop`, `remove`, `reverse` and `sort`. `sort` currently takes no arguments and orders elements using Python less-than comparison. The iterator reads the current list size at each `next`, so mutations can affect an ongoing iteration.

**Dictionaries.** `PyDict` stores entries in insertion order using parallel key/value/hash arrays and an open-addressing index with perturbation probing and tombstones. Implemented operations include length, lookup, assignment, deletion, membership, equality, truthiness, repr and key iteration. Replacing the value for an equal key retains the original key object and position; deleting and reinserting appends the key at the end. Iteration permits value replacement but detects key-set/size changes and then fails with `PyRuntimeError`. The exposed methods are `clear`, `copy`, `get`, `pop`, `popitem`, `setdefault` and `update`; the dictionary type object exposes `fromkeys`. `update` accepts a dict or an iterable of two-element pairs.

**Tuples.** Tuple storage and core operations include size, integer indexing, slicing, concatenation, repetition, equality, hashing, ordering, membership, iteration and repr. Tuple displays compile. Tuple unpacking is not implemented. Very large tuple concatenation/repetition remains subject to JVM array/resource limits and is not consistently translated to a Python `MemoryError`-like exception.

### 2.4 Ranges and slices [PARTIAL / IMPLEMENTED for supported operations]

`range(...)` creates an immutable `PyRange`. `RangeIntrinsics` supports one, two or three integer/bool arguments, zero-step validation, length, emptiness, indexing, membership, sequence equality and hashing, lazy small/big iteration, and slicing that returns another range for supported lengths. Construction does not implement a general Python `__index__` protocol. Slicing a range whose length exceeds `2**63 - 1` raises `UnimplementedFeatureError` because slice resolution is limited to a signed-long sequence length.

`PySlice` supports strings, lists, tuples and ranges. Slice-bound normalization handles omitted bounds, negative bounds, positive/negative steps and zero-step `PyValueError`. List slice assignment and deletion are implemented.

### 2.5 Hashing [IMPLEMENTED for canonical values]

- Lists and dictionaries raise `PyTypeError` as unhashable types.
- Equal numeric values across bool/int/float representations have compatible hashes.
- Integer and float hashes follow the 64-bit CPython algorithm for supported values.
- Range hashing uses a canonical tuple derived from the sequence; slice hashing uses its `(start, stop, step)` tuple representation.
- `None`, functions and `PyType` objects hash by identity.
- String and tuple hash values are implementation details; tests should not assert exact values unless testing the algorithm.
- Hashing a non-canonical Java object raises `NotCanonicalException`, not a Python exception or `UnimplementedFeatureError`.

## 3. Functions, calls, globals and scopes [IMPLEMENTED with lazy body compilation]

### 3.1 Function parameters and argument binding

User-defined functions support:

- positional-or-keyword parameters and defaults;
- positional-only parameters declared before `/`;
- keyword-only parameters declared after a bare `*` or after `*rest`;
- one `*rest` parameter, collected into a `PyTuple`;
- one trailing `**kwargs` parameter, collected into a fresh `PyDict` per call;
- keyword calls, including mixed positional/keyword calls.

Default expressions are evaluated once per `def` execution and stored in `PyFunction.defaults`. They are bound at call time when omitted. A function's recursive name is resolved through `self`, not captured. Captured locals and captured parameters are effectively final; captured object mutation is allowed.

[NOT IMPLEMENTED] `*args`/`**kwargs` unpacking at the call site (for example `f(*items)` or `f(**mapping)`) remains rejected. This is distinct from defining `*rest` and `**kwargs` parameters, which are implemented.

### 3.2 Function call sites [IMPLEMENTED]

- Calls use `invokedynamic` and `RT.bsmCall`.
- `FunctionCallSite` keeps a bounded polymorphic guard chain (`MAX_DEPTH = 4`) and then switches to a megamorphic array-based path.
- The call site validates arity, binds positional/keyword arguments, adapts `*rest`, reorders named arguments and fills defaults.
- Keyword-rest calls receive a fresh `PyDict` through `KeywordRestAdapter`.
- Arguments are evaluated before the arity check. Failed calls and exceptions do not permanently poison a call site.
- `PyFunction.call(Object...)` uses the megamorphic path. `createDirectMethodHandle` binds captures/self and adapts rest arguments.
- There is no specialized global-call path, the VM removes guards if the global value does not change too many times.

### 3.3 Method calls [PARTIAL: intrinsic-backed dispatch, including keyword binding]

`obj.name(...)` is supported for a narrow set of receiver types and methods. `RT.bsmMethodCall` passes positional and keyword argument metadata to `MethodSupport.MethodCallSite`. The method site uses the same argument-reordering/default adapters as function calls, and binds keyword arguments to the declared method parameter names. The receiver is treated as the bound `self` parameter.

This path supports keyword calls such as `text.find(sub="x")`. `str.format` is registered with variadic positional and keyword-rest support, so replacement fields can be supplied as named arguments (for example `"{name}".format(name="Ada")`). Missing fields still raise `PyKeyError`.

This is not a general descriptor or bound-method implementation. Ordinary attribute reads/writes, arbitrary attribute lookup, descriptors and methods outside the explicit intrinsic method tables remain unsupported. `str.format` supports automatic/manual positional fields, `!r`/`!s`/`!a`, item lookup, escaped braces and one nested format-spec replacement level; attribute access in fields remains unsupported.

### 3.4 Globals and local scopes

`ModuleContext` owns global cells in a `ConcurrentHashMap`. A cell starts with the builtin value for that name, if any, or an unbound (`null`) value. A module assignment updates the cell and shadows the builtin. `GlobalSupport` optimizes reads with a `SwitchPoint`-guarded constant value; rebinding invalidates it, and after repeated invalidations the site falls back to a volatile cell read.

`ScopeAnalyzer` collects locals/parameters/child scopes, resolves free variables to captures or module globals, enforces effectively-final capture rules and checks definite assignment. Assignments bind a name for the whole function (no block scoping). Captures propagate through intermediate functions. Mutual recursion between nested functions is rejected; self recursion works through `self`.

### 3.5 Compilation and diagnostic timing [PARTIAL]

The script class and module-level code are generated eagerly. Function bodies are generated on first call; nested scopes are registered when their enclosing function is generated. Some diagnostics in never-called function bodies may therefore never be reported, and diagnostics in called functions may appear after the script has already produced output. An eager source-validation/preflight phase is not implemented.

## 4. Builtins [PARTIAL]

### 4.1 Implemented entry points

Implemented plain builtin functions are:

`abs`, `all`, `any`, `ascii`, `bin`, `callable`, `chr`, `divmod`, `format`, `hash`, `hex`, `id`, `len`, `max`, `min`, `oct`, `ord`, `pow`, `print`, `repr`, `round` and `sum`.

Implemented built-in type objects/constructors are:

`bool`, `dict`, `float`, `int`, `list`, `range`, `slice`, `str`, `tuple` and `type`.

These are implemented entry points, not a promise of complete CPython argument or keyword semantics.

### 4.2 Argument and keyword behavior

Builtin keyword support is **per builtin**, not uniformly absent:

- `int` accepts `base=` but its first parameter is positional-only.
- `pow` accepts `base=`, `exp=` and `mod=`.
- `round` accepts `number=` and `ndigits=`.
- `sum` accepts `start=`; `iterable` is positional-only.
- `max`/`min` accept `key=` and `default=`; the iterable argument is positional-only.
- `dict` accepts zero or one positional source plus keyword entries (`dict(a=1, b=2)`).
- `print` accepts `sep=`, `end=` and `flush=`. `file=None` is accepted; a non-`None` file object raises `UnimplementedFeatureError`.
- Positional-only builtins such as `abs` and `len` reject named arguments with `PyTypeError`.
- `str` has a default empty-string argument, so `str()` returns `""`; it accepts one object argument. The `list` and `tuple` constructors accept zero or one source argument; `dict` accepts zero or one source plus keyword entries. `range` accepts one to three arguments.
- The `format` builtin accepts one or two positional arguments. This is separate from the `str.format` method, which accepts named replacement-field arguments.

The generic function-call binder handles declared parameter names and keyword-rest metadata. `**` call-site unpacking remains unsupported.

### 4.3 Registered but unimplemented builtins

The registry also contains placeholders that resolve to `UnimplementedFeatureError` when called. They include:

- iterator/async helpers: `aiter`, `anext`, `enumerate`, `filter`, `iter`, `map`, `next`, `reversed`, `sorted`, `zip`;
- types: `bytearray`, `bytes`, `complex`, `frozenset`, `frozendict`, `memoryview`, `object`, `set`;
- class/descriptor helpers: `classmethod`, `property`, `staticmethod`, `super`;
- attribute/introspection helpers: `delattr`, `dir`, `getattr`, `globals`, `hasattr`, `locals`, `setattr`, `vars`;
- execution/I/O helpers: `breakpoint`, `compile`, `eval`, `exec`, `help`, `input`, `open`, `__import__`;
- `sentinel` (Python 3.15).

`isinstance` and `issubclass` are also registered but have no implementation yet. They are not supported builtins. An unknown name still raises `PyNameError`.

Builtin implementation lookup is lazy: a registered function resolves its `$name$` intrinsic or `_<name>_` helper on first call. A registered-but-unimplemented builtin therefore fails only when called.

## 5. Intrinsics and specialization [IMPLEMENTED]

Intrinsic entry points are public static methods annotated `@Intrinsic`, with names such as `$add$` or `$getItem$`.

| Class | Responsibilities |
|---|---|
| `ArithmeticIntrinsics` | numeric/string/tuple/list arithmetic, unary and bitwise operations, shifts and augmented assignment |
| `ComparisonIntrinsics` | equality, inequality, ordering, comparison chains and identity-or-equality helper |
| `HashingIntrinsics` | hashes for supported canonical values and explicit NaN policy |
| `TupleIntrinsics` | tuple factories, size/get/concat/repeat/membership/slicing |
| `ListIntrinsics` | list construction, size/get/set/delete/concat/repeat/in-place operations/membership/slicing |
| `DictIntrinsics` | dict construction, size/get/set/delete/membership/equality and selected dict methods |
| `ItemIntrinsics` | `len`, generic get/set/delete item, index conversion and subscripting |
| `RangeIntrinsics` | range construction, size/empty/get/membership/slicing/iteration/equality support |
| `TypeIntrinsics` | `type`, `bool`, `int` and `float` conversions |
| `ContainmentIntrinsics` | generic containment dispatch |
| `TruthinessIntrinsics` | truthiness and logical not |
| `IteratorIntrinsics` | iterator creation and next-element dispatch |
| `StringIntrinsics` | `str`/`repr`, string operations and method entry points, with Latin-1 fast paths |
| `FormattingIntrinsics` | printf-style `%` string formatting and PEP 3101 format-value/replacement-field handling; shared by `StringIntrinsics` and the `format` builtin |

`IntrinsicSupport` holds shared non-intrinsic helpers (canonicality checks, value normalization and type names) that the specializer never rewrites.

### 5.1 Specializer and type-switch cache

`engine.Specializer` reads intrinsic class files with ASM. It builds hidden nestmate classes containing copied intrinsic bodies, rewrites eligible type-switch call sites to `RT.bsmTypeSwitch`, and rewrites calls to other intrinsic methods into `invokedynamic` linked by `RT.bsmSpecialize`. `SpecializationSupport` caches immutable factory maps per intrinsic class with `ClassValue`; each intrinsic linkage creates its own hidden class and `ConstantCallSite`.

Generic intrinsic bodies define behavior for supported canonical inputs. The specializer expects supported type-pattern switches, a default arm unless cases are exhaustive for a sealed selector, and no direct intrinsic self-recursion. Non-canonical input handling is not uniform.

### 5.2 JDK/class-file coupling

The Maven compiler targets Java release 25. `ClassFileVersion` chooses generated bytecode class-file version from the running JDK feature version, with special handling for a detected Valhalla preview class-file marker on JDK 28+. The type-switch rewrite depends on `javac` pattern-switch lowering; `IntrinsicShapeTest` checks selected bytecode shapes.

## 6. Language subset

### 6.1 Compiled constructs

- Statements/control flow: expression statements, `pass`, `return`, `break`, `continue`, assignment/chained assignment, `if`/`elif`/`else`, `while`, `for` and loop `else`.
- Functions: nested `def`, closures, recursion, defaults, positional-only `/`, bare `*` keyword-only parameters, `*rest`, `**kwargs`, positional calls and keyword calls.
- Expressions: numeric arithmetic, floor division, modulo, exponentiation, bitwise operators, shifts, comparisons/chains, membership, `and`/`or`/`not`, conditional expressions and truth-value testing.
- Containers/sequences: list/dict/tuple displays, indexing, supported slicing, list slice assignment/deletion, concatenation and repetition.
- Iteration: strings, lists, tuples, dictionaries and ranges.
- Method calls: `obj.name(...)` for the intrinsic-backed method tables in §3.3/§7; keyword arguments bind to declared method parameters. On foreign Python objects (§9), a method call is a Python attribute lookup followed by the ordinary call machinery.
- Attribute reads: `obj.name` is compiled to an `getAttribute` invokedynamic. On foreign Python objects it performs a Python attribute lookup (descriptors and module-level `__getattr__` included) and converts the result through the foreign conversion boundary. On Orvet-native values it still reports an unsupported attribute.
- Imports: `import module`, `import module as alias` and comma-separated lists, including dotted names; see §9.
- String formatting: printf-style `%` formatting is implemented for `s r a c d i u f F e E g G x X o %%`, flags `-+ 0#`, width, precision, `*` width/precision and `%(key)s` mapping keys restricted to `PyDict`. `str.format` and the `format` builtin are described in §3.3 and §4.2.

### 6.2 Front-end rejections and unavailable constructs

The AST builder rejects unsupported syntax with source location. Current unsupported categories include:

- `is` / `is not`;
- set displays; list/dict/set comprehensions and generator expressions;
- `lambda`, assignment expressions (`:=`), star expressions/unpacking, `*`/`**` call-site unpacking and `{**...}` dict displays;
- duplicate keyword names, annotations, type parameters/type aliases and decorators;
- classes, `with`, `try`, `raise`, `assert`, `from ... import ...`, relative imports, `global`, `nonlocal`, `match`;
- async/await/yield constructs;
- attribute assignment and deletion (`obj.attr = value`, `del obj.attr`; attribute *reads* are supported, see §6.1);
- `del name`, matrix multiplication, ellipsis, f-strings/t-strings, bytes, imaginary literals, unsupported escapes and lone-surrogate escapes.

Tuple-unpacking assignment and `for` targets are represented in the AST but rejected later by code generation.

## 7. Runtime exceptions and semantic divergences [PARTIAL]

Implemented Python exception classes include `PyArithmeticError`, `PyOverflowError`, `PyZeroDivisionError`, `PyLookupError`, `PyIndexError`, `PyKeyError`, `PyAttributeError`, `PyNameError`, `PyRuntimeError`, `PyTypeError` and `PyValueError`. Not every class is raised by supported source constructs. There is no source-level `try`/`except`/`finally`; uncaught runtime exceptions propagate out of `Engine.run`, and Python-style traceback formatting is not implemented.

`UnimplementedFeatureError` is a Java-side signal for valid operations the runtime does not implement. Examples include missing builtin implementations, selected huge operations, unsupported range-slicing sizes and output-file handling in `print`. **`%` string formatting is implemented and must not be listed as an unimplemented feature.** `NotCanonicalException` is another Java-side signal used when non-canonical Java values reach operations such as hashing, comparison, type lookup or conversion. Some allocation/resource failures still escape as raw JVM errors.

Known deviations/limits:

- `id()` synthesizes a value from Java identity hash codes; CPython identity and uniqueness semantics are not guaranteed.
- Equality dispatch is left-operand-driven for non-canonical values and can be asymmetric.
- Very large tuple concatenation/repetition can fail through JVM array/resource errors rather than a Python `MemoryError`-like exception.
- Diagnostics in function bodies are delayed by lazy compilation.
- Java-to-Python normalization is absent; intrinsics expect canonical runtime representations.
- `float ** float` uses `StrictMath.pow` after CPython-like special cases; the final bit can differ from CPython's platform libm result.
- String `repr` printability follows JDK Unicode tables, not a separately pinned CPython Unicode database.
- Slicing a `PyRange` with more than `2**63 - 1` elements raises `UnimplementedFeatureError`.
- NaN hashing derives from raw double bits, whereas CPython 3.10+ hashes NaN by object identity. NaN equality remains false; dict lookup is identity-or-equality.
- `str.format`/`format()` type `n` uses C-locale behavior rather than locale-aware formatting. Format widths/precisions outside supported numeric/allocation limits can raise `PyValueError` or `UnimplementedFeatureError` rather than matching CPython's allocation failure behavior.
- `str.format` supports named replacement fields when supplied as method keyword arguments; a missing field still raises `PyKeyError`. Attribute access in replacement fields remains unsupported.

## 8. Build and toolchain [IMPLEMENTED; corpus update profile available]

- Maven coordinates: `com.github.forax.orvet4j:orvet4j:0.1`.
- Maven compiler plugin 3.16.0 with `<release>25</release>`.
- ANTLR 4.13.2; ASM and ASM-util 9.11.1; JUnit Jupiter 5.14.3; JEP (`org.ninia:jep`) 4.4.0.
- JMH core/annotation processor 1.37; Surefire and Failsafe 3.6.1; Shade plugin 3.6.2.
- The shaded JAR manifest main class is `com.github.forax.orvet.Main`. The launcher accepts a Python script path, `--help`/`-h`, or `--jmh` followed by JMH options.
- Failsafe is bound to `integration-test`/`verify` and runs `ConformanceTestIT`.
- The `update-corpus` profile clones MicroPython `tests/basics` and `tests/float` at `v1.24.1` and downloads the python-build-standalone CPython 3.14.10 release `20261110`.
- Four OS-activated profiles select Linux x86_64/aarch64 and macOS x86_64/aarch64 archives; the base property is macOS aarch64.
- The profile downloads the CPython archive, extracts it and regenerates committed `.golden` files. No SHA-256 verification of the downloaded archive is configured.
- The JEP native library (`libjep.so`) built against CPython 3.14.10 is bundled for Linux x86_64 under `src/main/resources/native/linux-x86_64/`, together with the JEP Python package under `native/jep-python/`; `docs/build-jep-native.sh` rebuilds them for another platform.

## 9. CPython foreign object integration [IMPLEMENTED, initial scope]

Orvet embeds CPython through JEP to import and use existing Python modules. JEP is an
implementation detail of the foreign subsystem: JEP objects stay private to the runtime
package and never escape through the public API.

### 9.1 Components

- `ForeignPythonRuntime` owns the lazily initialized interpreter: distribution resolution (user-provided via `orvet.python.home` or a versioned cache, downloaded from python-build-standalone when missing), native library loading (libpython loaded explicitly, then `MainInterpreter.setJepLibraryPath`), CPython home configuration, interpreter creation, owner-thread storage, deferred reference management and shutdown. Every operation checks thread ownership first; there is no executor and no thread switching.
- `PyForeignObject` is the single wrapper for every complex Python object (modules, functions, classes, instances, bound methods, containers, iterators, extension objects). It preserves the identity of the underlying Python object, exposes `getAttribute` and lazily adapts callables through `asFunction()` (cached; a non-callable object raises `PyTypeError`). There is no `PyModule` type.
- `ForeignContext` extends the sealed `PyFunction.CodeContext` hierarchy: a foreign adapter is a variadic builtin function with a keyword-rest parameter, so CPython performs the argument binding (defaults, validation, unexpected keywords).
- `ForeignSupport` resolves the foreign compiled entry (`(PyFunction, Object[], PyDict) -> Object`, the builtin calling convention), performs foreign attribute access and translates JEP exceptions into Orvet ones (`PyTypeError`, `PyAttributeError`, `PyImportError`, `PyValueError`, `PyIndexError`, `PyKeyError`, `PyZeroDivisionError`, ...; unknown types keep their Python name in a generic `PyException`). The Python traceback is preserved as stack trace elements on the exception cause.
- `PythonValueConverter.expose` converts CPython values entering Orvet: exact built-in type checks through a Python prelude (`bool` before `int`), `None`/`bool`/`int`/`float`/`str` to Orvet primitives (big ints to `BigInteger`), everything else stays a `PyForeignObject`. Complex objects are wrapped from the raw JEP reference, never from a JEP-converted tuple element (JEP materializes containers inside converted tuples).
- `PythonValueConverter.toPython` converts Orvet values going into CPython: primitives, `PyNone` to Java null, containers recursively with cycle/repeated-reference handling through a memo, and foreign objects passed back as the original Python object without copying. Passing a foreign object of another runtime, an Orvet `PyFunction` callback or other non-canonical values is rejected.
- `AttributeSupport`/`ImportSupport` are the `bsmGetAttribute`/`bsmImport` call sites; imports use CPython's `__import__` machinery, bind the top-level module for a plain dotted import and the leaf module for `import a.b as alias`, and never inspect module attributes.

### 9.2 Status and known limits

- Lazy initialization: a script without imports never touches CPython; the first import initializes it on the importing thread, which becomes the owner thread for the JVM-wide runtime. Operations from other threads fail immediately with `PyRuntimeError`.
- Foreign references are tracked with weak references drained during owner-thread operations, and closed at runtime shutdown on the owner thread; no `Cleaner` touches JEP objects.
- Supported operations: import (`import module [as alias]`), attribute reads (descriptors and module `__getattr__` included), lazy callable adaptation, foreign invocation with positional/keyword arguments, primitive argument/result conversion and recursive container conversion. Foreign method calls reuse generic attribute access plus the ordinary call machinery.
- Not yet wired: foreign item access, iteration, operators, equality, `str`/`repr`, attribute stores/deletions, `from ... import ...`, relative imports, Orvet callbacks passed to CPython, one runtime per owner thread.
- The interpreter configuration is process-wide: the first importing script's directory is registered in `sys.path` for the JVM lifetime; a runtime re-created after a close reuses the loaded native library and CPython main interpreter.
- `ForeignIntegrationTest` covers the integration end to end and is skipped when `orvet.python.home` (or `ORVET_PYTHON_HOME`) is not configured.

## 9. Tests and verification

### 9.1 Existing focused test suites

- AST/compiler: `ASTBuilderTest`, `ScopeAnalyzerTest`, `BytecodeGeneratorTest`, `ConformanceTestIT`, `SpecializerTest`, `SpecializerFixtures`.
- Runtime/functions/globals: `FunctionSupportTest`, `GlobalCallTest`, `MethodSupportTest`, `PyFunctionTest`, `BuiltinsTest`, `GlobalSwitchPointTest`, `RTTest`.
- Values/storage: `PyListTest`, `PyDictTest`, `PyTupleTest`, `PyNoneTest`, `PyIteratorTest`, `PyRangeTest`, `PySliceTest`, `PyTypeTest`.
- Intrinsics: `ArithmeticIntrinsicsTest`, `ComparisonIntrinsicsTest`, `HashingIntrinsicsTest`, `StringIntrinsicsTest`, `FormattingIntrinsicTest`, `TupleIntrinsicsTest`, `ListIntrinsicsTest`, `DictIntrinsicsTest`, `ItemIntrinsicsTest`, `ContainmentIntrinsicsTest`, `RangeIntrinsicsTest`, `TypeIntrinsicsTest`, `TruthinessIntrinsicsTest`, `IntrinsicShapeTest`.

There is no dedicated `IteratorIntrinsicsTest`; iterator behavior is covered by `PyIteratorTest` and `IntrinsicShapeTest`.

### 9.2 Notable coverage already present

- `FunctionSupportTest` covers positional-only and keyword-only parameters, defaults, `*rest`, `**kwargs`, closures, polymorphic/megamorphic calls, and keyword binding/error cases.
- `BuiltinsTest.KeywordArguments` covers `int(base=...)`, named `pow`/`round` parameters, `sum(start=...)`, `max`/`min` `key`/`default`, `dict` keyword entries, positional-only builtin errors and `print` options.
- `FormattingIntrinsicTest.stringFormatMethodAcceptsKeywordArguments` verifies named fields and nested format specs through `str.format`; `FormattingIntrinsicTest.keywordFieldsNeedKwargsSupport` verifies the missing-key error.
- `MethodSupportTest` covers linking, receiver guards, overload selection, missing-method errors and the varargs-signature fallback used by `str.format` for every call arity.
- `IntrinsicShapeTest` checks representative switch shapes for hashing, tuple, list, containment, iterator, truthiness, comparison, arithmetic and string intrinsics.
- JMH benchmark classes include `IsLatin1Benchmark`, `LookupBenchmark`, `RecursiveFunctionBenchmark` and `SumLoopBenchmark`.

### 9.3 Remaining verification gaps

1. Generic-versus-specialized equivalence is not systematically tested for every intrinsic. Add cross-checks for all intrinsic methods, especially item/range/type operations.
2. `IntrinsicShapeTest` does not cover `ItemIntrinsics`, `RangeIntrinsics` or `TypeIntrinsics`; tuple concat/repeat positive-switch assertions remain commented out.
3. Add explicit `MethodSupportTest` coverage for keyword binding on ordinary methods (for example `find(sub=..., start=...)`), unknown/duplicate keywords, positional/keyword collisions, defaults and `str.format` `**kwargs` routing. The source-level `str.format` keyword behavior is already covered by `FormattingIntrinsicTest`.
4. Add dedicated recursive-cycle repr tests for lists and dictionaries, including mixed list/dict cycles.
5. Add script-level diagnostic coverage for method-too-large bytecode and friendly handling of JVM local-slot limits; function-body method-too-large translation already exists.
6. Re-audit `ConformanceTestIT` on a fresh checkout: document the exact checked-in corpus count, skip classification (including `NotCanonicalException`) and whether stdout-only comparison remains the policy. Extend comparison to exception type/message if it is still missing.
7. Add SHA-256 verification and cross-platform validation for the downloaded CPython archive in `update-corpus`.
8. Add an isolated JMH baseline for a plain generic `invokedynamic` intrinsic call before attributing gains to specialization.
9. Add targeted `id()` tests or explicitly keep its approximate semantics as a documented divergence.
10. Verify the currently noted tautological arithmetic assertion and retain a cleanup task only if it remains present.

## 10. Work remaining / decisions

Prioritize correctness and reproducibility before adding a large new language surface:

1. **Strengthen intrinsic verification.** Add generic/specialized equivalence tests across all intrinsics and extend `IntrinsicShapeTest` to item/range/type operations.
2. **Close method-keyword test gaps.** Keyword method dispatch and `str.format` named fields are implemented; add focused tests for ordinary method parameter names, duplicate values, unknown names, defaults and error messages. Do not retain the old task to decide whether method calls should support keywords.
3. **Unify runtime failure policy.** Decide when to use a Python exception, `UnimplementedFeatureError` or `NotCanonicalException`; define how size/allocation failures, including tuple allocation, map to the public runtime contract.
4. **Complete sequence edge cases.** Decide whether range slicing must support lengths beyond the signed-long resolution limit, and add boundary tests for every sliceable type.
5. **Choose the object-model scope.** Decide whether user-defined classes, general attribute access, descriptors and full container/string method surfaces are project goals. Until then, keep unsupported constructs explicit.
6. **Consider Java interop normalization.** If `Engine`/runtime values are intended to accept arbitrary Java callers, define canonical accepted Java types and conversion rules before adding normalization.
7. **Decide on eager function validation.** If rejected source must fail before any program output, add a preflight phase that validates all function bodies before execution.
8. **Improve runtime edge-case coverage.** Add repr-cycle tests, source-level range/slice/type edge cases, placeholder-builtin tests and friendly JVM-limit diagnostics.
9. **Make conformance reproducible.** Checksum the downloaded CPython archive, verify all supported platform archives and compare exception outcomes as well as stdout if that is the desired conformance contract.
10. **Improve performance attribution.** Add a generic `invokedynamic` intrinsic baseline and keep global-call optimization as a separately benchmarked change; global reads already use switch points.
11. **Decide the `id()` contract.** Either implement a stable identity abstraction with explicit lifetime/uniqueness guarantees or retain/document the deliberate approximation.

## 11. Documentation and stale-comment cleanup

- Add `FormattingIntrinsicTest` to the test inventory (it is referenced in coverage notes but omitted from the original test-class list).
- Remove stale source/test comments that say method keyword arguments or `str.format` keyword fields are unsupported. In particular, re-check the commented fixed-arity-builtin keyword restriction in `FunctionSupport.reorderKeywordArguments`.
- Keep builtin availability documentation precise: the README's implemented builtin list is substantially aligned with the implementation; placeholders such as `isinstance`/`issubclass` must not be presented as working builtins.
