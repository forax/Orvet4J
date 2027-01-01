package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;

import java.io.IOException;

// On my MacBook Air
//time $JAVA_HOME/bin/java --enable-preview -cp target/orvet4j-0.1.jar com.github.forax.orvet.perf.FannkuchReduxMain
//3968050
//Pfannkuchen(12) = 65
//
//real    1m38.512s
//user    1m39.019s
//sys     0m0.541s
//
//time $JAVA_HOME/bin/java -cp target/orvet4j-0.1.jar com.github.forax.orvet.perf.FannkuchReduxMain
//3968050
//Pfannkuchen(12) = 65
//
//real    1m57.566s
//user    1m58.126s
//sys     0m0.445s
//
//time python3 src/main/resources/com/github/forax/orvet/perf/fannkuch-redux.py
//3968050
//Pfannkuchen(12) = 65
//
//real    12m42.524s
//user    12m7.922s
//sys     0m1.702s
public final class FannkuchReduxMain {

  private static ModuleContext run(String source) {
    var context = new ModuleContext();
    Engine.run(context, new Engine.Config(null, true), source);
    return context;
  }

  static void main() {
    String source;
    try(var input = FannkuchReduxMain.class.getResourceAsStream("fannkuch-redux.py")) {
      if (input == null) {
        throw new AssertionError("fannkuch-redux.py not found");
      }
      source = new String(input.readAllBytes());
    } catch (IOException e) {
      throw new AssertionError(e);
    }
    var main = (PyFunction) run(source).getGlobal("main");
    main.call();
  }
}