package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.rt.Dictionary;
import com.github.forax.orvet.rt.ForeignPythonRuntimeContext;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.RT;
import com.github.forax.orvet.rt.error.PySystemExit;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/// Facade: source -> AST -> `Script_<n>` class -> run `__main__`.
public final class Engine {
  private Engine() { throw new AssertionError(); }

  public record Config(Path workingDirectory, boolean shareForeignRuntime) { }

  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  /// Compiles the script eagerly and returns its `__main__`; function bodies are compiled on their first call.
  public static MethodHandle compile(ModuleContext context, Script script) {
    var internalName = "com/github/forax/orvet/gen/Script";
    var dictionary = new Dictionary();
    var bytes = BytecodeGenerator.generateScript(context, dictionary, script, internalName);

    var className = internalName.replace('/', '.');
    var clazz = RT.defineClass(context, dictionary, className, bytes);
    try {
      return LOOKUP.findStatic(clazz, "__main__", MethodType.methodType(void.class));
    } catch (NoSuchMethodException | IllegalAccessException e) {
      throw new AssertionError(e);
    }
  }

  /// Analyzes the complete script eagerly without executing it.
  public static void analyze(Script script) {
    Objects.requireNonNull(script);
    ScopeAnalyzer.analyzeAll(script);
  }

  /// Runs a program without a script directory, so no user directory is added to the
  /// Python import paths.
  public static void run(ModuleContext context, String source) {
    Objects.requireNonNull(context);
    Objects.requireNonNull(source);
    var script = ASTBuilder.createScript(source);
    runScript(context, null, script);
  }

  public static void run(ModuleContext context, Script script) {
    Objects.requireNonNull(context);
    Objects.requireNonNull(script);
    runScript(context, null, script);
  }

  /// Runs a program whose script directory is added to the Python import paths and returns
  /// its module, whose globals can then be inspected. CPython objects seen during the
  /// execution are closed when it ends, so only the Orvet values of the module remain usable.
  public static void run(ModuleContext context, Config config, String source) {
    Objects.requireNonNull(context);
    Objects.requireNonNull(config);
    Objects.requireNonNull(source);
    var script = ASTBuilder.createScript(source);
    run(context, config, script);
  }

  public static void run(ModuleContext context, Config config, Script script) {
    Objects.requireNonNull(context);
    Objects.requireNonNull(config);
    Objects.requireNonNull(script);
    runScript(context, config, script);
  }

  private static void runScript(ModuleContext context, Config config, Script script) {
    var workingDirectory = config == null ? null : config.workingDirectory;
    var shareForeignRuntime = config == null ? false : config.shareForeignRuntime;
    ForeignPythonRuntimeContext.inScope(workingDirectory, shareForeignRuntime, () -> {
      var main = compile(context, script);
      try {
        main.invokeExact();
      } catch (PySystemExit e) {
        // a SystemExit escaping the script terminates it normally.
      } catch (RuntimeException | Error e) {
        throw e;
      } catch (Throwable e) {
        throw new UndeclaredThrowableException(e);
      }
    });
  }


  /// Compiles the module and every function body, including nested functions, without
  /// invoking the module's `__main__` method.
  public static void compileTheWorld(FunctionScopeContext context, Script script) {
    Objects.requireNonNull(context);
    Objects.requireNonNull(script);

    var internalName = "com/github/forax/orvet/gen/Script";
    var dictionary = new Dictionary();
    BytecodeGenerator.generateScript(context, dictionary, script, internalName);

    compileModuleStatements(context, script.body().stmts());
  }

  private static void compileModuleStatements(FunctionScopeContext scopeContext,
                                              List<Stmt> statements) {
    for (var stmt : statements) {
      switch (stmt) {
        case Stmt.FunctionDef def -> compileTree(scopeContext, scopeContext.resolveScope(def));
        case Stmt.If(_, var body, var orElse, _, _) -> {
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.While(_, var body, var orElse, _, _) -> {
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.For(_, _, var body, var orElse, _, _) -> {
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.Try(var body, var handlers, var orElse, var finallyBody, _, _) -> {
          compileModuleStatements(scopeContext, body.stmts());
          for (var handler : handlers) {
            compileModuleStatements(scopeContext, handler.body().stmts());
          }
          orElse.ifPresent(block -> compileModuleStatements(scopeContext, block.stmts()));
          finallyBody.ifPresent(block -> compileModuleStatements(scopeContext, block.stmts()));
        }
        case Stmt.Assert _, Stmt.Assign _, Stmt.AugAssign _, Stmt.Break _, Stmt.Collect _,
             Stmt.Continue _, Stmt.Del _, Stmt.ExprStmt _, Stmt.Global _, Stmt.Import _,
             Stmt.Raise _, Stmt.Return _ -> {}
      }
    }
  }

  private static void compileTree(FunctionScopeContext scopeContext, ScopeAnalyzer.FunctionScope scope) {
    ScopeAnalyzer.checkDefiniteAssignment(scope);

    var dictionary = new Dictionary();
    BytecodeGenerator.generateFunction(scopeContext, dictionary, scope.definition(), scope);

    for (var child : scope.children()) {
      compileTree(scopeContext, child);
    }
  }
}
