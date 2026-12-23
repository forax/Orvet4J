package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.error.PyNameError;
import com.github.forax.orvet.rt.error.PyTypeError;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

public final class EngineTest {
  @Test
  public void compileTheWorldDoesNotExecuteTheModule() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        marker = 42

        def unused():
            return 7
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldCompilesNestedFunctionsThatAreNeverCalled() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        def outer():
            def inner():
                return value
                value = 1
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldFindsFunctionsInsideModuleBlocks() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        if False:
            def hidden():
                return value
                value = 1
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldCompilesModuleLevelLambdas() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        marker = 42
        f = lambda x: x + 1
        g = lambda: lambda: 1
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldCompilesModuleLevelComprehensions() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        values = [1, 2, 3]
        doubles = [x * 2 for x in values if x > 0]
        uniques = {x for x in values}
        table = {x: x * 2 for x in values}
        nested = [[y for y in range(x)] for x in values]
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldFindsLambdasInsideModuleBlocks() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        if False:
            f = lambda x: x + 1
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldChecksModuleLevelLambdaBodies() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        f = lambda: (v := v)
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldChecksLambdasInsideFunctionBodies() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        def outer():
            return lambda: (v := v)
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldChecksLambdasInFunctionDefaultExpressions() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        def make(callback=lambda: (v := v)):
            return callback()
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldChecksNestedLambdas() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        f = lambda: lambda: (v := v)
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  // =====================================================================
  // Lambdas inside comprehensions
  // =====================================================================

  @Test
  public void lambdaDefaultInsideAComprehensionIsEvaluatedAtCreation() {
    Engine.run(new ModuleContext(), """
        functions = [
            lambda x=x: x
            for x in [10, 20, 30]
        ]

        assert [f() for f in functions] == [10, 20, 30]
        """);
  }

  @Test
  public void nestedClosureInsideAComprehensionLambda() {
    Engine.run(new ModuleContext(), """
        functions = [
            lambda x=x: (lambda: x)
            for x in [10, 20, 30]
        ]

        assert [f()() for f in functions] == [10, 20, 30]
        """);
  }

  @Test
  public void lambdasInsideSetAndDictComprehensions() {
    Engine.run(new ModuleContext(), """
        functionCount = len({lambda x=x: x for x in [10, 20]})
        assert functionCount == 2

        table = {k: (lambda x=k: x) for k in [1, 2]}
        assert [table[1](), table[2]()] == [1, 2]
        """);
  }

  @Test
  public void comprehensionLambdaInsideAFunction() {
    Engine.run(new ModuleContext(), """
        def make(xs):
            return [lambda x=x: x for x in xs]

        functions = make([1, 2, 3])
        assert [f() for f in functions] == [1, 2, 3]
        """);
  }

  @Test
  public void comprehensionLambdaShadowsAnEnclosingLocal() {
    Engine.run(new ModuleContext(), """
        def make(xs):
            x = 100
            x = 200
            return [lambda x=x: x for x in xs]

        functions = make([1, 2, 3])
        assert [f() for f in functions] == [1, 2, 3]
        """);
  }

  @Test
  public void lambdaBodyMayUseAWalrusInsideAComprehension() {
    Engine.run(new ModuleContext(), """
        functions = [lambda: (v := 5) * 2 for x in [10, 20]]
        assert [f() for f in functions] == [10, 10]
        """);
  }

  @Test
  public void capturingAComprehensionVariableAtModuleLevelIsRejected() {
    assertThrows(SemanticErrorException.class,
        () -> Engine.run(new ModuleContext(), """
            functions = [lambda: x for x in [10, 20, 30]]
            """));
  }

  @Test
  public void capturingAComprehensionVariableInsideAFunctionIsRejected() {
    assertThrows(SemanticErrorException.class,
        () -> Engine.run(new ModuleContext(), """
            def make(xs):
                return [lambda: x for x in xs]

            functions = make([1, 2, 3])
            """));
  }

  @Test
  public void compileTheWorldCompilesLambdasInsideModuleComprehensions() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        functions = [lambda x=x: x for x in range(3)]
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldCompilesNestedLambdasInsideModuleComprehensions() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        functions = [lambda x=x: (lambda: x) for x in range(3)]
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldCompilesLambdasInsideComprehensionsInsideFunctions() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        def make(xs):
            return [lambda x=x: (lambda: x) for x in xs]
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldRejectsCapturingAComprehensionVariable() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        functions = [lambda: x for x in range(3)]
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void aModuleLevelFunctionBodyIsStillCheckedLazily() {
    // no top-level comprehension creates a lambda, so the module scope analysis is skipped:
    // the effectively-final violation of `unused` is only reported when its body is compiled
    Engine.run(new ModuleContext(), """
        def unused():
            x = 1
            def g():
                return x
            x = 2
            return g
        """);
  }

  @Test
  public void theModuleScopeAnalysisRunsWhenATopLevelComprehensionCreatesALambda() {
    // the same script as above, with a lambda created by a top-level comprehension:
    // the module scope analysis runs and reports the violation at compile time
    assertThrows(SemanticErrorException.class,
        () -> Engine.run(new ModuleContext(), """
            functions = [lambda x=x: x for x in range(3)]

            def unused():
                x = 1
                def g():
                    return x
                x = 2
                return g
            """));
  }

  @Test
  public void ellipsisIsThePythonSingleton() {
    Engine.run(new ModuleContext(), """
        assert ... is Ellipsis
        assert Ellipsis is ...
        assert ... == Ellipsis
        assert bool(...) is True
        assert str(...) == "Ellipsis"
        assert repr(...) == "Ellipsis"
        assert type(Ellipsis) is type(...)
        assert type(Ellipsis)() is ...
        assert hash(Ellipsis) == hash(...)

        table = {Ellipsis: "value"}
        assert table[...] == "value"

        saved = Ellipsis
        Ellipsis = "shadowed"
        assert saved is ...
        assert Ellipsis == "shadowed"
        """);
  }

  @Test
  public void ellipsisIsNotOrderable() {
    assertThrows(PyTypeError.class, () -> Engine.run(new ModuleContext(), "... < 1\n"));
  }

  @Test
  public void ellipsisTypeNameIsNotABuiltin() {
    assertThrows(PyNameError.class, () -> Engine.run(new ModuleContext(), "ellipsis\n"));
  }

  @Test
  public void ellipsisAsStubContainmentAndSubscript() {
    Engine.run(new ModuleContext(), """
        def stub(): ...
        assert stub() is None
        assert ... not in range(3)
        assert {(1, ...): "value"}[1, ...] == "value"
        """);
  }
}
