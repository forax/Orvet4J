package com.github.forax.orvet.perf;

import com.github.forax.orvet.engine.Engine;
import com.github.forax.orvet.rt.ModuleContext;
import com.github.forax.orvet.rt.PyFunction;

import java.io.IOException;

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