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
3. `invokedynamic` links dynamic operators, comparisons, item operations, iteration, global access, attribute reads, function definitions, function calls and method calls.
4. Lists, dictionaries and mutable sets are owner-thread-confined runtime objects. Frozen sets are immutable values readable from any thread. Generators and external iterators are owner-thread-confined. Tuples, ranges and slices are immutable value objects.
5. Python equality, hashing etc. are implemented by runtime intrinsics, not by substituting Java `equals`/`hashCode` for Python semantics.
6. Unsupported syntax is rejected with located diagnostics where the relevant compiler path detects it. Some unsupported AST forms are rejected later by bytecode generation.
7. Generator functions suspend with the OpenJDK Continuation internal API. Generator use requires the JVM module-opening option documented below.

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
                                     ├─ imports: ImportSupport
                                     ├─ sequence unpacking: UnpackSupport
                                     ├─ function calls: FunctionSupport
                                     ├─ attributes: AttributeSupport
                                     ├─ method calls: MethodSupport
                                     ├─ generators: PyGenerator / ContinuationSupport
                                     ├─ foreign operations: ForeignIntrinsics
                                     │    └─ ForeignPythonRuntime (JEP) -> CPython SubInterpreter
                                     └─ intrinsic/type-switch dispatch: SpecializationSupport
                                          └─ engine.Specializer (ASM)
```

### 1.1 Source packages

| Package | Current contents |
|---|---|
| `grammar.antlr` | ANTLR lexer/parser sources and `PythonLexerBase` |
| `ast` | AST records, `ASTBuilder`, `ASTPrinter`, literal decoding and syntax exceptions |
| `engine` | `Engine`, `BytecodeGenerator`, `ScopeAnalyzer`, `Specializer`, class-file version and semantic diagnostics |
| `rt` | `RT`, `ModuleContext`, function/global/method/import/attribute and unpacking support, runtime values, generators, foreign objects, iterators and builtins |
| `rt.intrinsic` | `@Intrinsic` entry points and helpers for arithmetic, comparisons, containers, items, iteration, unpacking, ranges, sets, strings, formatting, math, truthiness and types; `GeneratorIntrinsics` supplies generator methods |
| `rt.error` | Python exception classes and `UnimplementedFeatureError` |
| `perf` | JMH benchmarks and benchmark Python programs |

### 1.2 Compilation and generated code

- `Engine.compile` generates a `Script` class with a static `__main__` method; `Engine.run` is the Java API for running source or an AST.
- `RT.defineClass` creates a private `FunctionClassLoader` for generated classes. The loader carries its `ModuleContext` and the `Dictionary` mapping function-definition sites to AST nodes.
- Module-level code and the script class are generated eagerly. Function bodies are generated on first call and cached in shared `PyFunction.Code` state.
- Dynamic operations are linked through bootstraps in `RT`; list/dict/set display construction and some tuple construction are emitted as direct JVM operations.
- Function-call sites use a bounded polymorphic inline cache and degrade to an array-based megamorphic path. Method-call sites resolve intrinsic-backed methods and cache successful resolutions behind receiver guards.
- Return-type specialization exists for selected builtins, including `hash`, `len`, `repr`, `str`, `type`, `bool`, `int` and `float`.
- A function containing `yield` is compiled as a generator factory: calling it creates a `PyGenerator` without executing the body. The body resumes on the first iteration/resume operation and suspends at generated calls to `PyGenerator.yieldValue`.

## 2. Runtime values and representation [IMPLEMENTED / PARTIAL]

| Python concept | Current representation | Status and notes |
|---|---|---|
| `None` | `PyNone.INSTANCE` | [IMPLEMENTED] singleton |
| `bool` | `Boolean` | [IMPLEMENTED] |
| `int` | `Long` when it fits, otherwise `BigInteger` | [IMPLEMENTED] normalized arithmetic values |
| `float` | `Double` | [IMPLEMENTED] arithmetic and supported conversion subset |
| `str` | `String` | [PARTIAL] code-point-aware length, iteration, indexing, slicing, conversion, formatting and selected methods |
| `tuple` | sealed `PyTuple` (`PyTuple1..4`, `PyTupleN`) | [IMPLEMENTED] core immutable operations, including slicing |
| `list` | `PyList<E>` | [IMPLEMENTED] core mutable operations and selected Python methods |
| `dict` | `PyDict<K,V>` | [IMPLEMENTED] core mapping operations and selected Python methods |
| dict views | `PyDictView` (`KEYS`, `VALUES`, `ITEMS`) | [IMPLEMENTED] live `dict_keys`, `dict_values` and `dict_items` views with iteration, length, truthiness, membership, repr and supported equality/hash behavior |
| `set` / `frozenset` | `PySet<E>` | [IMPLEMENTED] mutable and frozen forms; insertion-order iteration in Orvet and the supported methods/operators described below |
| Python function | `PyFunction` / shared `PyFunction.Code` | [IMPLEMENTED] lazy compilation, captures, defaults and keyword binding |
| foreign Python object | `PyForeignObject` | [PARTIAL] wraps non-primitive Python objects (modules, classes, instances, callables, etc.); operations delegate to CPython |
| `range` | sealed `PyRange`: `PyRangeSmall` or `PyRangeBig` | [PARTIAL] dedicated immutable sequence; see §2.4 |
| `slice` | `PySlice` | [IMPLEMENTED] start/stop/step resolution against supported sequence lengths |
| type object | `PyType` enum for Orvet builtins | [PARTIAL] Orvet built-in type objects; `type(foreign_object)` returns the actual foreign Python type object |
| iterators | nested `PyIterator` implementations | [IMPLEMENTED] internal iteration for tuple, string, list, dict, dictionary views, sets, frozensets, ranges, generators and the implemented iterator builtins |
| generator | `PyGenerator` | [IMPLEMENTED] lazy generator functions, yield expressions, iteration, `send`, `throw` and `close`; see §2.6 |

### 2.1 Representation invariants

- `BigInteger` arithmetic results are normalized to `Long` whenever the value fits.
- `PyTuple` uses fixed records for one to four elements and `PyTupleN` for the empty tuple and larger tuples. The empty tuple is shared.
- `PyRangeSmall` stores start/stop/step/length as `long`; `PyRangeBig` stores them as `BigInteger`.
- `PySlice` stores start/stop/step as runtime values; omitted components are represented by `PyNone.INSTANCE`.
- Runtime values and container contents reject Java `null`. `null` is reserved for internal states such as an unbound global, absent dictionary lookup result or exhausted iterator.
- `PyDict.get` returns Java `null` for an absent key; stored values cannot be Java `null`.
- `PyList`, `PyDict` and mutable `PySet` record the creating thread and reject access from another thread with `PyRuntimeError`. They are not synchronized concurrent collections.
- External iterators, including `PyGenerator`, are also owner-thread-confined. Internal iterators used within a script need not carry an owner thread.
- `ModuleContext` globals use a separate concurrency mechanism: the global map is a `ConcurrentHashMap`, and cell values have volatile visibility with switch-point invalidation on rebinding.

### 2.2 Java interop views

- `PyList` does not implement `java.util.List`; it exposes an `asJavaList()` adapter/view.
- `PyDict` does not implement `java.util.Map`; it exposes an `asJavaMap()` adapter/view.
- `PySet` does not implement `java.util.Set`; it exposes an `asJavaSet()` adapter/view.
- `PyTuple` exposes `asJavaList()`.
- Python-visible equality is routed through `ComparisonIntrinsics`, not storage-class Java equality.
- There is no general Java-to-Python normalization boundary. Java entry points expect canonical Orvet values; unsupported Java values raise `PyUnconvertibleError` (a `PyTypeError` subtype) when an operation or foreign call needs a Python representation.

### 2.3 Lists, dictionaries, tuples, sets and frozensets [IMPLEMENTED core operations; selected methods]

**Lists.** `PyList` is array-backed and grows by approximately 1.5×. Python-facing operations include length, integer indexing with negative indices, assignment/deletion, slicing, slice assignment/deletion, concatenation, repetition, in-place `+=`/`*=`, membership, equality/ordering, truthiness and repr. The exposed methods are `append`, `clear`, `copy`, `count`, `extend`, `index`, `insert`, `pop`, `remove`, `reverse` and `sort`. `sort` currently takes no arguments and orders elements using Python less-than comparison. The iterator reads the current list size at each `next`, so mutations can affect an ongoing iteration.

**Dictionaries.** `PyDict` stores entries in insertion order using parallel key/value/hash arrays and an open-addressing index with perturbation probing and tombstones. Implemented operations include length, lookup, assignment, deletion, membership, equality, truthiness, repr and key iteration. Replacing the value for an equal key retains the original key object and position; deleting and reinserting appends the key at the end. Iteration permits value replacement but detects key-set/size changes and then fails with `PyRuntimeError`. The exposed methods are `clear`, `copy`, `get`, `pop`, `popitem`, `setdefault`, `update`, `keys`, `values` and `items`; the dictionary type object exposes `fromkeys`. `update` accepts a dict or an iterable of two-element pairs. The three view methods return live `PyDictView` objects: they reflect later value/key changes, support iteration, `len`, truthiness and membership; keys/items have set-like equality, while values views compare by identity.

**Sets and frozensets.** `PySet` is the runtime set for both Python types, backed by an open-addressing hash table with tombstones and insertion-order iteration (an Orvet guarantee, not a Python language guarantee). A mutable set is owner-thread-confined; iterators detect structural mutation. `pop()` removes the element at the lowest probe-table slot. A frozen set (`ownerThread == null`, created by `PySet.frozen()` or the `frozenset()` builtin) is immutable, readable from any thread, has set equality and an order-independent hash, so it can be used as a dictionary key; the non-mutating operations preserve the frozen status of their receiver, while augmented assignment on a frozen set falls back to the binary operator and produces a new frozen result. `set()` and `frozenset()` each accept zero or one iterable argument. Set displays such as `{1, 2}` are compiled left-to-right into a fresh set; `{}` remains an empty dictionary. Set comprehensions (§6.1) build their accumulator with the same `newSet` intrinsic. `SetIntrinsics` implements membership, equality, ordering/subset relations, `|`, `&`, `^`, `-` and their augmented forms, plus the supported methods: the single shared method table exposes `add`, `clear`, `copy`, `difference`, `difference_update`, `discard`, `intersection`, `intersection_update`, `isdisjoint`, `issubset`, `issuperset`, `pop`, `remove`, `symmetric_difference`, `symmetric_difference_update`, `union`, `update` and `__contains__` to both types; the mutability checks of `PySet` reject the mutating ones on a frozen receiver, and the non-mutating ones return frozen results for a frozen receiver.

**Tuples.** Tuple storage and core operations include size, integer indexing, slicing, unpacking, concatenation, repetition, equality, hashing, ordering, membership, iteration and repr. Tuple displays compile. Very large tuple concatenation/repetition remains subject to JVM array/resource limits and is not consistently translated to a Python `MemoryError`-like exception.

### 2.4 Ranges and slices [PARTIAL / IMPLEMENTED for supported operations]

`range(...)` creates an immutable `PyRange`. `RangeIntrinsics` supports one, two or three integer/bool arguments, zero-step validation, length, emptiness, indexing, membership, sequence equality and hashing, lazy small/big iteration, and slicing that returns another range for supported lengths. Construction does not implement a general Python `__index__` protocol. Slicing a range whose length exceeds `2**63 - 1` raises `UnimplementedFeatureError` because slice resolution is limited to a signed-long sequence length.

`PySlice` supports strings, lists, tuples and ranges. Slice-bound normalization handles omitted bounds, negative bounds, positive/negative steps and zero-step `PyValueError`. List slice assignment and deletion are implemented.

### 2.5 Hashing [IMPLEMENTED for canonical values]

- Lists, dictionaries and mutable sets raise `PyTypeError` as unhashable types. Frozensets are hashable using an order-independent aggregate of element hashes. `dict_keys` and `dict_items` views are unhashable; `dict_values` views hash by identity.
- Equal numeric values across bool/int/float representations have compatible hashes.
- Integer and float hashes follow the 64-bit CPython algorithm for supported values.
- Range hashing uses a canonical tuple derived from the sequence; slice hashing uses its `(start, stop, step)` tuple representation.
- `None`, functions and `PyType` objects hash by identity.
- String and tuple hash values are implementation details; tests should not assert exact values unless testing the algorithm.
- Hashing a non-canonical Java object raises `PyUnconvertibleError`. Hashing a foreign object delegates to CPython and preserves Python's unhashable-type errors.

### 2.6 Generators [IMPLEMENTED for generator functions; partial Python protocol]

- A function containing `yield` is marked as a generator function during AST construction. Calling it creates a `PyGenerator`; the body does not execute until the generator is resumed.
- `Stmt.Yield` and `Expr.Yield` compile to `PyGenerator.yieldValue`. A bare `yield` produces `PyNone.INSTANCE`; a yield expression evaluates to the value supplied by the next `send()`/`next()` resume.
- `PyGenerator` uses `ContinuationSupport`, the only class that accesses `jdk.internal.vm.Continuation` and `ContinuationScope`. Generator execution is confined to the thread that created the generator.
- Implemented generator operations are iteration/`__next__`, `send`, `throw` and `close`. `throw()` currently accepts exactly one exception instance or builtin exception constructor; multi-argument legacy forms are not supported.
- A generator body that raises `StopIteration` is translated to `PyRuntimeError` (`generator raised StopIteration`), preventing it from being mistaken for normal exhaustion.
- `close()` injects `GeneratorExit` at the suspended yield, allowing `finally` blocks to run. If the generator yields again while handling close, `RuntimeError` is raised. A generator that catches `GeneratorExit` and returns exposes its return value from `close()`.
- Generator objects participate in iterator dispatch and are handled by `next`, `iter`, `list`, `tuple`, `sum`, `enumerate`, `filter`, `map`, `zip`, comprehensions and `for` loops where the underlying operation supports iteration.
- The generator object is not automatically finalized by garbage collection. Callers must explicitly use `close()` when deterministic cleanup is required.
- This is not full generator support: `yield from`, generator expressions, asynchronous generators and `async`/`await` are not implemented. `yield` is rejected outside a function and inside a comprehension.
- Running a script containing `yield` requires the JVM option `--add-opens=java.base/jdk.internal.vm=ALL-UNNAMED`. The runtime checks for access before the first generator is used and reports the required option if unavailable.

## 3. Functions, calls, globals and scopes [IMPLEMENTED with lazy body compilation]

### 3.1 Function parameters and argument binding

User-defined functions support:

- positional-or-keyword parameters and defaults;
- positional-only parameters declared before `/`;
- keyword-only parameters declared after a bare `*` or after `*rest`;
- one `*rest` parameter, collected into a `PyTuple`;
- one trailing `**kwargs` parameter, collected into a fresh `PyDict` per call;
- keyword calls, including mixed positional/keyword calls.

Default expressions are evaluated once per `def` execution and stored in `PyFunction.defaults`. They are bound at call time when omitted. A function's recursive name is resolved through `self`, not captured, unless the enclosing binding of that name is a cell, in which case the cell is captured like any other free variable and a rebind of the name is visible inside the function. Captured locals and captured parameters that their owning function can reassign are captured through a `PyCell` (see §3.4); the object stored in a captured binding is not made mutable by the capture, captured object mutation is allowed as before.

[NOT IMPLEMENTED] `*args`/`**kwargs` unpacking at the call site (for example `f(*items)` or `f(**mapping)`) remains rejected. This is distinct from defining `*rest` and `**kwargs` parameters, which are implemented.

Generator functions use the same parameter-binding and closure machinery. Their body is lazily resumed rather than run during the function call; see §2.6.

### 3.2 Function call sites [IMPLEMENTED]

- Calls use `invokedynamic` and `RT.bsmCall`.
- `FunctionCallSite` keeps a bounded polymorphic guard chain (`MAX_DEPTH = 4`) and then switches to a megamorphic array-based path.
- The call site validates arity, binds positional/keyword arguments, adapts `*rest`, reorders named arguments and fills defaults.
- Keyword-rest calls receive a fresh `PyDict` through `KeywordRestAdapter`.
- Arguments are evaluated before the arity check. Failed calls and exceptions do not permanently poison a call site.
- `PyFunction.call(Object...)` uses the megamorphic path. `createDirectMethodHandle` binds captures/self and adapts rest arguments.
- There is no specialized global-call path; the VM removes guards if the global value does not change too many times.

### 3.3 Method calls [PARTIAL: intrinsic-backed dispatch, including keyword binding]

`obj.name(...)` is supported for a narrow set of receiver types and methods. `RT.bsmMethodCall` passes positional and keyword argument metadata to `MethodSupport.MethodCallSite`. The method site uses the same argument-reordering/default adapters as function calls, and binds keyword arguments to the declared method parameter names. The receiver is treated as the bound `self` parameter.

This path supports keyword calls such as `text.find(sub="x")`. `str.format` is registered with variadic positional and keyword-rest support, so replacement fields can be supplied as named arguments (for example, `"{name}".format(name="Ada")`). Missing fields still raise `PyKeyError`.

On a `PyForeignObject`, attribute reads use Python normal lookup (including descriptors and module `__getattr__`), and method calls are attribute lookup followed by the ordinary call machinery; foreign bound methods and callable instances therefore work.

On Orvet-native values, general attribute reads/writes, descriptors and methods outside the explicit intrinsic tables remain unsupported. Generators expose the methods registered in `GeneratorIntrinsics` (`__iter__`, `__next__`, `close`, `send` and `throw`).

`str.format` supports automatic/manual positional fields, `!r`/`!s`/`!a`, item lookup, escaped braces and one nested format-spec replacement level; attribute access in fields remains unsupported.

### 3.4 Globals and local scopes

`ModuleContext` owns global cells in a `ConcurrentHashMap`. A cell starts with the builtin value for that name, if any, or an unbound (`null`) value. A module assignment updates the cell and shadows the builtin. `GlobalSupport` optimizes reads with a `SwitchPoint`-guarded constant value; rebinding invalidates it, and after repeated invalidations the site falls back to a volatile cell read.

`ScopeAnalyzer` collects locals/parameters/child scopes, resolves free variables to captures or module globals, selects the captured bindings that are stored in cells and checks definite assignment. Assignments bind a name for the whole function (no block scoping). Captures propagate through intermediate functions. Mutual recursion between nested functions is rejected; self recursion works through `self`.

Captured bindings that the owning function can reassign (a captured parameter assigned at least once, a captured local assigned more than once, or any captured binding assigned inside a loop) are stored in a `PyCell` (`rt/PyCell.java`) instead of a plain slot, so every closure observing the binding reads its current value at call time. The selection is conservative. A binding can be cell-backed even when all its assignments happen before the closure that captures it is created. Ordinary captures keep passing the value itself, and functions without cell-backed captures keep the same generated bytecode and calling convention.

The analysis exposes `cells` (locals of the function stored in cells) and `cellFrees` (free variables whose owning function stores the binding in a cell) per function; `cellFrees` is computed by walking up the scope tree to the first scope declaring the name as a local, so intermediate functions forward the same cell even if they never read it. The bytecode generator initializes owned cells in the function prologue (a cell parameter wraps the incoming value), dereferences cells on reads, writes through `PyCell.set` on every assignment path (assignment, augmented assignment, walrus, loop targets, unpacking, function-definition bindings, imports), and forwards cell bindings unchanged when creating nested functions. A function whose own name is a cell free variable captures the cell instead of using the `self` slot.

A cell is confined to its owner thread: `PyCell.get`/`set` raise `PyRuntimeError` when called from another thread, so invoking a cell-backed closure from another thread raises a Python `RuntimeError`, while closures without cells keep their cross-thread behavior. Java `null` stays an internal marker of an uninitialized cell: `PyCell.set` and the value-taking constructor reject `null`, and the definite-assignment analysis guarantees that generated code fills a cell before a valid read. `nonlocal` remains unsupported (an assignment inside a nested function makes the name local to it), and the capture-at-definition and definite-assignment checks (including the rejection of unassigned captures, exception aliases and list/set/dict comprehension iteration variables) are unchanged. Generator-expression iteration variables are locals of their synthetic generator function and can be captured through a cell.

### 3.5 Compilation and diagnostic timing [PARTIAL]

Normal `Engine.compile`/`Engine.run` execution still generates the script class and module-level code eagerly and function bodies on first call; nested scopes are registered when their enclosing function is generated. Consequently, diagnostics in never-called function bodies may not be reported before execution, and diagnostics in called functions may appear after the script has produced output. The optional `Engine.analyze` API analyzes the complete script without execution, while `Engine.compileTheWorld` compiles all function bodies before execution. These APIs provide explicit preflight paths, but normal `run` does not invoke them automatically.

## 4. Builtins [PARTIAL]

### 4.1 Implemented entry points

Implemented plain builtin functions are:

`abs`, `all`, `any`, `ascii`, `bin`, `callable`, `chr`, `divmod`, `enumerate`, `filter`, `format`, `hash`, `hex`, `id`, `iter`, `len`, `map`, `max`, `min`, `next`, `oct`, `ord`, `pow`, `print`, `repr`, `reversed`, `round`, `sorted`, `sum` and `zip`.

Implemented built-in type objects/constructors are:

`bool`, `dict`, `float`, `frozenset`, `int`, `list`, `range`, `set`, `slice`, `str`, `tuple` and `type`.

These are implemented entry points, not a promise of complete CPython argument or keyword semantics. In particular, `iter(callable, sentinel)` remains unimplemented; see §4.3.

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
- `str` has a default empty-string argument, so `str()` returns `""`; it accepts one object argument.
- `list` and `tuple` constructors accept zero or one source argument.
- `dict` accepts zero or one source plus keyword entries.
- `range` accepts one to three arguments.
- The `format` builtin accepts one or two positional arguments. This is separate from the `str.format` method, which accepts named replacement-field arguments.
- `enumerate` accepts an optional `start` argument; `map` and `zip` support `strict=`; `next` accepts an optional default value.

The generic function-call binder handles declared parameter names and keyword-rest metadata. `**` call-site unpacking remains unsupported.

### 4.3 Registered but unimplemented builtins

The registry also contains placeholders that resolve to `UnimplementedFeatureError` when called. They include:

- iterator/async helpers: `aiter`, `anext`;
- types: `bytearray`, `bytes`, `complex`, `frozendict`, `memoryview`, `object`;
- class/descriptor helpers: `classmethod`, `property`, `staticmethod`, `super`;
- attribute/introspection helpers: `delattr`, `dir`, `getattr`, `globals`, `hasattr`, `locals`, `setattr`, `vars`;
- execution/I/O helpers: `breakpoint`, `compile`, `eval`, `exec`, `help`, `input`, `open`, `__import__`;
- `sentinel` (Python 3.15).

`isinstance` and `issubclass` are also registered but have no implementation yet. They are not supported builtins. An unknown name still raises `PyNameError`.

Builtin implementation lookup is lazy: a registered function resolves its `$name$` intrinsic or `_<name>_` helper on first call. A registered-but-unimplemented builtin therefore fails only when called.

`iter(callable, sentinel)` is a specific unsupported form of the otherwise implemented `iter(iterable)` builtin; it raises `UnimplementedFeatureError`.

## 5. Intrinsics and specialization [IMPLEMENTED]

Intrinsic entry points are public static methods annotated `@Intrinsic`, with names such as `$add$` or `$getItem$`.

| Class | Responsibilities |
|---|---|
| `ArithmeticIntrinsics` | numeric/string/tuple/list/set/frozenset arithmetic and bitwise operations, unary operations, shifts and augmented assignment |
| `ComparisonIntrinsics` | equality, inequality, ordering, set/frozenset subset comparisons, comparison chains, identity comparisons and identity-or-equality helper |
| `HashingIntrinsics` | hashes for supported canonical values and explicit NaN policy |
| `TupleIntrinsics` | tuple factories, size/get/concat/repeat/membership/slicing/count/index |
| `ListIntrinsics` | list construction, size/get/set/delete/concat/repeat/in-place operations/membership/slicing |
| `DictIntrinsics` | dict construction, size/get/set/delete/membership/equality, dictionary views and selected dict methods |
| `SetIntrinsics` | `set`/`frozenset` construction helpers, membership, equality, ordering, binary/in-place operations and the shared method table |
| `ItemIntrinsics` | `len`, generic get/set/delete item, index conversion and subscripting |
| `RangeIntrinsics` | range construction, size/empty/get/membership/slicing/iteration/equality support |
| `TypeIntrinsics` | `type`, `bool`, `int` and `float` conversions |
| `ContainmentIntrinsics` | generic containment dispatch |
| `TruthinessIntrinsics` | truthiness (including empty/non-empty sets, frozensets and dictionary views) and logical not |
| `IteratorIntrinsics` | iterator creation and next-element dispatch for supported native iterables, including dictionary views, sets and frozensets |
| `UnpackIntrinsics` | fixed-size and starred sequence-unpacking operations, including iterator fallbacks |
| `StringIntrinsics` | `str`/`repr`, string operations and method entry points, with Latin-1 fast paths |
| `FormattingIntrinsics` | printf-style `%` string formatting and PEP 3101 format-value/replacement-field handling; shared by `StringIntrinsics` and the `format` builtin |
| `GeneratorIntrinsics` | generator method table and protocol entry points for `__iter__`, `__next__`, `close`, `send` and `throw` |

`IntrinsicSupport` holds shared non-intrinsic helpers (canonicality checks, value normalization and type names) that the specializer never rewrites. Foreign slow paths are implemented separately by `rt.ForeignIntrinsics`, which delegates supported protocols to the owning CPython runtime.

### 5.1 Specializer and type-switch cache

`engine.Specializer` reads intrinsic class files with ASM. It builds hidden nestmate classes containing copied intrinsic bodies, rewrites eligible type-switch call sites to `RT.bsmTypeSwitch`, and rewrites calls to other intrinsic methods into `invokedynamic` linked by `RT.bsmSpecialize`. `SpecializationSupport` caches immutable factory maps per intrinsic class with `ClassValue`; each intrinsic linkage creates its own hidden class and `ConstantCallSite`.

Generic intrinsic bodies define behavior for supported canonical inputs. The specializer expects supported type-pattern switches, a default arm unless cases are exhaustive for a sealed selector, and no direct intrinsic self-recursion. Non-canonical input handling is not uniform.

### 5.2 JDK/class-file coupling

The Maven compiler targets Java release 25. `ClassFileVersion` chooses generated bytecode class-file version from the running JDK feature version, with special handling for a detected Valhalla preview class-file marker on JDK 28+. The type-switch rewrite depends on `javac` pattern-switch lowering; `IntrinsicShapeTest` checks selected bytecode shapes.

## 6. Language subset

### 6.1 Compiled constructs

- Statements/control flow: expression statements, `pass`, `return`, `break`, `continue`, `assert`, assignment/chained assignment, `if`/`elif`/`else`, `while`, `for`, loop `else` and `global`.
- Exceptions: `raise expr`, `try`/`except`, `except ... as name` aliases, `else` and `finally`; see §7.
- Functions: nested `def`, closures, recursion, defaults, positional-only `/`, bare `*` keyword-only parameters, `*rest`, `**kwargs`, positional calls and keyword calls.
- Generators: generator functions, `yield value`, bare `yield`, yield expressions, lazy execution, generator iteration and the supported `send`/`throw`/`close` protocol; see §2.6.
- Lambdas: `lambda params: body` expressions.
- Expressions: numeric arithmetic, floor division, modulo, exponentiation, bitwise operators, shifts, comparisons/chains, membership, `and`/`or`/`not`, conditional expressions, walrus operator and truth-value testing.
- Comprehensions: list, set and dictionary comprehensions with multiple `for` clauses, `if` filters, and tuple/list-style or starred targets. They are desugared in the AST builder into an `Expr.BlockExpr` that declares the accumulator and the iteration variables as block-local names, with ordinary `for`/`if` statements and one `Stmt.Collect` per element; the first iterable is evaluated in the containing scope, and assignment expressions inside a comprehension bind in the containing scope and obey the PEP 572 restrictions (no walrus in a comprehension iterable, no rebinding of an iteration variable).
- Containers/sequences: list/dict/tuple/set displays, `set()` and `frozenset()` constructors, indexing, supported slicing, list slice assignment/deletion, dictionary views, concatenation and repetition. There is no frozenset literal; use `frozenset(iterable)`.
- Iteration: strings, lists, tuples, dictionaries, dictionary views, sets, frozensets, ranges and generators. `iter(iterable)` is implemented; `iter(callable, sentinel)` remains unimplemented.
- Iterator builtins: `enumerate`, `filter`, `map`, `next`, `reversed` and `zip`, with the limitations described in §4.
- Method calls: `obj.name(...)` for the intrinsic-backed method tables in §3.3/§7; keyword arguments bind to declared method parameters. On foreign Python objects (§9), a method call is a Python attribute lookup followed by the ordinary call machinery.
- Attribute reads: `obj.name` is compiled to an `getAttribute` invokedynamic. On foreign Python objects it performs Python attribute lookup (including descriptors and module-level `__getattr__`) and exposes the result through the foreign conversion boundary. On Orvet-native values it still reports an unsupported attribute, except for the explicit method-call tables.
- Imports: `import module`, `import module as alias` and comma-separated lists, including dotted names; see §9.
- String formatting: printf-style `%` formatting is implemented for `s r a c d i u f F e E g G x X o %%`, flags `-+ 0#`, width, precision, `*` width/precision and `%(key)s` mapping keys restricted to `PyDict`. `str.format` and the `format` builtin are described in §3.3 and §4.2.
- F-strings (PEP 498 / PEP 701 syntax supported by the parser): adjacent ordinary/formatted literals, expressions from the supported expression subset, `!s`/`!r`/`!a` conversions, nested replacement fields in format specifications, and debug (`=`) fields with preserved source whitespace. Bytecode generation uses `StringConcatFactory`; each concatenation site is limited to 200 replacement fields, and text-only f-strings fold to ordinary string literals.

### 6.2 Front-end rejections and unavailable constructs

The AST builder rejects unsupported syntax with source location. Current unsupported categories include:

- generator expressions;
- `yield from` (ordinary `yield` and yield expressions are implemented inside generator functions; see §2.6);
- star expressions/unpacking in call arguments (`*args`/`**kwargs`), and `{**...}` dict displays; starred sequence-unpacking assignment and `for` targets remain supported;
- duplicate keyword names, annotations, type parameters/type aliases and decorators;
- classes, `with`, `from ... import ...`, relative imports, `nonlocal`, `match`;
- exception constructs outside the supported subset: bare `raise`, `raise ... from ...` (exception chaining), `except*`, dynamic exception expressions and non-builtin names in `except` clauses and `except ()`; a bare `except` that is not the last handler is a syntax error;
- async/await constructs and asynchronous generators;
- attribute assignment and deletion (`obj.attr = value`, `del obj.attr`; attribute *reads* are supported as described in §6.1);
- `del name`, matrix multiplication, t-strings, bytes, imaginary literals, unsupported escapes and lone-surrogate escapes.

Sequence-unpacking assignment and `for` targets (tuple-style, list-style, nested and starred) are supported. Fixed-size and starred unpacking have dedicated `UnpackIntrinsics`/`UnpackSupport` paths, with native tuple/list fast paths and iterator fallbacks. `*`/`**` call-site unpacking and starred tuple/list displays remain rejected by the AST builder.

## 7. Runtime exceptions and semantic divergences [IMPLEMENTED for the supported subset]

The recognized builtin exception runtime classes include `PyArithmeticError`, `PyAssertionError`, `PyAttributeError`, `PyBaseException`, `PyEOFError`, `PyException`, `PyIndentationError`, `PyIndexError`, `PyImportError`, `PyKeyError`, `PyLookupError`, `PyMemoryError`, `PyModuleNotFoundError`, `PyNameError`, `PyNotImplementedError`, `PyOverflowError`, `PyRecursionError`, `PyRuntimeError`, `PyStopIteration`, `PySyntaxError`, `PySystemExit`, `PyTypeError` and `PyValueError`, plus `PyZeroDivisionError`. `PyGeneratorExit` is also present for generator closing. `PyUnconvertibleError` is a `PyTypeError` subtype. Not every class is raised by supported source constructs. Source-level `raise` and `try`/`except`/`else`/`finally` are implemented natively on the JVM exception mechanism, without Python exception type objects, an active-exception stack or runtime completion states:

- `raise expr` evaluates the expression and calls `RT.toThrowable`. Existing `Throwable` values are propagated; a builtin exception-constructor function is invoked with no arguments to create its exception instance; other values raise `PyTypeError("exceptions must derive from BaseException")`.
- The builtin exception constructors (`ValueError("invalid value")`, ...) are ordinary builtin callables backed by the Java constructors; the message is converted with `str()` and defaults to the empty string. Full `BaseException.args` compatibility is postponed.
- Each `except` clause is one or several JVM exception table entries catching the runtime class of the Python exception (an exception tuple registers several entries sharing one handler); Java inheritance provides the Python subclass matching (`except ArithmeticError` catches `PyZeroDivisionError`). A bare `except` catches `PyBaseException` and must be the last handler. Exception names are restricted to the statically recognized builtin exceptions (see `BuiltinExceptions`).
- The `else` block runs only on the normal completion path of the protected body; exceptions raised by a handler body or by the `else` block are not caught by the handlers of the same `try`, but stay protected by enclosing tries and finalizers.
- The `finally` block is generated javac-style: a copy of the finalizer is emitted inline on the normal completion path and in a catch-all handler that preserves and rethrows the throwable; `return`/`break`/`continue` exiting the try emit their own copies from innermost to outermost finalizer. The exception table ranges are split around the copies of the own finalizer of each try, so an exception thrown by a finalizer never executes that same finalizer again and never reaches a handler of the same try, while enclosing finalizers still protect the copies.
- An `except ... as name` alias is a local binding registered by the scope analysis and deleted (in the data-flow model) after its handler: using it afterwards is rejected, capturing it in a nested function is rejected. At module level the alias is a global binding that is not cleared, so an external Java inspection can still observe it after the handler.
- `return`, `break` and `continue` inside a `finally` block are semantic errors, even when the `break`/`continue` would target a loop declared inside the finalizer; this is deliberately stricter than CPython 3.14, which only emits a `SyntaxWarning`.
- A generator that raises `StopIteration` from its body is terminated and the exception is translated to `PyRuntimeError("generator raised StopIteration")`. Normal generator completion raises `StopIteration` through the Python-facing iterator protocol and can carry the function body's `return` value.

Uncaught runtime exceptions propagate out of `Engine.run` with their type and message, except an escaping `PySystemExit`, which `Engine.run` treats as normal termination. Python-style traceback formatting is not implemented (`Main` reports `orvet: <message>`).

`UnimplementedFeatureError` is a Java-side signal for valid operations the runtime does not implement. Examples include missing builtin implementations, `iter(callable, sentinel)`, selected huge operations, unsupported range-slicing sizes and output-file handling in `print`. **`%` string formatting is implemented and must not be listed as an unimplemented feature.** `PyUnconvertibleError` is a dedicated `PyTypeError` subtype used when a Java value has no Orvet/Python representation (for example, when converting arguments for a CPython call or hashing a non-canonical value). Some allocation/resource failures still escape as raw JVM errors.

Known deviations/limits:

- `str(exception)` returns the exception message and `repr(exception)` returns `ClassName('message')`; `BaseException.args` handling is postponed.
- `id()` synthesizes a value from Java identity hash codes; CPython identity and uniqueness semantics are not guaranteed.
- Equality and membership at the foreign boundary have an explicit fallback for unconvertible Java-side operands: `==` and identity-or-equality return false, `!=` returns true, and membership returns false instead of attempting to pass the unsupported value into CPython.
- Very large tuple concatenation/repetition can fail through JVM array/resource errors rather than a Python `MemoryError`-like exception.
- Diagnostics in function bodies are delayed by lazy compilation.
- Java-to-Python normalization is absent; intrinsics expect canonical runtime representations.
- `float ** float` uses `StrictMath.pow` after CPython-like special cases; the final bit can differ from CPython's platform libm result.
- String `repr` printability follows JDK Unicode tables, not a separately pinned CPython Unicode database.
- Slicing a `PyRange` with more than `2**63 - 1` elements raises `UnimplementedFeatureError`.
- NaN hashing derives from raw double bits, whereas CPython 3.10+ hashes NaN by object identity. NaN equality remains false; dict lookup is identity-or-equality.
- `str.format`/`format()` type `n` uses C-locale behavior rather than locale-aware formatting. Format widths/precisions outside supported numeric/allocation limits can raise `PyValueError` or `UnimplementedFeatureError` rather than matching CPython's allocation failure behavior.
- `str.format` supports named replacement fields when supplied as method keyword arguments; a missing field still raises `PyKeyError`. Attribute access in replacement fields remains unsupported.
- Generators depend on the non-public OpenJDK Continuation API and require `--add-opens=java.base/jdk.internal.vm=ALL-UNNAMED`; they are confined to their creating thread and are not automatically closed by garbage collection.

## 8. Build and toolchain [IMPLEMENTED; corpus update profile available]

- Maven coordinates: `com.github.forax.orvet4j:orvet4j:0.1`.
- Maven compiler plugin 3.16.0 with `<release>25</release>`.
- ANTLR 4.13.2; ASM and ASM-util 9.11.1; JUnit Jupiter 5.14.3; JEP (`org.ninia:jep`) 4.4.0.
- JMH core/annotation processor 1.37; Surefire and Failsafe 3.6.1; Shade plugin 3.6.2.
- The shaded JAR manifest main class is `com.github.forax.orvet.Main`. The launcher accepts a Python script path, `--help`/`-h`, or `--jmh` followed by JMH options.
- Failsafe is bound to `integration-test`/`verify` and runs `ConformanceTestIT`. Use `mvn verify` to execute the Failsafe integration-test lifecycle.
- The `update-corpus` profile clones MicroPython `tests/basics` and `tests/float` at `v1.24.1` and downloads the python-build-standalone CPython 3.14.10 release `20261110`.
- Four OS-activated profiles select Linux x86_64/aarch64 and macOS x86_64/aarch64 archives; the base property is macOS aarch64.
- The profile downloads the CPython archive, extracts it and regenerates committed `.golden` files. No SHA-256 verification of the downloaded archive is configured.
- JEP native libraries built against CPython 3.14.10 are bundled for Linux x86_64 (`src/main/resources/native/linux-x86_64/libjep.so`) and macOS aarch64 (`src/main/resources/native/macos-aarch64/libjep.dylib`), together with the JEP Python package under `native/jep-python/`; `scripts` rebuilds them for other platforms.
- Scripts containing generators require `--add-opens=java.base/jdk.internal.vm=ALL-UNNAMED`. Tests configure this option through Surefire/Failsafe `argLine`.

## 9. CPython foreign object integration [IMPLEMENTED, scoped bridge]

Orvet embeds CPython through JEP to import and use existing Python modules and objects. JEP objects stay private to the runtime package and never escape through the public API. Supported runtime protocols on `PyForeignObject` values are delegated to CPython.

### 9.1 Components

- `ForeignPythonRuntimeContext` provides the execution scope used by `Engine.run()` and by callers that compile separately and invoke code inside `ForeignPythonRuntimeContext.inScope()`. The scope creates its runtime lazily on the first import. At scope exit, isolated mode closes the interpreter; shared mode drops the per-execution runtime wrapper without closing the shared interpreter.
- `ForeignPythonRuntime` owns one JEP `SubInterpreter` per execution scope. Its process-wide initialization resolves CPython (from `orvet.python.home` or a versioned cache, downloading python-build-standalone when needed), loads libpython and the matching JEP native library, and configures JEP/CPython. Each sub-interpreter receives the JEP Python package path, its script directory and optional `orvet.python.path` entries.
- `Engine.Config.shareForeignRuntime` optionally selects a shared JEP `SharedInterpreter` instead of per-execution sub-interpreters. Shared mode reuses interpreter state across executions and fixes the shared interpreter's import path at first creation. If that first script directory is non-null, later shared executions must use the same directory. The default remains isolated.
- `PyForeignObject` wraps non-primitive Python objects (modules, functions, classes, instances, bound methods, containers, iterators and extension objects). It retains Python object identity, exposes `getAttribute`, and lazily adapts callables through `asFunction()`; calling a non-callable value raises `PyTypeError`.
- `ForeignContext` adapts foreign callables as variadic builtin functions with keyword-rest support, allowing CPython itself to bind arguments, apply defaults and validate duplicate or unexpected keywords.
- `ForeignSupport` implements foreign attribute/call dispatch and translates JEP exceptions into Orvet exceptions (`PyTypeError`, `PyAttributeError`, `PyImportError`, `PyValueError`, `PyIndexError`, `PyKeyError`, `PyZeroDivisionError`, and generic `PyException` values retaining unknown Python exception names). Python traceback frames are preserved on the cause.
- `ForeignIntrinsics` provides generic slow paths for foreign arithmetic, unary and in-place operators, shifts and bitwise operators, rich comparisons, truthiness, membership, length, item get/set/delete, iteration, hashing, `str`/`repr`/`format`, `int`/`float` conversion and `type`. Ordinary intrinsic entry points dispatch to these paths for `PyForeignObject` operands.
- `MathSupport` intercepts selected attributes on the imported foreign `math` module and returns native Orvet constants/functions backed by `MathIntrinsics`; unlisted attributes continue through normal CPython attribute lookup.
- CPython-to-Orvet exposure and Orvet-to-CPython conversion live in private methods of `ForeignPythonRuntime` (there is no separate `PythonValueConverter` class). Exact builtin `None`, `bool`, `int`, `float` and `str` values become Orvet values (`bool` is checked before `int`, and large integers become `BigInteger`); other Python objects remain foreign wrappers. String subclasses are accepted by the string exposure path.
- Conversion to CPython supports Orvet primitives, `PyNone`, lists, tuples, dictionaries, ranges and slices. Container conversion is recursive and preserves cycles/repeated references through an identity memo for each invocation; same-runtime foreign objects pass back as their original Python object.
- `AttributeSupport` and `ImportSupport` back `RT.bsmGetAttribute` and `RT.bsmImport`. Imports use CPython's `__import__` machinery, bind the top-level module for plain dotted imports and the leaf module for `import a.b as alias`; `from ... import ...` is not implemented.

### 9.2 Status and known limits

- A run with no imports does not initialize CPython. The first import creates a sub-interpreter on the current thread in the default mode, which becomes its owner thread. Default executions get independent interpreters. With `shareForeignRuntime=true`, executions reuse the shared interpreter subject to its script-directory constraint. Foreign operations from a non-owner thread fail immediately with `PyRuntimeError`.
- Foreign references are tracked with weak references drained during owner-thread operations and closed at runtime shutdown on the owner thread; no `Cleaner` touches JEP objects.
- Supported operations include imports (aliases, comma-separated imports and dotted names), Python attribute reads (including descriptors and module `__getattr__`), calls to foreign callables and callable instances with positional/keyword arguments, and method calls via attribute lookup plus the ordinary call path.
- Foreign arithmetic, unary/in-place operators, rich comparisons, truthiness, membership, length, item access/mutation/deletion and iteration are delegated to CPython. `hash`, `str`, `repr`, `format`, `int`, `float` and `type` use the corresponding Python protocols. Foreign type objects remain `PyForeignObject` instances and are callable.
- Conversion of native lists, tuples, dictionaries, ranges and slices is supported. Foreign objects from another runtime are rejected. Passing an Orvet `PyFunction` as a Python callback is not supported.
- Not implemented: attribute assignment/deletion syntax, `from ... import ...`, relative imports, user-defined classes in Orvet source, and source-level `is` / `is not` comparisons. Imported CPython classes and their instances can still be constructed and used through this bridge.
- CPython distribution/native-library configuration is process-wide. In the default mode each execution has its own sub-interpreter and script-specific import paths, and that interpreter closes with its execution scope. Shared mode reuses the process-wide `SharedInterpreter`, whose lifetime is not bounded by an individual execution scope.
- `ForeignIntrinsicsTest` verifies operation-level delegation. `ForeignPythonRuntimeTest` covers runtime isolation/lifecycle, imports, attributes/callables, conversions and exception translation; these integration tests require a configured CPython distribution (`orvet.python.home` / `ORVET_PYTHON_HOME`).

## 10. Tests and verification

### 10.1 Existing focused test suites

- AST/compiler: `ASTBuilderTest`, `EngineTest`, `FStringTest`, `ScopeAnalyzerTest`, `BytecodeGeneratorTest`, `ConformanceTestIT`, `SpecializerTest`, `SpecializerFixtures`.
- Runtime/functions/globals/foreign: `FunctionSupportTest`, `GlobalCallTest`, `MethodSupportTest`, `PyFunctionTest`, `BuiltinsTest`, `GlobalSwitchPointTest`, `RTTest`, `ForeignIntrinsicsTest`, `ForeignPythonRuntimeTest`.
- Generators: `PyGeneratorTest` and `BytecodeGeneratorTest.GeneratorTest` cover the runtime continuation protocol and its source/compiler integration.
- Values/storage: `PyListTest`, `PyDictTest`, `PyDictViewTest`, `PySetTest`, `PyTupleTest`, `PyNoneTest`, `PyIteratorTest`, `PyRangeTest`, `PySliceTest`, `PyTypeTest`.
- Intrinsics: `ArithmeticIntrinsicsTest`, `ComparisonIntrinsicsTest`, `HashingIntrinsicsTest`, `StringIntrinsicsTest`, `FormattingIntrinsicTest`, `TupleIntrinsicsTest`, `ListIntrinsicsTest`, `DictIntrinsicsTest`, `ItemIntrinsicsTest`, `ContainmentIntrinsicsTest`, `RangeIntrinsicsTest`, `TypeIntrinsicsTest`, `TruthinessIntrinsicsTest`, `IteratorIntrinsicTest`, `SetIntrinsicsTest`, `UnpackIntrinsicsTest`, `IntrinsicShapeTest`.

Iteration is covered by `PyIteratorTest`, `IteratorIntrinsicTest`, `IntrinsicShapeTest`, generator tests and foreign-iterator cases in `ForeignIntrinsicsTest`.

### 10.2 Notable coverage already present

- `FStringTest` covers interpolation, adjacent/raw literals, escapes and newlines, nested expressions and format specifications, `!s`/`!r`/`!a`, debug fields and whitespace, evaluation order, scope analysis and JVM concatenation limits. It also checks the text-only literal fast path and keeps t-strings unsupported.
- `FunctionSupportTest` covers positional-only and keyword-only parameters, defaults, `*rest`, `**kwargs`, closures, polymorphic/megamorphic calls and keyword binding/error cases.
- `BuiltinsTest.KeywordArguments` covers named builtin parameters, `dict` keyword entries, positional-only errors and `print` options.
- `BuiltinsTest` covers `enumerate`, `filter`, `map`, `next`, `reversed` and `zip`, including `map`/`zip` strict mode, iterator ownership and use with generators.
- `FormattingIntrinsicTest` covers named `str.format` fields and nested format specs, including missing-key behavior.
- `MethodSupportTest` covers linking, receiver guards, overload selection and the varargs-signature fallback used by `str.format`.
- `ForeignIntrinsicsTest` covers arithmetic/reflected/in-place protocols, rich comparisons, identity-aware equality, unconvertible operands, membership, mixed operands, length/item operations, slicing/index conversion, iteration, hashing, string/format protocols, `type`, `int`/`float`, exception translation and owner-thread enforcement.
- `ForeignPythonRuntimeTest` covers per-execution sub-interpreter isolation, lifecycle/cleanup, per-run import paths, dotted imports, nested attributes, callable attributes/instances, bound methods, keyword calls, native/foreign conversion, identity preservation, native math replacements and exception handling.
- `PyDictViewTest` covers live view behavior, iteration, membership, equality, hashing and repr; `PySetTest` and `SetIntrinsicsTest` cover mutable set/frozenset storage, methods, operators and hashing. `EngineTest` covers whole-script compilation without executing the module.
- `PyGeneratorTest` covers multiple yields, lazy start, preserved locals, interleaved/nested generators, owner-thread checks, `StopIteration` conversion, `send`, `throw`, `close`, finalizer execution and invalid/reentrant operations.
- `BytecodeGeneratorTest.GeneratorTest` covers source-level generator creation, `for` iteration, captured variables, generator return values, `send`/`throw`/`close`, comprehensions and consumption by iterator builtins.
- `IntrinsicShapeTest` checks representative switch shapes for hashing, tuple, list, containment, iterator, unpacking, truthiness, comparison, arithmetic and string intrinsics.

### 10.3 Remaining verification gaps

1. Generic-versus-specialized equivalence is not systematically tested for every intrinsic. Add cross-checks for all intrinsic methods, especially item/range/type operations.
2. `IntrinsicShapeTest` does not cover `ItemIntrinsics`, `RangeIntrinsics` or `TypeIntrinsics`; tuple concat/repeat positive-switch assertions remain commented out.
3. Add focused `MethodSupportTest` coverage for ordinary method keyword binding, unknown/duplicate keywords, positional/keyword collisions, defaults and error messages. Named `str.format` fields are already covered by `FormattingIntrinsicTest`.
4. Add script-level diagnostics for oversized generated methods and friendly handling of JVM local-slot limits; function-body method-size translation already exists.
5. Re-audit `ConformanceTestIT` on a fresh checkout: document the exact corpus count, skip classification and whether stdout-only comparison remains the policy. Extend comparison to exception type/message if it is still missing.
6. Add SHA-256 verification and cross-platform validation for the downloaded CPython archive in `update-corpus`.
7. Add an isolated JMH baseline for a plain generic `invokedynamic` intrinsic call before attributing gains to specialization.
8. Verify the noted tautological arithmetic assertion and retain a cleanup task only if it remains.

## 11. Work remaining / decisions

Prioritize correctness and reproducibility before adding a large new language surface:

1. **Strengthen intrinsic verification.** Add generic/specialized equivalence tests across all intrinsics and extend `IntrinsicShapeTest` to item/range/type operations.
2. **Close method-keyword test gaps.** Keyword method dispatch and named `str.format` fields are implemented; add focused tests for ordinary method parameter names, duplicate values, unknown names, defaults and errors.
3. **Choose the object-model scope.** Decide whether user-defined Orvet classes, native attribute reads/writes and descriptors, and fuller native container/string method surfaces are goals. Keep this separate from CPython-backed foreign attributes, descriptors and imported classes.
4. **Consider Java interop normalization.** If Java callers should pass arbitrary Java values, define canonical accepted Java types and conversion rules before adding normalization.
5. **Improve runtime edge-case coverage.** Add source-level range/slice/type edge cases, placeholder-builtin tests and friendly JVM-limit diagnostics. Add explicit generator integration tests for any future supported generator protocol extensions.
6. **Make conformance reproducible.** Checksum the downloaded CPython archive, verify all supported platform archives and compare exception outcomes as well as stdout if that is the intended conformance contract.
7. **Improve performance attribution.** Add a generic `invokedynamic` intrinsic baseline and benchmark global-call optimization separately; global reads already use switch points.

## 12. Documentation and stale-comment cleanup

- Remove the stale `ConformanceTestIT` class comment claiming that Failsafe is not activated; `pom.xml` binds Failsafe to `integration-test` and `verify`.
- Keep README's f-string support aligned with `FStringTest`, including t-string limitations and the 200-field concatenation-site bound.
- Update README's implemented-builtin list to include `enumerate`, `filter`, `map`, `next`, `reversed` and `zip`; keep `isinstance` and `issubclass` out of the working-builtin list.
- Update README's iteration section to mention generators and the implemented iterator builtins.
- Update README's foreign-runtime limitations: foreign arithmetic, item access/mutation, iteration, comparisons, hashing and string/format/conversion protocols are now wired through `ForeignIntrinsics`; do not describe them as merely planned.
- Keep the implementation-plan distinction between `yield` (implemented), `yield from` (unsupported) and generator expressions (unsupported) aligned with `ASTBuilder`, `BytecodeGenerator`, `PyGenerator` and their tests.
- Keep builtin availability precise: placeholders such as `isinstance` and `issubclass` must not be presented as working builtins; `enumerate`, `filter`, `map`, `next`, `reversed` and `zip` must not be described as placeholders.
