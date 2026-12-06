# Orvet4J

Orvet4J (orvet for short) is an experimental implementation of a subset of Python that
runs on the Java Virtual Machine (JVM).

Orvet compiles Python source code into JVM bytecode.

The goal is to support a useful subset of Python while taking advantage of JVM optimizations,
including `invokedynamic` and specialized runtime operations.

A French *orvet* is a legless lizard that is often mistaken for a snake.


## How it works

The execution pipeline is:

```text
Python source
    |
    v
ANTLR lexer and parser
    |
    v
Abstract Syntax Tree
    |
    v
Scope analysis and bytecode generation (ASM)
    |
    v
JVM bytecode
    |
    v
Execution on the JVM
```

Orvet uses JVM objects to represent Python values. Dynamic operations such as arithmetic, comparisons,
global variable access and function calls are linked through `invokedynamic` call sites.
Function bodies are compiled lazily, when they are first called.


## Python language support

Orvet targets the semantics of CPython 3.14 for its supported subset. It is not a complete Python implementation,
and successful parsing does not necessarily mean that a construct is executable.


### Supported features

| Category | Supported functionality |
|---|---|
| Basic statements | Assignments, chained assignments, expression statements, `pass`, `return` |
| Control flow | `if` / `elif` / `else`, `while`, `for`, `break`, `continue`, loop `else` |
| Functions | Function definitions, nested functions, recursion, closures |
| Function arguments | Positional arguments, positional-only parameters, one `*args` parameter, keyword arguments,<br/> keyword-only parameters, default values and `**kwargs` for user-defined functions |
| Numeric types | Integers, arbitrary-precision integer arithmetic, floating-point values and mixed integer/float arithmetic |
| Operators | Arithmetic, floor division, modulo, exponentiation, bitwise operators, shifts and augmented assignments |
| Comparisons | Equality, ordering, chained comparisons and membership |
| Boolean expressions | `and`, `or`, `not`, conditional expressions and truth-value testing |
| Strings | Literals, concatenation, repetition, comparison, containment, iteration, indexing and slicing |
| Collections | Lists, dictionaries and tuples |
| Sequences | Indexing, slicing, membership, concatenation and repetition where supported |
| Other types | `None`, `range` and `slice` |
| Iteration | Iteration over strings, lists, tuples, dictionaries and ranges |

Some implementation details are worth noting:

- Integers use JVM `long` values when possible and promote to `BigInteger` when necessary.
- Ranges have their own immutable runtime representation and support lazy iteration.
- Lists and dictionaries are mutable; everything else is immutable.
- String indexing, iteration and length operate on Unicode code points.
- Closures are supported but captured local variables cannot be reassigned.
- The runtime is designed for concurrency (no GIL); mutable objects are confined to their owner thread,
  and global bindings have volatile semantics.


### Implemented builtins

The current implementation includes the following builtins:

`abs`, `all`, `any`, `ascii`, `bin`, `bool`, `callable`, `chr`, `dict`, `divmod`, `float`, `format`, `hash`,
`hex`, `id`, `int`, `len`, `list`, `max`, `min`, `oct`, `ord`, `pow`, `print`, `range`, `repr`, `round`,
`slice`, `str`, `sum`, `tuple` and `type`.

This does not mean that every CPython constructor or builtin behavior is fully implemented.

### Not yet supported, but maybe in the future

The following Python features are currently outside the supported subset:

- Classes and user-defined object types.
- String, list and dictionary methods not included in the supported method-call list below.
- Set operations and set literals.
- List, dictionary and set comprehensions.
- `from ... import ...`, relative imports and import alias stores.
- `try` / `except` / `finally`, `raise`, `assert` and `with`.
- F-strings and bytes literals.
- Tuple unpacking.
- `is` and `is not` comparisons.

Imports of Python modules are supported through the CPython foreign object
integration described below.

### Supported method calls

Method calls use a limited dispatch path.
The following methods are supported:

- `str`: `capitalize`, `casefold`, `count`, `endswith`, `find`, `format`, `index`, `isalnum`,
  `isalpha`, `isascii`, `isdecimal`, `isdigit`, `islower`, `isspace`, `isupper`, `join`, `lower`,
  `lstrip`, `partition`, `removeprefix`, `removesuffix`, `replace`, `rfind`, `rindex`, `rpartition`,
  `rsplit`, `rstrip`, `split`, `splitlines`, `startswith`, `strip`, `swapcase`, `title`, `upper`
  and `zfill`.
- `list`: `append`, `clear`, `copy`, `count`, `extend`, `index`, `insert`, `pop`, `remove`,
  `reverse` and `sort`.
- `dict`: `clear`, `copy`, `fromkeys`, `get`, `pop`, `popitem`, `setdefault` and `update`.

Methods not listed above, attribute reads on Orvet-native values, and attribute writes remain unsupported.
Attribute reads on foreign Python objects are supported through the CPython integration described below.

## CPython foreign object integration

Orvet can import Python modules and use them through an embedded CPython interpreter,
using [JEP](https://ninia.github.io/jep/) (Java Embedded Python) as the bridge. JEP is an
implementation detail: JEP objects are never exposed to Orvet programs.

### How it works

```text
                    Orvet4J
                       |
              Orvet runtime values
                       |
              Foreign object boundary
                       |
               PyForeignObject
                       |
               ForeignSupport
                       |
              ForeignPythonRuntime
                       |
                      JEP
                       |
                    CPython
                       |
                 Python libraries
```

Orvet keeps compiling Python source into JVM bytecode and keeps using its own runtime
values and `invokedynamic` call sites. CPython executes the imported library code.

Every complex Python object coming from CPython — modules, functions, classes, instances,
bound methods, lists, dictionaries, tuples, NumPy arrays and extension objects — is
represented by a single `PyForeignObject` wrapper. There is no `PyModule` type: a module is
just another foreign object. Primitive values are converted lazily when they cross the
boundary: `None` to Orvet `None`, `bool` to `Boolean`, `int` to `Long` (or `BigInteger`
when it does not fit), `float` to `Double`, `str` to `String`; everything else stays
wrapped. Python callables are adapted into an Orvet function adapter only when they are
called, and CPython itself performs the argument binding.

A foreign method call such as `array.tolist()` is a Python attribute lookup returning a
bound method, followed by the ordinary Orvet call mechanism.

### Lazy runtime initialization

CPython is initialized lazily: a script that does not import any Python module never
loads the native libraries nor starts CPython. The first import resolves the CPython
distribution, extracts (and, if necessary, downloads) it into a versioned cache directory
and creates the interpreter.

### Interpreter thread ownership

The interpreter belongs to the Java thread that created it. Operations initiated from any
other thread fail immediately with a `RuntimeError`; there is no executor, no thread
switching and no automatic thread attachment. One runtime is shared by all the Orvet
executions in the JVM; the thread that performed the first import stays the owner for the
runtime's lifetime.

### Configuring the runtime

| System property (or environment variable) | Meaning |
|---|---|
| `orvet.python.home` / `ORVET_PYTHON_HOME` | Directory of a CPython distribution that contains a shared libpython library; when unset, a python-build-standalone distribution is downloaded and extracted into the cache |
| `orvet.jep.library.path` / `ORVET_JEP_LIBRARY` | Path of the `libjep.so` native library; when unset, the one bundled in the application jar for the current platform is used |
| `orvet.python.path` | Extra entries appended to `sys.path`, separated by the path separator |
| `orvet.cache.dir` | Base directory of the runtime cache (default `~/.cache/orvet4j`) |

The directory of the running script is appended to `sys.path`, so modules placed next to
the script can be imported. CPython's native import machinery handles everything else:
`sys.modules` caching, packages, standard library, native extensions and third-party
libraries installed in the distribution.

### Exceptions

Python exceptions raised by foreign calls are translated into the matching Orvet
exceptions (`TypeError` to `PyTypeError`, `AttributeError` to `PyAttributeError`,
`ImportError` to `PyImportError`, ...), preserving the message; the Python traceback is
kept as stack trace elements on the exception cause. Exception types without an Orvet
equivalent keep their type name in a generic Python exception.

### Current limitations

- Attribute assignment and deletion (`obj.attr = value`, `del obj.attr`) are not supported.
- Foreign item access (`obj[index]`), iteration, operators, equality and `str()`/`repr()`
  are not wired yet; they are planned as generic foreign operations.
- Passing an Orvet function to CPython as a callback is not supported.
- One interpreter per JVM, owned by one thread (one runtime per owner thread may come later).
- The interpreter is configured once per JVM: the script directory of the first importing
  script is the one registered in `sys.path`.

### Bundled CPython and native library

The JEP Java API comes from the `org.ninia:jep` Maven artifact. The JEP native library
(`libjep.so`) must be built against the exact CPython distribution that is shipped; the
build for Linux x86_64 is bundled in the jar under `native/linux-x86_64/` and extracted
into the cache directory at runtime. [docs/build-jep-native.sh](docs/build-jep-native.sh)
rebuilds it against a new CPython distribution, and the foreign integration tests
(`ForeignIntegrationTest`) run when `orvet.python.home` is configured.

See [implementation-plan.md](implementation-plan.md) for more detailed implementation status,
limitations and known semantic differences.


## Using Orvet

Orvet exposes both a command-line launcher and a Java API.

After building the project, run a Python script with:

```bash
java -jar target/orvet4j-0.1.jar hello.py
```

Use `--help` (or `-h`) to display the launcher usage.
The launcher also accepts `--jmh` followed by JMH options to run benchmarks, for example:

```bash
java -jar target/orvet4j-0.1.jar --jmh SumLoopBenchmark
```

A Python script can also be executed using `Engine` and `ModuleContext`:

```java
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;

public class Example {
  static void main() {
    var context = new ModuleContext();

    Engine.run(context, """
        def loop():
            i = 0
            total = 0
            while i < 10_000:
                total = total + i
                i = i + 1
            return total

        result = loop()
        """);

    IO.println(context.getGlobal("result"));
  }
}
```

Output:

```text
49995000
```

`ModuleContext` exposes module-level variables through `getGlobal` and `setGlobal`,
allowing Java code to exchange values with executed Python scripts.


## Performance: the while-loop benchmark

Orvet includes a JMH benchmark that compares a simple summation loop implemented in several ways.

The Python function calculates the sum of integers from 0 to 9,999 (see above).

### Recorded results

The following results are recorded in `SumLoopBenchmark.java` for Java 28 preview.

Java 28 `--enable preview`
```text
Benchmark                              Mode  Cnt   Score   Error  Units
SumLoopBenchmark.java_boxed_Long       avgt    5   6.516 ± 0.272  us/op
SumLoopBenchmark.java_primitive_long   avgt    5   3.041 ± 0.007  us/op
SumLoopBenchmark.python_int            avgt    5   6.494 ± 0.095  us/op
```

Java 27
```text
Benchmark                              Mode  Cnt    Score   Error  Units
SumLoopBenchmark.java_boxed_Long       avgt    5   20.646 ± 0.226  us/op
SumLoopBenchmark.java_primitive_long   avgt    5    3.039 ± 0.004  us/op
SumLoopBenchmark.python_int            avgt    5   22.833 ± 0.079  us/op
```

Python 3.14.8
```text
Benchmark                              Mode  Cnt    Score   Error  Units
                                       avgt    5  223.183 ± 0.711  us/op
```

The JMH benchmark is [SumLoopBenchmark.java](src/main/java/com/github/forax/orvet/perf/SumLoopBenchmark.java)

And you can run it with
```bash
java -jar target/orvet4j-0.1.jar --jmh SumLoopBenchmark
```

## Building and testing

Orvet is a Maven project and targets Java 25+.

Run the unit tests:

```bash
mvn test
```

Build the project:

```bash
mvn package
```

## Project status

Orvet is a work in progress. Its supported Python subset is evolving, and semantic compatibility
with CPython is not guaranteed outside the explicitly implemented features.

The project includes tests for parsing, scope analysis, bytecode generation, runtime operations,
builtins and specialized intrinsics.
