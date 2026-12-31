package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.Stmt;
import com.github.forax.orvet.ast.Target;
import com.github.forax.orvet.rt.RT.Dictionary;
import com.github.forax.orvet.rt.ForeignPythonRuntimeContext;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyGenerator;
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
    checkGeneratorSupport(script);
    var internalName = "com/github/forax/orvet/gen/Script";
    var dictionary = new Dictionary();
    if (script.hasComprehension()) {
      ScopeAnalyzer.analyzeModule(script, context);
    }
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
    checkGeneratorSupport(script);

    var internalName = "com/github/forax/orvet/gen/Script";
    var dictionary = new Dictionary();
    if (script.hasComprehension()) {
      ScopeAnalyzer.analyzeModule(script, context);
    }
    BytecodeGenerator.generateScript(context, dictionary, script, internalName);

    compileModuleStatements(context, script.body().stmts());
  }

  /// A script containing `yield` needs the OpenJDK Continuation API; the check is applied
  /// at compile time, so a script without generator fails only if it is actually run with
  /// the JVM option absent. Scripts without `yield` never require the option.
  private static void checkGeneratorSupport(Script script) {
    if (script.hasYield()) {
      PyGenerator.checkSupported(script.firstYieldLine(), script.firstYieldColumn());
    }
  }

  private static void compileModuleStatements(FunctionScopeContext scopeContext,
                                              List<Stmt> statements) {
    for (var stmt : statements) {
      switch (stmt) {
        case Stmt.FunctionDef def -> {
          // the default expressions are evaluated at module scope, the body belongs to the function
          for (var parameter : def.parameters()) {
            parameter.defaultExpr().ifPresent(expr -> compileModuleExpressions(scopeContext, expr));
          }
          compileTree(scopeContext, scopeContext.resolveScope(def));
        }
        case Stmt.Assign(var targets, var value, _, _) -> {
          for (var target : targets) {
            compileModuleTargetExprs(scopeContext, target);
          }
          compileModuleExpressions(scopeContext, value);
        }
        case Stmt.AugAssign(var target, _, var value, _, _) -> {
          compileModuleTargetExprs(scopeContext, target);
          compileModuleExpressions(scopeContext, value);
        }
        case Stmt.Del(var targets, _, _) -> {
          for (var target : targets) {
            compileModuleTargetExprs(scopeContext, target);
          }
        }
        case Stmt.ExprStmt(var expr, _, _) -> compileModuleExpressions(scopeContext, expr);
        case Stmt.Assert(var test, var message, _, _) -> {
          compileModuleExpressions(scopeContext, test);
          message.ifPresent(expr -> compileModuleExpressions(scopeContext, expr));
        }
        case Stmt.Raise(var exception, _, _) -> compileModuleExpressions(scopeContext, exception);
        case Stmt.Collect(_, _, var key, var value, _, _) -> {
          key.ifPresent(expr -> compileModuleExpressions(scopeContext, expr));
          compileModuleExpressions(scopeContext, value);
        }
        case Stmt.If(_, var body, var orElse, _, _) -> {
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.While(var test, var body, var orElse, _, _) -> {
          compileModuleExpressions(scopeContext, test);
          compileModuleStatements(scopeContext, body.stmts());
          compileModuleStatements(scopeContext, orElse.stmts());
        }
        case Stmt.For(var target, var iter, var body, var orElse, _, _) -> {
          compileModuleTargetExprs(scopeContext, target);
          compileModuleExpressions(scopeContext, iter);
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
        case Stmt.With(var items, var body, _, _) -> {
          for (var item : items) {
            compileModuleExpressions(scopeContext, item.contextExpr());
            item.target().ifPresent(target -> compileModuleTargetExprs(scopeContext, target));
          }
          compileModuleStatements(scopeContext, body.stmts());
        }
        case Stmt.Break _, Stmt.Continue _, Stmt.Global _, Stmt.Import _,
             Stmt.ImportFrom _, Stmt.Return _ -> {}
        case Stmt.Yield _ -> { }  // unreachable: a yield is rejected outside a function
      }
    }
  }

  /// Compiles the lambda functions of the expressions evaluated at module scope.
  private static void compileModuleExpressions(FunctionScopeContext scopeContext, Expr expr) {
    switch (expr) {
      case Expr.Lambda(var function, _, _) -> compileTree(scopeContext, scopeContext.resolveScope(function));
      case Expr.Name _, Expr.Literal _, Expr.NoneLiteral _, Expr.EllipsisLiteral _ -> { }
      case Expr.BinOp(_, var left, var right, _, _) -> {
        compileModuleExpressions(scopeContext, left);
        compileModuleExpressions(scopeContext, right);
      }
      case Expr.UnaryOp(_, var operand, _, _) -> compileModuleExpressions(scopeContext, operand);
      case Expr.Not(var operand, _, _) -> compileModuleExpressions(scopeContext, operand);
      case Expr.And(var left, var right, _, _) -> {
        compileModuleExpressions(scopeContext, left);
        compileModuleExpressions(scopeContext, right);
      }
      case Expr.Or(var left, var right, _, _) -> {
        compileModuleExpressions(scopeContext, left);
        compileModuleExpressions(scopeContext, right);
      }
      case Expr.NamedAssignment(_, var value, _, _) -> compileModuleExpressions(scopeContext, value);
      case Expr.Yield _ -> { }  // unreachable: a yield expression is rejected outside a function
      case Expr.Compare(var first, _, var rest, _, _) -> {
        compileModuleExpressions(scopeContext, first);
        for (var restItem : rest) {
          compileModuleExpressions(scopeContext, restItem);
        }
      }
      case Expr.Conditional(var test, var then, var orElse, _, _) -> {
        compileModuleExpressions(scopeContext, test);
        compileModuleExpressions(scopeContext, then);
        compileModuleExpressions(scopeContext, orElse);
      }
      case Expr.Call(var func, var args, _, _) -> {
        compileModuleExpressions(scopeContext, func);
        compileModuleCallArguments(scopeContext, args);
      }
      case Expr.MethodCall(var receiver, _, var args, _, _) -> {
        compileModuleExpressions(scopeContext, receiver);
        compileModuleCallArguments(scopeContext, args);
      }
      case Expr.Attribute(var receiver, _, _, _) -> compileModuleExpressions(scopeContext, receiver);
      case Expr.Subscript(var value, var index, _, _) -> {
        compileModuleExpressions(scopeContext, value);
        compileModuleExpressions(scopeContext, index);
      }
      case Expr.Slice(var lower, var upper, var step, _, _) -> {
        compileModuleExpressions(scopeContext, lower);
        compileModuleExpressions(scopeContext, upper);
        compileModuleExpressions(scopeContext, step);
      }
      case Expr.ListDisplay(var elements, _, _) -> compileModuleExprs(scopeContext, elements);
      case Expr.TupleDisplay(var elements, _, _) -> compileModuleExprs(scopeContext, elements);
      case Expr.SetDisplay(var elements, _, _) -> compileModuleExprs(scopeContext, elements);
      case Expr.DictDisplay(var entries, _, _) -> {
        for (var entry : entries) {
          compileModuleExpressions(scopeContext, entry.key());
          compileModuleExpressions(scopeContext, entry.value());
        }
      }
      case Expr.JoinedString(var parts, _, _) -> compileModuleFStringParts(scopeContext, parts);
      case Expr.Comprehension(var _, var clauses, var key, var element, _, _) -> {
        for (var clause : clauses) {
          compileModuleExpressions(scopeContext, clause.iterable());
          compileModuleTargetExprs(scopeContext, clause.target());
          compileModuleExprs(scopeContext, clause.filters());
        }
        key.ifPresent(k -> compileModuleExpressions(scopeContext, k));
        compileModuleExpressions(scopeContext, element);
      }
      case Expr.GeneratorExpr(var function, var iterable, _, _) -> {
        compileModuleExpressions(scopeContext, iterable);
        compileTree(scopeContext, scopeContext.resolveScope(function));
      }
    }
  }

  private static void compileModuleCallArguments(FunctionScopeContext scopeContext, Expr.CallArguments args) {
    compileModuleExprs(scopeContext, args.positional());
    for (var keyword : args.keywords()) {
      compileModuleExpressions(scopeContext, keyword.value());
    }
  }

  private static void compileModuleExprs(FunctionScopeContext scopeContext, List<Expr> exprs) {
    for (var expr : exprs) {
      compileModuleExpressions(scopeContext, expr);
    }
  }

  private static void compileModuleFStringParts(FunctionScopeContext scopeContext,
                                                List<Expr.FStringPart> parts) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field(var expression, _, _, var formatSpec, _, _, _)) {
        compileModuleExpressions(scopeContext, expression);
        compileModuleFStringParts(scopeContext, formatSpec);
      }
    }
  }

  /// The expressions read by an assignment target, walked like any other module expression.
  private static void compileModuleTargetExprs(FunctionScopeContext scopeContext, Target target) {
    switch (target) {
      case Target.NameTarget _ -> { }
      case Target.SubscriptTarget(var value, var index, _, _) -> {
        compileModuleExpressions(scopeContext, value);
        compileModuleExpressions(scopeContext, index);
      }
      case Target.SequenceTarget(var elements, _, _) -> {
        for (var element : elements) {
          compileModuleTargetExprs(scopeContext, element);
        }
      }
      case Target.StarTarget(var inner, _, _) -> compileModuleTargetExprs(scopeContext, inner);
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
