package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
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

  @Test
  public void compileTheWorldFindsLambdasInsideModuleLevelComprehensions() {
    var context = FunctionScopeContext.create();
    // the body of the lambda is wrong, so it is only reported if the comprehension is traversed
    var script = ASTBuilder.createScript("""
        v = [lambda: (w := w) for x in range(3)]
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldAcceptsLambdasInsideModuleLevelComprehensions() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        a = [lambda: 1 for x in range(3)]
        b = [lambda y=i: y for i in range(3)]
        c = {k: (lambda z: z) for k in range(3) if k > 0}
        """);

    Engine.compileTheWorld(context, script);
  }

  @Test
  public void compileTheWorldRejectsTheCaptureOfAnIterationVariable() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        v = [lambda: x for x in range(3)]
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldChecksLambdasInTheDefaultsOfAModuleLevelLambda() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        v = [lambda f=lambda: i: f for i in range(3)]
        """);

    assertThrows(SemanticErrorException.class,
        () -> Engine.compileTheWorld(context, script));
  }

  @Test
  public void compileTheWorldCompilesLambdasInsideComprehensionsOfAFunction() {
    var context = FunctionScopeContext.create();
    var script = ASTBuilder.createScript("""
        def outer():
            factor = 10
            return [lambda y: factor + y for x in range(3)]
        """);

    Engine.compileTheWorld(context, script);
  }
}
