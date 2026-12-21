package com.github.forax.orvet.ast;

import com.github.forax.orvet.ast.Stmt.FunctionDef.Param;
import com.github.forax.orvet.grammar.antlr.PythonLexer;
import com.github.forax.orvet.grammar.antlr.PythonParser;
import com.github.forax.orvet.grammar.antlr.PythonParser.Annotated_rhsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.AnnotationContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ArgsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ArgumentsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Assert_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.AssignmentContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Assignment_expressionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.AtomContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.AugassignContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Await_primaryContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Bitwise_andContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Bitwise_xorContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.BlockContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Break_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Class_defContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Compare_op_bitwise_or_pairContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ComparisonContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Compound_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ConjunctionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Continue_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.DecoratorsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Del_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Del_t_atomContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Del_targetContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Del_targetsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.DictContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.DictcompContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.DisjunctionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Dotted_as_nameContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Dotted_as_namesContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Dotted_nameContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Double_starred_kvpairContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Double_starred_kvpairsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Elif_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Else_blockContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Except_blockContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Except_star_blockContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ExpressionsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Eq_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ExpressionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.FactorContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Finally_blockContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.File_inputContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.For_if_clauseContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.For_if_clausesContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.For_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.FstringContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Fstring_conversionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Fstring_format_specContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Fstring_full_format_specContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Fstring_middleContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Fstring_replacement_fieldContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Function_defContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Function_def_rawContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.GenexpContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Global_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.GroupContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Gt_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Gte_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.If_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Import_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Import_nameContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Import_fromContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.In_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.InversionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Is_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Isnot_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.KvpairContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Kwarg_or_starredContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.KwargsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.KwdsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_kwdsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_param_maybe_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_param_no_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_param_with_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_paramContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_parametersContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_paramsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_slash_no_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_slash_with_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lambda_star_etcContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.LambdefContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ListContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ListcompContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lt_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Lte_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Match_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.NameContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Named_expressionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Nonlocal_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Noteq_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Notin_bitwise_orContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ParamContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Param_maybe_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Param_no_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Param_no_default_star_annotationContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Param_with_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ParametersContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.ParamsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Pass_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.PowerContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.PrimaryContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Raise_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Return_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.SetContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.SetcompContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Shift_exprContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Simple_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Simple_stmtsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Single_subscript_attribute_targetContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Single_targetContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Slash_no_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Slash_with_defaultContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.SliceContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.SlicesContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_atomContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_etcContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_expressionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_expressionsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_named_expressionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_named_expressionsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_targetContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_targetsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_targets_list_seqContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Star_targets_tuple_seqContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Starred_expressionContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.StatementContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.StatementsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.StringContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.StringsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.SumContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.T_primaryContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Target_with_star_atomContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.TermContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Try_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.TstringContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.TupleContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Type_aliasContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Type_paramsContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.While_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.With_stmtContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Yield_exprContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Yield_stmtContext;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/// Builds the AST from the ANTLR parse tree.
public final class ASTBuilder {
  private final CharStream input;
  private boolean inFunction;
  private int loopDepth;

  private boolean namedAssignmentSeen;
  private boolean globalDeclarationSeen;
  private boolean lambdaSeen;

  private record ComprehensionFrame(HashMap<String, String> renameMap, HashMap<String, NameContext> iterationTargets) {}

  /// The frames of the comprehensions currently being built, innermost first.
  private final ArrayDeque<ComprehensionFrame> comprehensionFrames = new ArrayDeque<>();

  /// Greater than 0 while a comprehension iterable is parsed.
  private int comprehensionIterableDepth;

  /// Counter incremented for every generated name, so the generated names
  /// of two comprehensions never collide (`$` can not appear in a Python identifier).
  private int comprehensionCounter;

  private ASTBuilder(CharStream input) {
    this.input = input;
  }

  public static Script createScript(String source) {
    var input = CharStreams.fromString(source);
    var lexer = new PythonLexer(input);
    lexer.removeErrorListeners();
    var throwingErrorListener = new ThrowingErrorListener();
    lexer.addErrorListener(throwingErrorListener);
    var parser = new PythonParser(new CommonTokenStream(lexer));
    parser.removeErrorListeners();
    parser.addErrorListener(throwingErrorListener);
    var tree = parser.file_input();
    var builder = new ASTBuilder(input);
    var body = builder.fileInput(tree);
    return new Script(body, builder.namedAssignmentSeen, builder.lambdaSeen);
  }

  private static final class ThrowingErrorListener extends BaseErrorListener {
    private ThrowingErrorListener() {}

    @Override
    public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
                            int charPositionInLine, String msg, RecognitionException e) {
      throw new SyntaxErrorException(msg, line, charPositionInLine);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // helpers

  private record VariadicParams(Param rest, Param keywordRest, List<Param> keywordOnly) {}

  private static Token token(ParseTree tree) {
    return switch (tree) {
      case TerminalNode terminal -> terminal.getSymbol();
      case ParserRuleContext ctx -> ctx.getStart();
      default -> throw new AssertionError("unexpected tree " + tree);
    };
  }

  private static int line(ParseTree tree) {
    return token(tree).getLine();
  }

  private static int column(ParseTree tree) {
    return token(tree).getCharPositionInLine();
  }

  private static UnsupportedSyntaxException unsupported(String feature, ParseTree where) {
    var token = token(where);
    return new UnsupportedSyntaxException(feature, token.getLine(), token.getCharPositionInLine());
  }

  private static UnsupportedSyntaxException unsupported(String feature, int line, int column) {
    return new UnsupportedSyntaxException(feature, line, column);
  }

  private static SyntaxErrorException syntaxError(String reason, ParseTree where) {
    var token = token(where);
    return new SyntaxErrorException(reason, token.getLine(), token.getCharPositionInLine());
  }

  private static <T extends ParserRuleContext> T one(ParserRuleContext ctx, Class<T> type) {
    return ctx.getRuleContext(type, 0);  // null if absent
  }

  private static <T extends ParserRuleContext> List<T> all(ParserRuleContext ctx, Class<T> type) {
    return ctx.getRuleContexts(type);
  }

  private static boolean has(ParserRuleContext ctx, String text) {
    if (ctx.children == null) {
      return false;
    }
    for (var child : ctx.children) {
      if (child instanceof TerminalNode terminal && terminal.getText().equals(text)) {
        return true;
      }
    }
    return false;
  }

  private static TerminalNode terminal(ParserRuleContext ctx, String text) {
    for (var child : ctx.children) {
      if (child instanceof TerminalNode terminal && terminal.getText().equals(text)) {
        return terminal;
      }
    }
    throw new AssertionError("no '" + text + "' in " + ctx.getText());
  }

  private static String identifier(NameContext ctx) {
    return Normalizer.normalize(ctx.getText(), Normalizer.Form.NFKC);  // as CPython does
  }

  private static Block emptyBlock(ParserRuleContext owner) {
    return new Block(List.of(), line(owner), column(owner));
  }

  // ---------------------------------------------------------------------------------------------
  // statements

  private Block fileInput(File_inputContext ctx) {
    var out = new ArrayList<Stmt>();
    var statements = one(ctx, StatementsContext.class);
    if (statements != null) {
      statements(statements, out);
    }
    return new Block(out, line(ctx), column(ctx));
  }

  private void statements(StatementsContext ctx, List<Stmt> out) {
    for (var statement : all(ctx, StatementContext.class)) {
      switch (statement.getChild(0)) {
        case Compound_stmtContext compound -> compoundStmt(compound, out);
        case Simple_stmtsContext simple -> simpleStmts(simple, out);
        default -> throw new AssertionError(statement.getText());
      }
    }
  }

  private Block block(BlockContext ctx) {
    var out = new ArrayList<Stmt>();
    ParserRuleContext at;
    var simple = one(ctx, Simple_stmtsContext.class);
    if (simple != null) {
      simpleStmts(simple, out);
      at = simple;
    } else {
      var statements = one(ctx, StatementsContext.class);
      statements(statements, out);
      at = statements;
    }
    return new Block(out, line(at), column(at));
  }

  private void simpleStmts(Simple_stmtsContext ctx, List<Stmt> out) {
    for (var simple : all(ctx, Simple_stmtContext.class)) {
      simpleStmt(simple, out);
    }
  }

  private void simpleStmt(Simple_stmtContext ctx, List<Stmt> out) {
    switch (ctx.getChild(0)) {
      case AssignmentContext c -> out.add(assignment(c));
      case Type_aliasContext c -> throw unsupported("type alias", c);
      case Star_expressionsContext c -> out.add(new Stmt.ExprStmt(starExpressions(c), line(c), column(c)));
      case Return_stmtContext c -> out.add(returnStmt(c));
      case Import_stmtContext c -> out.add(importStmt(c));
      case Raise_stmtContext c -> out.add(raiseStmt(c));
      case Pass_stmtContext _ -> { }
      case Del_stmtContext c -> out.add(delStmt(c));
      case Yield_stmtContext c -> throw unsupported("yield", c);
      case Assert_stmtContext c -> out.add(assertStmt(c));
      case Break_stmtContext c -> {
        if (loopDepth == 0) {
          throw syntaxError("'break' outside loop", c);
        }
        out.add(new Stmt.Break(line(c), column(c)));
      }
      case Continue_stmtContext c -> {
        if (loopDepth == 0) {
          throw syntaxError("'continue' not properly in loop", c);
        }
        out.add(new Stmt.Continue(line(c), column(c)));
      }
      case Global_stmtContext c -> out.add(globalStmt(c));
      case Nonlocal_stmtContext c -> throw unsupported("nonlocal", c);
      default -> throw new AssertionError(ctx.getText());
    }
  }

  private Stmt returnStmt(Return_stmtContext ctx) {
    if (!inFunction) {
      throw syntaxError("'return' outside function", ctx);
    }
    var value = one(ctx, Star_expressionsContext.class);
    var expr = value == null
        ? new Expr.NoneLiteral(line(ctx), column(ctx))
        : starExpressions(value);
    return new Stmt.Return(expr, line(ctx), column(ctx));
  }

  private Stmt importStmt(Import_stmtContext ctx) {
    var importName = one(ctx, Import_nameContext.class);
    if (importName == null) {
      throw unsupported("from import", one(ctx, Import_fromContext.class));
    }
    var items = new ArrayList<Stmt.ImportItem>();
    for (var dottedAsName : all(one(importName, Dotted_as_namesContext.class), Dotted_as_nameContext.class)) {
      var dottedName = one(dottedAsName, Dotted_nameContext.class);
      var alias = dottedAsName.getChild(dottedAsName.getChildCount() - 1) instanceof NameContext name
          ? identifier(name)
          : null;
      items.add(new Stmt.ImportItem(dottedName(dottedName), alias, line(dottedAsName), column(dottedAsName)));
    }
    return new Stmt.Import(items, line(ctx), column(ctx));
  }

  /// The dotted name of a module, `a.b.c`.
  private String dottedName(Dotted_nameContext ctx) {
    if (ctx.getChildCount() == 1) {
      return identifier((NameContext) ctx.getChild(0));
    }
    return dottedName((Dotted_nameContext) ctx.getChild(0)) + "." + identifier((NameContext) ctx.getChild(2));
  }

  private Stmt.Global globalStmt(Global_stmtContext ctx) {
    var nameContexts = all(ctx, NameContext.class);
    var names = new ArrayList<String>(nameContexts.size());
    for (var nameContext : nameContexts) {
      names.add(identifier(nameContext));
    }
    globalDeclarationSeen = true;
    return new Stmt.Global(names, line(ctx), column(ctx));
  }

  private Stmt delStmt(Del_stmtContext ctx) {
    var targets = delTargets(one(ctx, Del_targetsContext.class));
    return new Stmt.Del(targets, line(ctx), column(ctx));
  }

  private List<Target.SubscriptTarget> delTargets(Del_targetsContext ctx) {
    var list = new ArrayList<Target.SubscriptTarget>();
    for (var targetCtx : all(ctx, Del_targetContext.class)) {
      list.addAll(delTarget(targetCtx));
    }
    return list;
  }

  private List<Target.SubscriptTarget> delTarget(Del_targetContext ctx) {
    if (ctx.getChild(0) instanceof Del_t_atomContext atom) {
      if (atom.getChild(0) instanceof NameContext) {
        throw unsupported("del of a name", atom);
      }
      if (atom.getChildCount() == 3 && atom.getChild(1) instanceof Del_targetContext inner) {
        return delTarget(inner);  // parenthesized target
      }
      var targets = one(atom, Del_targetsContext.class);
      if (targets != null && !all(targets, Del_targetContext.class).isEmpty()) {
        return delTargets(targets);  // parenthesized or bracketed target list
      }
      throw unsupported("del of a target list", atom);
    }
    return List.of(subscriptTarget(ctx, "attribute deletion"));
  }

  private Stmt assignment(AssignmentContext ctx) {
    var augassign = one(ctx, AugassignContext.class);
    if (augassign != null) {
      var target = singleTarget(one(ctx, Single_targetContext.class));
      var op = augmentedOperator(augassign);
      var value = annotatedRhs(one(ctx, Annotated_rhsContext.class));
      return new Stmt.AugAssign(target, op, value, line(ctx), column(ctx));
    }
    if (has(ctx, ":")) {
      throw unsupported("annotation", terminal(ctx, ":"));
    }
    var targetContexts = all(ctx, Star_targetsContext.class);
    var targets = new ArrayList<Target>(targetContexts.size());
    for (var targetContext : targetContexts) {
      targets.add(starTargets(targetContext));
    }
    var value = annotatedRhs(one(ctx, Annotated_rhsContext.class));
    return new Stmt.Assign(targets, value, line(ctx), column(ctx));
  }

  private static Expr.BinaryOperator augmentedOperator(AugassignContext ctx) {
    return switch (ctx.getText()) {
      case "+=" -> Expr.BinaryOperator.ADD;
      case "-=" -> Expr.BinaryOperator.SUB;
      case "*=" -> Expr.BinaryOperator.MUL;
      case "/=" -> Expr.BinaryOperator.DIV;
      case "//=" -> Expr.BinaryOperator.FLOOR_DIV;
      case "%=" -> Expr.BinaryOperator.MOD;
      case "**=" -> Expr.BinaryOperator.POW;
      case "<<=" -> Expr.BinaryOperator.LSHIFT;
      case ">>=" -> Expr.BinaryOperator.RSHIFT;
      case "&=" -> Expr.BinaryOperator.BIT_AND;
      case "|=" -> Expr.BinaryOperator.BIT_OR;
      case "^=" -> Expr.BinaryOperator.BIT_XOR;
      case "@=" -> throw unsupported("matrix multiplication", ctx);
      default -> throw new AssertionError(ctx.getText());
    };
  }

  private Expr annotatedRhs(Annotated_rhsContext ctx) {
    return switch (ctx.getChild(0)) {
      case Yield_exprContext y -> throw unsupported("yield", y);
      case Star_expressionsContext s -> starExpressions(s);
      default -> throw new AssertionError(ctx.getText());
    };
  }

  // targets

  private Target singleTarget(Single_targetContext ctx) {
    return switch (ctx.getChild(0)) {
      case Single_subscript_attribute_targetContext s -> subscriptTarget(s, "attribute store");
      case NameContext n -> new Target.NameTarget(identifier(n), line(n), column(n));
      case TerminalNode _ -> singleTarget(one(ctx, Single_targetContext.class));  // '(' single_target ')'
      default -> throw new AssertionError(ctx.getText());
    };
  }

  /** Shared by the rules of the shape {@code t_primary ('.' name | '[' slices ']')}. */
  private Target.SubscriptTarget subscriptTarget(ParserRuleContext ctx, String attributeFeature) {
    var op = ctx.getChild(1);
    if (op.getText().equals(".")) {
      throw unsupported(attributeFeature, op);
    }
    var base = (T_primaryContext) ctx.getChild(0);
    var index = subscriptIndex(one(ctx, SlicesContext.class));
    return new Target.SubscriptTarget(primary(base), index, line(ctx), column(ctx));
  }

  private Target starTargets(Star_targetsContext ctx) {
    var items = all(ctx, Star_targetContext.class);
    if (items.size() == 1 && ctx.getChildCount() == 1) {  // no comma
      var target = starTarget(items.getFirst());
      if (target instanceof Target.StarTarget) {
        throw syntaxError("starred assignment target must be in a list or tuple", ctx);
      }
      return target;
    }
    var elements = new ArrayList<Target>(items.size());
    for (var item : items) {
      elements.add(starTarget(item));
    }
    checkOneStarAtMost(elements, ctx);
    return new Target.SequenceTarget(elements, line(ctx), column(ctx));
  }

  private Target starTarget(Star_targetContext ctx) {
    if (ctx.getChild(0) instanceof TerminalNode) {  // '*' star_target
      var inner = (Star_targetContext) ctx.getChild(1);
      if (inner.getChild(0) instanceof TerminalNode) {
        throw syntaxError("invalid starred assignment target", ctx);  // '**' target
      }
      return new Target.StarTarget(starTarget(inner), line(ctx), column(ctx));
    }
    var withStarAtom = one(ctx, Target_with_star_atomContext.class);
    if (withStarAtom.getChild(0) instanceof Star_atomContext atom) {
      return starAtom(atom);
    }
    return subscriptTarget(withStarAtom, "attribute store");
  }

  private Target starAtom(Star_atomContext ctx) {
    if (ctx.getChild(0) instanceof NameContext n) {
      return new Target.NameTarget(rename(identifier(n)), line(n), column(n));
    }
    // '(' target_with_star_atom ')'  or  '(' star_targets_tuple_seq? ')'  or  '[' star_targets_list_seq? ']'
    if (ctx.getChild(1) instanceof Target_with_star_atomContext inner) {
      if (inner.getChild(0) instanceof Star_atomContext atom) {
        return starAtom(atom);
      }
      return subscriptTarget(inner, "attribute store");
    }
    ParserRuleContext seq = one(ctx, Star_targets_tuple_seqContext.class);
    if (seq == null) {
      seq = one(ctx, Star_targets_list_seqContext.class);
    }
    if (seq == null) {
      return new Target.SequenceTarget(List.of(), line(ctx), column(ctx));  // '()' or '[]'
    }
    var targetContexts = all(seq, Star_targetContext.class);
    var elements = new ArrayList<Target>(targetContexts.size());
    for (var targetContext : targetContexts) {
      elements.add(starTarget(targetContext));
    }
    checkOneStarAtMost(elements, ctx);
    return new Target.SequenceTarget(elements, line(ctx), column(ctx));
  }

  private static void checkOneStarAtMost(List<Target> elements, ParserRuleContext ctx) {
    var stars = 0;
    for (var element : elements) {
      if (element instanceof Target.StarTarget && ++stars > 1) {
        throw syntaxError("multiple starred expressions in assignment", ctx);
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // comprehensions

  /// One step of the control flow of a comprehension, recorded while the clauses are parsed
  /// and folded from the inside out once the element is parsed
  /// (the element is textually first but needs every mapping of every clause, so it is parsed last).
  private sealed interface CompStep permits CompForStep, CompFilterStep {}

  private record CompForStep(Target target, Expr iterable, int line, int column) implements CompStep {}

  private record CompFilterStep(Expr test, int line, int column) implements CompStep {}

  /// The generated name `name` maps to in the comprehensions currently being built,
  private String rename(String name) {
    for (var frame : comprehensionFrames) {
      var renamed = frame.renameMap().get(name);
      if (renamed != null) {
        return renamed;
      }
    }
    return name;
  }

  /// `true` if `name` is the source name of an iteration variable of a comprehension being built.
  private boolean isIterationVariable(String name) {
    for (var frame : comprehensionFrames) {
      if (frame.renameMap().containsKey(name)) {
        return true;
      }
    }
    return false;
  }

  /// The name contexts bound by a `star_targets` parse tree (recursively).
  private static void collectTargetNames(ParseTree tree, List<NameContext> names) {
    if (tree instanceof Star_atomContext atom && atom.getChild(0) instanceof NameContext name) {
      names.add(name);
      return;
    }
    if (tree instanceof TerminalNode) {
      return;
    }
    for (var i = 0; i < tree.getChildCount(); i++) {
      collectTargetNames(tree.getChild(i), names);
    }
  }

  /// Desugars a list, set or dictionary comprehension into an [Expr.BlockExpr] that builds
  /// the accumulator with ordinary [Stmt.For]/[Stmt.If]/[Stmt.Collect] statements.
  private Expr comprehension(Stmt.Collect.Kind kind, ParserRuleContext ctx, ParseTree element) {
    var n = comprehensionCounter++;
    var acc = "$comp$" + n + "$acc";
    var locals = new ArrayList<String>();
    locals.add(acc);

    var clauses = all(one(ctx, For_if_clausesContext.class), For_if_clauseContext.class);
    // collect the target of each iteration variable upfront,
    // so a walrus target can be matched against a clause
    var iterationTargets = new HashMap<String, NameContext>();
    for (var clause : clauses) {
      var targets = new ArrayList<NameContext>();
      collectTargetNames(one(clause, Star_targetsContext.class), targets);
      for (var target : targets) {
        iterationTargets.putIfAbsent(identifier(target), target);
      }
    }

    var renameMap = new HashMap<String, String>();
    var frame = new ComprehensionFrame(renameMap, iterationTargets);
    comprehensionFrames.push(frame);
    try {
      var steps = new ArrayList<CompStep>();
      for (var clause : clauses) {
        if (has(clause, "async")) {
          throw unsupported("async comprehension", clause);
        }
        var disjunctions = all(clause, DisjunctionContext.class);
        Expr iterable;
        comprehensionIterableDepth++;  // PEP 572: no walrus inside a comprehension iterable
        try {
          iterable = disjunction(disjunctions.getFirst());
        } finally {
          comprehensionIterableDepth--;
        }
        // map every source name of this clause to a fresh generated name, overriding any
        // earlier mapping, so `[... for x in xs for x in x]` needs no special case
        var targets = new ArrayList<NameContext>();
        collectTargetNames(one(clause, Star_targetsContext.class), targets);
        for (var target : targets) {
          var name = identifier(target);
          var generated = "$comp$" + n + "$" + name;
          renameMap.put(name, generated);
          locals.add(generated);
        }
        var target = starTargets(one(clause, Star_targetsContext.class));
        steps.add(new CompForStep(target, iterable, line(clause), column(clause)));
        for (var i = 1; i < disjunctions.size(); i++) {
          var filter = disjunctions.get(i);
          steps.add(new CompFilterStep(disjunction(filter), line(filter), column(filter)));
        }
      }

      Expr key;
      Expr value;
      if (kind == Stmt.Collect.Kind.DICT) {
        var expressions = all((KvpairContext) element, ExpressionContext.class);
        key = expression(expressions.get(0));  // the key is evaluated before the value
        value = expression(expressions.get(1));
      } else {
        key = null;
        value = namedExpression((Named_expressionContext) element);
      }

      // fold the steps from the inside out, starting from the collection of the element:
      // one `if` per filter (innermost filter last, multiple filters are nested and not an
      // `and`), then the clause's `for`, so the outermost `for` is the first one in the source
      var current = (Stmt) new Stmt.Collect(kind, acc, Optional.ofNullable(key), value,
          line(element), column(element));
      for (var i = steps.size() - 1; i >= 0; i--) {
        current = switch (steps.get(i)) {
          case CompForStep(var target, var iterable, var line, var column) -> new Stmt.For(
              target, iterable, new Block(List.of(current), line, column),
              new Block(List.of(), line, column), line, column);
          case CompFilterStep(var test, var line, var column) -> new Stmt.If(
              test, new Block(List.of(current), line, column),
              new Block(List.of(), line, column), line, column);
        };
      }

      var emptyDisplay = switch (kind) {
        case LIST -> new Expr.ListDisplay(List.of(), line(ctx), column(ctx));
        case SET -> new Expr.SetDisplay(List.of(), line(ctx), column(ctx));
        case DICT -> new Expr.DictDisplay(List.of(), line(ctx), column(ctx));
      };
      return new Expr.BlockExpr(
          new Block(
              List.of(
                  new Stmt.Assign(
                      List.of(new Target.NameTarget(acc, line(ctx), column(ctx))),
                      emptyDisplay, line(ctx), column(ctx)),
                  current),
              line(ctx), column(ctx)),
          new Expr.Name(acc, line(ctx), column(ctx)),
          List.copyOf(locals), line(ctx), column(ctx));
    } finally {
      comprehensionFrames.pop();
    }
  }

  // compound statements

  private void compoundStmt(Compound_stmtContext ctx, List<Stmt> out) {
    switch (ctx.getChild(0)) {
      case Function_defContext c -> out.add(functionDef(c));
      case If_stmtContext c -> out.add(ifStmt(c));
      case Class_defContext c -> {
        var decorators = one(c, DecoratorsContext.class);
        throw unsupported(decorators != null ? "decorator" : "class", c);
      }
      case With_stmtContext c -> throw unsupported("with", c);
      case For_stmtContext c -> out.add(forStmt(c));
      case Try_stmtContext c -> out.add(tryStmt(c));
      case While_stmtContext c -> out.add(whileStmt(c));
      case Match_stmtContext c -> throw unsupported("match", c);
      default -> throw new AssertionError(ctx.getText());
    }
  }

  private Stmt functionDef(Function_defContext ctx) {
    var decorators = one(ctx, DecoratorsContext.class);
    if (decorators != null) {
      throw unsupported("decorator", decorators);
    }
    var raw = one(ctx, Function_def_rawContext.class);
    if (has(raw, "async")) {
      throw unsupported("async function", raw);
    }
    var typeParams = one(raw, Type_paramsContext.class);
    if (typeParams != null) {
      throw unsupported("type parameters", typeParams);
    }
    if (has(raw, "->")) {
      throw unsupported("return annotation", terminal(raw, "->"));
    }
    var name = identifier(one(raw, NameContext.class));

    var parameters = new ArrayList<Param>();
    var positionalOnlyCount = 0;
    var keywordOnlyCount = 0;
    Param rest = null;
    Param keywordRest = null;
    var params = one(raw, ParamsContext.class);
    if (params != null) {
      for (var child : one(params, ParametersContext.class).children) {
        switch (child) {
          case Slash_no_defaultContext c -> {
            slashParams(c, parameters);
            positionalOnlyCount = parameters.size();
          }
          case Slash_with_defaultContext c -> {
            slashParams(c, parameters);
            positionalOnlyCount = parameters.size();
          }
          case Param_no_defaultContext c -> parameters.add(paramNoDefault(c));
          case Param_with_defaultContext c -> parameters.add(paramWithDefault(c));

          case Star_etcContext c -> {
            var variadicParams = starEtc(c);
            rest = variadicParams.rest;
            keywordRest = variadicParams.keywordRest;
            // every parameter declared after a bare '*' or after '*rest' is keyword-only
            var keywordOnly = variadicParams.keywordOnly();
            parameters.addAll(keywordOnly);
            keywordOnlyCount = keywordOnly.size();
          }
          default -> throw new AssertionError(child.getText());
        }
      }
    }

    var seen = new HashSet<String>();
    var everyParameter = new ArrayList<>(parameters);
    if (rest != null) {
      everyParameter.add(rest);
    }
    if (keywordRest != null) {
      everyParameter.add(keywordRest);
    }
    for (var parameter : everyParameter) {
      if (!seen.add(parameter.name())) {
        throw new SyntaxErrorException(
            "duplicate argument '" + parameter.name() + "' in function definition",
            parameter.line(), parameter.column());
      }
    }

    var savedInFunction = inFunction;
    var savedLoopDepth = loopDepth;
    var savedNamedAssignment = namedAssignmentSeen;
    var savedGlobalDeclaration = globalDeclarationSeen;
    var savedLambdaSeen = lambdaSeen;
    inFunction = true;
    loopDepth = 0;  // a def resets the loop context
    namedAssignmentSeen = false;  // and the walrus seen
    globalDeclarationSeen = false;  // and the global declaration seen
    lambdaSeen = false;  // and the lambda seen
    var body = block(one(raw, BlockContext.class));
    var hasNamedAssignment = namedAssignmentSeen;
    var hasGlobalDeclaration = globalDeclarationSeen;
    var hasLambda = lambdaSeen;
    inFunction = savedInFunction;
    loopDepth = savedLoopDepth;
    namedAssignmentSeen = savedNamedAssignment;
    globalDeclarationSeen = savedGlobalDeclaration;
    lambdaSeen = savedLambdaSeen;

    return new Stmt.FunctionDef(name, parameters, positionalOnlyCount, keywordOnlyCount,
        Optional.ofNullable(rest), Optional.ofNullable(keywordRest),
        hasNamedAssignment, hasLambda, hasGlobalDeclaration,
        body, line(ctx), column(ctx));
  }

  /// A lambda expression: a synthetic `Stmt.FunctionDef` named `$lambda` whose body is a
  /// single `return` of the lambda's expression body, wrapped in an [Expr.Lambda].
  ///
  /// The default expressions of the parameters are parsed in the enclosing scope, the body
  /// is parsed with the scope state of the lambda itself. A lambda inside a comprehension
  /// is rejected.
  private Expr.Lambda lambda(LambdefContext ctx) {
    if (!comprehensionFrames.isEmpty()) {
      throw unsupported("lambda inside comprehension", ctx);
    }

    var parameters = new ArrayList<Param>();
    var positionalOnlyCount = 0;
    var keywordOnlyCount = 0;
    Param rest = null;
    Param keywordRest = null;
    var lambdaParams = one(ctx, Lambda_paramsContext.class);
    if (lambdaParams != null) {
      for (var child : one(lambdaParams, Lambda_parametersContext.class).children) {
        switch (child) {
          case Lambda_slash_no_defaultContext c -> {
            lambdaSlashParams(c, parameters);
            positionalOnlyCount = parameters.size();
          }
          case Lambda_slash_with_defaultContext c -> {
            lambdaSlashParams(c, parameters);
            positionalOnlyCount = parameters.size();
          }
          case Lambda_param_no_defaultContext c -> parameters.add(lambdaParamNoDefault(c));
          case Lambda_param_with_defaultContext c -> parameters.add(lambdaParamWithDefault(c));

          case Lambda_star_etcContext c -> {
            var variadicParams = lambdaStarEtc(c);
            rest = variadicParams.rest();
            keywordRest = variadicParams.keywordRest();
            // every parameter declared after a bare '*' or after '*rest' is keyword-only
            var keywordOnly = variadicParams.keywordOnly();
            parameters.addAll(keywordOnly);
            keywordOnlyCount = keywordOnly.size();
          }
          default -> throw new AssertionError(child.getText());
        }
      }
    }

    var seen = new HashSet<String>();
    var everyParameter = new ArrayList<>(parameters);
    if (rest != null) {
      everyParameter.add(rest);
    }
    if (keywordRest != null) {
      everyParameter.add(keywordRest);
    }
    for (var parameter : everyParameter) {
      if (!seen.add(parameter.name())) {
        throw new SyntaxErrorException(
            "duplicate argument '" + parameter.name() + "' in function definition",
            parameter.line(), parameter.column());
      }
    }

    // the default expressions above were parsed in the enclosing scope, so the scope state
    // is saved and reset only now, when the body is entered
    var savedInFunction = inFunction;
    var savedLoopDepth = loopDepth;
    var savedNamedAssignment = namedAssignmentSeen;
    var savedGlobalDeclaration = globalDeclarationSeen;
    inFunction = true;
    loopDepth = 0;  // a lambda resets the loop context
    namedAssignmentSeen = false;  // and the walrus seen
    globalDeclarationSeen = false;  // and the global declaration seen
    lambdaSeen = false;  // and the lambda seen
    var bodyExpression = expression(one(ctx, ExpressionContext.class));
    var hasNamedAssignment = namedAssignmentSeen;
    var hasGlobalDeclaration = globalDeclarationSeen;
    var hasLambda = lambdaSeen;
    inFunction = savedInFunction;
    loopDepth = savedLoopDepth;
    namedAssignmentSeen = savedNamedAssignment;
    globalDeclarationSeen = savedGlobalDeclaration;
    lambdaSeen = true;  // the lambda itself is a lambda expression of the enclosing scope

    var body = new Block(
        List.of(new Stmt.Return(bodyExpression, bodyExpression.line(), bodyExpression.column())),
        line(ctx), column(ctx));
    var functionDef = new Stmt.FunctionDef("$lambda", parameters, positionalOnlyCount, keywordOnlyCount,
        Optional.ofNullable(rest), Optional.ofNullable(keywordRest),
        hasNamedAssignment, hasLambda, hasGlobalDeclaration,
        body, line(ctx), column(ctx));
    return new Expr.Lambda(functionDef, line(ctx), column(ctx));
  }

  /// The parameters declared before a {@code '/'} marker, inside a lambda slash context.
  private void lambdaSlashParams(ParserRuleContext ctx, List<Param> parameters) {
    for (var child : ctx.children) {
      switch (child) {
        case Lambda_param_no_defaultContext c -> parameters.add(lambdaParamNoDefault(c));
        case Lambda_param_with_defaultContext c -> parameters.add(lambdaParamWithDefault(c));
        case TerminalNode terminal -> {
          if (!terminal.getText().equals("/") && !terminal.getText().equals(",")) {
            throw new AssertionError(terminal.getText());
          }
        }
        default -> throw new AssertionError(child.getText());
      }
    }
  }

  private Param lambdaParamNoDefault(Lambda_param_no_defaultContext c) {
    return lambdaParam(one(c, Lambda_paramContext.class), null);
  }

  private Param lambdaParamWithDefault(Lambda_param_with_defaultContext c) {
    return lambdaParam(
        one(c, Lambda_paramContext.class),
        expression(one(
            one(c, PythonParser.Default_assignmentContext.class),
            ExpressionContext.class)));
  }

  private Param lambdaParam(Lambda_paramContext ctx, Expr defaultExpr) {
    var name = one(ctx, NameContext.class);
    return new Param(identifier(name), Optional.ofNullable(defaultExpr),
        line(name), column(name));
  }

  private VariadicParams lambdaStarEtc(Lambda_star_etcContext ctx) {
    if (ctx.getChild(0) instanceof Lambda_kwdsContext kwds) {
      return new VariadicParams(null, lambdaKeywordStarParam(kwds), List.of());
    }
    // a bare '*' marker (second child is the ',' terminal) declares no rest parameter
    var rest = ctx.getChild(1) instanceof Lambda_param_no_defaultContext p ?
        lambdaParam(one(p, Lambda_paramContext.class), null) :
        null;
    // every parameter after the '*' or the rest parameter is keyword-only
    var keywordOnly = new ArrayList<Param>();
    var keywordRest = (Param) null;
    for (var i = 2; i < ctx.getChildCount(); i++) {
      switch (ctx.getChild(i)) {
        case Lambda_param_maybe_defaultContext c -> keywordOnly.add(lambdaParamMaybeDefault(c));
        case Lambda_kwdsContext kwds -> keywordRest = lambdaKeywordStarParam(kwds);
        default -> throw new AssertionError(ctx.getChild(i).getText());
      }
    }
    return new VariadicParams(rest, keywordRest, keywordOnly);
  }

  /// A {@code lambda_param_maybe_default}: a lambda parameter with an optional default value.
  private Param lambdaParamMaybeDefault(Lambda_param_maybe_defaultContext ctx) {
    var defaultAssignment = one(ctx, PythonParser.Default_assignmentContext.class);
    var defaultExpr = defaultAssignment == null ?
        null :
        expression(one(defaultAssignment, ExpressionContext.class));
    return lambdaParam(one(ctx, Lambda_paramContext.class), defaultExpr);
  }

  private Param lambdaKeywordStarParam(Lambda_kwdsContext ctx) {
    return lambdaParam(one(one(ctx, Lambda_param_no_defaultContext.class), Lambda_paramContext.class), null);
  }

  private Param param(ParamContext ctx, Expr defaultExpr) {
    var annotation = one(ctx, AnnotationContext.class);
    if (annotation != null) {
      throw unsupported("annotation", annotation);
    }
    var name = one(ctx, NameContext.class);
    return new Param(identifier(name), Optional.ofNullable(defaultExpr),
        line(name), column(name));
  }

  /// The parameters declared before a {@code '/'} marker, inside a slash context.
  private void slashParams(ParserRuleContext ctx, List<Param> parameters) {
    for (var child : ctx.children) {
      switch (child) {
        case Param_no_defaultContext c -> parameters.add(paramNoDefault(c));
        case Param_with_defaultContext c -> parameters.add(paramWithDefault(c));
        case TerminalNode terminal -> {
          if (!terminal.getText().equals("/") && !terminal.getText().equals(",")) {
            throw new AssertionError(terminal.getText());
          }
        }
        default -> throw new AssertionError(child.getText());
      }
    }
  }

  private Param paramNoDefault(Param_no_defaultContext c) {
    return param(one(c, ParamContext.class), null);
  }

  private Param paramWithDefault(Param_with_defaultContext c) {
    return param(
        one(c, ParamContext.class),
        expression(one(
            one(c, PythonParser.Default_assignmentContext.class),
            ExpressionContext.class)));
  }

  private Param keywordStarParam(KwdsContext ctx) {
    var paramNoDefaultContext = one(ctx, Param_no_defaultContext.class);
    return param(one(paramNoDefaultContext, ParamContext.class), null);
  }

  private VariadicParams starEtc(Star_etcContext ctx) {
    if (ctx.getChild(0) instanceof KwdsContext kwds) {
      return new VariadicParams(null, keywordStarParam(kwds), List.of());
    }
    var second = ctx.getChild(1);
    if (second instanceof Param_no_default_star_annotationContext c) {
      throw unsupported("annotation", c);
    }
    // a bare '*' marker (second child is the ',' terminal) declares no rest parameter
    var rest = second instanceof Param_no_defaultContext p ?
        param(one(p, ParamContext.class), null) :
        null;
    // every parameter after the '*' or the rest parameter is keyword-only
    var keywordOnly = new ArrayList<Param>();
    var keywordRest = (Param) null;
    for (var i = 2; i < ctx.getChildCount(); i++) {
      switch (ctx.getChild(i)) {
        case Param_maybe_defaultContext c -> keywordOnly.add(paramMaybeDefault(c));
        case KwdsContext kwds -> keywordRest = keywordStarParam(kwds);
        default -> throw new AssertionError(ctx.getChild(i).getText());
      }
    }
    return new VariadicParams(rest, keywordRest, keywordOnly);
  }

  /// A {@code param_maybe_default}: a parameter with an optional default value.
  private Param paramMaybeDefault(Param_maybe_defaultContext ctx) {
    var defaultAssignment = one(ctx, PythonParser.Default_assignmentContext.class);
    var defaultExpr = defaultAssignment == null ?
        null :
        expression(one(defaultAssignment, ExpressionContext.class));
    return param(one(ctx, ParamContext.class), defaultExpr);
  }

  /** Shared by {@code if_stmt} and {@code elif_stmt}. */
  private Stmt.If ifStmt(ParserRuleContext ctx) {
    var test = namedExpression(one(ctx, Named_expressionContext.class));
    var body = block(one(ctx, BlockContext.class));
    Block orElse;
    var elif = one(ctx, Elif_stmtContext.class);
    var elseBlock = one(ctx, Else_blockContext.class);
    if (elif != null) {
      var nested = ifStmt(elif);
      orElse = new Block(List.of(nested), nested.line(), nested.column());
    } else if (elseBlock != null) {
      orElse = block(one(elseBlock, BlockContext.class));
    } else {
      orElse = emptyBlock(ctx);
    }
    return new Stmt.If(test, body, orElse, line(ctx), column(ctx));
  }

  private Stmt whileStmt(While_stmtContext ctx) {
    var test = namedExpression(one(ctx, Named_expressionContext.class));
    var body = loopBody(one(ctx, BlockContext.class));
    return new Stmt.While(test, body, elseBlock(ctx), line(ctx), column(ctx));
  }

  private Stmt forStmt(For_stmtContext ctx) {
    if (has(ctx, "async")) {
      throw unsupported("async for", ctx);
    }
    var target = starTargets(one(ctx, Star_targetsContext.class));
    var iter = starExpressions(one(ctx, Star_expressionsContext.class));
    var body = loopBody(one(ctx, BlockContext.class));
    return new Stmt.For(target, iter, body, elseBlock(ctx), line(ctx), column(ctx));
  }

  private Block loopBody(BlockContext ctx) {
    loopDepth++;
    var body = block(ctx);
    loopDepth--;
    return body;
  }

  /** The else clause of a loop belongs to the enclosing context: a break there targets the outer loop. */
  private Block elseBlock(ParserRuleContext loop) {
    var elseBlock = one(loop, Else_blockContext.class);
    return elseBlock == null ? emptyBlock(loop) : block(one(elseBlock, BlockContext.class));
  }

  private Stmt assertStmt(Assert_stmtContext ctx) {
    var expressions = all(ctx, ExpressionContext.class);
    var test = expression(expressions.getFirst());
    var message = expressions.size() == 2 ? Optional.of(expression(expressions.get(1))) : Optional.<Expr>empty();
    return new Stmt.Assert(test, message, line(ctx), column(ctx));
  }

  /// {@code raise expression}; a bare raise and {@code raise ... from ...} are rejected.
  private Stmt raiseStmt(Raise_stmtContext ctx) {
    var expression = one(ctx, ExpressionContext.class);
    if (expression == null) {
      throw unsupported("bare raise", ctx);
    }
    if (has(ctx, "from")) {
      throw unsupported("exception chaining", terminal(ctx, "from"));
    }
    return new Stmt.Raise(expression(expression), line(ctx), column(ctx));
  }

  /// A {@code try} statement: an optional list of {@code except} handlers, an optional
  /// {@code else} and an optional {@code finally}.
  ///
  /// {@code except*} and exception expressions that are not statically recognized builtin
  /// exception names are rejected.
  private Stmt tryStmt(Try_stmtContext ctx) {
    var starBlock = one(ctx, Except_star_blockContext.class);
    if (starBlock != null) {
      throw unsupported("except*", starBlock);
    }
    var body = block(one(ctx, BlockContext.class));

    var handlers = new ArrayList<Stmt.ExceptHandler>();
    ParserRuleContext bareExcept = null;
    for (var exceptBlock : all(ctx, Except_blockContext.class)) {
      if (bareExcept != null) {
        throw syntaxError("default 'except:' must be last", bareExcept);
      }
      handlers.add(exceptHandler(exceptBlock));
      if (handlers.getLast().names().isEmpty()) {
        bareExcept = exceptBlock;
      }
    }

    var elseBlock = one(ctx, Else_blockContext.class);
    var orElse = elseBlock == null ?
        Optional.<Block>empty() :
        Optional.of(block(one(elseBlock, BlockContext.class)));
    var finallyBlock = one(ctx, Finally_blockContext.class);
    var finallyBody = finallyBlock == null ?
        Optional.<Block>empty() :
        Optional.of(block(one(finallyBlock, BlockContext.class)));

    return new Stmt.Try(body, List.copyOf(handlers), orElse, finallyBody, line(ctx), column(ctx));
  }

  /// One {@code except} clause: either bare, or a builtin exception name, a tuple of builtin
  /// exception names or an unparenthesized list of builtin exception names,
  /// with an optional alias after {@code as}.
  private Stmt.ExceptHandler exceptHandler(Except_blockContext ctx) {
    var exceptionCtx = one(ctx, ExpressionContext.class);
    var exceptionsCtx = one(ctx, ExpressionsContext.class);
    var names = exceptionCtx != null ?
      exceptionNamesFromExpr(expression(exceptionCtx)) :
      exceptionsCtx != null ?
          exceptionNamesFromExprContexts(all(exceptionsCtx, ExpressionContext.class)) :
          List.<Expr.Name>of();  // bare except
    var alias = one(ctx, NameContext.class);  // the alias, the exception names are nested deeper
    var body = block(one(ctx, BlockContext.class));
    return new Stmt.ExceptHandler(names, Optional.ofNullable(alias).map(ASTBuilder::identifier),
        body, line(ctx), column(ctx));
  }

  /// The exception types of one exception expression: a builtin exception name or a tuple of
  /// builtin exception names.
  private List<Expr.Name> exceptionNamesFromExpr(Expr exception) {
    return switch (exception) {
      case Expr.Name name -> List.of(name);
      case Expr.TupleDisplay(var elements, var line, var column) -> {
        if (elements.isEmpty()) {
          throw unsupported("empty exception tuple", line, column);
        }
        yield exceptionNamesFromExprs(elements);
      }
      default -> throw unsupported("dynamic exception expression", exception.line(), exception.column());
    };
  }

  /// The exception types of a comma separated list of exception expressions
  /// (a tuple without parentheses, Python 3.14).
  private List<Expr.Name> exceptionNamesFromExprContexts(List<ExpressionContext> expressions) {
    var names = new ArrayList<Expr.Name>(expressions.size());
    for (var expressionContext : expressions) {
      names.add(asExceptionName(expression(expressionContext)));
    }
    return names;
  }

  private List<Expr.Name> exceptionNamesFromExprs(List<Expr> exprs) {
    var names = new ArrayList<Expr.Name>(exprs.size());
    for (var expr : exprs) {
      names.add(asExceptionName(expr));
    }
    return names;
  }

  private Expr.Name asExceptionName(Expr expr) {
    if (!(expr instanceof Expr.Name name)) {
      throw unsupported("dynamic exception expression", expr.line(), expr.column());
    }
    return name;
  }

  // ---------------------------------------------------------------------------------------------
  // expressions

  private Expr expr(ParseTree tree) {
    return switch (tree) {
      case Named_expressionContext c -> namedExpression(c);
      case ExpressionContext c -> expression(c);
      case DisjunctionContext c -> disjunction(c);
      case ConjunctionContext c -> conjunction(c);
      case InversionContext c -> inversion(c);
      case ComparisonContext c -> comparison(c);
      case Bitwise_orContext c -> binary(c);
      case Bitwise_xorContext c -> binary(c);
      case Bitwise_andContext c -> binary(c);
      case Shift_exprContext c -> binary(c);
      case SumContext c -> binary(c);
      case TermContext c -> binary(c);
      case FactorContext c -> factor(c);
      case PowerContext c -> power(c);
      case Await_primaryContext c -> awaitPrimary(c);
      case PrimaryContext c -> primary(c);
      case T_primaryContext c -> primary(c);
      case AtomContext c -> atom(c);
      default -> throw new AssertionError("unexpected " + tree.getClass().getSimpleName());
    };
  }

  private Expr namedExpression(Named_expressionContext ctx) {
    if (ctx.getChild(0) instanceof Assignment_expressionContext walrus) {
      return assignmentExpression(walrus);
    }
    return expression((ExpressionContext) ctx.getChild(0));
  }

  /// The walrus operator, `name := value`; `name` is the only accepted target form.
  private Expr.NamedAssignment assignmentExpression(Assignment_expressionContext ctx) {
    var name = ctx.name();
    var id = identifier(name);
    if (comprehensionIterableDepth > 0) {
      throw new SyntaxErrorException(
          "assignment expression cannot be used in a comprehension iterable expression",
          line(name), column(name));
    }
    var frame = comprehensionFrames.peek();
    if (frame != null) {  // inside a comprehension
      if (isIterationVariable(id)) {
        throw new SyntaxErrorException(
            "assignment expression cannot rebind comprehension iteration variable '" + id + "'",
            line(name), column(name));
      }
      var target = frame.iterationTargets().get(id);
      if (target != null) {
        throw new SyntaxErrorException(
            "comprehension inner loop cannot rebind assignment expression target '" + id + "'",
            line(target), column(target));
      }
    }
    namedAssignmentSeen = true;
    return new Expr.NamedAssignment(id, expression(ctx.expression()), line(name), column(name));
  }

  private Expr expression(ExpressionContext ctx) {
    if (ctx.getChild(0) instanceof LambdefContext lambda) {
      return lambda(lambda);
    }
    var disjunctions = all(ctx, DisjunctionContext.class);
    var then = expr(disjunctions.getFirst());
    if (disjunctions.size() == 1) {
      return then;
    }
    var test = expr(disjunctions.get(1));
    var orElse = expression(one(ctx, ExpressionContext.class));
    return new Expr.Conditional(test, then, orElse, line(ctx), column(ctx));
  }

  private Expr starExpressions(Star_expressionsContext ctx) {
    var items = all(ctx, Star_expressionContext.class);
    if (items.size() == 1 && ctx.getChildCount() == 1) {  // no comma
      return starExpression(items.getFirst());
    }
    var expressions = new ArrayList<Expr>(items.size());
    for (var item : items) {
      expressions.add(starExpression(item));
    }
    return new Expr.TupleDisplay(expressions, line(ctx), column(ctx));
  }

  private Expr starExpression(Star_expressionContext ctx) {
    if (ctx.getChild(0) instanceof TerminalNode) {  // '*' bitwise_or
      throw unsupported("star expression", ctx);
    }
    return expression((ExpressionContext) ctx.getChild(0));
  }

  private Expr starNamedExpression(Star_named_expressionContext ctx) {
    if (ctx.getChild(0) instanceof TerminalNode) {
      throw unsupported("star expression", ctx);
    }
    return namedExpression((Named_expressionContext) ctx.getChild(0));
  }

  private Expr disjunction(DisjunctionContext ctx) {
    var items = all(ctx, ConjunctionContext.class);
    var result = expr(items.getFirst());
    for (var i = 1; i < items.size(); i++) {
      result = new Expr.Or(result, expr(items.get(i)), line(ctx), column(ctx));
    }
    return result;
  }

  private Expr conjunction(ConjunctionContext ctx) {
    var items = all(ctx, InversionContext.class);
    var result = expr(items.getFirst());
    for (var i = 1; i < items.size(); i++) {
      result = new Expr.And(result, expr(items.get(i)), line(ctx), column(ctx));
    }
    return result;
  }

  private Expr inversion(InversionContext ctx) {
    if (ctx.getChild(0) instanceof TerminalNode) {  // 'not' inversion
      return new Expr.Not(expr(ctx.getChild(1)), line(ctx), column(ctx));
    }
    return expr(ctx.getChild(0));
  }

  private Expr comparison(ComparisonContext ctx) {
    var first = expr(ctx.getChild(0));
    var pairs = all(ctx, Compare_op_bitwise_or_pairContext.class);
    if (pairs.isEmpty()) {
      return first;
    }
    var ops = new ArrayList<Expr.CompareOperator>();
    var rest = new ArrayList<Expr>();
    for (var pair : pairs) {
      var op = pair.getChild(0);
      ops.add(switch (op) {
        case Eq_bitwise_orContext _ -> Expr.CompareOperator.EQ;
        case Noteq_bitwise_orContext _ -> Expr.CompareOperator.NE;
        case Lt_bitwise_orContext _ -> Expr.CompareOperator.LT;
        case Lte_bitwise_orContext _ -> Expr.CompareOperator.LE;
        case Gt_bitwise_orContext _ -> Expr.CompareOperator.GT;
        case Gte_bitwise_orContext _ -> Expr.CompareOperator.GE;
        case In_bitwise_orContext _ -> Expr.CompareOperator.IN;
        case Notin_bitwise_orContext _ -> Expr.CompareOperator.NOT_IN;
        case Isnot_bitwise_orContext _ -> Expr.CompareOperator.IS_NOT;
        case Is_bitwise_orContext _ -> Expr.CompareOperator.IS;
        default -> throw new AssertionError(op.getText());
      });
      rest.add(expr(op.getChild(op.getChildCount() - 1)));
    }
    return new Expr.Compare(first, ops, rest, line(ctx), column(ctx));
  }

  /** bitwise_or, bitwise_xor, bitwise_and, shift_expr, sum and term: left recursive binary rules. */
  private Expr binary(ParserRuleContext ctx) {
    if (ctx.getChildCount() == 1) {
      return expr(ctx.getChild(0));
    }
    var op = ctx.getChild(1);
    var operator = switch (op.getText()) {
      case "|" -> Expr.BinaryOperator.BIT_OR;
      case "^" -> Expr.BinaryOperator.BIT_XOR;
      case "&" -> Expr.BinaryOperator.BIT_AND;
      case "<<" -> Expr.BinaryOperator.LSHIFT;
      case ">>" -> Expr.BinaryOperator.RSHIFT;
      case "+" -> Expr.BinaryOperator.ADD;
      case "-" -> Expr.BinaryOperator.SUB;
      case "*" -> Expr.BinaryOperator.MUL;
      case "/" -> Expr.BinaryOperator.DIV;
      case "//" -> Expr.BinaryOperator.FLOOR_DIV;
      case "%" -> Expr.BinaryOperator.MOD;
      case "@" -> throw unsupported("matrix multiplication", op);
      default -> throw new AssertionError(op.getText());
    };
    return new Expr.BinOp(operator, expr(ctx.getChild(0)), expr(ctx.getChild(2)), line(ctx), column(ctx));
  }

  private Expr factor(FactorContext ctx) {
    if (ctx.getChildCount() == 1) {
      return expr(ctx.getChild(0));
    }
    var operator = switch (ctx.getChild(0).getText()) {
      case "+" -> Expr.UnaryOperator.POS;
      case "-" -> Expr.UnaryOperator.NEG;
      case "~" -> Expr.UnaryOperator.INVERT;
      default -> throw new AssertionError(ctx.getText());
    };
    return new Expr.UnaryOp(operator, expr(ctx.getChild(1)), line(ctx), column(ctx));
  }

  private Expr power(PowerContext ctx) {
    if (ctx.getChildCount() == 1) {
      return expr(ctx.getChild(0));
    }
    return new Expr.BinOp(Expr.BinaryOperator.POW, expr(ctx.getChild(0)), expr(ctx.getChild(2)),
        line(ctx), column(ctx));
  }

  private Expr awaitPrimary(Await_primaryContext ctx) {
    if (ctx.getChild(0) instanceof TerminalNode await) {
      throw unsupported("await", await);
    }
    return expr(ctx.getChild(0));
  }

  /** Shared by {@code primary} and {@code t_primary}. */
  private Expr primary(ParserRuleContext ctx) {
    if (ctx.getChildCount() == 1) {
      return atom((AtomContext) ctx.getChild(0));
    }
    var base = (ParserRuleContext) ctx.getChild(0);
    var op = ctx.getChild(1);
    if (op instanceof GenexpContext genexp) {
      throw unsupported("generator expression", genexp);
    }
    return switch (op.getText()) {
      case "." -> new Expr.Attribute(expr(base), identifier((NameContext) ctx.getChild(2)),
          line(ctx), column(ctx));  // 'obj.name'; only 'obj.name(args)' was accepted before
      case "(" -> call(ctx, base);
      case "[" -> new Expr.Subscript(expr(base), subscriptIndex(one(ctx, SlicesContext.class)),
          line(ctx), column(ctx));
      default -> throw new AssertionError(ctx.getText());
    };
  }

  private Expr call(ParserRuleContext ctx, ParserRuleContext base) {
    var args = callArguments(one(ctx, ArgumentsContext.class));
    if (base.getChildCount() == 3
        && base.getChild(1) instanceof TerminalNode dot
        && dot.getText().equals(".")) {
      var receiver = expr(base.getChild(0));
      var name = identifier((NameContext) base.getChild(2));
      return new Expr.MethodCall(receiver, name, args, line(ctx), column(ctx));
    }
    return new Expr.Call(expr(base), args, line(ctx), column(ctx));
  }

  private Expr.CallArguments callArguments(ArgumentsContext ctx) {
    if (ctx == null) {
      return new Expr.CallArguments(List.of(), List.of());
    }
    var positional = new ArrayList<Expr>();
    var keywords = new ArrayList<Expr.KeywordArgument>();
    for (var child : one(ctx, ArgsContext.class).children) {
      switch (child) {
        case Starred_expressionContext c ->
            throw unsupported("star-unpacking in call", c);
        case Assignment_expressionContext c ->
            positional.add(assignmentExpression(c));
        case ExpressionContext c ->
            positional.add(expression(c));
        case KwargsContext c ->
            keywordArguments(c, keywords);
        default -> { }  // commas
      }
    }

    var seen = new HashSet<String>();
    for (var keyword : keywords) {
      if (!seen.add(keyword.name())) {
        throw new SyntaxErrorException("keyword argument repeated: '" + keyword.name() + "'",
            keyword.line(), keyword.column());
      }
    }

    return new Expr.CallArguments(positional, keywords);
  }

  private void keywordArguments(KwargsContext ctx, List<Expr.KeywordArgument> keywords) {
    for (var child : ctx.children) {
      switch (child) {
        case Kwarg_or_starredContext c -> keywords.add(keywordArgument(c));
        case PythonParser.Kwarg_or_double_starredContext c -> keywords.add(keywordArgument(c));
        default -> { }  // commas
      }
    }
  }

  private Expr.KeywordArgument keywordArgument(ParserRuleContext ctx) {
    var first = ctx.getChild(0);
    if (first instanceof Starred_expressionContext c) {
      throw unsupported("star-unpacking in call", c);
    }
    if (first instanceof TerminalNode) {
      throw unsupported("**-unpacking in call", ctx);
    }
    var name = one(ctx, NameContext.class);
    var value = one(ctx, ExpressionContext.class);
    return new Expr.KeywordArgument(
        identifier(name),
        expression(value),
        line(name),
        column(name)
    );
  }


  private Expr subscriptIndex(SlicesContext ctx) {
    var items = new ArrayList<Expr>();
    for (var child : ctx.children) {
      switch (child) {
        case SliceContext c -> items.add(slice(c));
        case Starred_expressionContext c -> throw unsupported("star expression", c);
        default -> { }  // ','
      }
    }
    if (items.size() == 1 && ctx.getChildCount() == 1) {  // no comma
      return items.getFirst();
    }
    return new Expr.TupleDisplay(items, line(ctx), column(ctx));
  }

  private Expr slice(SliceContext ctx) {
    if (ctx.getChild(0) instanceof Named_expressionContext named) {
      return namedExpression(named);
    }
    var parts = new Expr[3];
    var colons = 0;
    for (var child : ctx.children) {
      if (child instanceof ExpressionContext e) {
        parts[colons] = expression(e);
      } else {
        colons++;  // ':'
      }
    }
    for (var i = 0; i < parts.length; i++) {
      if (parts[i] == null) {
        parts[i] = new Expr.NoneLiteral(line(ctx), column(ctx));
      }
    }
    return new Expr.Slice(parts[0], parts[1], parts[2], line(ctx), column(ctx));
  }

  private Expr atom(AtomContext ctx) {
    return switch (ctx.getChild(0)) {
      case NameContext n -> new Expr.Name(rename(identifier(n)), line(ctx), column(ctx));
      case StringsContext s -> strings(s);
      case TupleContext t -> new Expr.TupleDisplay(starNamedExpressions(t), line(t), column(t));
      case GroupContext g -> group(g);
      case GenexpContext g -> throw unsupported("generator expression", g);
      case ListContext l -> new Expr.ListDisplay(starNamedExpressions(l), line(l), column(l));
      case ListcompContext c -> comprehension(Stmt.Collect.Kind.LIST, c, one(c, Named_expressionContext.class));
      case DictContext d -> dictDisplay(d);
      case SetContext s -> new Expr.SetDisplay(starNamedExpressions(s), line(s), column(s));
      case DictcompContext c -> comprehension(Stmt.Collect.Kind.DICT, c, one(c, KvpairContext.class));
      case SetcompContext c -> comprehension(Stmt.Collect.Kind.SET, c, one(c, Named_expressionContext.class));
      case TerminalNode t -> switch (t.getText()) {
        case "True" -> new Expr.Literal(Boolean.TRUE, line(t), column(t));
        case "False" -> new Expr.Literal(Boolean.FALSE, line(t), column(t));
        case "None" -> new Expr.NoneLiteral(line(t), column(t));
        case "..." -> throw unsupported("ellipsis", t);
        default -> new Expr.Literal(Literals.parseNumber(t.getText(), line(t), column(t)), line(t), column(t));
      };
      default -> throw new AssertionError(ctx.getText());
    };
  }

  private Expr strings(StringsContext ctx) {
    var parts = new ArrayList<Expr.FStringPart>();
    for (var child : ctx.children) {
      switch (child) {
        case StringContext s -> addText(parts, Literals.decodeString(s.getText(), line(s), column(s)));
        case FstringContext f -> fstring(f, parts);
        case TstringContext t -> throw unsupported("t-string", t);
        default -> throw new AssertionError(child.getText());
      }
    }
    if (!hasField(parts)) {
      var sb = new StringBuilder();
      for (var part : parts) {
        if (part instanceof Expr.FStringPart.Text(String text)) {
          sb.append(text);
        }
      }
      return new Expr.Literal(sb.toString(), line(ctx), column(ctx));  // adjacent literals are concatenated
    }
    return new Expr.JoinedString(parts, line(ctx), column(ctx));
  }

  // -- f-strings (PEP 498 and PEP 701)

  private void fstring(FstringContext ctx, List<Expr.FStringPart> out) {
    var raw = false;
    for (var child : ctx.children) {
      switch (child) {
        case TerminalNode terminal when terminal.getSymbol().getType() == PythonLexer.FSTRING_START ->
            raw = isRaw(terminal.getText());
        case TerminalNode _ -> { }  // FSTRING_END
        case Fstring_middleContext middle -> fstringMiddle(middle, out, raw);
        default -> throw new AssertionError(ctx.getText());
      }
    }
  }

  private void fstringMiddle(Fstring_middleContext ctx, List<Expr.FStringPart> out, boolean raw) {
    switch (ctx.getChild(0)) {
      case Fstring_replacement_fieldContext field -> out.add(replacementField(field, raw));
      case TerminalNode terminal ->
          addText(out, Literals.decodeMiddle(terminal.getText(), raw, line(ctx), column(ctx)));
      default -> throw new AssertionError(ctx.getText());
    }
  }

  private Expr.FStringPart.Field replacementField(Fstring_replacement_fieldContext ctx, boolean raw) {
    var expression = annotatedRhs(one(ctx, Annotated_rhsContext.class));

    // debug syntax: the exact source text between '{' and the '=', both included, extended
    // with the whitespace following the '=' (CPython keeps it in the debug text, but stops at
    // the conversion, the ':' or the '}')
    var debugPrefix = (String) null;
    for (var child : ctx.children) {
      if (child instanceof TerminalNode terminal && terminal.getText().equals("=")) {
        var start = ctx.getStart().getStopIndex() + 1;
        var end = terminal.getSymbol().getStopIndex() + 1;
        while (end < input.size() && isSpace(input.getText(Interval.of(end, end)).charAt(0))) {
          end++;
        }
        debugPrefix = input.getText(Interval.of(start, end - 1));
        break;
      }
    }

    var conversion = switch (one(ctx, Fstring_conversionContext.class)) {
      case null -> Expr.FStringPart.Field.Conversion.NONE;
      case Fstring_conversionContext c -> conversion(c);
    };

    var specCtx = one(ctx, Fstring_full_format_specContext.class);
    var formatSpec = specCtx == null ? List.<Expr.FStringPart>of() : formatSpec(specCtx, raw);

    // a debug field without explicit conversion formats with repr, unless a format
    // specification is present, then it formats like str
    if (debugPrefix != null && conversion == Expr.FStringPart.Field.Conversion.NONE && specCtx == null) {
      conversion = Expr.FStringPart.Field.Conversion.REPR;
    }
    return new Expr.FStringPart.Field(expression, conversion, specCtx != null, formatSpec,
        debugPrefix, line(ctx), column(ctx));
  }

  private Expr.FStringPart.Field.Conversion conversion(Fstring_conversionContext ctx) {
    var name = identifier(one(ctx, NameContext.class));
    return switch (name) {
      case "s" -> Expr.FStringPart.Field.Conversion.STR;
      case "r" -> Expr.FStringPart.Field.Conversion.REPR;
      case "a" -> Expr.FStringPart.Field.Conversion.ASCII;
      default -> throw syntaxError("f-string: invalid conversion character: expected 's', 'r', or 'a'", ctx);
    };
  }

  /// A format specification: literal text interleaved with replacement fields.
  private List<Expr.FStringPart> formatSpec(Fstring_full_format_specContext ctx, boolean raw) {
    var parts = new ArrayList<Expr.FStringPart>();
    for (var spec : all(ctx, Fstring_format_specContext.class)) {
      switch (spec.getChild(0)) {
        case Fstring_replacement_fieldContext field -> parts.add(replacementField(field, raw));
        case TerminalNode terminal ->
            addText(parts, Literals.decodeMiddle(terminal.getText(), raw, line(spec), column(spec)));
        default -> throw new AssertionError(ctx.getText());
      }
    }
    return parts;
  }

  private static boolean isRaw(String fstringStart) {
    for (var i = 0; i < fstringStart.length(); i++) {
      var c = fstringStart.charAt(i);
      if (c == 'r' || c == 'R') {
        return true;
      }
      if (c == '\'' || c == '"') {
        return false;  // the quotes terminate the prefix
      }
    }
    return false;
  }

  private static boolean isSpace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f';
  }

  /// Appends a text part, merging it with the previous one; empty text is dropped.
  private static void addText(List<Expr.FStringPart> parts, String text) {
    if (text.isEmpty()) {
      return;
    }
    if (!parts.isEmpty() && parts.getLast() instanceof Expr.FStringPart.Text(String previousText)) {
      parts.set(parts.size() - 1, new Expr.FStringPart.Text(previousText + text));
      return;
    }
    parts.add(new Expr.FStringPart.Text(text));
  }

  private static boolean hasField(List<Expr.FStringPart> parts) {
    for (var part : parts) {
      if (part instanceof Expr.FStringPart.Field) {
        return true;
      }
    }
    return false;
  }

  private Expr group(GroupContext ctx) {
    return switch (ctx.getChild(1)) {
      case Yield_exprContext y -> throw unsupported("yield", y);
      case Named_expressionContext n -> namedExpression(n);
      default -> throw new AssertionError(ctx.getText());
    };
  }

  /** The elements of a tuple or list display, flattening the {@code star_named_expressions} child. */
  private List<Expr> starNamedExpressions(ParserRuleContext ctx) {
    var result = new ArrayList<Expr>();
    for (var child : ctx.children) {
      switch (child) {
        case Star_named_expressionContext e -> result.add(starNamedExpression(e));
        case Star_named_expressionsContext es -> result.addAll(starNamedExpressions(es));
        default -> { }
      }
    }
    return result;
  }

  private Expr dictDisplay(DictContext ctx) {
    var entries = new ArrayList<Expr.DictEntry>();
    var pairs = one(ctx, Double_starred_kvpairsContext.class);
    if (pairs != null) {
      for (var pair : all(pairs, Double_starred_kvpairContext.class)) {
        if (pair.getChild(0) instanceof TerminalNode) {  // '**' bitwise_or
          throw unsupported("dict unpacking", pair);
        }
        var kv = (KvpairContext) pair.getChild(0);
        var expressions = all(kv, ExpressionContext.class);
        entries.add(new Expr.DictEntry(expression(expressions.get(0)), expression(expressions.get(1)),
            line(kv), column(kv)));
      }
    }
    return new Expr.DictDisplay(entries, line(ctx), column(ctx));
  }
}