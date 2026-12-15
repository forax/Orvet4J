
package com.github.forax.orvet;

import com.github.forax.orvet.ast.ASTBuilder;
import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.engine.FunctionScopeContext;
import com.github.forax.orvet.rt.ModuleContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class Main {
  private Main() {
    throw new AssertionError();
  }

  private static boolean isHelp(String arg) {
    return arg.equals("--help") || arg.equals("-h");
  }

  private static void printUsage() {
    System.out.println("""
        Orvet4J - a lightweight Python subset running on the JVM

        Usage:
          orvet [options] <script.py>   Run a Python script
          options:
            --compile-the-world         Compile all function bodies without executing
            --eager-analyzer            Analyze the entire AST before execution
            --help, -h                  Display this help
            --jmh [jmh-options]         Run JMH benchmarks

        Examples:
          orvet hello.py
          orvet --eager-analyzer hello.py
          orvet --compile-the-world hello.py
          orvet --compile-the-world --eager-analyzer hello.py
          orvet --jmh
          orvet --jmh SumLoopBenchmark
          orvet --jmh SumLoopBenchmark -wi 3 -i 5 -f 2
        """);
  }

  private static void runScript(Path path, boolean compileTheWorld, boolean eagerAnalyzer) throws IOException {
    var source = Files.readString(path);
    var script = ASTBuilder.createScript(source);
    var scriptDirectory = path.toAbsolutePath().getParent();

    if (eagerAnalyzer) {
      Engine.analyze(script);
    }
    if (compileTheWorld) {
      var context = FunctionScopeContext.create();
      Engine.compileTheWorld(context, script);
      return;
    }
    var context = new ModuleContext();
    Engine.run(context, new Engine.Config(scriptDirectory, false), script);
  }

  private static void runScript(String[] args) throws IOException {
    var compileTheWorld = false;
    var eagerAnalyzer = false;
    Path script = null;

    for (var arg : args) {
      switch (arg) {
        case "--compile-the-world" -> compileTheWorld = true;
        case "--eager-analyzer" -> eagerAnalyzer = true;
        case "--help", "-h" -> {
          printUsage();
          return;
        }
        default -> {
          if (arg.startsWith("-")) {
            throw new IllegalArgumentException("unknown option: " + arg);
          }
          if (script != null) {
            throw new IllegalArgumentException("only one script is allowed");
          }
          script = Path.of(arg);
        }
      }
    }

    if (script == null) {
      throw new IllegalArgumentException("missing script");
    }
    runScript(script, compileTheWorld, eagerAnalyzer);
  }

  private static void runJMH(String[] args) throws IOException {
    org.openjdk.jmh.Main.main(args);
  }

  static void main(String[] args) {
    if (args.length == 0 || isHelp(args[0])) {
      printUsage();
      return;
    }

    try {
      switch (args[0]) {
        case "--jmh" -> runJMH(Arrays.copyOfRange(args, 1, args.length));
        default -> runScript(args);
      }
    } catch (IOException | RuntimeException e) {
      System.err.println("orvet: " + e.getMessage());
      System.exit(1);
    }
  }
}
