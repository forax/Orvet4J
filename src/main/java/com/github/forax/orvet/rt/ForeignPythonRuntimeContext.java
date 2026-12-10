package com.github.forax.orvet.rt;

import com.github.forax.orvet.rt.error.PyRuntimeError;

import java.nio.file.Path;

/// The Python execution context of one Orvet execution.
///
/// Each execution (an `Engine.run()` call) establishes its own context and binds it to the
/// [CURRENT] [ScopedValue] for the duration of the execution. The context owns at most one
/// [ForeignPythonRuntime], created lazily on the first Python import, and closes it when the
/// execution ends, including when the execution fails. A context is confined to the thread
/// that created it: the runtime and its interpreter are created, accessed and closed on that
/// owner thread, so no synchronization is needed.
///
/// The static [inScope] method is the scoped execution entry point for a script compiled
/// with `Engine.compile()`: a script that imports Python modules can only be invoked inside
/// an active execution scope, either established by `Engine.run()` or by [inScope] directly.
public final class ForeignPythonRuntimeContext implements AutoCloseable {
  /// The context of the running execution, bound during an `Engine.run()` call
  /// or an [inScope] invocation.
  private static final ScopedValue<ForeignPythonRuntimeContext> CURRENT = ScopedValue.newInstance();

  private final Thread ownerThread;
  private final Path scriptDirectory;
  private final boolean shared;

  private ForeignPythonRuntime runtime;
  private boolean closed;

  /// Creates an execution context; the creating thread becomes the owner thread.
  /// `scriptDirectory` may be `null` when the executed script has no directory.
  ForeignPythonRuntimeContext(Path scriptDirectory, boolean shared) {
    this.ownerThread = Thread.currentThread();
    this.scriptDirectory = scriptDirectory;
    this.shared = shared;
    super();
  }

  /// Runs `action` inside a fresh execution scope for `scriptDirectory`, on the current
  /// thread, and closes the context afterward, including when `action` fails.
  ///
  /// This is the scoped execution entry point for a script compiled with `Engine.compile()`:
  /// the import instructions of the generated code require an active execution scope.
  ///
  /// @throws IllegalStateException if a scope is already active on the current thread
  public static void inScope(Path scriptDirectory, boolean shared, Runnable action) {
    if (CURRENT.isBound()) {
      throw new IllegalStateException("a Python execution scope is already active");
    }
    try (var context = new ForeignPythonRuntimeContext(scriptDirectory, shared)) {
      ScopedValue
          .where(CURRENT, context)
          .run(action);
    }
  }

  static ForeignPythonRuntime getRuntime() {
    if (!ForeignPythonRuntimeContext.CURRENT.isBound()) {
      throw new IllegalStateException("no Python execution scope is active: a script that imports Python modules must be run with Engine.run() or inside ForeignPythonRuntimeContext.inScope()");
    }
    var context = ForeignPythonRuntimeContext.CURRENT.get();
    context.checkOwnerThread();
    if (context.closed) {
      throw new IllegalStateException("the Python execution context is closed");
    }
    if (context.runtime == null) {
      context.runtime = ForeignPythonRuntime.create(context.scriptDirectory, context.shared);
    }
    return context.runtime;
  }

  private void checkOwnerThread() {
    if (Thread.currentThread() != ownerThread) {
      throw new PyRuntimeError("CPython can only be accessed from its owner thread");
    }
  }

  /// Closes the runtime on the owner thread; called when the execution ends, including
  /// when the execution or the compilation fails. The context is unusable afterwards.
  @Override
  public void close() {
    checkOwnerThread();
    if (!shared && runtime != null) {
      runtime.close();
    }
    runtime = null;
    closed = true;
  }
}
