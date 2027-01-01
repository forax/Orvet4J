package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;

import java.io.IOException;

// On my MacBook Air
//time $JAVA_HOME/bin/java --enable-preview -cp target/orvet4j-0.1.jar com.github.forax.orvet.perf.SpectralNormMain
//
//real    0m7.996s
//user    0m8.627s
//sys     0m0.191s
//
//time $JAVA_HOME/bin/java -cp target/orvet4j-0.1.jar com.github.forax.orvet.perf.SpectralNormMain
//
//real    0m9.125s
//user    0m9.629s
//sys     0m0.234s
//
//time python3 src/main/resources/com/github/forax/orvet/perf/spectralnorm.py
//
//real    1m53.223s
//user    1m52.836s
//sys     0m0.273s
public final class SpectralNormMain {

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, new Engine.Config(null, true), source);
    return context;
  }

  static void main() {
    String source;
    try(var input = SpectralNormMain.class.getResourceAsStream("spectralnorm.py")) {
      if (input == null) {
        throw new AssertionError("spectralnorm.py not found");
      }
      source = new String(input.readAllBytes());
    } catch (IOException e) {
      throw new AssertionError(e);
    }
    var main = (PyFunction) run(source).getGlobal("main");
    main.call();
  }
}