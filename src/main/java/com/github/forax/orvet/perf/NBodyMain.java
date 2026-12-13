package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;

import java.io.IOException;

// On an old Intel(R) Xeon(R) Gold 5218 CPU @ 2.30GHz
//time $JAVA_HOME/bin/java --enable-preview -cp target/orvet4j-0.1.jar com.github.forax.orvet.perf.NBodyMain
//-0.169075164
//-0.169059907
//
//real	11m26.531s
//user	11m31.809s
//sys	0m1.322s
//
//time python3 src/main/resources/com/github/forax/orvet/perf/nbody.py 50000000
//-0.169075164
//-0.169059907
//
//real	6m11.844s
//user	6m11.688s
//sys	0m0.009s
public final class NBodyMain {

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, new Engine.Config(null, true), source);
    return context;
  }

  static void main() {
    String source;
    try(var input = NBodyMain.class.getResourceAsStream("nbody.py")) {
      if (input == null) {
        throw new AssertionError("nbody.py not found");
      }
      source = new String(input.readAllBytes());
    } catch (IOException e) {
      throw new AssertionError(e);
    }
    var main = (PyFunction) run(source).getGlobal("main");
    main.call(50_000_000L);
  }
}