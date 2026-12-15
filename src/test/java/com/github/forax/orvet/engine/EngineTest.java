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
}
