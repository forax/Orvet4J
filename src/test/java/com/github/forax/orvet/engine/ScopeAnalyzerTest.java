package com.github.forax.orvet.engine;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.Expr;
import com.github.forax.orvet.ast.Script;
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
  // Pass 3 - effectively final (captured variable never changes)
  // =====================================================================

  @Nested
  public final class EffectivelyFinal {

    @Test
    public void assignedOnceAndCaptured() {
      assertAccepts("""
                    def outer():
                        x = 1
                        def inner():
                            return x
                        return inner
                    """);
    }

    @Test
    public void reassignedCapturedLocalRejected() {
      assertRejected("""
                    def outer():
                        x = 1
                        x = 2
                        def inner():
                            return x
                        return inner
                    """, "assigned 2 times");
    }

    @Test
    public void augAssignCountsAsReassignment() {
      assertRejected("""
                    def outer():
                        x = 1
                        x += 2
                        def inner():
                            return x
                        return inner
                    """, "assigned 2 times");
    }

    @Test
    public void reassignedCapturedParameterRejected() {
      assertRejected("""
                    def outer(p):
                        p = 1
                        def inner():
                            return p
                        return inner
                    """, "reassigned");
    }

    @Test
    public void neverReassignedCapturedParameterAccepted() {
      assertAccepts("""
                    def outer(p):
                        def inner():
                            return p
                        return inner
                    """);
    }

    @Test
    public void reassignedLocalNotCapturedAccepted() {
      assertAccepts("""
                    def f():
                        x = 1
                        x = 2
                        return x
                    """);
    }

    @Test
    public void reassignedParameterNotCapturedAccepted() {
      assertAccepts("""
                    def f(p):
                        p = 1
                        return p
                    """);
    }

    @Test
    public void reassignedSelfRecursiveNameRejected() {
      assertRejected("""
                    def outer():
                        def fact(n):
                            return 1 if n <= 1 else n * fact(n - 1)
                        fact = 5
                        return fact
                    """, "assigned 2 times");
    }

    @Test
    public void shadowedInIntermediateFunctionIsNotACapture() {
      assertAccepts("""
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
    }

    @Test
    public void moduleVariableReassignedAndShadowedInFunction() {
      assertAccepts("""
          x = 1
          x = 2
          def outer():
              x = 3
              def inner():
                  return x
              return inner
          """);
    }

    @Test
    public void reassignedCapturedThroughIntermediateFunctionRejected() {
      assertRejected("""
          def outer():
              x = 1
              x = 2
              def middle():
                  def inner():
                      return x
                  return inner
              return middle
          """, "captured by 'middle'");
    }

    @Test
    public void capturedForTargetRejected() {
      assertRejected("""
          def outer(xs):
              fs = []
              for i in xs:
                  def g():
                      return i
                  fs.append(g)
              return fs
          """, "assigned inside a loop");
    }

    @Test
    public void capturedWhileBodyAssignmentRejected() {
      assertRejected("""
          def outer(c):
              while c:
                  x = 1
                  def inner():
                      return x
          """, "assigned inside a loop");
    }

    @Test
    public void selfRecursiveDefInsideLoopRejected() {
      assertRejected("""
          def outer(xs):
              for i in xs:
                  def f(n):
                      return f(n)
          """, "assigned inside a loop");
    }

    @Test
    public void loopElseAssignmentAcceptedWhenNotNestedInLoop() {
      assertAccepts("""
          def outer(c):
              while c:
                  pass
              else:
                  x = 1
              def inner():
                  return x
              return inner
          """);
    }

    @Test
    public void loopElseAssignmentRejectedWhenEnclosingLoop() {
      assertRejected("""
          def outer(c, d):
              while d:
                  while c:
                      pass
                  else:
                      x = 1
                  def inner():
                      return x
          """, "assigned inside a loop");
    }

    @Test
    public void loopVariableNotCapturedAccepted() {
      assertAccepts("""
          def f(xs):
              for i in xs:
                  pass
          """);
    }

    @Test
    public void factoryFunctionIsTheWorkaround() {
      assertAccepts("""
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
    }

    @Test
    public void firstCapturingChildIsNamedInError() {
      assertRejected("""
          def outer():
              x = 1
              x = 2
              def g():
                  return x
              def h():
                  return x
              return g
          """, "captured by 'g'");
    }

    @Test
    public void reassignedCapturedKeywordRestRejected() {
      assertRejected("""
      def outer(**kw):
          kw = 1
          def inner():
              return kw
          return inner
      """, "reassigned");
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
    public void capturedAfterIfElseAssignRejected() {
      assertRejected("""
                    def outer(c):
                        if c:
                            x = 1
                        else:
                            x = 2
                        def inner():
                            return x
                        return inner
                    """, "assigned 2 times (at most 1 allowed)");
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
    public void capturedWalrusAssignedTwiceIsRejected() {
      assertRejected("""
          def outer():
              (x := 1)
              if flag:
                  (x := 2)
              def inner():
                  return x
          """, "assigned 2 times");
    }

    @Test
    public void capturedWalrusInsideALoopIsRejected() {
      assertRejected("""
          def outer():
              while (x := read()):
                  def inner():
                      return x
          """, "assigned inside a loop");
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
  }


  @Nested
  public final class GlobalDeclarations {

    private ScopeAnalyzer.FunctionScope resolve(String source) {
      var script = ASTBuilder.createScript(source);
      var def = (Stmt.FunctionDef) script.body().stmts().getFirst();
      return ScopeAnalyzer.resolveTopLevel(def);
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
      var outerScope = ScopeAnalyzer.resolveTopLevel(outer);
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
      var scope = ScopeAnalyzer.resolveTopLevel(def);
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
  }

  // =====================================================================
  // Comprehensions
  // =====================================================================

  @Nested
  public final class Comprehensions {

    /// The lowered function of the comprehension held by the statement at `index`
    /// (an assignment or an expression statement at module level).
    private static Stmt.FunctionDef lowered(Script script, int index) {
      var expr = switch (script.body().stmts().get(index)) {
        case Stmt.Assign(var _, var value, _, _) -> value;
        case Stmt.ExprStmt(var value, _, _) -> value;
        default -> throw new AssertionError("no comprehension at " + index);
      };
      return ((Expr.Comprehension) expr).lowered();
    }

    private static ScopeAnalyzer.FunctionAnalysis byIndex(
        Map<Stmt.FunctionDef, ScopeAnalyzer.FunctionAnalysis> result, Script script, int index) {
      var analysis = result.get(lowered(script, index));
      if (analysis == null) {
        var names = result.keySet().stream().map(Stmt.FunctionDef::name).toList();
        throw new AssertionError("no analysis for the comprehension at " + index + " among " + names);
      }
      return analysis;
    }

    private static void assertRejectedAt(String source, String messageFragment, int line, int column) {
      var ex = assertThrows(SemanticErrorException.class, () -> analyze(source));
      assertTrue(ex.getMessage().contains(messageFragment),
          () -> "expected message containing '" + messageFragment
              + "' but was: " + ex.getMessage());
      assertEquals(line, ex.line(), () -> ex.getMessage());
      assertEquals(column, ex.column(), () -> ex.getMessage());
    }

    @Test
    public void resultIsKeyedOnTheLoweredFunction() {
      var script = ASTBuilder.createScript("r = [x for x in xs]");
      var result = ScopeAnalyzer.analyzeAll(script);
      assertTrue(result.containsKey(lowered(script, 0)));
      assertEquals(1, result.size());  // the module scope is not in the result
    }

    @Test
    public void targetsAreLocalsOfTheComprehensionAndDoNotLeak() {
      var script = ASTBuilder.createScript("r = [x for x in xs]");
      var analysis = byIndex(ScopeAnalyzer.analyzeAll(script), script, 0);
      assertEquals(Set.of(".0", ".r", "x"), analysis.locals());
      assertEquals(Set.of(), analysis.freeVariables());
    }

    @Test
    public void outermostIterableResolvesInTheEnclosingScope() {
      var script = ASTBuilder.createScript("""
          def f(xs):
              k = 3
              return [x + k for x in xs]
          """);
      var result = ScopeAnalyzer.analyzeAll(script);
      // k, read inside the lowered body, becomes a free of the comprehension and an
      // implicit parameter of the generated method
      assertEquals(Set.of("k"), byName(result, "<listcomp>").freeVariables());
      // xs, read as the outermost iterable in the enclosing scope, is not a free of the
      // comprehension; it is a parameter of f, so f captures nothing
      assertFalse(byName(result, "<listcomp>").freeVariables().contains("xs"));
      assertEquals(Set.of(), byName(result, "f").freeVariables());
    }

    @Test
    public void moduleGlobalsDoNotBecomeImplicitParameters() {
      var script = ASTBuilder.createScript("""
          xs = [1, 2]
          r = [x for x in xs]
          """);
      var analysis = byIndex(ScopeAnalyzer.analyzeAll(script), script, 1);
      assertEquals(Set.of(), analysis.freeVariables());
    }

    @Test
    public void enclosingLocalBecomesAnImplicitParameter() {
      var script = ASTBuilder.createScript("""
          def f(xs):
              k = 3
              return [x + k for x in xs]
          """);
      ScopeAnalyzer.analyzeAll(script);
      var fScope = ScopeAnalyzer.resolveTopLevel(
          (Stmt.FunctionDef) script.body().stmts().getFirst());
      var compScope = fScope.children().getFirst();
      assertEquals(List.of("k"), compScope.comprehensionImplicitParameters());
    }

    @Test
    public void comprehensionIsAFunctionScope() {
      var script = ASTBuilder.createScript("""
          def f(xs):
              return [x for x in xs]
          """);
      ScopeAnalyzer.analyzeAll(script);
      var fDef = (Stmt.FunctionDef) script.body().stmts().getFirst();
      var compDef = ((Expr.Comprehension) ((Stmt.Return) fDef.body().stmts().getFirst()).value()).lowered();
      var scope = ScopeAnalyzer.resolveTopLevel(fDef);
      var child = scope.children().getFirst();
      assertTrue(child.isComprehension());
      assertSame(compDef, child.definition());
      assertEquals("<listcomp>", compDef.name());
      // comprehension scopes appear in childByDef like any nested function
      assertSame(child, scope.childByDef().get(compDef));
    }

    @Test
    public void laterIterablesFiltersElementKeyAndValueResolveInTheComprehension() {
      var script = ASTBuilder.createScript("""
          def f(a, b, c, d, e):
              return {k: v for k in a for v in b if k > c if v < d for _ in e}
          """);
      var analysis = byName(ScopeAnalyzer.analyzeAll(script), "<dictcomp>");
      // only the first iterable resolves in the enclosing scope; the later iterables and
      // the filters are part of the lowered body, so b, c, d and e are free variables
      assertEquals(Set.of("b", "c", "d", "e"), analysis.freeVariables());
      assertEquals(Set.of(".0", ".r", "k", "v", "_"), analysis.locals());
    }

    @Test
    public void forwardingThroughAParentComprehension() {
      var script = ASTBuilder.createScript("""
          def f(xs):
              return [[y for y in xs] for _ in [1, 2]]
          """);
      var result = ScopeAnalyzer.analyzeAll(script);
      // the outer comprehension never reads xs itself, but the first iterable of its child
      // resolves in its scope, so xs is forwarded through it
      var f = (Stmt.FunctionDef) script.body().stmts().getFirst();
      var outer = (Expr.Comprehension) ((Stmt.Return) f.body().stmts().getFirst()).value();
      var inner = (Expr.Comprehension) ((Expr.ListComprehension) outer).element();
      // xs is an implicit parameter of the outer comprehension, even though the outer body
      // never reads it itself; the inner evaluates its first iterable in the outer scope,
      // so it needs no parameter of its own
      assertEquals(Set.of("xs"), result.get(outer.lowered()).freeVariables());
      assertEquals(Set.of(), result.get(inner.lowered()).freeVariables());
    }

    @Test
    public void comprehensionInANestedFunctionReadsAGrandparentLocal() {
      var result = analyze("""
          def outer():
              a = 1
              def inner():
                  return [a + x for x in xs]
              return inner
          """);
      assertEquals(Set.of("a"), byName(result, "inner").freeVariables());
      assertEquals(Set.of("a"), byName(result, "<listcomp>").freeVariables());
    }

    @Test
    public void reassignedAndLoopAssignedLocalsMayBeRead() {
      // a comprehension receives its free variables as arguments, so unlike a nested
      // function it may read a local that is reassigned or assigned inside a loop
      assertAccepts("""
          def f(xs):
              total = 0
              for i in xs:
                  total = total + i
              return [total + x for x in xs]
          """);
      assertAccepts("""
          def f(xs):
              k = 1
              k = 2
              return [x + k for x in xs]
          """);
    }

    @Test
    public void enclosingLocalAssignedAfterTheComprehensionIsRejected() {
      assertRejected("""
          def f(xs):
              r = [x + y for x in xs]
              y = 1
              return r
          """, "may be used before assignment");
      // the error is reported at the position of the comprehension, when the enclosing
      // function is analyzed
      assertRejectedAt("""
          def f(xs):
              r = [x + y for x in xs]
              y = 1
              return r
          """, "may be used before assignment", 2, 8);
    }

    @Test
    public void unassignedTargetReadInItsOwnClauseIterableIsRejected() {
      assertRejected("r = [y for x in xs for y in [y]]", "may be used before assignment");
    }

    @Test
    public void exceptionAliasMayBeReadByAComprehension() {
      // the value is passed immediately to the generated method, so it is still alive,
      // unlike for a nested function
      assertAccepts("""
          def f(xs):
              try:
                  pass
              except ValueError as e:
                  return [x + e for x in xs]
              return []
          """);
    }

    @Test
    public void walrusIsRejectedInsideAComprehension() {
      // element
      assertRejectedAt("r = [v := x for x in xs]",
          "assignment expression cannot be used in a comprehension", 1, 5);
      // value of a dictionary comprehension
      assertRejectedAt("r = {x: (v := 1) for x in xs}",
          "assignment expression cannot be used in a comprehension", 1, 9);
      // filter
      assertRejectedAt("r = [x for x in xs if (v := x)]",
          "assignment expression cannot be used in a comprehension", 1, 23);
      // later iterable
      assertRejectedAt("r = [x for x in xs for y in (v := ys)]",
          "assignment expression cannot be used in a comprehension", 1, 29);
      // outermost iterable, evaluated in the enclosing function
      assertRejectedAt("def f():\n    return [x for x in (v := xs)]",
          "assignment expression cannot be used in a comprehension", 2, 24);
      // outermost iterable of a module-level comprehension
      assertRejectedAt("r = [x for x in (v := xs)]",
          "assignment expression cannot be used in a comprehension", 1, 17);
      // inside an f-string field
      assertRejectedAt("r = [x for x in f'{(v := 1)}']",
          "assignment expression cannot be used in a comprehension", 1, 20);
      // inside a nested comprehension
      assertRejectedAt("r = [x for x in [v := 1 for y in xs]]",
          "assignment expression cannot be used in a comprehension", 1, 17);
    }

    @Test
    public void walrusIsStillLegalOutsideAComprehension() {
      assertAccepts("""
          def f(xs):
              w = (n := 3)
              return [x + n for x in xs]
          """);
    }

    @Test
    public void globalDeclarationInTheEnclosingFunction() {
      // a read of a name declared global stays a global lookup, it never becomes a parameter
      var script = ASTBuilder.createScript("""
          def f():
              global n
              return [n for x in range(3)]
          """);
      var analysis = byName(ScopeAnalyzer.analyzeAll(script), "<listcomp>");
      assertEquals(Set.of(), analysis.freeVariables());
      // a comprehension target named like a declared global is still a comprehension local:
      // the comprehension scope has its own (empty) globals
      var script2 = ASTBuilder.createScript("""
          def f():
              global n
              return [n for n in range(3)]
          """);
      var analysis2 = byName(ScopeAnalyzer.analyzeAll(script2), "<listcomp>");
      assertTrue(analysis2.locals().contains("n"));
      assertEquals(Set.of(), analysis2.freeVariables());
      // an outer function with a local n: the read resolves as a global because of the
      // declaration, mirroring the pre-existing behavior of nested functions
      assertAccepts("""
          def outer():
              n = 1
              def inner():
                  global n
                  return [n for x in range(3)]
              return inner
          """);
    }

    @Test
    public void comprehensionOfEveryKindHasAScope() {
      var script = ASTBuilder.createScript("""
          a = [x for x in xs]
          b = {x for x in xs}
          c = {x: x for x in xs}
          """);
      var result = ScopeAnalyzer.analyzeAll(script);
      assertTrue(result.containsKey(lowered(script, 0)));
      assertTrue(result.containsKey(lowered(script, 1)));
      assertTrue(result.containsKey(lowered(script, 2)));
      assertEquals(3, result.size());
    }
  }
}
}
