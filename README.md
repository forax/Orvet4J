# Orvet4J
![Orvet4J logo](logo/orvet-small.png)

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
    |
    --> Libraries on CPython
```

Orvet uses JVM objects to represent Python values. Dynamic operations such as arithmetic, comparisons,
global variable access and function calls are linked through `invokedynamic` call sites.
Function bodies are compiled lazily, when they are first called.


## Python language support

Orvet targets the semantics of CPython 3.14 for its supported subset. It is not a complete Python implementation.


### Supported features

| Category | Supported functionality |
|---|---|
| Basic statements | Assignments, chained assignments, expression statements, `pass`, `return`, `global` |
| Control flow | `if` / `elif` / `else`, `while`, `for`, `break`, `continue`, loop `else` |
| Functions | Function definitions, nested functions, recursion, closures, lambdas |
| Function arguments | Positional arguments, positional-only parameters, one `*args` parameter, keyword arguments,<br/> keyword-only parameters, default values and `**kwargs` for user-defined functions |
| Numeric types | Integers, arbitrary-precision integer arithmetic, floating-point values and mixed integer/float arithmetic |
| Operators | Arithmetic, floor division, modulo, exponentiation, bitwise operators, shifts and augmented assignments |
| Comparisons | Equality, identity, ordering, chained comparisons and membership |
| Boolean expressions | `and`, `or`, `not`, conditional expressions and truth-value testing |
| Assignment expressions | The walrus operator `name := value` |
| Comprehensions | List, set and dictionary comprehensions with multiple `for` clauses, `if` filters,<br/> tuple/list-style and starred targets |
| Strings | Literals, concatenation, repetition, comparison, containment, iteration, indexing and slicing |
| F-strings | Interpolation, conversions (`!s`, `!r`, `!a`), format specifications with nested fields and debug fields |
| Collections | Lists, dictionaries, sets, frozensets and tuples |
| Sequences | Indexing, slicing, membership, concatenation and repetition where supported |
| Other types | `None`, `Ellipsis`, `range` and `slice` |
| Iteration | Iteration over strings, lists, tuples, dictionaries, sets and ranges |
| Generators | Generator functions (`yield value`, bare `yield`), lazy iteration with `for` loops<br/>and the iterator builtins, `next()` with an optional default value, the protocol methods<br/>`send()`, `throw()` and `close()`, the return value exposed by `StopIteration.value`<br/>and `type()` reporting `&lt;class 'generator'&gt;` |
| Sequence unpacking | Tuple-style and list-style targets, nested targets and starred targets |
| Exceptions | `raise expr`, `assert`, `try`/`except`, `except ... as name` aliases, `else` and `finally` |

Some implementation details are worth noting:

- Integers use JVM `long` values when possible and promote to `BigInteger` when necessary.
- Ranges have their own immutable runtime representation and support lazy iteration.
- Lists, sets and dictionaries are mutable; everything else is immutable.
- Set iteration follows the insertion order, frozensets are hashable and can be dictionary keys.
- String indexing, iteration and length operate on Unicode code points.
- Closures are supported but captured local variables cannot be reassigned.
- Lambdas are supported, inside comprehensions included: the parameter defaults of such a lambda
  are evaluated when the lambda is created and may read the iteration variables of the comprehension,
  while its body cannot capture them (capturing an iteration variable is a semantic error).
- Exceptions are the built-in exception hierarchy only (`ValueError`, `TypeError`, ...),
  `except ... as name` alias is deleted after its handler, using it afterward is a semantic error.
- `return`, `break` and `continue` inside a `finally` block are rejected (CPython only emits a `SyntaxWarning`).
- Generator functions run on the OpenJDK Continuation API (`jdk.internal.vm`).
  A script containing `yield` requires the JVM option `--add-opens=java.base/jdk.internal.vm=ALL-UNNAMED`.
- The runtime is designed for concurrency (no GIL); mutable objects are confined to their owner thread,
  and global bindings have volatile semantics.


### Not yet supported, but maybe in the future

The following Python features are currently outside the supported subset:

- Classes and user-defined object types.
- String, list and dictionary methods not included in the supported method-call list below.
- Generator expressions and `yield from`.
- `from ... import ...`, relative imports and import alias stores.
- Bare `raise`, `raise ... from ...`, `except*` and exception groups, custom exception
  classes and `with`.
- Bytes literals and t-strings.
- `*` / `**` argument unpacking at call sites and starred tuple/list display expressions.

Imports of Python modules are supported through the CPython foreign object integration described below.

### Implemented builtins

The current implementation includes the following builtins:

`abs`, `all`, `any`, `ascii`, `bin`, `bool`, `callable`, `chr`, `dict`, `divmod`, `float`, `format`, `frozenset`, `hash`,
`hex`, `id`, `int`, `iter`, `len`, `list`, `max`, `min`, `oct`, `ord`, `pow`, `print`, `range`, `repr`, `round`,
`set`, `slice`, `sorted`, `str`, `sum`, `tuple` and `type`.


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
- `set`: `add`, `clear`, `copy`, `difference`, `difference_update`, `discard`, `intersection`,
  `intersection_update`, `isdisjoint`, `issubset`, `issuperset`, `pop`, `remove`,
  `symmetric_difference`, `symmetric_difference_update`, `union`, `update` and `__contains__`.
- `frozenset`: the non-mutating subset of the `set` methods (`copy`, `difference`, `intersection`,
  `isdisjoint`, `issubset`, `issuperset`, `symmetric_difference`, `union` and `__contains__`).
- `dict`: `clear`, `copy`, `fromkeys`, `get`, `items`, `keys`, `pop`, `popitem`, `setdefault`, `update` and `values`.
- `tuple`: `count` and `index`.
Methods not listed above, attribute reads on Orvet-native values, and attribute writes remain unsupported.
Attribute reads on foreign Python objects are supported through the CPython integration.

## CPython foreign object integration

Orvet can import Python modules and use them through an embedded CPython interpreter,
using [JEP](https://ninia.github.io/jep/) (Java Embedded Python) as the bridge.

Currently, orvet comes with a bundled CPython native library only for Linux x86_64 / MacOS aarch64.

Otherwise, you have to run `mvn -Pbuild-jep-native package` to download and compile the JEP native library.
You can then run the foreign runtime tests `ForeignPythonRuntimeTest` to confirm that the foreign runtime works.

### Current limitations

- Attribute assignment and deletion (`obj.attr = value`, `del obj.attr`) are not supported.
- Foreign item access (`obj[index]`), iteration, operators, equality and `str()`/`repr()`
  are not wired yet; they are planned as generic foreign operations.
- Passing an Orvet function to CPython as a callback is not supported.
- Each execution (`Engine.run()`) gets its own CPython sub-interpreter, created lazily on
  the first Python import and closed when the execution ends. The interpreter is confined
  to its owner thread (the thread that runs the script).
- Foreign Python objects kept in `ModuleContext` globals (for example an imported module)
  can not be used after the execution ends unless you ask for a shared interpreter.

## Using Orvet

Orvet exposes both a command-line launcher and a Java API.

After building the project, run a Python script with:

```bash
java -jar target/orvet4j-0.1.jar hello.py
```

A script containing `yield` additionally requires the OpenJDK Continuation API to be accessible,
so start the JVM with the module opening below (compilation fails with a message naming the option
when it is missing, and scripts without generator do not need it):

```bash
java --add-opens=java.base/jdk.internal.vm=ALL-UNNAMED -jar target/orvet4j-0.1.jar generator.py
```

The launcher accepts the following options:

- `--help` (or `-h`) to display the launcher usage.
- `--eager-analyzer` runs the complete semantic analyzer over the AST before execution.
- `--compile-the-world` compiles the module and every function body, including nested functions,
  without invoking the module.

Options can be combined, for example,  to analyze the complete AST, compile all generated code, and skip execution:

```bash
java -jar target/orvet4j-0.1.jar --eager-analyzer --compile-the-world hello.py
```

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

Build the project:

```bash
mvn package
```

## Project status

Orvet is a work in progress. Its supported Python subset is evolving, and semantic compatibility
with CPython is not guaranteed outside the explicitly implemented features.

The project includes tests for parsing, scope analysis, bytecode generation, runtime operations,
builtins and specialized intrinsics.
