package conformance;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.ast.Script;
import com.github.forax.orvet.ast.SyntaxErrorException;
import com.github.forax.orvet.ast.UnsupportedSyntaxException;
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.engine.ScopeAnalyzer;
import com.github.forax.orvet.engine.SemanticErrorException;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOError;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// failsafe maven plugin is not yet activate on this repository
/// You have to run this conformance test by hand (this is the early days, do not expect a miracle)
public final class ConformanceTestIT {

  private static final Path CONFORMANCE_DIR = Path.of("target/test-classes/");
  private static final List<String> CONFORMANCE_FOLDERS =
      List.of("micropython/basics", "micropython/float", "beginner");
  /// Tests that are known to fail, keyed by their path relative to the conformance
  /// directory (the same name may exist in several folders, e.g. `lexer.py`).
  private static final Set<String> WELL_KNOWN_FAILURES = Set.of(
      "micropython/basics/dict_update.py", "micropython/basics/dict_specialmeth.py",
      "micropython/float/float_format_ints_doubleprec.py",
      "micropython/basics/exception1.py", "micropython/basics/generator_throw_multi_arg.py",
      "micropython/basics/errno1.py", "micropython/basics/int_bytes_intbig.py",
      "micropython/float/math_fun_int.py", "micropython/basics/exceptpoly2.py",
      "micropython/basics/dict_union.py", "micropython/basics/lexer.py",
      "micropython/basics/builtin_sorted.py", "micropython/basics/array_construct2.py"
  );

  private static Path toGolden(Path pyFile) {
    var goldenFileName = pyFile.getFileName().toString().replace(".py", ".golden");
    return pyFile.resolveSibling(goldenFileName);
  }

  public record TestPair(Path pyFile, String source, String goldenSource, Script script) {
    @Override
    public String toString() {
      return CONFORMANCE_DIR.relativize(pyFile).toString();
    }
  }

  private static TestPair createTestPair(Path pyFile) {
    try {
      var source = Files.readString(pyFile);
      var script = ASTBuilder.createScript(source);
      ScopeAnalyzer.analyzeAll(script);

      var goldenFile = toGolden(pyFile);
      var goldenSource = Files.readString(goldenFile);
      return new TestPair(pyFile, source, goldenSource, script);
    } catch (IOException e) {
      // no .golden: the reference interpreter itself does not run the test,
      // so there is no reference output to compare with
      return null;
    } catch(SyntaxErrorException | UnsupportedSyntaxException | SemanticErrorException e) {
      return null;
    }
  }

  /** Provides each .py file that has a matching .golden file. */
  static Stream<TestPair> pyFiles() {
    return CONFORMANCE_FOLDERS.stream()
        .flatMap(f -> {
          var dir = CONFORMANCE_DIR.resolve(f);
          return Files.exists(dir) ? Stream.of(dir) : Stream.empty();
        })
        .flatMap(dir-> {
          try {
            return Files.list(dir);
          } catch (IOException e) {
            throw new IOError(e);
          }
        })
        .filter(p -> p.toString().endsWith(".py"))
        .flatMap(p -> Stream.ofNullable(createTestPair(p)))
        .sorted(Comparator.comparing(TestPair::pyFile));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("pyFiles")
  public void compareWithGolden(TestPair testPair) throws IOException {
    var pyFile = testPair.pyFile;
    var source = testPair.source;
    var goldenSource = testPair.goldenSource;

    String actual;
    var originalOut = System.out;
    try (var out = new ByteArrayOutputStream();
         var capture = new PrintStream(out)) {
      System.setOut(capture);
      //System.setErr(capture);

      var script = ASTBuilder.createScript(source);

      // Execute the source
      try {
        var context = new ModuleContext();
        Engine.run(context, script);
      } catch (UnsupportedSyntaxException | UnimplementedFeatureError e) {
        Assumptions.assumeTrue(false, e.getMessage());
        return;
      } catch (Throwable e) {
        var filename = CONFORMANCE_DIR.relativize(pyFile).toString();
        if (WELL_KNOWN_FAILURES.contains(filename)) {
          Assumptions.assumeTrue(false, "WELL KNOWN FAILURE:\n" + e.getMessage());
          return;
        }
        e.addSuppressed(new AssertionError("while executing " + filename));
        throw e;
      }

      // Capture the result
      actual = out.toString();
    } finally {
      System.setOut(originalOut);
      //System.setErr(originalErr);
    }

    // 4. Compare
    try {
      assertEquals(goldenSource, actual,
          "Output mismatch for " + pyFile.getFileName());
    } catch (Throwable e) {
      var filename = CONFORMANCE_DIR.relativize(pyFile).toString();
      if (WELL_KNOWN_FAILURES.contains(filename)) {
        Assumptions.assumeTrue(false, "WELL KNOWN FAILURE:\n" + e.getMessage());
        return;
      }
      throw e;
    }

    var filename = CONFORMANCE_DIR.relativize(pyFile).toString();
    if (WELL_KNOWN_FAILURES.contains(filename)) {
      throw new AssertionError(filename + " is not failing anymore !");
    }
  }
}