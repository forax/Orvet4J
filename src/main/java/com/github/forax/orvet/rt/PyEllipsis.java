package com.github.forax.orvet.rt;

public final class PyEllipsis {
  public static final PyEllipsis INSTANCE = new PyEllipsis();

  private PyEllipsis() {
  }

  @Override
  public String toString() {
    return "Ellipsis";
  }
}

