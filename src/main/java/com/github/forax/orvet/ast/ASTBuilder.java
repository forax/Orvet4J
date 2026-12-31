package com.github.forax.orvet.ast;

import com.github.forax.orvet.ast.Stmt.FunctionDef.Param;
import com.github.forax.orvet.ast.Stmt.FunctionDef.SpeculativeType;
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
import com.github.forax.orvet.grammar.antlr.PythonParser.Import_from_as_nameContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Import_from_as_namesContext;
import com.github.forax.orvet.grammar.antlr.PythonParser.Import_from_targetsContext;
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
import com.github.forax.orvet.grammar.antlr.PythonParser.Param_star_annotationContext;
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
import com.github.forax.orvet.grammar.antlr.PythonParser.With_itemContext;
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
import java.util.function.Supplier;

/// Builds the AST from the ANTLR parse tree.
public final class ASTBuilder {
  private final CharStream input;
  private boolean inFunction;
  private int loopDepth;

  private boolean namedAssignmentSeen;
  private boolean globalDeclarationSeen;
  private boolean lambdaSeen;
  private boolean comprehensionSeen;  // ouside any function body
  private boolean genexpSeen;
  private boolean yieldSeen;
  private int firstYieldLine = -1;  // never reset, the position of the first yield parsed
  private int firstYieldColumn = -1;
  private int genexpBodyDepth;

  /// The state of a comprehension being built.
  private static final class ComprehensionFrame {
    final HashMap<String, NameContext> iterationTargets;
    final HashSet<String> activeIterationNames;
    final String scopeName;  // for error report
    boolean yieldForbidden;

    ComprehensionFrame(HashMap<String, NameContext> iterationTargets, HashSet<String> activeIterationNames,
                       String scopeName) {
      this.iterationTargets = iterationTargets;
      this.activeIterationNames = activeIterationNames;
      this.scopeName = scopeName;
      super();
    }
  }

  /// A marker when the lambda is inside a comprehensio
  private static final ComprehensionFrame LAMBDA_BOUNDARY =
      new ComprehensionFrame(new HashMap<>(), new HashSet<>(), "");

  /// The frames of the comprehensions currently being built, innermost first.
  private final ArrayDeque<ComprehensionFrame> comprehensionFrames = new ArrayDeque<>();

  /// Greater than 0 while a comprehension iterable is parsed.
  private int comprehensionIterableDepth;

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
    // the script-level yield flag can not reuse yieldSeen: functionBody restores it to
    // the value saved before a function body was parsed; the position of the first yield,
    // written once and never reset, tracks a yield seen anywhere in the script
    return new Script(body, builder.namedAssignmentSeen, builder.lambdaSeen,
        builder.comprehensionSeen, builder.genexpSeen,
        builder.firstYieldLine != -1, builder.firstYieldLine, builder.firstYieldColumn);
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
      case AssignmentContext c -> {
        var stmt = assignment(c);
        if (stmt.isPresent()) {
          out.add(stmt.get());
        }
      }
      case Type_aliasContext c -> throw unsupported("type alias", c);
      case Star_expressionsContext c -> out.add(new Stmt.ExprStmt(starExpressions(c), line(c), column(c)));
      case Return_stmtContext c -> out.add(returnStmt(c));
      case Import_stmtContext c -> out.add(importStmt(c));
      case Raise_stmtContext c -> out.add(raiseStmt(c));
      case Pass_stmtContext _ -> { }
      case Del_stmtContext c -> out.add(delStmt(c));
      case Yield_stmtContext c -> out.add(yieldStmt(c));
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

  private Stmt yieldStmt(Yield_stmtContext ctx) {
    return new Stmt.Yield(yieldExpr(one(ctx, Yield_exprContext.class)).value(), line(ctx), column(ctx));
  }

  private Expr.Yield yieldExpr(Yield_exprContext ctx) {
    if (!inFunction) {
      throw syntaxError("'yield' outside function", ctx);
    }
    var restrictedScopeName = restrictedScopeName();
    if (restrictedScopeName != null) {
      throw syntaxError("'yield' inside " + restrictedScopeName, ctx);
    }
    if (has(ctx, "from")) {
      throw unsupported("yield from", terminal(ctx, "from"));
    }
    var expressions = one(ctx, Star_expressionsContext.class);
    var value = expressions == null
        ? new Expr.NoneLiteral(line(ctx), column(ctx))
        : starExpressions(expressions);
    if (firstYieldLine == -1) {
      firstYieldLine = line(ctx);
      firstYieldColumn = column(ctx);
    }
    yieldSeen = true;
    return new Expr.Yield(value, line(ctx), column(ctx));
  }

  private Stmt importStmt(Import_stmtContext ctx) {
    var importName = one(ctx, Import_nameContext.class);
    if (importName == null) {
      return importFromStmt(one(ctx, Import_fromContext.class));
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

  private Stmt importFromStmt(Import_fromContext ctx) {
    for (var child : ctx.children) {
      if (child instanceof TerminalNode terminal && terminal.getText().startsWith(".")) {
        throw unsupported("relative import", terminal);
      }
    }
    var targets = one(ctx, Import_from_targetsContext.class);
    var asNames = one(targets, Import_from_as_namesContext.class);
    if (asNames == null) {  // the '*' alternative
      throw unsupported("wildcard import", targets);
    }
    var items = new ArrayList<Stmt.ImportFromItem>();
    for (var asName : all(asNames, Import_from_as_nameContext.class)) {
      var names = all(asName, NameContext.class);
      var name = identifier(names.get(0));
      var alias = names.size() == 2 ? identifier(names.get(1)) : null;
      items.add(new Stmt.ImportFromItem(name, alias, line(asName), column(asName)));
    }
    return new Stmt.ImportFrom(dottedName(one(ctx, Dotted_nameContext.class)), items, line(ctx), column(ctx));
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

  /// An annotation without a value (`x: int`) is Optional.empty()
  private Optional<Stmt> assignment(AssignmentContext ctx) {
    var augassign = one(ctx, AugassignContext.class);
    if (augassign != null) {
      var target = singleTarget(one(ctx, Single_targetContext.class));
      var op = augmentedOperator(augassign);
      var value = annotatedRhs(one(ctx, Annotated_rhsContext.class));
      return Optional.of(new Stmt.AugAssign(target, op, value, line(ctx), column(ctx)));
    }
    if (has(ctx, ":")) {
      // only the optional assignment survives
      var rhs = one(ctx, Annotated_rhsContext.class);
      if (rhs == null) {
        return Optional.empty();
      }
      var target = annotatedTarget(ctx);
      var value = annotatedRhs(rhs);
      return Optional.of(new Stmt.Assign(List.of(target), value, line(ctx), column(ctx)));
    }
    var targetContexts = all(ctx, Star_targetsContext.class);
    var targets = new ArrayList<Target>(targetContexts.size());
    for (var targetContext : targetContexts) {
      targets.add(starTargets(targetContext));
    }
    var value = annotatedRhs(one(ctx, Annotated_rhsContext.class));
    return Optional.of(new Stmt.Assign(targets, value, line(ctx), column(ctx)));
  }

  /// The target of an annotated assignment.
  private Target annotatedTarget(AssignmentContext ctx) {
    var name = one(ctx, NameContext.class);
    if (name != null) {
      return new Target.NameTarget(identifier(name), line(name), column(name));
    }
    var single = one(ctx, Single_targetContext.class);
    if (single != null) {
      return singleTarget(single);  // '(' single_target ')'
    }
    var subscriptAttribute = one(ctx, Single_subscript_attribute_targetContext.class);
    if (subscriptAttribute != null) {
      return subscriptTarget(subscriptAttribute, "attribute store");
    }
    throw new AssertionError(ctx.getText());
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
      case Yield_exprContext y -> yieldExpr(y);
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
      return new Target.NameTarget(identifier(n), line(n), column(n));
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

  /// `true` if `name` is the source name of an iteration variable of a comprehension being built.
  private boolean isIterationVariable(String name) {
    for (var frame : comprehensionFrames) {
      if (frame == LAMBDA_BOUNDARY) {
        break;
      }
      if (frame.activeIterationNames.contains(name)) {
        return true;
      }
    }
    return false;
  }

  /// The name of the innermost restricted scope (a comprehension, or the body of a generator
  /// expression) being built if `yield` is parsed inside it, null otherwise.
  ///
  /// A comprehension forbids `yield` everywhere but in the iterable of its first `for` clause;
  /// the body of a generator expression forbids it everywhere; a lambda body has its own
  /// function scope and does not inherit that restriction.
  private String restrictedScopeName() {
    for (var frame : comprehensionFrames) {
      if (frame == LAMBDA_BOUNDARY) {
        break;
      }
      if (frame.yieldForbidden) {
        return frame.scopeName;
      }
    }
    return null;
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

  /// Builds a source-level comprehension node.
  private Expr comprehension(Expr.Comprehension.Kind kind, ParserRuleContext ctx, ParseTree element) {
    // a comprehension evaluated by the module body needs the comprehension scope
    if (!inFunction) {
      comprehensionSeen = true;
    }
    var clauses = all(one(ctx, For_if_clausesContext.class), For_if_clauseContext.class);
    // Collect every target up front to find if there is a walrus
    var iterationTargets = new HashMap<String, NameContext>();
    for (var clause : clauses) {
      var targets = new ArrayList<NameContext>();
      collectTargetNames(one(clause, Star_targetsContext.class), targets);
      for (var target : targets) {
        iterationTargets.putIfAbsent(identifier(target), target);
      }
    }

    var frame = new ComprehensionFrame(iterationTargets, new HashSet<>(), "comprehension");
    comprehensionFrames.push(frame);
    try {
      var resultClauses = new ArrayList<Expr.ComprehensionClause>(clauses.size());
      for (var clauseIndex = 0; clauseIndex < clauses.size(); clauseIndex++) {
        var clause = clauses.get(clauseIndex);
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
        if (clauseIndex == 0) {
          // only the iterable of the outermost `for` clause is evaluated in the enclosing scope,
          // every later iterable, filter and the element are parsed with `yield` forbidden
          frame.yieldForbidden = true;
        }
        var targetNames = new ArrayList<NameContext>();
        collectTargetNames(one(clause, Star_targetsContext.class), targetNames);
        for (var targetName : targetNames) {
          frame.activeIterationNames.add(identifier(targetName));
        }
        var filters = new ArrayList<Expr>();
        var target = starTargets(one(clause, Star_targetsContext.class));
        for (var i = 1; i < disjunctions.size(); i++) {
          var filter = disjunctions.get(i);
          filters.add(disjunction(filter));
        }
        resultClauses.add(new Expr.ComprehensionClause(
            target, iterable, filters, line(clause), column(clause)));
      }

      Expr key;
      Expr value;
      if (kind == Expr.Comprehension.Kind.DICT) {
        var expressions = all((KvpairContext) element, ExpressionContext.class);
        key = expression(expressions.get(0));  // the key is evaluated before the value
        value = expression(expressions.get(1));
      } else {
        key = null;
        value = namedExpression((Named_expressionContext) element);
      }

      return new Expr.Comprehension(kind, resultClauses, Optional.ofNullable(key),
          value, line(ctx), column(ctx));
    } finally {
      comprehensionFrames.pop();
    }
  }

  /// The internal name of the iterator parameter of the synthetic function of a generator
  /// expression; no user identifier starts with a '.', so it can not collide with a parameter.
  private static final String GENEXP_ITERATOR_PARAMETER = ".0";
  /// The name of every synthetic generator function of a generator expression, like `$lambda`.
  private static final String GENEXP_FUNCTION_NAME = "$genexpr";

  /// One clause of a generator expression, parsed in source order and folded from the inside
  /// out once the element is parsed (the element is textually first but needs every mapping
  /// of every clause, so it is parsed last).
  private record GenexpClause(Target target, Expr iterable, List<Expr> filters) {}

  /// A generator expression `(element for target in iterable if filter ...)`, lowered to a
  /// synthetic generator function called immediately with the iterator of its outermost
  /// iterable: `gen = (x * x for x in range(10))` is compiled as
  /// `gen = $genexpr(iterator(range(10)))` with `def $genexpr(.0): for x in .0: yield x * x`.`
  private Expr generatorExpr(GenexpContext ctx) {
    var clauses = all(one(ctx, For_if_clausesContext.class), For_if_clauseContext.class);
    // Collect every target up front to find if there is a walrus
    var iterationTargets = new HashMap<String, NameContext>();
    for (var clause : clauses) {
      var targets = new ArrayList<NameContext>();
      collectTargetNames(one(clause, Star_targetsContext.class), targets);
      for (var target : targets) {
        iterationTargets.putIfAbsent(identifier(target), target);
      }
    }

    var frame = new ComprehensionFrame(iterationTargets, new HashSet<>(), "generator expression");
    comprehensionFrames.push(frame);
    Expr firstIterable;
    Stmt.FunctionDef syntheticFunction;
    try {
      var firstClause = clauses.getFirst();
      if (has(firstClause, "async")) {
        throw unsupported("async comprehension", firstClause);
      }
      comprehensionIterableDepth++;  // PEP 572: no walrus inside a comprehension iterable
      try {
        firstIterable = disjunction(all(firstClause, DisjunctionContext.class).getFirst());
      } finally {
        comprehensionIterableDepth--;
      }
      // every following iterable, filter and the element belong to the synthetic function,
      // whose body contains an implicit yield
      frame.yieldForbidden = true;

      var functionBody = functionBody(() -> {
        var parsedClauses = new ArrayList<GenexpClause>(clauses.size());
        Expr element;
        genexpBodyDepth++;  // the walrus can not write a variable of the containing scope
        try {
          for (var clauseIndex = 0; clauseIndex < clauses.size(); clauseIndex++) {
            var clause = clauses.get(clauseIndex);
            if (has(clause, "async")) {
              throw unsupported("async comprehension", clause);
            }
            var target = starTargets(one(clause, Star_targetsContext.class));
            Expr iterable;
            if (clauseIndex == 0) {
              iterable = new Expr.Name(GENEXP_ITERATOR_PARAMETER, line(clause), column(clause));
            } else {
              iterable = disjunction(all(clause, DisjunctionContext.class).getFirst());
            }
            var filters = new ArrayList<Expr>();
            var disjunctions = all(clause, DisjunctionContext.class);
            for (var i = 1; i < disjunctions.size(); i++) {
              filters.add(disjunction(disjunctions.get(i)));
            }
            parsedClauses.add(new GenexpClause(target, iterable, filters));
          }
          element = switch (ctx.getChild(1)) {
            // rejected by assignmentExpression: the target can not be captured by value
            case Assignment_expressionContext walrus -> assignmentExpression(walrus);
            case ExpressionContext elementCtx -> expression(elementCtx);
            default -> throw new AssertionError(ctx.getText());
          };
        } finally {
          genexpBodyDepth--;
        }
        return genExpBody(parsedClauses, element, clauses);
      });
      syntheticFunction = new Stmt.FunctionDef(GENEXP_FUNCTION_NAME,
          List.of(new Param(GENEXP_ITERATOR_PARAMETER, Optional.empty(), SpeculativeType.OTHER_OR_NONE,
              line(ctx), column(ctx))),
          0, 0, Optional.empty(), Optional.empty(),
          functionBody.hasNamedAssignment, functionBody.hasLambda, functionBody.hasGenexp,
          functionBody.hasGlobalDeclaration,
          true,  // the body contains an implicit yield
          functionBody.block, line(ctx), column(ctx));
    } finally {
      comprehensionFrames.pop();
    }
    genexpSeen = true;
    // the lowered body contains an implicit yield
    if (firstYieldLine == -1) {
      firstYieldLine = line(ctx);
      firstYieldColumn = column(ctx);
    }
    return new Expr.GeneratorExpr(syntheticFunction, firstIterable, line(ctx), column(ctx));
  }

  /// Folds the parsed clauses and the element of a generator expression into the body of its
  /// synthetic function: one [Stmt.For] per clause, the filters of a clause as nested [Stmt.If]
  /// guarding the body of its loop, and the innermost block yielding the element.
  private Block genExpBody(List<GenexpClause> parsedClauses, Expr element, List<For_if_clauseContext> clauses) {
    var elementLine = element.line();
    var elementColumn = element.column();
    var block = new Block(
        List.of(new Stmt.Yield(element, elementLine, elementColumn)),
        elementLine, elementColumn);
    for (var clauseIndex = parsedClauses.size() - 1; clauseIndex >= 0; clauseIndex--) {
      var clause = parsedClauses.get(clauseIndex);
      var clauseFilters = clause.filters;
      var loopBody = block;
      for (var i = clauseFilters.size() - 1; i >= 0; i--) {
        var filter = clauseFilters.get(i);
        var filterLine = filter.line();
        var filterColumn = filter.column();
        loopBody = new Block(
            List.of(new Stmt.If(filter, loopBody, new Block(List.of(), filterLine, filterColumn),
                filterLine, filterColumn)),
            filterLine, filterColumn);
      }
      var clauseCtx = clauses.get(clauseIndex);
      block = new Block(
          List.of(new Stmt.For(clause.target, clause.iterable, loopBody,
              emptyBlock(clauseCtx), line(clauseCtx), column(clauseCtx))),
          line(clauseCtx), column(clauseCtx));
    }
    return block;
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
      case With_stmtContext c -> out.add(withStmt(c));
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
    // a return annotation is accepted but not retained: it does not participate in speculation
    var name = identifier(one(raw, NameContext.class));

    var parameterList = parameters(one(raw, ParamsContext.class));
    var body = functionBody(() -> block(one(raw, BlockContext.class)));
    return new Stmt.FunctionDef(name, parameterList.parameters, parameterList.positionalOnlyCount,
        parameterList.keywordOnlyCount,
        Optional.ofNullable(parameterList.rest), Optional.ofNullable(parameterList.keywordRest),
        body.hasNamedAssignment, body.hasLambda, body.hasGenexp, body.hasGlobalDeclaration, body.hasYield,
        body.block, line(ctx), column(ctx));
  }

  private Expr.Lambda lambda(LambdefContext ctx) {
    var parameterList = parameters(one(ctx, Lambda_paramsContext.class));
    comprehensionFrames.push(LAMBDA_BOUNDARY);
    FunctionBody body;
    var savedGenexpBodyDepth = genexpBodyDepth;
    genexpBodyDepth = 0;  // a lambda body has its own scope, a walrus inside it binds to the lambda
    try {
      body = functionBody(() -> {
        var bodyExpression = expression(one(ctx, ExpressionContext.class));
        return new Block(
            List.of(new Stmt.Return(bodyExpression, bodyExpression.line(), bodyExpression.column())),
            line(ctx), column(ctx));
      });
    } finally {
      genexpBodyDepth = savedGenexpBodyDepth;
      comprehensionFrames.pop();
    }
    lambdaSeen = true;
    var functionDef = new Stmt.FunctionDef("$lambda", parameterList.parameters, parameterList.positionalOnlyCount,
        parameterList.keywordOnlyCount,
        Optional.ofNullable(parameterList.rest), Optional.ofNullable(parameterList.keywordRest),
        body.hasNamedAssignment, body.hasLambda, body.hasGenexp, body.hasGlobalDeclaration, body.hasYield,
        body.block(), line(ctx), column(ctx));
    return new Expr.Lambda(functionDef, line(ctx), column(ctx));
  }

  /// The parameters in declaration order, the number of positional-only and keyword-only parameters and
  /// the `*rest`/`**kwargs`.
  private record ParameterList(
      List<Param> parameters,
      int positionalOnlyCount,
      int keywordOnlyCount,
      Param rest,
      Param keywordRest
  ) {}

  /// Parses the parameter list of a def/lambda.
  private ParameterList parameters(ParseTree params) {
    var parameters = new ArrayList<Param>();
    var positionalOnlyCount = 0;
    var keywordOnlyCount = 0;
    var rest = (Param) null;
    var keywordRest = (Param) null;
    var children = switch (params) {
      case null -> List.<ParseTree>of();
      case ParamsContext c -> one(c, ParametersContext.class).children;
      case Lambda_paramsContext c -> one(c, Lambda_parametersContext.class).children;
      default -> throw new AssertionError(params.getText());
    };
    var variadicParams = (VariadicParams) null;
    for (var child : children) {
      switch (child) {
        // the parameter rules of a `def`
        case Slash_no_defaultContext c -> {
          parameters.addAll(slashParams(c));
          positionalOnlyCount = parameters.size();
        }
        case Slash_with_defaultContext c -> {
          parameters.addAll(slashParams(c));
          positionalOnlyCount = parameters.size();
        }
        case Param_no_defaultContext c -> parameters.add(param(one(c, ParamContext.class), null));
        case Param_with_defaultContext c -> parameters.add(param(one(c, ParamContext.class), parameterDefault(c)));
        case Star_etcContext c -> variadicParams = starEtc(c);

        // the same rules for a `lambda`, without annotations
        case Lambda_slash_no_defaultContext c -> {
          parameters.addAll(slashParams(c));
          positionalOnlyCount = parameters.size();
        }
        case Lambda_slash_with_defaultContext c -> {
          parameters.addAll(slashParams(c));
          positionalOnlyCount = parameters.size();
        }
        case Lambda_param_no_defaultContext c -> parameters.add(param(one(c, Lambda_paramContext.class), null));
        case Lambda_param_with_defaultContext c -> parameters.add(param(one(c, Lambda_paramContext.class), parameterDefault(c)));
        case Lambda_star_etcContext c -> variadicParams = starEtc(c);
        default -> throw new AssertionError(child.getText());
      }
    }
    if (variadicParams != null) {
      rest = withoutSpeculation(variadicParams.rest);
      keywordRest = withoutSpeculation(variadicParams.keywordRest);
      // every parameter declared after a bare '*' or after '*rest' is keyword-only
      parameters.addAll(variadicParams.keywordOnly);
      keywordOnlyCount = variadicParams.keywordOnly.size();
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
    return new ParameterList(parameters, positionalOnlyCount, keywordOnlyCount, rest, keywordRest);
  }

  /// The body of a function definition/lambda.
  private record FunctionBody(
      Block block,
      boolean hasNamedAssignment,
      boolean hasLambda,
      boolean hasGenexp,
      boolean hasGlobalDeclaration,
      boolean hasYield
  ) {}

  /// Parses the body of a function definition/lambda.
  private FunctionBody functionBody(Supplier<Block> body) {
    var savedInFunction = inFunction;
    var savedLoopDepth = loopDepth;
    var savedNamedAssignment = namedAssignmentSeen;
    var savedGlobalDeclaration = globalDeclarationSeen;
    var savedLambdaSeen = lambdaSeen;
    var savedGenexpSeen = genexpSeen;
    var savedYieldSeen = yieldSeen;
    inFunction = true;
    loopDepth = 0;  // a function body resets the loop context
    namedAssignmentSeen = false;  // and the walrus seen
    globalDeclarationSeen = false;  // and the global declaration seen
    lambdaSeen = false;  // and the lambda seen
    genexpSeen = false;  // and the generator expression seen
    yieldSeen = false;  // and the yield seen
    var block = body.get();
    var functionBody = new FunctionBody(block, namedAssignmentSeen, lambdaSeen, genexpSeen,
        globalDeclarationSeen, yieldSeen);
    inFunction = savedInFunction;
    loopDepth = savedLoopDepth;
    namedAssignmentSeen = savedNamedAssignment;
    globalDeclarationSeen = savedGlobalDeclaration;
    lambdaSeen = savedLambdaSeen;
    genexpSeen = savedGenexpSeen;
    yieldSeen = savedYieldSeen;
    return functionBody;
  }

  private Param param(ParserRuleContext ctx, Expr defaultExpr) {
    var annotation = one(ctx, AnnotationContext.class);
    var name = one(ctx, NameContext.class);
    return new Param(identifier(name), Optional.ofNullable(defaultExpr),
        speculativeType(annotation), line(name), column(name));
  }

  /// Only recognized `int` and `flot` (for speculation at runtime)
  private static SpeculativeType speculativeType(AnnotationContext annotation) {
    if (annotation == null) {
      return SpeculativeType.OTHER_OR_NONE;
    }
    return switch (one(annotation, ExpressionContext.class).getText()) {
      case "int" -> SpeculativeType.INT;
      case "float" -> SpeculativeType.FLOAT;
      default -> SpeculativeType.OTHER_OR_NONE;
    };
  }

  /// The default value expression of a parameter,
  /// or null if the parameter has no default value.
  private Expr parameterDefault(ParserRuleContext ctx) {
    var defaultAssignment = one(ctx, PythonParser.Default_assignmentContext.class);
    return defaultAssignment == null ?
        null :
        expression(one(defaultAssignment, ExpressionContext.class));
  }

  /// A rest or keyword-rest parameter never carries a speculative annotation: an annotation
  /// on `*args`/`**kwargs` is not an annotation on individual scalar arguments.
  private static Param withoutSpeculation(Param parameter) {
    return parameter == null || parameter.speculativeType() == SpeculativeType.OTHER_OR_NONE ?
        parameter :
        new Param(parameter.name(), parameter.defaultExpr(), SpeculativeType.OTHER_OR_NONE,
            parameter.line(), parameter.column());
  }

  /// The parameters declared before a {@code '/'} marker, in a slash context.
  private List<Param> slashParams(ParserRuleContext ctx) {
    var parameters = new ArrayList<Param>();
    for (var child : ctx.children) {
      switch (child) {
        case Param_no_defaultContext c -> parameters.add(param(one(c, ParamContext.class), null));
        case Param_with_defaultContext c -> parameters.add(param(one(c, ParamContext.class), parameterDefault(c)));
        case Lambda_param_no_defaultContext c -> parameters.add(param(one(c, Lambda_paramContext.class), null));
        case Lambda_param_with_defaultContext c -> parameters.add(param(one(c, Lambda_paramContext.class), parameterDefault(c)));
        case TerminalNode terminal -> {
          if (!terminal.getText().equals("/") && !terminal.getText().equals(",")) {
            throw new AssertionError(terminal.getText());
          }
        }
        default -> throw new AssertionError(child.getText());
      }
    }
    return parameters;
  }

  private VariadicParams starEtc(ParserRuleContext ctx) {
    // a tail with only a `**kwargs` parameter
    switch (ctx.getChild(0)) {
      case KwdsContext kwds -> {
        return new VariadicParams(null, keywordStarParam(kwds), List.of());
      }
      case Lambda_kwdsContext kwds -> {
        return new VariadicParams(null, keywordStarParam(kwds), List.of());
      }
      default -> {}
    }
    // a bare '*' marker (second child is the ',' terminal) declares no rest parameter
    var rest = switch (ctx.getChild(1)) {
      // an annotation on a rest parameter is accepted but never becomes a scalar speculation
      case Param_no_default_star_annotationContext c -> param(one(c, Param_star_annotationContext.class), null);
      case Param_no_defaultContext c -> param(one(c, ParamContext.class), null);
      case Lambda_param_no_defaultContext c -> param(one(c, Lambda_paramContext.class), null);
      default -> null;
    };
    // every parameter after the '*' or the rest parameter is keyword-only
    var keywordOnly = new ArrayList<Param>();
    var keywordRest = (Param) null;
    for (var i = 2; i < ctx.getChildCount(); i++) {
      switch (ctx.getChild(i)) {
        case Param_maybe_defaultContext c -> keywordOnly.add(param(one(c, ParamContext.class), parameterDefault(c)));
        case KwdsContext kwds -> keywordRest = keywordStarParam(kwds);
        case Lambda_param_maybe_defaultContext c -> keywordOnly.add(param(one(c, Lambda_paramContext.class), parameterDefault(c)));
        case Lambda_kwdsContext kwds -> keywordRest = keywordStarParam(kwds);
        default -> throw new AssertionError(ctx.getChild(i).getText());
      }
    }
    return new VariadicParams(rest, keywordRest, keywordOnly);
  }

  /// The `**kwargs` parameter, of a `def` or of a lambda.
  private Param keywordStarParam(ParserRuleContext ctx) {
    return switch (ctx) {
      case KwdsContext c -> param(one(one(c, Param_no_defaultContext.class), ParamContext.class), null);
      case Lambda_kwdsContext c -> param(one(one(c, Lambda_param_no_defaultContext.class), Lambda_paramContext.class), null);
      default -> throw new AssertionError(ctx.getText());
    };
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

  private Stmt withStmt(With_stmtContext ctx) {
    if (has(ctx, "async")) {
      throw unsupported("async with", ctx);
    }
    var items = new ArrayList<Stmt.WithItem>();
    for (var itemCtx : all(ctx, With_itemContext.class)) {
      var contextExpr = expression(one(itemCtx, ExpressionContext.class));
      var targetCtx = one(itemCtx, Star_targetContext.class);
      var target = targetCtx == null ?
          Optional.<Target>empty() :
          Optional.of(starTarget(targetCtx));
      items.add(new Stmt.WithItem(contextExpr, target, line(itemCtx), column(itemCtx)));
    }
    var body = block(one(ctx, BlockContext.class));
    return new Stmt.With(List.copyOf(items), body, line(ctx), column(ctx));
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
    if (genexpBodyDepth > 0) {
      throw unsupported("assignment expression in a generator expression", ctx);
    }
    var frame = comprehensionFrames.peek();
    if (frame != null && frame != LAMBDA_BOUNDARY) {  // inside a comprehension, not inside a lambda body
      if (isIterationVariable(id)) {
        throw new SyntaxErrorException(
            "assignment expression cannot rebind comprehension iteration variable '" + id + "'",
            line(name), column(name));
      }
      var target = frame.iterationTargets.get(id);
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
      // an unparenthesized generator expression is accepted only as the sole argument of a call
      return new Expr.Call(expr(base), new Expr.CallArguments(List.of(generatorExpr(genexp)), List.of()),
          line(ctx), column(ctx));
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
      case NameContext n -> new Expr.Name(identifier(n), line(ctx), column(ctx));
      case StringsContext s -> strings(s);
      case TupleContext t -> new Expr.TupleDisplay(starNamedExpressions(t), line(t), column(t));
      case GroupContext g -> group(g);
      case GenexpContext g -> generatorExpr(g);
      case ListContext l -> new Expr.ListDisplay(starNamedExpressions(l), line(l), column(l));
      case ListcompContext c -> comprehension(Expr.Comprehension.Kind.LIST, c, one(c, Named_expressionContext.class));
      case DictContext d -> dictDisplay(d);
      case SetContext s -> new Expr.SetDisplay(starNamedExpressions(s), line(s), column(s));
      case DictcompContext c -> comprehension(Expr.Comprehension.Kind.DICT, c, one(c, KvpairContext.class));
      case SetcompContext c -> comprehension(Expr.Comprehension.Kind.SET, c, one(c, Named_expressionContext.class));
      case TerminalNode t -> switch (t.getText()) {
        case "True" -> new Expr.Literal(Boolean.TRUE, line(t), column(t));
        case "False" -> new Expr.Literal(Boolean.FALSE, line(t), column(t));
        case "None" -> new Expr.NoneLiteral(line(t), column(t));
        case "..." -> new Expr.EllipsisLiteral(line(t), column(t));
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
      case Yield_exprContext y -> yieldExpr(y);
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