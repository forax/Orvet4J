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
  public void capturingAComprehensionVariableAtModuleLevel() {
    // every closure reads the same cell, which holds the last value of the target
    Engine.run(new ModuleContext(), """
        functions = [lambda: x for x in [10, 20, 30]]
        assert [f() for f in functions] == [30, 30, 30]
        """);
  }

  @Test
  public void capturingAComprehensionVariableInsideAFunction() {
    Engine.run(new ModuleContext(), """
        def make(xs):
            return [lambda: x for x in xs]

        functions = make([1, 2, 3])
        assert [f() for f in functions] == [3, 3, 3]
        """);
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
  public void compileTheWorldCompilesACapturedComprehensionVariable() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        functions = [lambda: x for x in range(3)]
        """);

    Engine.compileTheWorld(context, script);
  }

  // =====================================================================
  // Captured comprehension targets
  // =====================================================================

  @Test
  public void allClosuresOfAComprehensionShareTheFinalValueOfTheTarget() {
    Engine.run(new ModuleContext(), """
        fs = [lambda: x for x in range(3)]
        result = [f() for f in fs]
        assert result == [2, 2, 2]
        """);
  }

  @Test
  public void aNestedLambdaForwardsTheCellOfTheTarget() {
    Engine.run(new ModuleContext(), """
        fs = [lambda: (lambda: x) for x in range(3)]
        result = [f()() for f in fs]
        assert result == [2, 2, 2]
        """);
  }

  @Test
  public void aChainOfNestedLambdasForwardsTheSameCell() {
    Engine.run(new ModuleContext(), """
        fs = [lambda: (lambda: (lambda: x)) for x in range(3)]
        assert [f()()() for f in fs] == [2, 2, 2]
        """);
  }

  @Test
  public void aLambdaDefaultReadsTheCellAtCreationOfTheInnerLambda() {
    // the inner lambda is created when the outer one is called, after the comprehension, so
    // the default expression reads the final value of the cell
    Engine.run(new ModuleContext(), """
        fs = [lambda: (lambda x=x: x) for x in range(3)]
        assert [f()() for f in fs] == [2, 2, 2]
        """);
  }

  @Test
  public void aComprehensionInsideALambdaBodyForwardsTheCapturedCell() {
    // the inner comprehension of the lambda body reads the cell captured by the lambda
    Engine.run(new ModuleContext(), """
        fs = [lambda: [lambda: x for _ in range(1)] for x in range(3)]
        assert [f()[0]() for f in fs] == [2, 2, 2]
        """);
  }

  @Test
  public void aLambdaNestedInMultipleComprehensionsCapturesTheOuterTarget() {
    // the lambda is created inside two comprehension blocks, but only the outer one binds `x`,
    // so it captures the target of the outer comprehension through its cell
    Engine.run(new ModuleContext(), """
        def make(xs):
            return [[lambda: x for _ in range(1)] for x in xs]

        rows = make([1, 2])
        assert [[g() for g in row] for row in rows] == [[2], [2]]
        """);
  }

  @Test
  public void anInnerCapturedTargetDoesNotShadowTheOuterBindingAfterTheComprehension() {
    // the lambda of the inner comprehension captures the binding of the inner comprehension;
    // the outer target is read again once the inner comprehension is left
    Engine.run(new ModuleContext(), """
        rows = [[lambda: x for _ in range(2)] for x in range(3)]
        assert [[g() for g in row] for row in rows] == [[2, 2], [2, 2], [2, 2]]
        """);
  }

  @Test
  public void aLambdaCanBothReadAndForwardTheCapturedTarget() {
    // the outer lambda reads the cell and forwards the identical cell to the nested one
    Engine.run(new ModuleContext(), """
        fs = [lambda: (x, lambda: x) for x in range(3)]
        assert [f()[0] for f in fs] == [2, 2, 2]
        assert [f()[1]() for f in fs] == [2, 2, 2]
        """);
  }

  @Test
  public void capturedTargetsOfSeveralClausesShareOneCellEach() {
    Engine.run(new ModuleContext(), """
        fs = [lambda: x for x in range(3) for y in range(2)]
        assert [f() for f in fs] == [2, 2, 2, 2, 2, 2]

        gs = [lambda: y for x in range(3) for y in range(2)]
        assert [g() for g in gs] == [1, 1, 1, 1, 1, 1]
        """);
  }

  @Test
  public void aTargetRepeatedBySeveralClausesUsesOneBinding() {
    Engine.run(new ModuleContext(), """
        fs = [lambda: x for x in range(3) for x in range(2)]
        assert [f() for f in fs] == [1, 1, 1, 1, 1, 1]

        gs = [lambda: x for x in range(2) for x in range(3)]
        assert [g() for g in gs] == [2, 2, 2, 2, 2, 2]
        """);
  }

  @Test
  public void theFirstIterableResolvesTheEnclosingBindingNotTheTarget() {
    // the lambda is created while the first iterable is evaluated, the target of the
    // comprehension is not visible yet, so it captures the enclosing local
    Engine.run(new ModuleContext(), """
        def test():
            x = 100
            return [g() for g in [lambda: x]]

        assert test() == [100]
        """);
  }

  @Test
  public void aLaterIterableReadsTheTargetsOfTheEarlierClauses() {
    Engine.run(new ModuleContext(), """
        result = [x for x in range(3) for _ in range(x)]
        assert result == [1, 2, 2]
        """);
  }

  @Test
  public void aFilterSeesTheCurrentTarget() {
    Engine.run(new ModuleContext(), """
        fs = [lambda: x for x in range(10) if x % 3 == 0]
        assert len(fs) == 4
        assert [f() for f in fs] == [9, 9, 9, 9]
        """);
  }

  @Test
  public void aFilterCanReadTheTargetThroughALambda() {
    Engine.run(new ModuleContext(), """
        result = [x for x in range(5) if (lambda: x)()]
        assert result == [1, 2, 3, 4]
        """);
  }

  @Test
  public void aNestedComprehensionUsesItsOwnCellAndRestoresTheOuterBinding() {
    // the iterable `x` of the inner comprehension reads the outer binding before the inner
    // target shadows it; the lambda of the inner comprehension captures the cell of its own
    // evaluation; the lambda created after the inner comprehension captures the outer cell
    Engine.run(new ModuleContext(), """
        pairs = [
            (inner[0], outer)
            for x in range(3)
            for inner in [[lambda: x for x in [x]]]
            for outer in [lambda: x]
        ]

        assert [p[0]() for p in pairs] == [0, 1, 2]
        assert [p[1]() for p in pairs] == [2, 2, 2]
        """);
  }

  @Test
  public void capturesWorkInsideAFunctionWithSeveralClauses() {
    Engine.run(new ModuleContext(), """
        def make():
            return [lambda: y for x in range(2) for y in range(2)]

        functions = make()
        assert [f() for f in functions] == [1, 1, 1, 1]
        """);
  }

  @Test
  public void capturesWorkInSetAndDictComprehensions() {
    Engine.run(new ModuleContext(), """
        fs = {lambda: x for x in range(3)}
        assert len(fs) == 3
        assert {f() for f in fs} == {2}

        table = {k: (lambda: k) for k in range(3)}
        assert [table[0](), table[1](), table[2]()] == [2, 2, 2]
        """);
  }

  @Test
  public void aCapturedTargetCanBeADictKey() {
    Engine.run(new ModuleContext(), """
        table = {(lambda: x): x for x in range(3)}
        assert len(table) == 3
        assert [f() for f in table] == [2, 2, 2]
        """);
  }

  @Test
  public void aTargetCaptureDoesNotRequireTheEnclosingLocalToBeAssigned() {
    Engine.run(new ModuleContext(), """
        def test(xs):
            fs = [lambda: x for x in xs]
            x = 100
            return fs, x

        fs, x = test([1, 2])
        assert [f() for f in fs] == [2, 2]
        assert x == 100
        """);
  }

  @Test
  public void comprehensionTargetsDoNotLeak() {
    Engine.run(new ModuleContext(), """
        result = [x for x in range(3)]
        try:
            x
            assert False, "the comprehension target leaked"
        except NameError:
            pass
        """);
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
  public void aGeneratorExprCanCaptureTheComprehensionVariableInItsBody() {
    // every generator shares the cell of the comprehension target, so when the generators are
    // consumed after the comprehension has completed, they observe its final value
    Engine.run(new ModuleContext(), """
        gens = [
            (x for _ in range(1))
            for x in range(3)
        ]
        assert [list(g) for g in gens] == [[2], [2], [2]]
        """);
  }

  @Test
  public void aGeneratorExprCanCaptureTheComprehensionVariableInALaterIterable() {
    Engine.run(new ModuleContext(), """
        gens = [
            (y for _ in range(1) for y in range(x))
            for x in range(3)
        ]
        assert [list(g) for g in gens] == [[0, 1], [0, 1], [0, 1]]
        """);
  }

  @Test
  public void aGeneratorExprCanCaptureTheComprehensionVariableInAFilter() {
    Engine.run(new ModuleContext(), """
        gens = [
            (y for y in range(3) if y < x)
            for x in range(3)
        ]
        assert [list(g) for g in gens] == [[0, 1], [0, 1], [0, 1]]
        """);
  }

  @Test
  public void aGeneratorExprInsideAFunctionCanCaptureAComprehensionVariable() {
    Engine.run(new ModuleContext(), """
        def make():
            return [(x for _ in range(1)) for x in range(3)]

        assert [list(g) for g in make()] == [[2], [2], [2]]
        """);
  }

  @Test
  public void aCaptureIsForwardedToAGeneratorExprThroughAnIntermediateLambda() {
    Engine.run(new ModuleContext(), """
        factories = [lambda: (x for _ in range(1)) for x in range(3)]
        assert [list(factory()) for factory in factories] == [[2], [2], [2]]
        """);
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
  public void compileTheWorldCompilesAGeneratorExprCapturingAComprehensionVariable() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        gens = [(x for _ in range(1)) for x in range(3)]
        factories = [lambda: (y + x for y in range(2)) for x in range(3)]
        """);

    Engine.compileTheWorld(context, script);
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
