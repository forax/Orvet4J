package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.ast.Target;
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

/// Facade: source -> AST -> `Script class -> run `__main__`.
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
        case Stmt.If(var test, var body, var orElse, _, _) -> {
          compileModuleExpr(scopeContext, test);
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.While(var test, var body, var orElse, _, _) -> {
          compileModuleExpr(scopeContext, test);
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.For(_, var iter, var body, var orElse, _, _) -> {
          compileModuleExpr(scopeContext, iter);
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
        case Stmt.Assign(var targets, var value, _, _) -> {
          for (var target : targets) {
            compileModuleTarget(scopeContext, target);
          }
          compileModuleExpr(scopeContext, value);
        }
        case Stmt.AugAssign(var target, _, var value, _, _) -> {
          compileModuleTarget(scopeContext, target);
          compileModuleExpr(scopeContext, value);
        }
        case Stmt.Del(var targets, _, _) -> {
          for (var target : targets) {
            compileModuleExpr(scopeContext, target.value());
            compileModuleExpr(scopeContext, target.index());
          }
        }
        case Stmt.Assert(var test, var message, _, _) -> {
          compileModuleExpr(scopeContext, test);
          message.ifPresent(m -> compileModuleExpr(scopeContext, m));
        }
        case Stmt.Raise(var exception, _, _) -> compileModuleExpr(scopeContext, exception);
        case Stmt.ExprStmt(var expr, _, _) -> compileModuleExpr(scopeContext, expr);
        case Stmt.Break _, Stmt.Continue _, Stmt.Global _, Stmt.Import _, Stmt.Return _, Stmt.Collect _ -> {}
      }
    }
  }

  /// Compiles the tree of a module-level comprehension; the lowered function is analyzed
  /// as a top-level function. A comprehension nested inside the lowered body is compiled
  /// by the recursion of [Engine#compileTree]; one nested in the outermost iterable belongs
  /// to the module, so the iterable is walked too.
  private static void compileModuleExpr(FunctionScopeContext scopeContext, Expr expr) {
    switch (expr) {
      case Expr.Comprehension c -> {
        compileTree(scopeContext, scopeContext.resolveScope(c.lowered()));
        compileModuleExpr(scopeContext, c.firstIterable());
      }
      case Expr.Name _, Expr.Literal _, Expr.NoneLiteral _ -> { }
      case Expr.BinOp(_, var left, var right, _, _) -> {
        compileModuleExpr(scopeContext, left);
        compileModuleExpr(scopeContext, right);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> compileModuleExpr(scopeContext, operand);
      case Expr.Not(var operand, _, _) -> compileModuleExpr(scopeContext, operand);
      case Expr.And(var left, var right, _, _) -> {
        compileModuleExpr(scopeContext, left);
        compileModuleExpr(scopeContext, right);
      }
      case Expr.Or(var left, var right, _, _) -> {
        compileModuleExpr(scopeContext, left);
        compileModuleExpr(scopeContext, right);
      }
      case Expr.NamedAssignment(_, var value, _, _) -> compileModuleExpr(scopeContext, value);
      case Expr.Compare(var first, _, var rest, _, _) -> {
        compileModuleExpr(scopeContext, first);
        for (var restItem : rest) {
          compileModuleExpr(scopeContext, restItem);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        compileModuleExpr(scopeContext, test);
        compileModuleExpr(scopeContext, then);
        compileModuleExpr(scopeContext, orElse);
      }
      case Expr.Call(var func, var args, _, _) -> {
        compileModuleExpr(scopeContext, func);
        for (var arg : args.positional()) {
          compileModuleExpr(scopeContext, arg);
        }
        for (var arg : args.keywords()) {
          compileModuleExpr(scopeContext, arg.value());
        }
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        compileModuleExpr(scopeContext, receiver);
        for (var arg : args.positional()) {
          compileModuleExpr(scopeContext, arg);
        }
        for (var arg : args.keywords()) {
          compileModuleExpr(scopeContext, arg.value());
        }
      }
      case Expr.Attribute(var receiver, _, _, _) -> compileModuleExpr(scopeContext, receiver);
      case Expr.Subscript(var value, var index, _, _) -> {
        compileModuleExpr(scopeContext, value);
        compileModuleExpr(scopeContext, index);
      }
      case Expr.Slice(var lower, var upper, var step, _, _) -> {
        compileModuleExpr(scopeContext, lower);
        compileModuleExpr(scopeContext, upper);
        compileModuleExpr(scopeContext, step);
      }
      case Expr.ListDisplay(var elements, _, _) -> {
        for (var element : elements) {
          compileModuleExpr(scopeContext, element);
        }
      }
      case Expr.TupleDisplay(var elements, _, _) -> {
        for (var element : elements) {
          compileModuleExpr(scopeContext, element);
        }
      }
      case Expr.SetDisplay(var elements, _, _) -> {
        for (var element : elements) {
          compileModuleExpr(scopeContext, element);
        }
      }
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          compileModuleExpr(scopeContext, entry.key());
          compileModuleExpr(scopeContext, entry.value());
        }
      }
      case Expr.JoinedString(var parts, _, _) -> compileModuleFStringParts(scopeContext, parts);
    }
  }

  private static void compileModuleFStringParts(FunctionScopeContext scopeContext,
                                                List<Expr.FStringPart> parts) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        compileModuleExpr(scopeContext, expression);
        compileModuleFStringParts(scopeContext, formatSpec);
      }
    }
  }

  private static void compileModuleTarget(FunctionScopeContext scopeContext, Target target) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        compileModuleExpr(scopeContext, value);
        compileModuleExpr(scopeContext, index);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          compileModuleTarget(scopeContext, element);
        }
      }
      case Target.StarTarget(var inner, _, _) -> compileModuleTarget(scopeContext, inner);
    }
  }

  private static void compileTree(FunctionScopeContext scopeContext, ScopeAnalyzer.FunctionScope scope) {
    ScopeAnalyzer.checkDefiniteAssignment(scope);

    var dictionary = new Dictionary();
    if (scope.isComprehension()) {
      BytecodeGenerator.generateComprehension(scopeContext, dictionary, scope.definition(), scope);
    } else {
      BytecodeGenerator.generateFunction(scopeContext, dictionary, scope.definition(), scope);
    }

    for (var child : scope.children()) {
      compileTree(scopeContext, child);
    }
  }
}
