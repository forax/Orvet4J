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
  public void aCapturedLocalReassignedByItsOwnerIsObservedByTheClosure() {
    // no top-level comprehension creates a lambda, so the module scope analysis is skipped:
    // the body of `unused` is only compiled when it is called, and the closure observes
    // the current value of the captured binding (late binding)
    Engine.run(new ModuleContext(), """
        def unused():
            x = 1
            def g():
                return x
            x = 2
            return g()

        result = unused()
        """);
  }

  @Test
  public void theModuleScopeAnalysisRunsWhenATopLevelComprehensionCreatesALambda() {
    // the same script as above, with a lambda created by a top-level comprehension:
    // the module scope analysis runs and the capture of `x` is compiled through a cell
    Engine.run(new ModuleContext(), """
        functions = [lambda x=x: x for x in range(3)]

        def unused():
            x = 1
            def g():
                return x
            x = 2
            return g()

        result = unused()
        assert result == 2
        """);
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
  // =====================================================================
  // Generator expressions
  // =====================================================================

  @Test
  public void generatorExpressionYieldsInOrderAndIsExhausted() {
    Engine.run(new ModuleContext(), """
        gen = (x * x for x in range(5))
        assert next(gen) == 0
        assert next(gen) == 1
        assert list(gen) == [4, 9, 16]
        assert next(gen, "done") == "done"
        """);
  }

  @Test
  public void theOutermostIterableIsEvaluatedAtCreation() {
    Engine.run(new ModuleContext(), """
        def values():
            print("evaluated")
            return range(3)

        gen = (x * x for x in values())
        print("created")
        assert next(gen) == 0
        """);
  }

  @Test
  public void theElementIsEvaluatedLazily() {
    Engine.run(new ModuleContext(), """
        def square(x):
            print("square", x)
            return x * x

        gen = (square(x) for x in range(3))
        print("created")
        assert next(gen) == 0
        """);
  }

  @Test
  public void multipleClausesAndFilters() {
    Engine.run(new ModuleContext(), """
        gen = (
            (x, y)
            for x in range(3)
            for y in range(x)
            if y < 2
        )
        assert list(gen) == [(1, 0), (2, 0), (2, 1)]
        """);
  }

  @Test
  public void multipleFiltersInOneClause() {
    Engine.run(new ModuleContext(), """
        gen = (x for x in range(10) if x % 2 == 0 if x > 3)
        assert list(gen) == [4, 6, 8]
        """);
  }

  @Test
  public void tupleAndListUnpackingTargets() {
    Engine.run(new ModuleContext(), """
        gen = (a + b for a, b in [(1, 2), (3, 4)])
        assert list(gen) == [3, 7]

        gen2 = (a for [a, b] in [[5, 6], [7, 8]])
        assert list(gen2) == [5, 7]
        """);
  }

  @Test
  public void anEmptyIterableProducesAnEmptyGenerator() {
    Engine.run(new ModuleContext(), """
        gen = (x for x in [])
        assert list(gen) == []
        assert next(gen, "done") == "done"
        """);
  }

  @Test
  public void twoGeneratorExpressionsInOneExpression() {
    Engine.run(new ModuleContext(), """
        total = sum(a for a in range(3)) + sum(b for b in range(4))
        assert total == 9
        """);
  }

  @Test
  public void generatorsOfTheSameExpressionAreIndependent() {
    Engine.run(new ModuleContext(), """
        def make():
            return (x for x in range(3))

        a = make()
        b = make()
        assert next(a) == 0
        assert next(a) == 1
        assert list(b) == [0, 1, 2]
        assert list(a) == [2]
        """);
  }

  @Test
  public void aGeneratorIsItsOwnIterator() {
    Engine.run(new ModuleContext(), """
        gen = (x for x in range(2))
        assert iter(gen) is gen
        assert list(iter(gen)) == [0, 1]
        """);
  }

  @Test
  public void anUnparenthesizedGeneratorExprIsTheSoleArgumentOfACall() {
    Engine.run(new ModuleContext(), """
        assert sum(x * x for x in range(10)) == 285

        def limit(xs):
            return list(xs)[:3]

        assert limit(x * 2 for x in range(5)) == [0, 2, 4]
        """);
  }

  @Test
  public void anErrorFromTheOutermostIterableOccursAtCreation() {
    assertThrows(PyTypeError.class, () -> Engine.run(new ModuleContext(), """
        gen = (x for x in 42)
        """));
  }

  @Test
  public void anErrorFromTheBodyOccursAtConsumption() {
    Engine.run(new ModuleContext(), """
        gen = (x[0] for x in range(3))
        try:
            next(gen)
            assert False, "the body error should occur at consumption"
        except TypeError:
            pass
        """);
  }

  @Test
  public void sendCloseStillWorkOnAGenerator() {
    Engine.run(new ModuleContext(), """
        source = (x + 1 for x in range(3))
        gen = (v * 2 for v in source)
        assert gen.send(None) == 2
        assert gen.send(0) == 4
        gen.close()
        assert list(gen) == []
        """);
  }

  @Test
  public void anEnclosingLocalIsCapturedByValue() {
    Engine.run(new ModuleContext(), """
        def test():
            factor = 10
            gen = (x * factor for x in range(3))
            return list(gen)

        assert test() == [0, 10, 20]
        """);
  }

  @Test
  public void aGeneratorExprCapturingAReassignedLocalObservesTheNewValue() {
    // the capture of the synthetic generator function is cell-backed, so the rebind of `x`
    // after the creation of the generator expression is visible when it is consumed
    Engine.run(new ModuleContext(), """
        def test():
            x = 1
            gen = (y + x for y in range(3))
            x = 2
            return gen

        assert list(test()) == [2, 3, 4]
        """);
  }

  @Test
  public void nestedGeneratorExpressions() {
    Engine.run(new ModuleContext(), """
        gen = (y * 10 for y in (x + 1 for x in range(3)))
        assert list(gen) == [10, 20, 30]
        """);
  }

  @Test
  public void generatorExpressionsInsideNestedFunctions() {
    Engine.run(new ModuleContext(), """
        def outer():
            def inner():
                return list(x * 2 for x in range(3))
            return inner()

        assert outer() == [0, 2, 4]
        """);
  }

  @Test
  public void generatorExprInAComprehensionAtModuleLevel() {
    Engine.run(new ModuleContext(), """
        gens = [
            (y for y in range(x))
            for x in range(3)
        ]
        assert [list(g) for g in gens] == [[], [0], [0, 1]]
        """);
  }

  @Test
  public void aGeneratorExprIterationVariableShadowsAnEnclosingComprehensionVariable() {
    Engine.run(new ModuleContext(), """
        gens = [
            (x * 2 for x in range(1))
            for x in range(3)
        ]
        assert [next(g) for g in gens] == [0, 0, 0]
        """);
  }

  @Test
  public void aGeneratorExprInsideAComprehensionInsideAFunction() {
    Engine.run(new ModuleContext(), """
        def make(n):
            return [list(g) for g in ((y for y in range(x)) for x in range(n))]

        assert make(3) == [[], [0], [0, 1]]
        """);
  }

  @Test
  public void capturingAComprehensionVariableInTheGeneratorExprBodyIsRejected() {
    assertThrows(SemanticErrorException.class, () -> Engine.run(new ModuleContext(), """
        gens = [
            (x for _ in range(1))
            for x in range(3)
        ]
        """));
  }

  @Test
  public void capturingAComprehensionVariableInALaterIterableIsRejected() {
    assertThrows(SemanticErrorException.class, () -> Engine.run(new ModuleContext(), """
        gens = [
            (y for _ in range(1) for y in range(x))
            for x in range(3)
        ]
        """));
  }

  @Test
  public void capturingAComprehensionVariableInAFilterIsRejected() {
    assertThrows(SemanticErrorException.class, () -> Engine.run(new ModuleContext(), """
        gens = [
            (y for y in range(10) if y < x)
            for x in range(3)
        ]
        """));
  }

  @Test
  public void capturingAComprehensionVariableInsideAFunctionByAGeneratorExprIsRejected() {
    assertThrows(SemanticErrorException.class, () -> Engine.run(new ModuleContext(), """
        def make():
            return [(x for _ in range(1)) for x in range(3)]

        make()
        """));
  }

  @Test
  public void compileTheWorldCompilesModuleLevelGeneratorExprs() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        marker = 42
        gen = (x * 2 for x in range(3))
        gens = [(y + marker for y in range(x)) for x in range(3)]
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldRejectsCapturingAComprehensionVariableByAGeneratorExpr() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        gens = [(x for _ in range(1)) for x in range(3)]
        """);

    assertThrows(SemanticErrorException.class, () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldCompilesGeneratorExprInsideFunctionBodies() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        def make(n):
            return (x * n for x in range(3))
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void anUnconsumedGeneratorExprDoesNotRunItsBody() {
    Engine.run(new ModuleContext(), """
        sideEffects = []

        def track(x):
            sideEffects.append(x)
            return x

        gen = (track(x) for x in range(3))
        assert sideEffects == []
        assert next(gen) == 0
        assert sideEffects == [0]
        gen.close()
        assert sideEffects == [0]
        """);
  }
}
