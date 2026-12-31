package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Stmt;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public final class ScopeAnalyzerTest {

  private static Map<Stmt.FunctionDef, ScopeAnalyzer.FunctionAnalysis> analyze(String source) {
    var script = ASTBuilder.createScript(source);
    return ScopeAnalyzer.analyzeAll(script);
  }

  private static void assertAccepts(String source) {
    analyze(source);
  }

  private static void assertRejected(String source, String messageFragment) {
    var ex = assertThrows(SemanticErrorException.class, () -> analyze(source));
    assertTrue(ex.getMessage().contains(messageFragment),
        () -> "expected message containing '" + messageFragment
            + "' but was: " + ex.getMessage());
  }

  private static ScopeAnalyzer.FunctionAnalysis byName(
      Map<Stmt.FunctionDef, ScopeAnalyzer.FunctionAnalysis> result, String name) {
    for (var entry : result.entrySet()) {
      if (entry.getKey().name().equals(name)) {
        return entry.getValue();
      }
    }
    var names = result.keySet().stream().map(Stmt.FunctionDef::name).toList();
    throw new AssertionError("no function '" + name + "' among " + names);
  }

  @Nested
  public final class AssertionExpressions {
    @Test
    public void assertionMessageResolvesAsAFreeVariable() {
      var result = analyze("""
          def outer(message):
              def inner(test):
                  assert test, message
              return inner
          """);
      assertEquals(Set.of("message"), byName(result, "inner").freeVariables());
    }

    @Test
    public void bothAssertionExpressionsAreCheckedForDefiniteAssignment() {
      assertRejected("""
          def f():
              assert test
              test = True
          """, "may be used before assignment");
      assertRejected("""
          def f(test):
              assert test, message
              message = "assigned later"
          """, "may be used before assignment");
    }
  }

  // =====================================================================
  // Pass 1 - locals, parameters, scope tree
  // =====================================================================

  @Nested
  public final class WithStatements {

    @Test
    public void asTargetIsALocalOfTheCurrentScope() {
      var result = analyze("""
          def f():
              with open('x') as file:
                  return file.read()
          """);
      assertTrue(byName(result, "f").locals().contains("file"));
    }

    @Test
    public void targetIsVisibleInTheBodyAndAfterwards() {
      assertAccepts("""
          def f():
              with m as x:
                  print(x)
              return x
          """);
    }

    @Test
    public void withDoesNotIntroduceAScope() {
      // the target and the body bindings live in the same scope: a nested function can
      // capture the target, and a later assignment is a binding of the same local
      var result = analyze("""
          def f():
              with m as x:
                  def g():
                      return x
                  x = 1
                  return g
          """);
      var analysis = byName(result, "f");
      assertTrue(analysis.locals().contains("x"));
    }

    @Test
    public void targetOfALaterItemIsVisibleInItsContextExpression() {
      assertAccepts("""
          def f():
              with m as a, n(a) as b:
                  return b
          """);
    }

    @Test
    public void bodyAssignmentIsCollected() {
      var result = analyze("""
          def f():
              with m:
                  x = 1
          """);
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void contextExpressionFreeVariableIsResolved() {
      var result = analyze("""
          def outer(m):
              def inner():
                  with m as x:
                      return x
              return inner
          """);
      assertEquals(Set.of("m"), byName(result, "inner").freeVariables());
    }

    @Test
    public void targetDeclaredGlobal() {
      assertAccepts("""
          g = None
          def f():
              global g
              with m as g:
                  print(g)
          """);
    }

    @Test
    public void targetAssignedBeforeGlobalDeclarationIsRejected() {
      assertRejected("""
          def f():
              with m as g:
                  print(g)
              global g
          """, "assigned to before global declaration");
    }

    @Test
    public void asTargetIsDefinitelyAssignedAtThePointOfDefinition() {
      // the target binding happens inside the protected range, before the suite runs
      assertAccepts("""
          def f():
              with m as x:
                  return lambda: x
          """);
    }

    @Test
    public void bodyBindingIsAnalyzedLikeAnyOtherBlock() {
      assertRejected("""
          def f():
              with m:
                  if cond:
                      x = 1
                  print(x)
          """, "may be used before assignment");
    }
  }

  @Nested
  public final class BindingsAndScopeTree {

    @Test
    public void mapIsKeyedOnTheAstNode() {
      var script = ASTBuilder.createScript("""
                    def f():
                        pass
                    """);
      var result = ScopeAnalyzer.analyzeAll(script);
      var node = (Stmt.FunctionDef) script.body().stmts().getFirst();
      assertSame(node, result.keySet().iterator().next());
    }

    @Test
    public void emptyScript() {
      var result = analyze("");
      assertTrue(result.isEmpty());
    }

    @Test
    public void emptyFunctionBody() {
      var result = analyze("""
                    def f():
                        pass
                    """);
      assertTrue(byName(result, "f").locals().isEmpty());
    }

    @Test
    public void parametersAreLocals() {
      var result = analyze("""
                    def f(a, b):
                        pass
                    """);
      assertEquals(Set.of("a", "b"), byName(result, "f").locals());
    }

    @Test
    public void restParameterIsLocal() {
      var result = analyze("""
                    def f(a, *rest):
                        pass
                    """);
      assertEquals(Set.of("a", "rest"), byName(result, "f").locals());
    }

    @Test
    public void simpleAssignmentCreatesLocal() {
      var result = analyze("""
                    def f():
                        x = 1
                    """);
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void augmentedAssignmentCreatesLocal() {
      var result = analyze("""
                    def f():
                        x = 0
                        x += 1
                    """);
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void forTargetCreatesLocal() {
      var result = analyze("""
                    def f():
                        for i in [1, 2]:
                            pass
                    """);
      assertTrue(byName(result, "f").locals().contains("i"));
    }

    @Test
    public void multipleAssignmentTargetsAreAllLocals() {
      var result = analyze("""
                    def f():
                        a = b = 1
                    """);
      assertEquals(Set.of("a", "b"), byName(result, "f").locals());
    }

    @Test
    public void tupleUnpackingTargetsAreLocals() {
      var result = analyze("""
                    def f():
                        a, b = 1, 2
                    """);
      assertEquals(Set.of("a", "b"), byName(result, "f").locals());
    }

    @Test
    public void nestedTupleUnpackingTargetsAreLocals() {
      var result = analyze("""
                    def f():
                        a, (b, c) = 1, (2, 3)
                    """);
      assertEquals(Set.of("a", "b", "c"), byName(result, "f").locals());
    }

    @Test
    public void listStyleSequenceTargetsBindLikeTupleTargets() {
      var result = analyze("""
                    def f():
                        [a, b] = 1, 2
                        c, [d, e] = 3, (4, 5)
                    """);
      assertEquals(Set.of("a", "b", "c", "d", "e"), byName(result, "f").locals());
    }

    @Test
    public void starredTargetsBindTheirWrappedName() {
      var result = analyze("""
                    def f():
                        a, *rest = 1, 2
                        *head, tail = 3, 4
                        first, *middle, last = 5, 6, 7
                    """);
      assertEquals(Set.of("a", "rest", "head", "tail", "first", "middle", "last"),
          byName(result, "f").locals());
    }

    @Test
    public void starredTargetInsideANestedSequenceBindsRecursively() {
      var result = analyze("""
                    def f():
                        a, (*b,) = 1, (2, 3)
                        (c, *d), e = 4, 5, 6
                        for g, *h in [[7, 8, 9]]:
                            pass
                    """);
      assertEquals(Set.of("a", "b", "c", "d", "e", "g", "h"), byName(result, "f").locals());
    }

    @Test
    public void sequenceTargetSubscriptExpressionsResolveThroughTheScope() {
      var result = analyze("""
                    def outer():
                        index = 0
                        def f():
                            container = [0, 0]
                            container[index], bound = 1, 2
                            return container
                    """);

      // the index expression of the subscript target is a free variable of f
      assertTrue(byName(result, "f").freeVariables().contains("index"));
      assertEquals(Set.of("container", "bound"), byName(result, "f").locals());
    }

    @Test
    public void sequenceAssignmentMarksEveryBoundNameAsAssigned() {
      assertAccepts("""
                    def f():
                        a, (b, *c) = 1, (2, 3)
                        return a + b
                    """);
    }

    @Test
    public void usingASequenceTargetNameBeforeItsAssignmentIsRejected() {
      assertRejected("""
                    def f():
                        print(a)
                        a, b = 1, 2
                    """, "may be used before assignment");
      assertRejected("""
                    def f():
                        print(rest)
                        a, *rest = 1, 2
                    """, "may be used before assignment");
    }

    @Test
    public void sequenceBoundNamesAreCapturedLikeOtherLocals() {
      var result = analyze("""
                    def outer():
                        a, *rest = 1, 2
                        def inner():
                            return a
                        return inner
                    """);

      assertTrue(byName(result, "inner").freeVariables().contains("a"));
      assertFalse(byName(result, "inner").freeVariables().contains("rest"));
    }

    @Test
    public void subscriptTargetDoesNotBind() {
      var result = analyze("""
                    def f():
                        a = [0]
                        a[0] = 1
                    """);
      assertEquals(Set.of("a"), byName(result, "f").locals());
    }

    @Test
    public void nestedFunctionNameIsLocalOfEnclosing() {
      var result = analyze("""
                    def outer():
                        def inner():
                            pass
                    """);
      assertTrue(byName(result, "outer").locals().contains("inner"));
      assertTrue(byName(result, "inner").locals().isEmpty());
    }

    @Test
    public void noBlockScoping() {
      var result = analyze("""
                    def f():
                        x = 0
                        if True:
                            x = 1
                        while False:
                            x = 2
                    """);
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void moduleNamesDoNotLeakIntoFunctions() {
      var result = analyze("""
                    x = 1
                    def f():
                        y = 2
                        return x + y
                    """);
      assertEquals(Set.of("y"), byName(result, "f").locals());
    }

    @Test
    public void keywordRestParameterIsLocal() {
      var result = analyze("""
      def f(a, *rest, **kw):
          pass
      """);
      assertEquals(Set.of("a", "rest", "kw"), byName(result, "f").locals());
    }

    @Test
    public void bindingsInASubscriptTargetAreCollected() {
      var result = analyze("""
          def f():
              d = {}
              d[(k := 1)] = 2
              return k
          """);
      assertEquals(Set.of("d", "k"), byName(result, "f").locals());
    }

    @Test
    public void lambdaInASubscriptTargetIsCollected() {
      assertAccepts("""
          def f(d):
              d[lambda: 0] = 1
              return len(d)
          """);
    }
  }

  // =====================================================================
  // Pass 2 - free-variable resolution
  // =====================================================================

  @Nested
  public final class FreeVariableResolution {

    @Test
    public void simpleCapture() {
      var result = analyze("""
                    def outer():
                        x = 1
                        def inner():
                            return x
                        return inner
                    """);
      assertEquals(Set.of("x"), byName(result, "inner").freeVariables());
      assertTrue(byName(result, "outer").freeVariables().isEmpty());
    }

    @Test
    public void noCaptureWhenLocalInSameFunction() {
      var result = analyze("""
                    def f():
                        x = 1
                        return x
                    """);
      assertTrue(byName(result, "f").freeVariables().isEmpty());
    }

    @Test
    public void moduleGlobalIsNotCaptured() {
      // module is not a function scope, so 'x' is a global reference, not a capture.
      var result = analyze("""
                    x = 1
                    def f():
                        return x
                    """);
      assertTrue(byName(result, "f").freeVariables().isEmpty());
    }

    @Test
    public void closureChainPropagation() {
      // 'middle' never reads y directly, but must re-export it for 'inner'.
      var result = analyze("""
                    def outer():
                        y = 1
                        def middle():
                            def inner():
                                return y
                        return middle
                    """);
      assertEquals(Set.of("y"), byName(result, "middle").freeVariables());
      assertEquals(Set.of("y"), byName(result, "inner").freeVariables());
    }

    @Test
    public void parameterIsCaptured() {
      var result = analyze("""
                    def outer(p):
                        def inner():
                            return p
                        return inner
                    """);
      assertEquals(Set.of("p"), byName(result, "inner").freeVariables());
    }

    @Test
    public void selfRecursionTopLevelIsNotCaptured() {
      var result = analyze("""
                    def fact(n):
                        return 1 if n <= 1 else n * fact(n - 1)
                    """);
      assertTrue(byName(result, "fact").freeVariables().isEmpty());
    }

    @Test
    public void selfRecursionIsCaptured() {
      var result = analyze("""
                    def outer():
                        def fact(n):
                            return 1 if n <= 1 else n * fact(n - 1)
                        return fact
                    """);
      assertEquals(Set.of("fact"), byName(result, "fact").freeVariables());
    }

    @Test
    public void deepNestingPropagatesFullChain() {
      var result = analyze("""
                    def a():
                        x = 1
                        def b():
                            def c():
                                def d():
                                    return x
                    """);
      assertEquals(Set.of("x"), byName(result, "b").freeVariables());
      assertEquals(Set.of("x"), byName(result, "c").freeVariables());
      assertEquals(Set.of("x"), byName(result, "d").freeVariables());
    }

    @Test
    public void freeVariableSetDoesNotContainLocals() {
      var result = analyze("""
                    def outer():
                        x = 1
                        def inner():
                            y = 2
                            return x + y
                        return inner
                    """);
      assertEquals(Set.of("x"), byName(result, "inner").freeVariables());
      assertFalse(byName(result, "inner").freeVariables().contains("y"));
    }
  }

  // =====================================================================
  // Pass 3 - cell selection (captured bindings that need a PyCell)
  // =====================================================================

  @Nested
  public final class CellSelection {

    @Test
    public void assignedOnceAndCapturedNeedsNoCell() {
      var result = analyze("""
                    def outer():
                        x = 1
                        def inner():
                            return x
                        return inner
                    """);
      assertTrue(byName(result, "outer").cells().isEmpty());
      assertTrue(byName(result, "inner").cellFrees().isEmpty());
    }

    @Test
    public void reassignedCapturedLocalNeedsACell() {
      // all the assignments of `x` happen before the closure is created; the conservative
      // policy still selects it as a cell because it meets the assignment-count condition
      var result = analyze("""
                    def outer():
                        x = 1
                        x = 2
                        def inner():
                            return x
                        return inner
                    """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
      assertEquals(Set.of("x"), byName(result, "inner").cellFrees());
    }

    @Test
    public void augAssignCountsAsReassignment() {
      var result = analyze("""
                    def outer():
                        x = 1
                        x += 2
                        def inner():
                            return x
                        return inner
                    """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
    }

    @Test
    public void reassignedCapturedParameterNeedsACell() {
      // a captured parameter needs a cell as soon as it is assigned at least once
      var result = analyze("""
                    def outer(p):
                        p = 1
                        def inner():
                            return p
                        return inner
                    """);
      assertEquals(Set.of("p"), byName(result, "outer").cells());
      assertEquals(Set.of("p"), byName(result, "inner").cellFrees());
    }

    @Test
    public void neverReassignedCapturedParameterNeedsNoCell() {
      var result = analyze("""
                    def outer(p):
                        def inner():
                            return p
                        return inner
                    """);
      assertTrue(byName(result, "outer").cells().isEmpty());
    }

    @Test
    public void reassignedLocalNotCapturedNeedsNoCell() {
      var result = analyze("""
                    def f():
                        x = 1
                        x = 2
                        return x
                    """);
      assertTrue(byName(result, "f").cells().isEmpty());
    }

    @Test
    public void reassignedParameterNotCapturedNeedsNoCell() {
      var result = analyze("""
                    def f(p):
                        p = 1
                        return p
                    """);
      assertTrue(byName(result, "f").cells().isEmpty());
    }

    @Test
    public void reassignedSelfRecursiveNameNeedsACell() {
      // the def binding and the later assignment are two assignments of the captured name
      var result = analyze("""
                    def outer():
                        def fact(n):
                            return 1 if n <= 1 else n * fact(n - 1)
                        fact = 5
                        return fact
                    """);
      assertEquals(Set.of("fact"), byName(result, "outer").cells());
      assertEquals(Set.of("fact"), byName(result, "fact").cellFrees());
    }

    @Test
    public void shadowedInIntermediateFunctionIsNotACapture() {
      // `inner` reads the local of `middle`, so `outer` has no capturing child for its `x`
      var result = analyze("""
          def outer():
              x = 1
              x = 2
              def middle():
                  x = 3
                  def inner():
                      return x
                  return inner
              return middle
          """);
      assertTrue(byName(result, "outer").cells().isEmpty());
      assertTrue(byName(result, "middle").cells().isEmpty());
      assertTrue(byName(result, "inner").cellFrees().isEmpty());
    }

    @Test
    public void moduleVariableReassignedAndShadowedInFunction() {
      var result = analyze("""
          x = 1
          x = 2
          def outer():
              x = 3
              def inner():
                  return x
              return inner
          """);
      assertTrue(byName(result, "outer").cells().isEmpty());
    }

    @Test
    public void transitiveCaptureMarksTheOwnerAndEveryForwardingScope() {
      // `x` is owned by `outer`; `middle` never reads it but forwards the same cell
      var result = analyze("""
          def outer():
              x = 1
              x = 2
              def middle():
                  def inner():
                      return x
                  return inner
              return middle
          """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
      assertEquals(Set.of("x"), byName(result, "middle").cellFrees());
      assertEquals(Set.of("x"), byName(result, "inner").cellFrees());
      assertTrue(byName(result, "middle").cells().isEmpty());
    }

    @Test
    public void capturedForTargetNeedsACell() {
      var result = analyze("""
          def outer(xs):
              fs = []
              for i in xs:
                  def g():
                      return i
                  fs.append(g)
              return fs
          """);
      assertEquals(Set.of("i"), byName(result, "outer").cells());
      assertEquals(Set.of("i"), byName(result, "g").cellFrees());
    }

    @Test
    public void capturedWhileBodyAssignmentNeedsACell() {
      var result = analyze("""
          def outer(c):
              while c:
                  x = 1
                  def inner():
                      return x
          """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
    }

    @Test
    public void selfRecursiveDefInsideLoopNeedsACell() {
      var result = analyze("""
          def outer(xs):
              for i in xs:
                  def f(n):
                      return f(n)
          """);
      assertEquals(Set.of("f"), byName(result, "outer").cells());
      assertEquals(Set.of("f"), byName(result, "f").cellFrees());
    }

    @Test
    public void loopElseAssignmentNeedsNoCellWhenNotNestedInLoop() {
      // the assignment of the `else` belongs to the enclosing context, it is not loop-assigned
      var result = analyze("""
          def outer(c):
              while c:
                  pass
              else:
                  x = 1
              def inner():
                  return x
              return inner
          """);
      assertTrue(byName(result, "outer").cells().isEmpty());
    }

    @Test
    public void loopElseAssignmentNeedsACellWhenEnclosingLoop() {
      var result = analyze("""
          def outer(c, d):
              while d:
                  while c:
                      pass
                  else:
                      x = 1
                  def inner():
                      return x
          """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
    }

    @Test
    public void loopVariableNotCapturedNeedsNoCell() {
      var result = analyze("""
          def f(xs):
              for i in xs:
                  pass
          """);
      assertTrue(byName(result, "f").cells().isEmpty());
    }

    @Test
    public void factoryParametersStayCapturedByValue() {
      // `v` is never reassigned in `make`, and the loop variable `i` is not captured
      var result = analyze("""
          def outer(xs):
              def make(v):
                  def get():
                      return v
                  return get
              fs = []
              for i in xs:
                  fs.append(make(i))
              return fs
          """);
      assertTrue(byName(result, "outer").cells().isEmpty());
      assertTrue(byName(result, "make").cells().isEmpty());
    }

    @Test
    public void everyCapturingChildSeesTheOwnerCell() {
      var result = analyze("""
          def outer():
              x = 1
              x = 2
              def g():
                  return x
              def h():
                  return x
              return g
          """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
      assertEquals(Set.of("x"), byName(result, "g").cellFrees());
      assertEquals(Set.of("x"), byName(result, "h").cellFrees());
    }

    @Test
    public void reassignedCapturedKeywordRestNeedsACell() {
      var result = analyze("""
      def outer(**kw):
          kw = 1
          def inner():
              return kw
          return inner
      """);
      assertEquals(Set.of("kw"), byName(result, "outer").cells());
    }

    @Test
    public void capturedRestParameterNeedsACellWhenReassigned() {
      var result = analyze("""
      def outer(*rest):
          rest = 1
          def inner():
              return rest
          return inner
      """);
      assertEquals(Set.of("rest"), byName(result, "outer").cells());
    }

    @Test
    public void walrusAssignedTwiceInSubscriptTargetsAndCapturedNeedsACell() {
      // the walrus of a subscript target is a local, assigned twice
      var result = analyze("""
          def f():
              d = {}
              d[(k := 1)] = 2
              d[(k := 3)] = 4
              def g():
                  return k
              return g
          """);
      assertEquals(Set.of("k"), byName(result, "f").cells());
    }

    @Test
    public void importedAndCapturedNeedsACellWhenReassigned() {
      var result = analyze("""
          def f():
              import math
              math = 2
              def g():
                  return math
              return g
          """);
      assertEquals(Set.of("math"), byName(result, "f").cells());
    }

    @Test
    public void unpackingTargetCapturedAndReassignedNeedsACell() {
      var result = analyze("""
          def f():
              a, b = 1, 2
              a, b = 3, 4
              def g():
                  return a + b
              return g
          """);
      assertEquals(Set.of("a", "b"), byName(result, "f").cells());
    }

    @Test
    public void functionDefinitionBindingCountsTowardTheCellCondition() {
      // two nested defs bind the same name, the second one is captured
      var result = analyze("""
          def outer():
              def f():
                  return 1
              def f():
                  return 2
              def g():
                  return f()
              return g
          """);
      assertEquals(Set.of("f"), byName(result, "outer").cells());
    }
  }

  // =====================================================================
  // Pass 4 - definite assignment
  // =====================================================================

  @Nested
  public final class DefiniteAssignment {

    // ---------------------------------------------------------------
    // Basic flow
    // ---------------------------------------------------------------

    @Test
    public void parameterIsAssignedAtEntry() {
      assertAccepts("""
                    def f(p):
                        return p
                    """);
    }

    @Test
    public void assignThenUse() {
      assertAccepts("""
                    def f():
                        x = 1
                        return x
                    """);
    }

    @Test
    public void readBeforeAssignRejected() {
      assertRejected("""
                    def f():
                        return x
                        x = 1
                    """, "may be used before assignment");
    }

    @Test
    public void augAssignReadsBeforeWriting() {
      assertRejected("""
                    def f():
                        x += 1
                    """, "may be used before assignment");
    }

    @Test
    public void multiTargetLeftToRight() {
      // x = x[0] = []  binds x first, then reads x for the subscript target.
      assertAccepts("""
                    def f():
                        x = x[0] = []
                    """);
    }

    @Test
    public void multiTargetLeftToRightReverseOrderRejected() {
      assertRejected("""
                    def f():
                        x[0] = x = []
                    """, "may be used before assignment");
    }

    @Test
    public void chainedAssignment() {
      assertAccepts("""
                    def f():
                        a = b = c = 1
                        return a + b + c
                    """);
    }

    @Test
    public void sameNameChainedAssignmentAccepted() {
      assertAccepts("""
          def f():
              x = x = 1
              return x
          """);
    }

    // ---------------------------------------------------------------
    // if / elif / else
    // ---------------------------------------------------------------

    @Test
    public void ifBothBranchesAssign() {
      assertAccepts("""
                    def f(c):
                        if c:
                            x = 1
                        else:
                            x = 2
                        return x
                    """);
    }

    @Test
    public void ifOneBranchAssignsRejected() {
      assertRejected("""
                    def f(c):
                        if c:
                            x = 1
                        return x
                    """, "may be used before assignment");
    }

    @Test
    public void elifChainNotExhaustiveRejected() {
      assertRejected("""
                    def f(a, b):
                        if a:
                            x = 1
                        elif b:
                            x = 2
                        return x
                    """, "may be used before assignment");
    }

    @Test
    public void elifChainWithElseAccepts() {
      assertAccepts("""
                    def f(a, b):
                        if a:
                            x = 1
                        elif b:
                            x = 2
                        else:
                            x = 3
                        return x
                    """);
    }

    @Test
    public void oneBranchReturnsOtherAssigns() {
      assertAccepts("""
                    def f(c):
                        if c:
                            return 0
                        x = 1
                        return x
                    """);
    }

    @Test
    public void bothBranchesReturnMakesUnreachable() {
      assertAccepts("""
                    def f(c):
                        if c:
                            return 1
                        else:
                            return 2
                        x = 3
                        return x
                    """);
    }

    // ---------------------------------------------------------------
    // while / for
    // ---------------------------------------------------------------

    @Test
    public void whileZeroIterationsRejected() {
      assertRejected("""
                    def f(c):
                        while c:
                            x = 1
                        return x
                    """, "may be used before assignment");
    }

    @Test
    public void forZeroIterationsRejected() {
      assertRejected("""
                    def f(xs):
                        for i in xs:
                            x = 1
                        return x
                    """, "may be used before assignment");
    }

    @Test
    public void whileWithElseAssigns() {
      assertAccepts("""
                    def f(c):
                        while c:
                            pass
                        else:
                            x = 1
                        return x
                    """);
    }

    @Test
    public void forWithElseAssigns() {
      assertAccepts("""
                    def f(xs):
                        for i in xs:
                            pass
                        else:
                            x = 1
                        return x
                    """);
    }

    @Test
    public void whileBodyAssignsBeforeUse() {
      assertAccepts("""
                    def f(c):
                        while c:
                            x = 1
                            return x
                    """);
    }

    @Test
    public void breakSkipsElse() {
      assertRejected("""
                    def f(c):
                        while c:
                            if c:
                                break
                        else:
                            x = 1
                        return x
                    """, "may be used before assignment");
    }

    @Test
    public void breakAssignsSkipsElseAccepted() {
      assertAccepts("""
                    def f(c):
                        while c:
                            if c:
                                x = 1
                                break
                        else:
                            x = 2
                        return x
                    """);
    }

    @Test
    public void whileExitsOnlyViaReturn() {
      // while whose else returns, and no break: following code is unreachable.
      assertAccepts("""
                    def f(c):
                        while c:
                            pass
                        else:
                            return 0
                        x = 1
                        return x
                    """);
    }

    @Test
    public void forTargetCheckedAgainstBase() {
      // 'a' is local (assigned in the `if c:` branch) but not definitely assigned
      // at the `for`, so reading it for the subscript target is rejected.
      assertRejected("""
            def f(xs, c):
                if c:
                    a = [0]
                for a[0] in xs:
                    pass
            """, "may be used before assignment");
    }

    @Test
    public void forSubscriptTargetWithBaseAssigned() {
      // 'a' is local and definitely assigned before the loop.
      assertAccepts("""
            def f(xs):
                a = [0]
                for a[0] in xs:
                    pass
            """);
    }

    @Test
    public void whileTrueIsTreatedAsReachableTail() {
      assertAccepts("""
          def f():
              while True:
                  pass
              x = 1
              return x
          """);
    }

    @Test
    public void forTargetBoundBeforeBody() {
      assertAccepts("""
          def f(xs):
              for i in xs:
                  return i
          """);
    }

    // ---------------------------------------------------------------
    // return / break / continue / unreachable tail
    // ---------------------------------------------------------------

    @Test
    public void returnMakesFollowingUnreachable() {
      assertAccepts("""
                    def f():
                        return 1
                        x = 2
                        return x
                    """);
    }

    @Test
    public void continueMakesFollowingUnreachable() {
      assertAccepts("""
                    def f(c):
                        while c:
                            continue
                            x = 1
                            return x
                    """);
    }

    @Test
    public void breakMakesFollowingUnreachable() {
      assertAccepts("""
                    def f(c):
                        while c:
                            break
                            x = 1
                            return x
                    """);
    }

    @Test
    public void unreachableDefAfterReturnBodyNotChecked() {
      assertAccepts("""
          def outer():
              return 1
              def inner():
                  return y
              y = 1
          """);
    }

    // ---------------------------------------------------------------
    // expressions: conditional, short-circuit
    // ---------------------------------------------------------------

    @Test
    public void conditionalExpressionChecksBothBranches() {
      assertRejected("""
                    def f(c):
                        y = 1 if c else x
                        x = 0
                        return y
                    """, "may be used before assignment");
    }

    @Test
    public void conditionalExpressionAcceptedWhenAllAssigned() {
      assertAccepts("""
                    def f(c):
                        x = 0
                        y = 1 if c else x
                        return y
                    """);
    }

    @Test
    public void shortCircuitAndChecksRightOperand() {
      assertRejected("""
            def f(c, d):
                if d:
                    x = 1
                return c and x
            """, "may be used before assignment");
    }

    @Test
    public void shortCircuitOrChecksRightOperand() {
      assertRejected("""
            def f(c, d):
                if d:
                    x = 1
                return c or x
            """, "may be used before assignment");
    }

    @Test
    public void shortCircuitReadBeforeBindRejected() {
      assertRejected("""
                    def f():
                        x = x and 1
                    """, "may be used before assignment");
    }

    // ---------------------------------------------------------------
    // capture at def time
    // ---------------------------------------------------------------

    @Test
    public void capturedAfterAssignmentAccepted() {
      assertAccepts("""
                    def outer():
                        x = 1
                        def inner():
                            return x
                        return inner
                    """);
    }

    @Test
    public void capturedBeforeAssignmentRejected() {
      assertRejected("""
                    def outer():
                        def inner():
                            return x
                        x = 1
                        return inner
                    """, "may be unassigned at the point of definition");
    }

    @Test
    public void capturedMustBeAssignedInAllPrecedingBranches() {
      assertRejected("""
                    def outer(c):
                        if c:
                            x = 1
                        def inner():
                            return x
                        return inner
                    """, "may be unassigned at the point of definition");
    }

    @Test
    public void capturedAfterIfElseAssignSelectsACell() {
      // `x` is assigned in both branches, so the capture is definitely assigned; the two
      // assignments still select a cell
      var result = analyze("""
                    def outer(c):
                        if c:
                            x = 1
                        else:
                            x = 2
                        def inner():
                            return x
                        return inner
                    """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
      assertEquals(Set.of("x"), byName(result, "inner").cellFrees());
    }

    @Test
    public void transitiveCaptureBeforeAssignmentRejected() {
      assertRejected("""
          def outer():
              def middle():
                  def inner():
                      return x
                  return inner
              x = 1
              return middle
          """, "may be unassigned at the point of definition");
    }

    @Test
    public void transitiveCaptureAfterAssignmentAccepted() {
      assertAccepts("""
          def outer():
              x = 1
              def middle():
                  def inner():
                      return x
                  return inner
              return middle
          """);
    }

    // ---------------------------------------------------------------
    // self / mutual recursion
    // ---------------------------------------------------------------

    @Test
    public void selfRecursionAccepted() {
      assertAccepts("""
                    def outer():
                        def fact(n):
                            return 1 if n <= 1 else n * fact(n - 1)
                        return fact
                    """);
    }

    @Test
    public void mutualRecursionRejected() {
      assertRejected("""
                    def outer():
                        def a():
                            return b()
                        def b():
                            return a()
                        return a
                    """, "captured by 'a'");
    }

    // ---------------------------------------------------------------
    // nested blocks flow correctly
    // ---------------------------------------------------------------

    @Test
    public void nestedIfsMerge() {
      assertAccepts("""
                    def f(a, b):
                        if a:
                            if b:
                                x = 1
                            else:
                                x = 2
                        else:
                            x = 3
                        return x
                    """);
    }

    @Test
    public void nestedLoopsWithBreakAccepted() {
      assertAccepts("""
                    def f(cs):
                        for c in cs:
                            while c:
                                if c:
                                    x = 1
                                    break
                            else:
                                x = 2
                            return x
                    """);
    }

    // ---------------------------------------------------------------
    // del
    // ---------------------------------------------------------------

    @Test
    public void delUndefinedBaseRejected() {
      assertRejected("""
          def f(c):
              if c:
                  xs = [0]
              del xs[0]
          """, "may be used before assignment");
    }

    @Test
    public void delSubscriptAccepted() {
      assertAccepts("""
          def f():
              xs = [0]
              del xs[0]
          """);
    }

    @Test
    public void delSubscriptDoesNotUnbind() {
      assertAccepts("""
          def f():
              xs = [0]
              del xs[0]
              xs.append(1)
          """);
    }

    @Test
    public void delUndefinedIndexRejected() {
      assertRejected("""
          def f(c):
              xs = [0]
              if c:
                  i = 0
              del xs[i]
          """, "may be used before assignment");
    }

    // ---------------------------------------------------------------
    // augmented assignment with a subscript target
    // ---------------------------------------------------------------

    @Test
    public void augAssignSubscriptUndefinedBaseRejected() {
      assertRejected("""
          def f(c):
              if c:
                  xs = [0]
              xs[0] += 1
          """, "may be used before assignment");
    }

    @Test
    public void augAssignSubscriptAccepted() {
      assertAccepts("""
          def f():
              xs = [0]
              xs[0] += 1
          """);
    }

    @Test
    public void augAssignSubscriptUndefinedIndexRejected() {
      assertRejected("""
          def f(c):
              xs = [0]
              if c:
                  i = 0
              xs[i] += 1
          """, "may be used before assignment");
    }

    
  // =====================================================================
  // Exception statements
  // =====================================================================

  @Nested
  public final class Exceptions {

    @Test
    public void exceptionAliasIsALocalOfItsScope() {
      var result = analyze("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  print(error)
          """);
      assertTrue(byName(result, "f").locals().contains("error"));
    }

    @Test
    public void exceptionAliasIsALocalAtModuleLevel() {
      // module level: the alias is registered like an assignment target
      assertAccepts("""
          try:
              operation()
          except ValueError as error:
              print(error)
          """);
    }

    @Test
    public void exceptionAliasIsNotUsableAfterItsHandler() {
      assertRejected("""
          try:
              operation()
          except ValueError as error:
              print(error)

          print(error)
          """, "may be used before assignment");
    }

    @Test
    public void exceptionAliasIsNotUsableAfterItsHandlerInsideAFunction() {
      assertRejected("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  print(error)
              print(error)
          """, "may be used before assignment");
    }

    @Test
    public void exceptionAliasShadowingAVariableIsStillDeletedAfterTheHandler() {
      assertRejected("""
          error = 1
          try:
              operation()
          except ValueError as error:
              print(error)
          print(error)
          """, "may be used before assignment");
    }

    @Test
    public void exceptionAliasIsUsableInNestedBlocksOfItsHandler() {
      assertAccepts("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  if True:
                      print(error)
          """);
    }

    @Test
    public void exceptionAliasOfOneHandlerIsNotVisibleInAnother() {
      assertRejected("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  print(error)
              except TypeError:
                  print(error)
          """, "may be used before assignment");
    }

    @Test
    public void capturingAnExceptionAliasInANestedFunctionIsRejected() {
      assertRejected("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  def g():
                      return error
          """, "can not be captured");
    }

    @Test
    public void capturingAnExceptionAliasThroughTwoLevelsIsRejected() {
      assertRejected("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  def g():
                      def h():
                          return error
          """, "can not be captured");
    }

    @Test
    public void aLocalOfTheNestedFunctionWithTheSameNameIsNotACapture() {
      assertAccepts("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  def g():
                      error = 1
                      return error
          """);
    }

    @Test
    public void referencingAnAliasOutsideItsHandlerFunctionIsRejectedAtTheUse() {
      assertRejected("""
          def f():
              try:
                  operation()
              except ValueError as error:
                  pass
              def g():
                  return error
          """, "can not be captured");
    }

    @Test
    public void returnInsideFinallyIsRejected() {
      assertRejected("""
          def f():
              try:
                  operation()
              finally:
                  return 1
          """, "'return' inside a 'finally' block");
    }

    @Test
    public void breakInsideFinallyIsRejected() {
      assertRejected("""
          while True:
              try:
                  operation()
              finally:
                  break
          """, "'break' inside a 'finally' block");
    }

    @Test
    public void continueInsideFinallyIsRejected() {
      assertRejected("""
          while True:
              try:
                  operation()
              finally:
                  continue
          """, "'continue' inside a 'finally' block");
    }

    @Test
    public void breakInsideALoopDeclaredInsideTheFinalizerIsRejected() {
      assertRejected("""
          try:
              operation()
          finally:
              while True:
                  break
          """, "'break' inside a 'finally' block");
    }

    @Test
    public void returnInsideANestedFunctionDeclaredInsideTheFinalizerIsValid() {
      assertAccepts("""
          def f():
              try:
                  operation()
              finally:
                  def g():
                      return 1
          """);
    }

    @Test
    public void returnInsideANestedFunctionInsideAHandlerIsValid() {
      assertAccepts("""
          def f():
              try:
                  operation()
              except ValueError:
                  def g():
                      return 1
          """);
    }

    @Test
    public void assignmentsOfTheBodyAreNotVisibleInHandlers() {
      assertRejected("""
          def f():
              try:
                  x = 1
                  raise ValueError('boom')
              except ValueError:
                  print(x)
          """, "may be used before assignment");
    }

    @Test
    public void assignmentsBeforeTheTryAreVisibleInHandlers() {
      assertAccepts("""
          def f():
              x = 1
              try:
                  raise ValueError('boom')
              except ValueError:
                  print(x)
          """);
    }

    @Test
    public void assignmentsOfHandlersSurviveWhenTheHandlerIsTheOnlyNormalPath() {
      // the body always raises into its only handler, so x is definitely assigned after the try
      assertAccepts("""
          def f():
              try:
                  raise ValueError('boom')
              except ValueError:
                  x = 1
              print(x)
          """);
    }

    @Test
    public void assignmentsOfHandlersDoNotSurviveWhenTheBodyCompletesNormally() {
      assertRejected("""
          def f(c):
              try:
                  if c:
                      raise ValueError('boom')
              except ValueError:
                  x = 1
              print(x)
          """, "may be used before assignment");
    }

    @Test
    public void assignmentsOfTheElseUseTheNormalCompletionStateOfTheBody() {
      assertAccepts("""
          def f():
              try:
                  x = 1
              except ValueError:
                  print('handler')
              else:
                  print(x)
          """);
    }

    @Test
    public void assignmentsOfTheBodyAreNotVisibleInTheElseWhenHandlersMayRun() {
      assertRejected("""
          def f():
              try:
                  x = 1
              except ValueError:
                  print('handler')
              else:
                  print(x)
              print(x)
          """, "may be used before assignment");
    }

    @Test
    public void anAssignmentGuaranteedByTheFinalizerSurvivesTheTryStatement() {
      assertAccepts("""
          def f():
              try:
                  operation()
              finally:
                  y = 1
              print(y)
          """);
    }

    @Test
    public void aConditionalAssignmentOfTheFinalizerIsNotGuaranteed() {
      assertRejected("""
          def f(c):
              try:
                  operation()
              finally:
                  if c:
                      y = 1
              print(y)
          """, "may be used before assignment");
    }

    @Test
    public void raiseExpressionVariablesAreChecked() {
      assertRejected("""
          def f(c):
              if c:
                  error = ValueError('x')
              raise error
          """, "may be used before assignment");
    }

    @Test
    public void raisingAGlobalVariableIsAccepted() {
      assertAccepts("""
          def f():
              raise error
          """);
    }

    @Test
    public void codeAfterAnUnconditionalRaiseIsUnreachable() {
      assertAccepts("""
          def f():
              raise ValueError('boom')
              return 1
          """);
    }

    @Test
    public void bindingsInARaiseArgumentAreCollected() {
      var result = analyze("""
          def f():
              try:
                  raise ValueError(x := 42)
              except ValueError:
                  x = 43
              return x
          """);
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void lambdaInARaiseArgumentIsCollected() {
      // before the fix, pass 2 resolved the lambda body against a scope
      // that was never registered, raising '$lambda' is not directly nested in 'f'
      assertAccepts("""
          def f():
              try:
                  raise ValueError(lambda: 1)
              except ValueError:
                  return 'caught'
          """);
    }

    @Test
    public void walrusBoundOnlyByARaiseArgumentIsNotCapturedFromTheGlobal() {
      // x is a local of f (bound by the walrus), so a nested function can not
      // silently read the module global instead
      assertRejected("""
          x = 'global'
          def f():
              def show():
                  return x
              raise ValueError(x := 'local')
              return show
          """, "variable 'x' is captured by 'show' but may be unassigned");
    }

    @Test
    public void finalizerIsCheckedWhenNoPathCompletesNormally() {
      // the return makes the protected body complete abruptly, the finalizer
      // still runs (on the exceptional path) and must be checked
      assertRejected("""
          def f():
              try:
                  return 1
              finally:
                  print(x)
              x = 2
          """, "may be used before assignment");
    }

    @Test
    public void codeAfterATryWithOnlyAbruptPathsIsUnreachable() {
      // no path of the try completes normally, so the code after it is unreachable
      // and, like after an unconditional raise, is not checked
      assertAccepts("""
          def f():
              try:
                  return 1
              finally:
                  x = 2
              print(x)
          """);
    }

    @Test
    public void finalizerThatCompletesAbruptlyIsAccepted() {
      assertAccepts("""
          def f():
              try:
                  return 1
              finally:
                  raise ValueError('boom')
          """);
    }
  }

  // =====================================================================
  // Assignment expressions (walrus operator)
  // =====================================================================

  @Nested
  public final class AssignmentExpressions {

    @Test
    public void walrusCreatesALocal() {
      var result = analyze("""
          def f():
              if (value := compute()) > 10:
                  return value
          """);
      assertTrue(byName(result, "f").locals().contains("value"));
    }

    @Test
    public void walrusInAnyExpressionPositionCreatesALocal() {
      var result = analyze("""
          def f(xs):
              total = (a := xs[0]) + (b := xs[1])
              return f'{a} {b}'
          """);
      var locals = byName(result, "f").locals();
      assertTrue(locals.contains("a"));
      assertTrue(locals.contains("b"));
    }

    @Test
    public void moduleLevelWalrusIsAGlobalNotACapture() {
      var result = analyze("""
          if (value := 42) > 10:
              pass

          def read():
              return value
          """);
      assertTrue(byName(result, "read").freeVariables().isEmpty());
    }

    @Test
    public void functionLocalWalrusIsACaptureWhenReadByNestedFunction() {
      var result = analyze("""
          def outer():
              (x := 10)
              def inner():
                  return x
              return inner
          """);
      assertEquals(Set.of("x"), byName(result, "inner").freeVariables());
    }

    @Test
    public void walrusMakesTheNameLocalAndShadowsAnOuterLocal() {
      var result = analyze("""
          def outer():
              x = 1
              def inner():
                  return (x := 5)
              return inner
          """);
      assertTrue(byName(result, "inner").locals().contains("x"));
      assertTrue(byName(result, "inner").freeVariables().isEmpty());
    }

    @Test
    public void walrusInADefaultExpressionBindsInTheEnclosingScope() {
      var result = analyze("""
          def outer():
              def inner(a=(x := 1)):
                  return a
              return x
          """);
      assertTrue(byName(result, "outer").locals().contains("x"));
      assertFalse(byName(result, "inner").locals().contains("x"));
    }

    @Test
    public void capturedWalrusAssignedTwiceSelectsACell() {
      var result = analyze("""
          def outer():
              (x := 1)
              if flag:
                  (x := 2)
              def inner():
                  return x
          """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
    }

    @Test
    public void capturedWalrusInsideALoopSelectsACell() {
      var result = analyze("""
          def outer():
              while (x := read()):
                  def inner():
                      return x
          """);
      assertEquals(Set.of("x"), byName(result, "outer").cells());
    }

    @Test
    public void walrusInAndRightOperandDoesNotDefinitelyAssign() {
      assertRejected("""
          def f(flag):
              x = (flag and (b := 1))
              return b
          """, "'b' may be used before assignment");
    }

    @Test
    public void walrusInOrRightOperandDoesNotDefinitelyAssign() {
      assertRejected("""
          def f(flag):
              x = (flag or (b := 1))
              return b
          """, "'b' may be used before assignment");
    }

    @Test
    public void walrusInOneConditionalBranchDoesNotDefinitelyAssign() {
      assertRejected("""
          def f(flag):
              x = (b := 1) if flag else 2
              return b
          """, "'b' may be used before assignment");
    }

    @Test
    public void walrusInBothConditionalBranchesDefinitelyAssigns() {
      assertAccepts("""
          def f(flag):
              x = (b := 1) if flag else (b := 2)
              return b
          """);
    }

    @Test
    public void walrusInIfTestDefinitelyAssignsForBothBranches() {
      assertAccepts("""
          def f():
              if (value := compute()) > 10:
                  return value
              return value
          """);
    }

    @Test
    public void walrusInWhileTestIsAssignedAfterTheLoop() {
      assertAccepts("""
          def f():
              while (item := read()):
                  pass
              return item
          """);
    }

    @Test
    public void walrusValueMayReadAlreadyAssignedLocals() {
      assertAccepts("""
          def f():
              x = 1
              return (x := x + 1)
          """);
    }

    @Test
    public void walrusValueMayNotReadItsOwnTargetBeforeAssignment() {
      assertRejected("""
          def f():
              return (x := x + 1)
          """, "'x' may be used before assignment");
    }

    @Test
    public void walrusBindingIsVisibleToTheStatementsAfterIt() {
      assertAccepts("""
          def f():
              (x := 1)
              return x
          """);
    }

    @Test
    public void walrusInADefaultExpressionMustBeAssignedBeforeItIsCaptured() {
      assertRejected("""
          def outer():
              def reader():
                  return x
              def inner(a=(x := 1)):
                  return a
              return reader()
          """, "may be unassigned at the point of definition");
    }

    @Test
    public void walrusInAssertTestDefinitelyAssigns() {
      assertAccepts("""
          def f():
              assert (value := check()) > 0
              return value
          """);
    }

    @Test
    public void walrusInAComparisonChainDoesNotLeakAfterTheChain() {
      // the first two operands are always evaluated
      var result = analyze("""
          def f(a):
              a < (y := 1) < 2
              return y
          """);
      assertTrue(byName(result, "f").locals().contains("y"));
    }

    @Test
    public void walrusInALaterComparisonOperandIsNotDefinite() {
      // operands after the second are short-circuited: y may never be bound
      assertRejected("""
          def f(a):
              a < 0 < (y := 1)
              return y
          """, "may be used before assignment");
    }

    @Test
    public void walrusBindingsCascadeThroughAComparisonChain() {
      // each operand of comparison i+1 is evaluated only after the operand of
      // comparison i, so it can read the binding performed by that operand
      assertAccepts("""
          def f(a):
              return a < (y := 1) < y
          """);
    }

    @Test
    public void walrusInAnAssertMessageIsNotDefinite() {
      // the message is only evaluated if the assertion fails: m may never be bound
      assertRejected("""
          def f(a):
              assert a, (m := 'no')
              return m
          """, "may be used before assignment");
    }

    @Test
    public void walrusInAnAssertMessageIsStillALocal() {
      var result = analyze("""
          def f(a):
              assert a, (m := 'no')
              return 1
          """);
      assertTrue(byName(result, "f").locals().contains("m"));
    }
  }


  @Nested
  public final class GlobalDeclarations {

    private ScopeAnalyzer.FunctionScope resolve(String source) {
      var script = ASTBuilder.createScript(source);
      var def = (Stmt.FunctionDef) script.body().stmts().getFirst();
      return ScopeAnalyzer.resolveTopLevel(def, FunctionScopeContext.create());
    }

    @Test
    public void declaredGlobalIsNeitherALocalNorAFreeVariable() {
      var scope = resolve("""
          def f():
              global counter
              counter = 1
              return counter
          """);
      assertTrue(scope.globals().contains("counter"));
      var analysis = scope.analysis();
      assertFalse(analysis.locals().contains("counter"));
      assertFalse(analysis.freeVariables().contains("counter"));
    }

    @Test
    public void declarationInsideAControlFlowBlockAppliesToTheWholeFunction() {
      var source = """
          def f(flag):
              if flag:
                  global counter
              counter = 1
              return counter
          """;
      var scope = resolve(source);
      assertTrue(scope.globals().contains("counter"));
      var analysis = scope.analysis();
      assertFalse(analysis.locals().contains("counter"));

      var inLoop = resolve("""
          def f():
              for _ in [1]:
                  global value
              value = 1
          """);
      assertTrue(inLoop.globals().contains("value"));
      assertFalse(inLoop.analysis().locals().contains("value"));

      var inTry = resolve("""
          def f():
              try:
                  pass
              except ValueError as e:
                  global alias
                  alias = 1
          """);
      assertTrue(inTry.globals().contains("alias"));
      assertFalse(inTry.analysis().locals().contains("alias"));
    }

    @Test
    public void nestedFunctionDeclarationDoesNotAffectTheParent() {
      var script = ASTBuilder.createScript("""
          def outer():
              def inner():
                  global counter
                  counter = 1
          """);
      var outer = (Stmt.FunctionDef) script.body().stmts().getFirst();
      var outerScope = ScopeAnalyzer.resolveTopLevel(outer, FunctionScopeContext.create());
      assertFalse(outerScope.globals().contains("counter"));
      var innerScope = outerScope.children().getFirst();
      assertTrue(innerScope.globals().contains("counter"));
      // the outer name binding stays a local of the outer function
      assertTrue(outerScope.analysis().locals().contains("inner"));
    }

    @Test
    public void nestedFunctionDeclaringGlobalDoesNotCaptureAnEnclosingLocal() {
      var result = analyze("""
          def outer():
              value = 1
              def inner():
                  global value
                  value = 2
              return inner
          """);
      var inner = byName(result, "inner");
      assertTrue(inner.freeVariables().isEmpty());
      assertFalse(inner.locals().contains("value"));
    }

    @Test
    public void globalNameIsRejectedWhenItIsAParameter() {
      assertRejected("""
          def f(counter):
              global counter
          """, "name 'counter' is parameter and global");
      assertRejected("""
          def f(a, *rest):
              global rest
          """, "name 'rest' is parameter and global");
    }

    @Test
    public void readBeforeTheDeclarationIsRejected() {
      assertRejected("""
          def f():
              return counter
              global counter
          """, "name 'counter' is used prior to global declaration");
    }

    @Test
    public void bindingBeforeTheDeclarationIsRejected() {
      assertRejected("""
          def f():
              counter = 1
              global counter
          """, "name 'counter' is assigned to before global declaration");
    }

    @Test
    public void augmentedAssignmentBeforeTheDeclarationIsRejected() {
      assertRejected("""
          def f():
              counter += 1
              global counter
          """, "name 'counter' is assigned to before global declaration");
    }

    @Test
    public void useBeforeTheDeclarationInsideAControlFlowBlockIsRejected() {
      assertRejected("""
          def f(flag):
              if flag:
                  return counter
              global counter
          """, "name 'counter' is used prior to global declaration");
      assertRejected("""
          def f():
              for _ in [1]:
                  value = 1
              global value
          """, "name 'value' is assigned to before global declaration");
    }

    @Test
    public void useBeforeTheDeclarationOfASemicolonSeparatedStatementIsRejected() {
      assertRejected("""
          def f():
              other = counter; global counter
          """, "name 'counter' is used prior to global declaration");
      assertAccepts("""
          def f():
              global counter; counter = 1
          """);
    }

    @Test
    public void everyBindingFormRespectsTheDeclarationOrder() {
      // walrus
      assertRejected("""
          def f():
              (value := 1)
              global value
          """, "name 'value' is assigned to before global declaration");
      // for target
      assertRejected("""
          def f():
              for item in [1]:
                  pass
              global item
          """, "name 'item' is assigned to before global declaration");
      // function definition name
      assertRejected("""
          def f():
              def callback():
                  pass
              global callback
          """, "name 'callback' is assigned to before global declaration");
      // import bound name
      assertRejected("""
          def f():
              import math
              global math
          """, "name 'math' is assigned to before global declaration");
      // exception alias
      assertRejected("""
          def f():
              try:
                  pass
              except ValueError as error:
                  pass
              global error
          """, "name 'error' is assigned to before global declaration");
    }

    @Test
    public void nestedFunctionDefaultsAndNameAreCheckedInTheEnclosingScope() {
      // the default expression is evaluated in the enclosing function
      assertRejected("""
          def outer():
              def inner(default=other):
                  pass
              global other
          """, "name 'other' is used prior to global declaration");
      // the nested function name is a binding of the enclosing function
      assertRejected("""
          def outer():
              def inner():
                  pass
              global inner
          """, "name 'inner' is assigned to before global declaration");
      // after the declaration, both are accepted
      assertAccepts("""
          def outer():
              global other
              other = 1
              def inner(default=other):
                  pass
              def named():
                  pass
          """);
    }

    @Test
    public void declaredGlobalIsBoundByEveryBindingForm() {
      var result = analyze("""
          def f():
              global a, b, c, d, e
              a = 1
              b += 1
              (c := 1)
              def d():
                  pass
              for e in [1]:
                  pass
          """);
      var locals = byName(result, "f").locals();
      for (var name : List.of("a", "b", "c", "d", "e")) {
        assertFalse(locals.contains(name), name);
      }
    }

    @Test
    public void functionWithoutGlobalDeclarationSkipsTheDiscoveryPass() {
      // the hint stays false, the discovery traversal never runs and the analysis is unchanged
      var script = ASTBuilder.createScript("""
          def f():
              value = 1
              return value
          """);
      var def = (Stmt.FunctionDef) script.body().stmts().getFirst();
      assertFalse(def.hasGlobalDeclaration());
      var scope = ScopeAnalyzer.resolveTopLevel(def, FunctionScopeContext.create());
      assertTrue(scope.globals().isEmpty());
      assertTrue(scope.analysis().locals().contains("value"));
    }

    @Test
    public void moduleLevelDeclarationIsANoopButValidatesOrdering() {
      // a declaration before any use is accepted
      assertAccepts("""
          global counter
          counter = 1
          print(counter)
          """);
      // CPython rejects uses that precede the declaration at module scope
      assertRejected("""
          print(counter)
          global counter
          """, "name 'counter' is used prior to global declaration");
      assertRejected("""
          counter = 1
          global counter
          """, "name 'counter' is assigned to before global declaration");
    }

    @Test
    public void duplicateDeclarationAndDeclarationOfABuiltinAreAccepted() {
      assertAccepts("""
          def f():
              global counter
              global counter
              counter = 1
          """);
      assertAccepts("""
          def f():
              global len
              len = 5
              return len
          """);
    }

    @Test
    public void globalDeclarationInAnIntermediateScopeStopsTheEnclosingLookup() {
      // b declares x global, so c must read the module global and not capture
      // the local x of a (CPython prints 0)
      var result = analyze("""
          x = 0
          def a():
              x = 1
              def b():
                  global x
                  def c():
                      return x
                  return c
              return b
          """);
      var analysisC = byName(result, "c");
      assertTrue(analysisC.freeVariables().isEmpty(),
          () -> "c should read the global, but captures " + analysisC.freeVariables());
      assertFalse(byName(result, "b").freeVariables().contains("x"));
      assertAccepts("""
          x = 0
          def a():
              x = 1
              def b():
                  global x
                  def c():
                      return x
                  return c
              return b
          r = a()()()
          """);
    }
  }


  @Nested
  public final class FromImports {

    @Test
    public void fromImportBoundNamesAreLocals() {
      var result = analyze("""
          def f():
              from math import sin, cos as cosine
          """);
      // the alias is bound, not the imported name
      assertEquals(Set.of("sin", "cosine"), byName(result, "f").locals());
    }

    @Test
    public void fromImportNameIsAssignedAfterTheStatement() {
      assertAccepts("""
          def f():
              from math import sin
              return sin
          """);
    }

    @Test
    public void fromImportNameUsedBeforeTheStatementIsRejected() {
      assertRejected("""
          def f():
              return sin
              from math import sin
          """, "may be used before assignment");
    }

    @Test
    public void fromImportNameDeclaredGlobalAfterTheStatementIsRejected() {
      assertRejected("""
          def f():
              from math import sin
              global sin
          """, "name 'sin' is assigned to before global declaration");
    }

    @Test
    public void fromImportNameDeclaredGlobalBindsTheModuleGlobal() {
      var result = analyze("""
          def f():
              global sine
              from math import sin as sine
          """);
      // a declared global name is not a local of the function
      assertFalse(byName(result, "f").locals().contains("sine"));
    }

    @Test
    public void fromImportInsideANestedFunctionCapturesWhenReassigned() {
      var result = analyze("""
          def f():
              from math import sin
              sin = 2
              def g():
                  return sin
              return g
          """);
      assertEquals(Set.of("sin"), byName(result, "f").cells());
    }
  }


  @Nested
  public final class Comprehensions {

    @Test
    public void iterationVariablesDoNotLeakIntoTheLocals() {
      var result = analyze("""
          def f():
              x = 42
              v = [x for x in range(3)]
              return x
          """);
      var analysis = byName(result, "f");
      assertEquals(Set.of("x", "v"), analysis.locals());
      assertTrue(analysis.freeVariables().isEmpty());
    }

    @Test
    public void generatedNamesAreNeitherLocalsNorFreeVariables() {
      var result = analyze("""
          def f(values):
              return [x * 2 for x in values]
          """);
      var analysis = byName(result, "f");
      assertEquals(Set.of("values"), analysis.locals());
      assertTrue(analysis.freeVariables().isEmpty());
    }

    @Test
    public void walrusInsideAComprehensionIsALocalOfTheFunction() {
      var result = analyze("""
          def f(values):
              last = 0
              out = [(last := x) for x in values]
              return out
          """);
      var analysis = byName(result, "f");
      assertEquals(Set.of("values", "last", "out"), analysis.locals());
    }

    @Test
    public void walrusInAFilterIsALocalOfTheFunction() {
      var result = analyze("""
          def f(values):
              v = [x for x in values if (flag := x) > 0]
              return v
          """);
      var analysis = byName(result, "f");
      assertEquals(Set.of("values", "v", "flag"), analysis.locals());
    }

    @Test
    public void walrusDeclaredGlobalCreatesNoLocal() {
      var result = analyze("""
          def f(values):
              global last
              v = [(last := x) for x in values]
              return v
          """);
      var analysis = byName(result, "f");
      assertEquals(Set.of("values", "v"), analysis.locals());
    }

    @Test
    public void aWalrusOfAZeroIterationComprehensionMayBeUsedBeforeAssignment() {
      assertRejected("""
          def f():
              v = [(last := x) for x in []]
              print(last)
          """, "may be used before assignment");
    }

    @Test
    public void aWalrusOfAFilteredComprehensionMayBeUsedBeforeAssignment() {
      assertRejected("""
          def f(values):
              v = [x for x in values if (last := x) > 0]
              print(last)
          """, "may be used before assignment");
    }

    @Test
    public void walrusAssignedBeforeTheComprehensionStaysDefinitelyAssignedAfterIt() {
      assertAccepts("""
          def f(values):
              last = 0
              v = [(last := x) for x in values]
              print(last)
          """);
    }

    @Test
    public void aWalrusAssignedOnlyInsideAComprehensionCanNotBeCaptured() {
      // the comprehension body runs zero or more times, so the capture-at-definition
      // check still rejects a capture of a target assigned only inside it
      assertRejected("""
          def f(values):
              v = [(last := x) for x in values]
              def g():
                  return last
              return g
          """, "variable 'last' is captured by 'g' but may be unassigned at the point of definition");
    }

    @Test
    public void aWalrusAssignedBeforeTheComprehensionIsCapturedThroughACell() {
      // `last` is definitely assigned before the comprehension; the walrus inside the
      // comprehension assigns it again, inside a loop, so the binding is cell-backed
      var result = analyze("""
          def f(values):
              last = 0
              v = [(last := x) for x in values]
              def g():
                  return last
              return g
          """);
      assertEquals(Set.of("last"), byName(result, "f").cells());
      assertEquals(Set.of("last"), byName(result, "g").cellFrees());
    }

    @Test
    public void nestedComprehensionsAndComprehensionsInLoopsAndTriesAreAccepted() {
      assertAccepts("""
          def f(matrix):
              m = [[y for y in row] for row in matrix]
              return m
          """);
      assertAccepts("""
          def f(xs):
              v = [y for y in [x for x in xs]]
              return v
          """);
      assertAccepts("""
          def f(n):
              total = 0
              try:
                  v = [i for i in range(n)]
              except ValueError:
                  v = []
              while n > 0:
                  w = [i for i in range(n)]
                  n -= 1
              return total
          """);
    }

    @Test
    public void comprehensionCollectsNoGlobals() {
      assertAccepts("""
          def f(values):
              v = [x for x in values if x > 0]
              return v
          """);
    }

    @Test
    public void aReadOfATargetBeforeItsClauseIsVisibleResolvesOutward() {
      // the filter of the first clause reads `y` before the target `y` of the second clause
      // is visible, so the read resolves to the local `y` of `f` instead of an error
      assertAccepts("""
          def f():
              y = 0
              return [x for x in [0] if y for y in [2]]
          """);
    }

    @Test
    public void aLambdaInAFilterReadingALaterTargetCapturesTheLocal() {
      // same resolution as above, but through a lambda: `y` is a free variable of the lambda,
      // it captures the local `y` of `f`, the target of the second clause is not visible yet
      var result = analyze("""
          def f():
              y = 0
              return [x for x in [0] if (lambda: y)() for y in [2]]
          """);
      assertEquals(Set.of("y"), byName(result, "$lambda").freeVariables());
    }
  }

  // =====================================================================
  // Lambda expressions
  // =====================================================================

  @Nested
  public final class Lambdas {

    private static ScopeAnalyzer.FunctionAnalysis byParams(
        Map<Stmt.FunctionDef, ScopeAnalyzer.FunctionAnalysis> result, String... parameters) {
      var expected = List.of(parameters);
      for (var entry : result.entrySet()) {
        var names = entry.getKey().parameters().stream().map(Stmt.FunctionDef.Param::name).toList();
        if (names.equals(expected)) {
          return entry.getValue();
        }
      }
      throw new AssertionError("no function with parameters " + expected);
    }

    @Test
    public void lambdaCapturesTheParameterOfTheEnclosingFunction() {
      var result = analyze("""
          def outer(x):
              return lambda y: x + y
          """);
      assertEquals(Set.of("x"), byName(result, "$lambda").freeVariables());
      assertEquals(Set.of("y"), byName(result, "$lambda").locals());
    }

    @Test
    public void lambdaCapturesALocalVariableOfTheEnclosingFunction() {
      var result = analyze("""
          def outer():
              v = 42
              return lambda: v
          """);
      assertEquals(Set.of("v"), byName(result, "$lambda").freeVariables());
    }

    @Test
    public void nestedLambdasCaptureThroughTheChain() {
      var result = analyze("""
          def outer(x):
              return lambda y: lambda z: x + y + z
          """);
      assertEquals(Set.of("x", "y"), byParams(result, "z").freeVariables());
      assertEquals(Set.of("x"), byParams(result, "y").freeVariables());
    }

    @Test
    public void lambdaIsRegisteredEvenWhenTheEnclosingFunctionHasNoOtherBindings() {
      // the enclosing function contains neither a walrus nor any other binding expression,
      // only its lambda flag makes `collectExprBindings` traverse the returned expression
      var result = analyze("""
          def outer(x):
              return lambda: x
          """);
      assertEquals(Set.of("x"), byName(result, "$lambda").freeVariables());
    }

    @Test
    public void lambdaBodyCanUseItsOwnWalrusBindings() {
      var result = analyze("""
          def outer():
              return lambda x: (v := x)
          """);
      var analysis = byName(result, "$lambda");
      assertEquals(Set.of("x", "v"), analysis.locals());
      assertTrue(analysis.freeVariables().isEmpty());
    }

    @Test
    public void lambdaDoesNotCollectItsBindingsInTheEnclosingScope() {
      var result = analyze("""
          def outer():
              return lambda x: (v := x)
          """);
      assertEquals(Set.of(), byName(result, "outer").locals());
    }

    @Test
    public void lambdaDefaultsResolveInTheEnclosingScope() {
      var result = analyze("""
          def outer(x):
              return lambda y=x: y
          """);
      var analysis = byName(result, "$lambda");
      assertEquals(Set.of("y"), analysis.locals());
      assertTrue(analysis.freeVariables().isEmpty());
    }

    @Test
    public void lambdaInAParameterDefaultBelongsToTheEnclosingScope() {
      var result = analyze("""
          def outer():
              v = 42
              def inner(callback=lambda: v):
                  return callback()
              return inner
          """);
      assertEquals(Set.of("v"), byName(result, "$lambda").freeVariables());
    }

    @Test
    public void moduleLevelLambdaIsCollected() {
      var result = analyze("f = lambda x: x + 1\n");
      var analysis = byName(result, "$lambda");
      assertEquals(Set.of("x"), analysis.locals());
      assertTrue(analysis.freeVariables().isEmpty());
    }

    @Test
    public void moduleLevelLambdaReadsGlobalsNotCaptures() {
      var result = analyze("""
          k = 40
          f = lambda y: k + y
          """);
      var analysis = byName(result, "$lambda");
      assertEquals(Set.of("y"), analysis.locals());
      assertTrue(analysis.freeVariables().isEmpty());
    }

    @Test
    public void unassignedLocalCaptureByLambdaIsRejected() {
      assertRejected("""
          def f():
              return lambda: v
              v = 1
          """, "variable 'v' is captured by '$lambda' but may be unassigned");
    }

    @Test
    public void reassignedLocalCaptureByLambdaSelectsACell() {
      var result = analyze("""
          def f():
              n = 10
              fn = lambda: n
              n = 11
              return fn
          """);
      assertEquals(Set.of("n"), byName(result, "f").cells());
      assertEquals(Set.of("n"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void parameterCapturedByLambdaAndReassignedSelectsACell() {
      var result = analyze("""
          def f(n):
              fn = lambda: n
              n = 11
              return fn
          """);
      assertEquals(Set.of("n"), byName(result, "f").cells());
      assertEquals(Set.of("n"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void variableAssignedInLoopAndCapturedByLambdaSelectsACell() {
      // `fn` is assigned before the loop: the state after a loop is the intersection of
      // its exit paths, so only bindings assigned before the loop survive it
      var result = analyze("""
          def f():
              fn = None
              while True:
                  v = 1
                  fn = lambda: v
                  break
              return fn
          """);
      assertEquals(Set.of("v"), byName(result, "f").cells());
      assertEquals(Set.of("v"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void exceptionAliasCanNotBeCapturedByALambda() {
      assertRejected("""
          def f():
              try:
                  raise ValueError("x")
              except ValueError as e:
                  fn = lambda: e
              return fn
          """, "exception alias 'e' can not be captured by '$lambda'");
    }

    @Test
    public void lambdaAssignedAfterItsCaptureIsRejectedAtTheCreationPoint() {
      // the lambda is created before the assignment of the captured variable
      assertRejected("""
          def f():
              fn = lambda: v
              v = 1
              return fn
          """, "variable 'v' is captured by '$lambda' but may be unassigned");
    }

    @Test
    public void lambdaInAFunctionCalledLaterIsAccepted() {
      assertAccepts("""
          def make(x):
              return lambda y: x + y
          f = make(40)
          r = f(2)
          """);
    }
  }


  @Nested
  public final class LambdasInsideComprehensions {

    /// The analysis of the function whose parameters are exactly {@code parameters},
    /// which disambiguates the `$lambda` functions of nested lambdas.
    private static ScopeAnalyzer.FunctionAnalysis byParams(
        Map<Stmt.FunctionDef, ScopeAnalyzer.FunctionAnalysis> result, String... parameters) {
      var expected = List.of(parameters);
      for (var entry : result.entrySet()) {
        var names = entry.getKey().parameters().stream().map(Stmt.FunctionDef.Param::name).toList();
        if (names.equals(expected)) {
          return entry.getValue();
        }
      }
      throw new AssertionError("no function with parameters " + expected);
    }

    @Test
    public void capturingAnIterationVariableRegistersACellBackedCapture() {
      // the binding of the iteration variable is captured through a PyCell, which is neither
      // a local nor a cell owned by the enclosing function
      var result = analyze("""
          def f(xs):
              return [lambda: x for x in xs]
          """);
      var lambdaAnalysis = byName(result, "$lambda");
      assertEquals(Set.of("x"), lambdaAnalysis.freeVariables());
      assertEquals(Set.of("x"), lambdaAnalysis.cellFrees());
      assertFalse(byName(result, "f").locals().contains("x"));
      assertFalse(byName(result, "f").cells().contains("x"));
    }

    @Test
    public void capturingAnIterationVariableThroughANestedLambdaForwardsTheCell() {
      // the outer lambda forwards the raw cell of the comprehension target to the inner one
      var result = analyze("""
          def f(xs):
              return [lambda: lambda: x for x in xs]
          """);
      var capturing = result.values().stream()
          .filter(analysis -> analysis.freeVariables().contains("x"))
          .toList();
      assertEquals(2, capturing.size());
      assertTrue(capturing.stream().allMatch(analysis -> analysis.cellFrees().contains("x")));
    }

    @Test
    public void anIterationVariableInADefaultOfANestedLambdaIsCapturedByTheOuterLambda() {
      // the default of the inner lambda is evaluated in the environment of the outer lambda,
      // which captures the iteration variable; the inner lambda reads its own parameter
      var result = analyze("""
          def f(xs):
              return [lambda: lambda x=x: x for x in xs]
          """);
      var outer = byParams(result);
      var inner = byParams(result, "x");
      assertEquals(Set.of("x"), outer.freeVariables());
      assertEquals(Set.of("x"), outer.cellFrees());
      assertTrue(inner.freeVariables().isEmpty());
    }

    @Test
    public void aFilterCanCaptureTheIterationVariable() {
      var result = analyze("""
          def f(xs):
              return [x for x in xs if (lambda: x)()]
          """);
      assertEquals(Set.of("x"), byName(result, "$lambda").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void lambdaDefaultReadsTheIterationVariable() {
      var result = analyze("""
          def f(xs):
              return [lambda x=x: x for x in xs]
          """);
      assertEquals(Set.of("xs"), byName(result, "f").locals());
      var lambdaAnalysis = byName(result, "$lambda");
      assertEquals(Set.of("x"), lambdaAnalysis.locals());
      assertTrue(lambdaAnalysis.freeVariables().isEmpty());
      assertTrue(result.values().stream().allMatch(a -> a.freeVariables().isEmpty()));
    }

    @Test
    public void lambdaWithAParameterShadowingTheIterationVariable() {
      var result = analyze("""
          def f(xs):
              return [lambda x: x for x in xs]
          """);
      assertEquals(Set.of("x"), byName(result, "$lambda").locals());
      assertTrue(byName(result, "$lambda").freeVariables().isEmpty());
    }

    @Test
    public void nestedClosureOverALambdaParameter() {
      // `lambda x=x: (lambda: x)`: the inner lambda captures the parameter of the outer lambda
      var result = analyze("""
          def f(xs):
              return [lambda x=x: (lambda: x) for x in xs]
          """);
      var outer = byParams(result, "x");
      var inner = byParams(result);
      assertEquals(Set.of("x"), inner.freeVariables());
      assertTrue(outer.freeVariables().isEmpty());
    }

    @Test
    public void anIntermediateLambdaParameterShadowsTheIterationVariable() {
      assertAccepts("""
          def f(xs):
              return [lambda x=x: (lambda x: x)(x) for x in xs]
          """);
    }

    @Test
    public void comprehensionTargetShadowsAnEnclosingLocalWithoutSelectingACell() {
      // the lambda never captures the local `x`, it reads the iteration variable and its own parameter
      assertAccepts("""
          def f(xs):
              x = 100
              x = 200
              return [lambda x=x: x for x in xs]
          """);
    }

    @Test
    public void theComprehensionBindingTakesPrecedenceOverALocalOfTheOwner() {
      // the iteration variable shadows the local `x`, so the lambda captures the iteration
      // variable through a cell, not the local of the owner
      var result = analyze("""
          def f(xs):
              x = 100
              x = 200
              return [lambda: x for x in xs]
          """);
      var lambdaAnalysis = byName(result, "$lambda");
      assertEquals(Set.of("x"), lambdaAnalysis.freeVariables());
      assertEquals(Set.of("x"), lambdaAnalysis.cellFrees());
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void capturingATargetDoesNotRequireASameNamedLocalOfTheOwnerToBeAssigned() {
      // the lambda captures the iteration variable, not the local `x` assigned after the
      // comprehension, so the capture-at-definition check does not see the local
      var result = analyze("""
          def f(xs):
              fs = [lambda: x for x in xs]
              x = 100
              return fs
          """);
      var lambdaAnalysis = byName(result, "$lambda");
      assertEquals(Set.of("x"), lambdaAnalysis.freeVariables());
      assertTrue(byName(result, "f").locals().contains("x"));
    }

    @Test
    public void comprehensionInsideALambdaBodyReadsTheLocalsOfTheEnclosingFunction() {
      // `values` is a local of `f`, not an iteration variable, so the lambda captures it by value
      assertAccepts("""
          def f(xss):
              values = [1, 2]
              return [lambda: [y for y in values] for xs in xss]
          """);
    }

    @Test
    public void comprehensionInsideALambdaBodyReadsTheCapturedIterationVariable() {
      // the iterable of the inner comprehension is evaluated when the lambda is called, it
      // reads the cell of the iteration variable `xs` captured at the creation of the lambda
      var result = analyze("""
          def f(xss):
              return [lambda: [y for y in xs] for xs in xss]
          """);
      assertEquals(Set.of("xs"), byName(result, "$lambda").freeVariables());
      assertEquals(Set.of("xs"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void walrusInsideALambdaBodyIsALocalOfTheLambda() {
      var result = analyze("""
          def f(xs):
              return [lambda: (v := 1) for x in xs]
          """);
      assertEquals(Set.of("xs"), byName(result, "f").locals());
      assertEquals(Set.of("v"), byName(result, "$lambda").locals());
    }

    @Test
    public void aModuleLevelLambdaInsideAComprehensionCapturesTheIterationVariable() {
      var result = analyze("functions = [lambda: x for x in range(10)]\n");
      var lambdaAnalysis = byName(result, "$lambda");
      assertEquals(Set.of("x"), lambdaAnalysis.freeVariables());
      assertEquals(Set.of("x"), lambdaAnalysis.cellFrees());
    }

    @Test
    public void aModuleLevelLambdaDefaultCanReadTheIterationVariable() {
      assertAccepts("""
          functions = [lambda x=x: x for x in range(10)]
          """);
    }

    @Test
    public void anExceptionAliasRemainsNonCapturableInsideAComprehension() {
      assertRejected("""
          def f(xs):
              try:
                  raise ValueError("x")
              except ValueError as e:
                  pass
              return [lambda: e for x in xs]
          """, "exception alias 'e' can not be captured by '$lambda'");
    }

    @Test
    public void ordinaryClosureCapturesStillPopulateTheFreeVariables() {
      var result = analyze("""
          def f(xs):
              extra = 42
              return [lambda x=x: extra for x in xs]
          """);
      assertEquals(Set.of("extra"), byName(result, "$lambda").freeVariables());
    }

    @Test
    public void aCapturedWalrusTargetReadBeforeItsAssignmentIsStillRejected() {
      // the lambda reads `last` before the walrus assigns it, inside the same filter
      assertRejected("""
          def f(xs):
              v = [x for x in xs if (lambda: last)() and (last := x)]
              return v
          """, "variable 'last' is captured by '$lambda' but may be unassigned at the point of definition");
    }

    @Test
    public void nestedComprehensionsReusingTheSameTargetNameCaptureTheInnerBinding() {
      // both comprehensions bind `x`, the lambda created in the inner comprehension captures
      // the binding of the inner one, the innermost visible target
      var result = analyze("""
          def f():
              return [[lambda: x for x in [1]] for x in [0]]
          """);
      assertEquals(Set.of("x"), byName(result, "$lambda").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void aLambdaNestedInMultipleComprehensionsCapturesALocalOfTheFunction() {
      // the lambda is created inside two comprehension blocks, so `enclosingFunction` has to
      // navigate both of them to find the scope owning the lambda; `extra` is visible through
      // neither block, so the lambda captures the local of `f`
      var result = analyze("""
          def f(xss):
              extra = 42
              return [[lambda: extra for y in row] for row in xss]
          """);
      assertEquals(Set.of("extra"), byName(result, "$lambda").freeVariables());
    }

    @Test
    public void aLambdaNestedInMultipleComprehensionsCapturesAnOuterTarget() {
      // `x` is the target of the outer comprehension: the read from the lambda walks outward
      // through the two comprehension blocks and captures the target of the outer one
      var result = analyze("""
          def f(xss):
              return [[lambda: x for y in row] for x in xss]
          """);
      assertEquals(Set.of("x"), byName(result, "$lambda").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void analyzeModuleRegistersTheComprehensionScope() {
      // `analyzeAll` reports the capture through the free variables, `analyzeModule`, the lazy
      // entry point used by the engine, also registers the identity-keyed comprehension scope
      // for the bytecode emitter
      var script = ASTBuilder.createScript("functions = [lambda: x for x in range(10)]\n");
      var context = FunctionScopeContext.create();
      ScopeAnalyzer.analyzeModule(script, context);
      var comprehension = (Expr.Comprehension)
          ((Stmt.Assign) script.body().stmts().getFirst()).value();
      var scope = context.comprehensionScope(comprehension);
      assertEquals(List.of(Set.of("x")), scope.newlyVisibleNamesByClause());
      assertEquals(Set.of("x"), scope.cellNames());
      assertEquals(Set.of("x"), scope.targetNames());

      var other = ASTBuilder.createScript("functions = [lambda: x for x in range(10)]\n");
      var otherComprehension = (Expr.Comprehension)
          ((Stmt.Assign) other.body().stmts().getFirst()).value();
      // the scope is keyed on the identity of the comprehension node, the comprehension of
      // another script has no registered scope, so the lookup fails instead of reporting
      // an empty scope
      assertThrows(IllegalStateException.class, () -> context.comprehensionScope(otherComprehension));
    }
  }


  @Nested
  public final class FinallyInsideGeneratorFunction {

    @Test
    public void tryFinallyInAGeneratorBeforeItsFirstYieldIsAccepted() {
      assertAccepts("""
          def gen():
              try:
                  x = 1
              finally:
                  x = 2
              yield x
          """);
    }

    @Test
    public void tryFinallyInAGeneratorAfterAYieldIsAccepted() {
      assertAccepts("""
          def gen():
              yield 1
              try:
                  x = 1
              finally:
                  x = 2
          """);
    }

    @Test
    public void tryFinallyAroundAYieldIsAccepted() {
      assertAccepts("""
          def gen():
              try:
                  yield 1
              finally:
                  x = 2
          """);
    }

    @Test
    public void tryFinallyNestedInABlockOfAGeneratorIsAccepted() {
      assertAccepts("""
          def gen():
              if True:
                  try:
                      x = 1
                  finally:
                      x = 2
              yield 1
          """);
    }

    @Test
    public void aFinallyInANestedOrdinaryFunctionOfAGeneratorIsAccepted() {
      assertAccepts("""
          def gen():
              def helper():
                  try:
                      x = 1
                  finally:
                      x = 2
                  return x
              yield helper()
          """);
    }

    @Test
    public void aFinallyInANestedGeneratorIsAccepted() {
      assertAccepts("""
          def gen():
              def inner():
                  try:
                      x = 1
                  finally:
                      x = 2
                  yield x
              yield inner()
          """);
    }

    @Test
    public void aModuleLevelTryFinallyContainingAGeneratorIsAccepted() {
      assertAccepts("""
          try:
              def gen():
                  yield 1
          finally:
              x = 2
          """);
    }
  }

  // =====================================================================
  // Generator expressions
  // =====================================================================

  @Nested
  public final class GeneratorExpressions {

    @Test
    public void theSyntheticFunctionHasItsOwnScope() {
      var result = analyze("gen = (x * x for x in range(10))\n");
      var synthetic = byName(result, "$genexpr");
      assertEquals(Set.of(".0", "x"), synthetic.locals());
      assertEquals(Set.of(), synthetic.freeVariables());
    }

    @Test
    public void anEnclosingLocalIsACapturedFreeVariable() {
      var result = analyze("""
          def f():
              factor = 10
              return (x * factor for x in range(3))
          """);
      assertEquals(Set.of("factor"), byName(result, "$genexpr").freeVariables());
    }

    @Test
    public void aGeneratorExprIterationVariableShadowsAnEnclosingLocal() {
      var result = analyze("""
          def f():
              x = 100
              return (x * 2 for x in range(3))
          """);
      assertEquals(Set.of(), byName(result, "$genexpr").freeVariables());
    }

    @Test
    public void theOutermostIterableIsResolvedInTheEnclosingScope() {
      // `range(x)` is evaluated when the generator is created, in the enclosing scope, so the
      // read of `x` belongs to the comprehension itself and is not a capture of the generator
      var result = analyze("gens = [(y for y in range(x)) for x in range(3)]\n");
      assertEquals(Set.of(), byName(result, "$genexpr").freeVariables());
    }

    @Test
    public void capturingAComprehensionVariableInTheBodyIsACellBackedCapture() {
      var result = analyze("gens = [(x for _ in range(1)) for x in range(3)]\n");
      assertEquals(Set.of("x"), byName(result, "$genexpr").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$genexpr").cellFrees());
    }

    @Test
    public void capturingAComprehensionVariableInALaterIterableIsACellBackedCapture() {
      var result = analyze("gens = [(y for _ in range(1) for y in range(x)) for x in range(3)]\n");
      assertEquals(Set.of("x"), byName(result, "$genexpr").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$genexpr").cellFrees());
    }

    @Test
    public void capturingAComprehensionVariableInAFilterIsACellBackedCapture() {
      var result = analyze("gens = [(y for y in range(10) if y < x) for x in range(3)]\n");
      assertEquals(Set.of("x"), byName(result, "$genexpr").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$genexpr").cellFrees());
    }

    @Test
    public void capturingAComprehensionVariableInsideAFunctionIsACellBackedCapture() {
      var result = analyze("""
          def make():
              return [(x for _ in range(1)) for x in range(3)]
          """);
      assertEquals(Set.of("x"), byName(result, "$genexpr").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$genexpr").cellFrees());
      // the target is a slot of the comprehension run by `make`, not a captured binding of it
      assertEquals(Set.of(), byName(result, "make").freeVariables());
    }

    @Test
    public void aCaptureIsForwardedThroughAnIntermediateLambda() {
      // the raw cell flows from the comprehension through the lambda to the synthetic
      // generator function, so both receive it as a capture and forward it unchanged
      var result = analyze("factories = [lambda: (x for _ in range(1)) for x in range(3)]\n");
      assertEquals(Set.of("x"), byName(result, "$lambda").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$lambda").cellFrees());
      assertEquals(Set.of("x"), byName(result, "$genexpr").freeVariables());
      assertEquals(Set.of("x"), byName(result, "$genexpr").cellFrees());
    }

    @Test
    public void aGeneratorExprOwnTargetShadowsAnEnclosingComprehensionTarget() {
      // the iteration target of the generator expression is a local of the synthetic function,
      // so a same-named target of the enclosing comprehension is not a capture
      var result = analyze("gens = [(x * 2 for x in range(1)) for x in range(3)]\n");
      assertEquals(Set.of(".0", "x"), byName(result, "$genexpr").locals());
      assertEquals(Set.of(), byName(result, "$genexpr").freeVariables());
      assertEquals(Set.of(), byName(result, "$genexpr").cellFrees());
    }

    @Test
    public void anOrdinaryLocalIsNeverRejectedAsAComprehensionVariable() {
      // only the iteration variables of an enclosing comprehension are capture-restricted
      assertAccepts("""
          def f():
              x = 10
              return (y + x for y in range(3))
          """);
    }

    @Test
    public void aLocalReassignedAfterTheCaptureSelectsACell() {
      // the conservative cell selection applies to the synthetic function too: the rebind
      // happens after the generator expression is created, the binding is still cell-backed
      var result = analyze("""
          def f():
              x = 1
              gen = (y + x for y in range(3))
              x = 2
              return gen
          """);
      assertEquals(Set.of("x"), byName(result, "f").cells());
      assertEquals(Set.of("x"), byName(result, "$genexpr").cellFrees());
    }

    @Test
    public void nestedGeneratorExprGetTheirOwnScopes() {
      var result = analyze("gen = (y * 10 for y in (x + 1 for x in range(3)))\n");
      var names = result.keySet().stream().map(Stmt.FunctionDef::name).toList();
      assertEquals(2, names.size());
      assertEquals(Set.of(), byName(result, "$genexpr").freeVariables());
    }

    @Test
    public void aLambdaInsideAGeneratorExprBodyCapturesTheIterationVariableWithACell() {
      // supported: the iteration variable is a local of the synthetic function, assigned
      // inside a loop, so it is captured through a cell; every closure observes the final
      // iteration binding
      var result = analyze("""
          gen = (lambda: x for x in range(3))
          """);
      assertEquals(Set.of("x"), byName(result, "$genexpr").cells());
      assertEquals(Set.of("x"), byName(result, "$lambda").cellFrees());
    }

    @Test
    public void aCapturedTargetIsRegisteredAsAComprehensionCellName() {
      // the comprehension allocates a PyCell for every captured target, so the emitter reads
      // the capture back from the ComprehensionScope registered into the context
      var script = ASTBuilder.createScript("gens = [(x for _ in range(1)) for x in range(3)]\n");
      var value = ((Stmt.Assign) script.body().stmts().getFirst()).value();
      var comprehension = (Expr.Comprehension) value;
      var context = FunctionScopeContext.create();
      ScopeAnalyzer.analyzeModule(script, context);
      assertEquals(Set.of("x"), context.comprehensionScope(comprehension).cellNames());
    }

    @Test
    public void anUncapturedTargetIsNotRegisteredAsAComprehensionCellName() {
      var script = ASTBuilder.createScript("gens = [(x * 2 for x in range(1)) for x in range(3)]\n");
      var value = ((Stmt.Assign) script.body().stmts().getFirst()).value();
      var comprehension = (Expr.Comprehension) value;
      var context = FunctionScopeContext.create();
      ScopeAnalyzer.analyzeModule(script, context);
      assertEquals(Set.of(), context.comprehensionScope(comprehension).cellNames());
    }
  }
}
}
