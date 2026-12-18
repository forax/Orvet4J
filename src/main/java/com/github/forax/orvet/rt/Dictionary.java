package com.github.forax.orvet.rt;

import com.github.forax.orvet.ast.Stmt;

import java.util.ArrayList;

/// The function definitions of one class, registered at code generation and looked up at
/// link time; both sides are `synchronized` because a hidden class can be linked by
/// several threads in a runtime.
public final class Dictionary {
  private final Object lock;
  private final ArrayList<Stmt.FunctionDef> functions;

  public Dictionary() {
    this.lock = new Object();
    this.functions = new ArrayList<>();
    super();
  }

  public int register(Stmt.FunctionDef function) {
    int index;
    synchronized(lock) {
      index = functions.size();
      functions.add(function);
    }
    return index;
  }

  public synchronized Stmt.FunctionDef lookup(int index) {
    Stmt.FunctionDef function;
    synchronized(lock) {
      function = functions.get(index);
    }
    if (function == null) {
      throw new AssertionError("function not found: " + index);
    }
    return function;
  }
}
