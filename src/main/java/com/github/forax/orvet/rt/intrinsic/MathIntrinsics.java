package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyNone;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;

import java.math.BigDecimal;
import java.math.BigInteger;

/// Native implementations for the scalar part of Python's math module.
///
/// Every unary and fixed-arity intrinsic has an explicit Double/Long fast path. All other
/// values go through the slow conversion path, which also handles BigInteger, bool and
/// foreign Python objects implementing __float__.
public final class MathIntrinsics {
  private MathIntrinsics() {
    throw new AssertionError();
  }



  // ---------------------------------------------------------------------------------------------
  // unary functions

  @Intrinsic
  public static Object $sin$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (Double.isInfinite(x)) {
          throw domainError();
        }
        return StrictMath.sin(x);
      }
      case Long l -> {
        var x = (double) l;
        if (Double.isInfinite(x)) {
          throw domainError();
        }
        return StrictMath.sin(x);
      }
      default -> { return trigValue("sin", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $cos$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (Double.isInfinite(x)) {
          throw domainError();
        }
        return StrictMath.cos(x);
      }
      case Long l -> {
        var x = (double) l;
        if (Double.isInfinite(x)) {
          throw domainError();
        }
        return StrictMath.cos(x);
      }
      default -> { return trigValue("cos", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $tan$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (Double.isInfinite(x)) {
          throw domainError();
        }
        return StrictMath.tan(x);
      }
      case Long l -> {
        var x = (double) l;
        if (Double.isInfinite(x)) {
          throw domainError();
        }
        return StrictMath.tan(x);
      }
      default -> { return trigValue("tan", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $asin$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (x < -1.0d || x > 1.0d) {
          throw domainError();
        }
        return StrictMath.asin(x);
      }
      case Long l -> {
        var x = (double) l;
        if (x < -1.0d || x > 1.0d) {
          throw domainError();
        }
        return StrictMath.asin(x);
      }
      default -> { return unitDomain("asin", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $acos$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (x < -1.0d || x > 1.0d) {
          throw domainError();
        }
        return StrictMath.asin(x);
      }
      case Long l -> {
        var x = (double) l;
        if (x < -1.0d || x > 1.0d) {
          throw domainError();
        }
        return StrictMath.asin(x);
      }
      default -> { return unitDomain("acos", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $atan$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.atan(d); }
      case Long l -> { return StrictMath.atan((double) l); }
      default -> { return StrictMath.atan(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $acosh$(Object value) {
    switch (value) {
      case Double d -> { return acoshValue(d); }
      case Long l -> { return acoshValue((double) l); }
      default -> { return acoshValue(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $asinh$(Object value) {
    switch (value) {
      case Double d -> { return asinhValue(d); }
      case Long l -> { return asinhValue((double) l); }
      default -> { return asinhValue(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $atanh$(Object value) {
    switch (value) {
      case Double d -> { return atanhValue(d); }
      case Long l -> { return atanhValue((double) l); }
      default -> { return atanhValue(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $cbrt$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.cbrt(d); }
      case Long l -> { return StrictMath.cbrt((double) l); }
      default -> { return StrictMath.cbrt(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $cosh$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        var result = StrictMath.cosh(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      case Long l -> {
        var x = (double) l;
        var result = StrictMath.cosh(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      default -> { return hyperbolicValue("cosh", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $sinh$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        var result = StrictMath.sinh(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      case Long l -> {
        var x = (double) l;
        var result = StrictMath.sinh(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      default -> { return hyperbolicValue("sinh", realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $tanh$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.tanh(d); }
      case Long l -> { return StrictMath.tanh((double) l); }
      default -> { return StrictMath.tanh(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $sqrt$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (x < 0.0d) {
          throw domainError();
        }
        return StrictMath.sqrt(x);
      }
      case Long l -> {
        var x = (double) l;
        if (x < 0.0d) {
          throw domainError();
        }
        return StrictMath.sqrt(x);
      }
      default -> { return sqrtValue(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $exp$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        var result = expRounded(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      case Long l -> {
        var x = (double) l;
        var result = expRounded(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      default -> { return expValue(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $exp2$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        var result = StrictMath.pow(2.0, x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      case Long l -> {
        var x = (double) l;
        var result = StrictMath.pow(2.0, x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      default -> { return exp2Value(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $expm1$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        var result = StrictMath.expm1(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      case Long l -> {
        var x = (double) l;
        var result = StrictMath.expm1(x);
        if (Double.isInfinite(result) && Double.isFinite(x)) {
          throw rangeError();
        }
        return result;
      }
      default -> { var x = realSlow(value); return finiteResult(StrictMath.expm1(x), x); }
    }
  }

  @Intrinsic
  public static Object $log10$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (x <= 0.0d) {
          throw domainError();
        }
        return StrictMath.log10(x);
      }
      case Long l -> {
        var x = (double) l;
        if (x <= 0L) {
          throw domainError();
        }
        return StrictMath.log10(x);
      }
      default -> {
        var x = realSlow(value);
        if (x <= 0.0d) {
          throw domainError();
        }
        return StrictMath.log10(x);
      }
    }
  }

  @Intrinsic
  public static Object $log2$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (x <= 0.0d) {
          throw domainError();
        }
        return StrictMath.log(x) / 0.693147180559945309417232121458176568d;
      }
      case Long l -> {
        var x = (double) l;
        if (x <= 0.0d) {
          throw domainError();
        }
        return StrictMath.log(x) / 0.693147180559945309417232121458176568d;
      }
      default -> { var x = realSlow(value); return logValue(x) / 0.693147180559945309417232121458176568d; }
    }
  }

  @Intrinsic
  public static Object $log1p$(Object value) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        if (x <= -1.0d) {
          throw domainError();
        }
        return StrictMath.log1p(x);
      }
      case Long l -> {
        var x = (double) l;
        if (x <= -1L) {
          throw domainError();
        }
        return StrictMath.log1p(x);
      }
      default -> {
        var x = realSlow(value);
        if (x <= -1.0d) throw domainError();
        return StrictMath.log1p(x);
      }
    }
  }

  @Intrinsic
  public static Object $log$(Object value, Object base) {
    switch (value) {
      case Double d -> {
        var x = (double) d;
        switch (base) {
          case PyNone _ -> { return logValue(d); }
          case Double b -> {
            var xb = (double) b;
            if (x <= 0.0d || xb <= 0.0d || xb == 1.0d) {
              throw domainError();
            }
            return StrictMath.log(x) / StrictMath.log(xb);
          }
          case Long b -> {
            var xb = (double) b;
            if (x <= 0.0d || xb <= 0.0d || xb == 1.0d) {
              throw domainError();
            }
            return StrictMath.log(x) / StrictMath.log(xb);
          }
          default -> { return logValue(x, base); }
        }
      }
      case Long l -> {
        var x = (double) l;
        switch (base) {
          case PyNone _ -> { return logValue(l); }
          case Double b -> {
            var xb = (double) b;
            if (x <= 0.0d || xb <= 0.0d || xb == 1.0d) {
              throw domainError();
            }
            return StrictMath.log(x) / StrictMath.log(xb);
          }
          case Long b -> {
            var xb = (double) b;
            if (x <= 0.0d || xb <= 0.0d || xb == 1.0d) {
              throw domainError();
            }
            return StrictMath.log(x) / StrictMath.log(xb);
          }
          default -> { return logValue(x, base); }
        }
      }
      default -> { return logValue(realSlow(value), base); }
    }
  }

  @Intrinsic
  public static Object $degrees$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.toDegrees(d); }
      case Long l -> { return StrictMath.toDegrees((double) l); }
      default -> { return StrictMath.toDegrees(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $radians$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.toRadians(d); }
      case Long l -> { return StrictMath.toRadians((double) l); }
      default -> { return StrictMath.toRadians(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $fabs$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.abs(d); }
      case Long l -> { return StrictMath.abs((double) l); }
      default -> { return StrictMath.abs(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $ulp$(Object value) {
    switch (value) {
      case Double d -> { return StrictMath.ulp(d); }
      case Long l -> { return StrictMath.ulp((double) l); }
      default -> { return StrictMath.ulp(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $ceil$(Object value) {
    switch (value) {
      case Double d -> { return integerFromDouble(StrictMath.ceil(d)); }
      case Long l -> { return l; }
      default -> { return ceilSlow(value); }
    }
  }

  private static Object ceilSlow(Object value) {
    if (value instanceof BigInteger || value instanceof Boolean) {
      return IntrinsicSupport.normalize(integerSlow(value));
    }
    return integerFromDouble(StrictMath.ceil(realSlow(value)));
  }

  @Intrinsic
  public static Object $floor$(Object value) {
    switch (value) {
      case Double d -> { return integerFromDouble(StrictMath.floor(d)); }
      case Long l -> { return l; }
      default -> { return floorSlow(value); }
    }
  }

  private static Object floorSlow(Object value) {
    if (value instanceof BigInteger || value instanceof Boolean) {
      return IntrinsicSupport.normalize(integerSlow(value));
    }
    return integerFromDouble(StrictMath.floor(realSlow(value)));
  }

  @Intrinsic
  public static Object $trunc$(Object value) {
    switch (value) {
      case Double d -> { return integerFromDouble(d < 0.0d ? StrictMath.ceil(d) : StrictMath.floor(d)); }
      case Long l -> { return l; }
      default -> { return truncSlow(value); }
    }
  }

  private static Object truncSlow(Object value) {
    if (value instanceof BigInteger || value instanceof Boolean) {
      return IntrinsicSupport.normalize(integerSlow(value));
    }
    var x = realSlow(value);
    return integerFromDouble(x < 0.0d ? StrictMath.ceil(x) : StrictMath.floor(x));
  }

  @Intrinsic
  public static Object $isfinite$(Object value) {
    switch (value) {
      case Double d -> { return Double.isFinite(d); }
      case Long _ -> { return true; }
      default -> { return Double.isFinite(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $isinf$(Object value) {
    switch (value) {
      case Double d -> { return Double.isInfinite(d); }
      case Long _ -> { return false; }
      default -> { return Double.isInfinite(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $isnan$(Object value) {
    switch (value) {
      case Double d -> { return Double.isNaN(d); }
      case Long _ -> { return false; }
      default -> { return Double.isNaN(realSlow(value)); }
    }
  }

  @Intrinsic
  public static Object $frexp$(Object value) {
    switch (value) {
      case Double d -> { return frexpValue(d); }
      case Long l -> { return frexpValue((double) l); }
      default -> { return frexpValue(realSlow(value)); }
    }
  }

  private static PyTuple frexpValue(double x) {
    if (x == 0.0d || !Double.isFinite(x)) {
      return new PyTuple.PyTuple2(x, 0L);
    }
    var exponent = StrictMath.getExponent(x) + 1;
    if (exponent == Double.MIN_EXPONENT) {
      // Scale subnormals into the normal range before extracting their exponent.
      exponent = StrictMath.getExponent(StrictMath.scalb(x, 54)) + 1 - 54;
    }
    return new PyTuple.PyTuple2(StrictMath.scalb(x, -exponent), (long) exponent);
  }

  @Intrinsic
  public static Object $modf$(Object value) {
    switch (value) {
      case Double d -> { return modfValue(d); }
      case Long l -> { return modfValue((double) l); }
      default -> { return modfValue(realSlow(value)); }
    }
  }

  private static PyTuple modfValue(double x) {
    if (Double.isNaN(x)) {
      return new PyTuple.PyTuple2(Double.NaN, Double.NaN);
    }
    if (Double.isInfinite(x)) {
      return new PyTuple.PyTuple2(StrictMath.copySign(0.0d, x), x);
    }
    var integer = x < 0.0d ? StrictMath.ceil(x) : StrictMath.floor(x);
    var fraction = x - integer;
    if (fraction == 0.0d) {
      fraction = StrictMath.copySign(0.0d, x);
    }
    return new PyTuple.PyTuple2(fraction, integer);
  }

  // ---------------------------------------------------------------------------------------------
  // binary and ternary functions

  @Intrinsic
  public static Object $atan2$(Object y, Object x) {
    switch (y) {
      case Double a -> {
        var xa = (double) a;
        switch (x) {
          case Double b -> { return StrictMath.atan2(xa, b); }
          case Long b -> { return StrictMath.atan2(xa, (double) b); }
          default -> { return StrictMath.atan2(xa, realSlow(x)); }
        }
      }
      case Long a -> {
        var xa = (double) a;
        switch (x) {
          case Double b -> { return StrictMath.atan2(xa, b); }
          case Long b -> { return StrictMath.atan2(xa, (double) b); }
          default -> { return StrictMath.atan2(xa, realSlow(x)); }
        }
      }
      default -> { return StrictMath.atan2(realSlow(y), real(x)); }
    }
  }

  @Intrinsic
  public static Object $copysign$(Object magnitude, Object sign) {
    switch (magnitude) {
      case Double a -> {
        var xa = (double) a;
        switch (sign) {
          case Double b -> { return StrictMath.copySign(xa, b); }
          case Long b -> { return StrictMath.copySign(xa, (double) b); }
          default -> { return StrictMath.copySign(xa, realSlow(sign)); }
        }
      }
      case Long a -> {
        var xa = (double) a;
        switch (sign) {
          case Double b -> { return StrictMath.copySign(xa, b); }
          case Long b -> { return StrictMath.copySign(xa, (double) b); }
          default -> { return StrictMath.copySign(xa, realSlow(sign)); }
        }
      }
      default -> { return StrictMath.copySign(realSlow(magnitude), real(sign)); }
    }
  }

  @Intrinsic
  public static Object $fmod$(Object x, Object y) {
    switch (x) {
      case Double a -> {
        var xa = (double) a;
        if (Double.isInfinite(xa)){
          throw domainError();
        }
        switch (y) {
          case Double b -> {
            var xb = (double) b;
            if (xb == 0.0d) {
              throw domainError();
            }
            return xa % xb;
          }
          case Long b -> {
            var xb = (double) b;
            if (xa == 0.0d) {
              throw domainError();
            }
            return xa % xb;
          }
          default -> { return fmodValue(xa, realSlow(y)); }
        }
      }
      case Long a -> {
        var xa = (double) a;
        if (Double.isInfinite(xa)){
          throw domainError();
        }
        switch (y) {
          case Double b -> {
            var xb = (double) b;
            if (xb == 0.0d) {
              throw domainError();
            }
            return xa % xb;
          }
          case Long b -> {
            var xb = (double) b;
            if (xa == 0.0d) {
              throw domainError();
            }
            return xa % xb;
          }
          default -> { return fmodValue(xa, realSlow(y)); }
        }
      }
      default -> { return fmodValue(realSlow(x), real(y)); }
    }
  }

  private static double fmodValue(double x, double y) {
    if (y == 0.0d || Double.isInfinite(x)) {
      throw domainError();
    }
    return x % y;
  }

  @Intrinsic
  public static Object $remainder$(Object x, Object y) {
    switch (x) {
      case Double a -> {
        var xa = (double) a;
        if (Double.isInfinite(xa)){
          throw domainError();
        }
        switch (y) {
          case Double b -> {
            var xb = (double) b;
            if (xb == 0.0d) {
              throw domainError();
            }
            return StrictMath.IEEEremainder(xa, xb);
          }
          case Long b -> {
            var xb = (double) b;
            if (xb == 0.0d) {
              throw domainError();
            }
            return StrictMath.IEEEremainder(xa, xb);
          }
          default -> { return remainderValue(xa, realSlow(y)); }
        }
      }
      case Long a -> {
        var xa = (double) a;
        if (Double.isInfinite(xa)){
          throw domainError();
        }
        switch (y) {
          case Double b -> {
            var xb = (double) b;
            if (xb == 0.0d) {
              throw domainError();
            }
            return StrictMath.IEEEremainder(xa, xb);
          }
          case Long b -> {
            var xb = (double) b;
            if (xb == 0.0d) {
              throw domainError();
            }
            return StrictMath.IEEEremainder(xa, xb);
          }
          default -> { return remainderValue(xa, realSlow(y)); }
        }
      }
      default -> { return remainderValue(realSlow(x), real(y)); }
    }
  }

  private static double remainderValue(double x, double y) {
    if (y == 0.0d || Double.isInfinite(x)) {
      throw domainError();
    }
    return StrictMath.IEEEremainder(x, y);
  }

  @Intrinsic
  public static Object $hypot$(Object... values) {
    var result = 0.0d;
    for (var value : values) {
      result = StrictMath.hypot(result, real(value));
    }
    return result;
  }

  @Intrinsic
  public static Object $pow$(Object x, Object y) {
    switch (x) {
      case Double a -> {
        switch (y) {
          case Double b -> { return powValue(a, b); }
          case Long b -> { return powValue(a, (double) b); }
          default -> { return powValue(a, realSlow(y)); }
        }
      }
      case Long a -> {
        switch (y) {
          case Double b -> { return powValue((double) a, b); }
          case Long b -> { return powValue((double) a, (double) b); }
          default -> { return powValue((double) a, realSlow(y)); }
        }
      }
      default -> { return powValue(realSlow(x), real(y)); }
    }
  }

  @Intrinsic
  public static Object $ldexp$(Object x, Object exponent) {
    switch (x) {
      case Double a -> { return ldexpValue(a, exponent); }
      case Long a -> { return ldexpValue((double) a, exponent); }
      default -> { return ldexpValue(realSlow(x), exponent); }
    }
  }

  private static double ldexpValue(double x, Object exponent) {
    var result = StrictMath.scalb(x, scaleFactor(exponent));
    if (Double.isInfinite(result) && Double.isFinite(x)) {
      throw rangeError();
    }
    return result;
  }

  @Intrinsic
  public static Object $fma$(Object x, Object y, Object z) {
    switch (x) {
      case Double a -> {
        var xa = (double) a;
        switch (y) {
          case Double b -> {
            var xb = (double) b;
            switch (z) {
              case Double c -> { return StrictMath.fma(xa, xb, c); }
              case Long c -> { return StrictMath.fma(xa, xb, (double) c); }
              default -> { return StrictMath.fma(xa, xb, realSlow(z)); }
            }
          }
          case Long b -> {
            var xb = (double) b;
            switch (z) {
              case Double c -> { return StrictMath.fma(xa, xb, c); }
              case Long c -> { return StrictMath.fma(xa, xb, (double) c); }
              default -> { return StrictMath.fma(xa, xb, realSlow(z)); }
            }
          }
          default -> { return StrictMath.fma(a, realSlow(y), real(z)); }
        }
      }
      case Long a -> {
        var xa = (double) a;
        switch (y) {
          case Double b -> {
            var xb = (double) b;
            switch (z) {
              case Double c -> { return StrictMath.fma(xa, xb, c); }
              case Long c -> { return StrictMath.fma(xa, xb, (double) c); }
              default -> { return StrictMath.fma(xa, xb, realSlow(z)); }
            }
          }
          case Long b -> {
            var xb = (double) b;
            switch (z) {
              case Double c -> { return StrictMath.fma(xa, xb, c); }
              case Long c -> { return StrictMath.fma(xa, xb, (double) c); }
              default -> { return StrictMath.fma(xa, xb, realSlow(z)); }
            }
          }
          default -> { return StrictMath.fma(a, realSlow(y), real(z)); }
        }
      }
      default -> { return StrictMath.fma(realSlow(x), real(y), real(z)); }
    }
  }


  // ---------------------------------------------------------------------------------------------
  // argument conversion and common errors

  private static double realSlow(Object value) {
    return switch (value) {
      case Boolean b -> b ? 1.0d : 0.0d;
      case BigInteger _ -> IntrinsicSupport.toDouble(value);
      case PyForeignObject foreign -> ForeignIntrinsics.floatValue(foreign);
      default -> throw new PyTypeError("must be real number, not '" + IntrinsicSupport.typeName(value) + "'");
    };
  }

  private static double real(Object value) {
    return switch (value) {
      case Double d -> d;
      case Long l -> (double) l;
      default -> realSlow(value);
    };
  }

  private static BigInteger integerSlow(Object value) {
    return switch (value) {
      case Boolean b -> b ? BigInteger.ONE : BigInteger.ZERO;
      case Long l -> BigInteger.valueOf(l);
      case BigInteger b -> b;
      default -> throw new PyTypeError("'" + IntrinsicSupport.typeName(value)
          + "' object cannot be interpreted as an integer");
    };
  }

  private static long stepCount(Object value) {
    var count = integerSlow(value);
    if (count.signum() < 0) {
      throw new PyValueError("steps must be a non-negative integer");
    }
    if (count.bitLength() > 63) {
      return Long.MAX_VALUE;
    }
    return count.longValue();
  }

  private static int scaleFactor(Object value) {
    var exponent = integerSlow(value);
    if (exponent.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
      return Integer.MAX_VALUE;
    }
    if (exponent.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) < 0) {
      return Integer.MIN_VALUE;
    }
    return exponent.intValue();
  }

  private static PyValueError domainError() {
    return new PyValueError("math domain error");
  }

  private static PyOverflowError rangeError() {
    return new PyOverflowError("math range error");
  }

  private static double finiteResult(double result, double... arguments) {
    if (Double.isInfinite(result)) {
      for (var argument : arguments) {
        if (Double.isFinite(argument)) {
          throw rangeError();
        }
      }
    }
    return result;
  }

  private static Object integerFromDouble(double value) {
    if (Double.isNaN(value)) {
      throw new PyValueError("cannot convert float NaN to integer");
    }
    if (Double.isInfinite(value)) {
      throw new PyOverflowError("cannot convert float infinity to integer");
    }
    return IntrinsicSupport.normalize(new BigDecimal(value).toBigInteger());
  }

  private static double sqrtValue(double x) {
    if (x < 0.0d) {
      throw domainError();
    }
    return StrictMath.sqrt(x);
  }

  private static double unitDomain(String function, double x) {
    if (x < -1.0d || x > 1.0d) {
      throw domainError();
    }
    return switch (function) {
      case "asin" -> StrictMath.asin(x);
      case "acos" -> StrictMath.acos(x);
      default -> throw new AssertionError(function);
    };
  }

  private static double logValue(double x) {
    if (x <= 0.0d) {
      throw domainError();
    }
    return StrictMath.log(x);
  }

  private static double logValue(double x, Object base) {
    if (base == PyNone.INSTANCE) {
      return logValue(x);
    }
    var b = real(base);
    if (x <= 0.0d || b <= 0.0d || b == 1.0d) {
      throw domainError();
    }
    return StrictMath.log(x) / StrictMath.log(b);
  }

  private static double expValue(double x) {
    return finiteResult(expRounded(x), x);
  }

  /// ln(2) split in two doubles (the classic fdlibm split) so that `k * LN2_HI`
  /// is exact for the small integers `k` produced by the range reduction.
  private static final double LN2_HI = 6.93147180369123816490e-01;
  private static final double LN2_LO = 1.90821492927058770002e-10;
  private static final double INV_LN2 = 1.44269504088896338700e+00;

  /// Correctly-rounded `exp(x)` (rounded-to-nearest, matching CPython's libm
  /// result for inputs that are not within a few ulps of a rounding boundary).
  ///
  /// `StrictMath.exp` uses the fdlibm implementation whose error bound is
  /// slightly above 1/2 ulp, so its result can be off by 1 ulp.
  /// Computing the Taylor expansion of `exp` on the range-reduced argument in
  /// double-double arithmetic (two-sum / FMA two-product) yields the exact
  /// reduction of the argument and roughly 100 bits of intermediate precision,
  /// so the final rounding back to a single double is correct.
  private static double expRounded(double x) {
    if (!Double.isFinite(x)) {           // NaN, +-Infinity
      return StrictMath.exp(x);
    }
    if (x == 0.0d) {
      return 1.0d;
    }
    var approx = StrictMath.exp(x);
    if (approx == 0.0d || Double.isInfinite(approx)) {
      return approx;                     // underflow / overflow
    }

    // k = nearest integer to x / ln(2)
    var k = Math.rint(x * INV_LN2);
    if (k > 1024.0d || k < -1075.0d) {
      return approx;                     // exponent outside the double range
    }

    // range reduction in double-double: r = x - k*ln(2), |r| <= ln(2)/2
    var kNEGHi = -(k * LN2_HI);          // k * LN2_HI is exact for small k
    var kNEGLo = -(k * LN2_LO);
    var h1 = x + kNEGHi;                 // rounded sum
    var v1 = h1 - x;                     // helper for the TwoSum residual
    var l1 = (x - (h1 - v1)) + (kNEGHi - v1);
    var h2 = h1 + kNEGLo;
    var v2 = h2 - h1;
    var l2 = (h1 - (h2 - v2)) + (kNEGLo - v2);
    var rHi = h2;
    var rLo = l1 + l2;                   // exact double-double x - k*ln(2)

    // exp(r) = sum r^n/n! in double-double; for |r| <= ln(2)/2 the terms
    // reach 1e-35 (far below the ulp of the result) in about 25 iterations.
    var sHi = 1.0d;
    var sLo = 0.0d;
    var tHi = rHi;
    var tLo = rLo;
    for (var n = 1; ; n++) {
      // s += t
      var sum = sHi + tHi;
      sLo += (sHi - sum) + tHi + tLo;
      sHi = sum;
      if (Math.abs(tHi) < Math.abs(sHi) * 1.0e-18) {
        break;
      }
      // t = t * r / (n + 1), product kept in double-double
      var pHi = tHi * rHi;
      var pLo = Math.fma(tHi, rHi, -pHi) + tHi * rLo + tLo * rHi;
      var div = n + 1;
      tHi = pHi / div;
      tLo = (pHi - tHi * div + pLo) / div;
    }

    // scale by 2^k and round to nearest
    return Math.scalb(sHi, (int) k) + Math.scalb(sLo, (int) k);
  }

  private static double hyperbolicValue(String function, double x) {
    var result = switch (function) {
      case "sinh" -> StrictMath.sinh(x);
      case "cosh" -> StrictMath.cosh(x);
      default -> throw new AssertionError(function);
    };
    return finiteResult(result, x);
  }

  private static double exp2Value(double x) {
    return finiteResult(StrictMath.pow(2.0d, x), x);
  }

  private static double acoshValue(double x) {
    if (x < 1.0d) {
      throw domainError();
    }
    if (x > 1.0e154d) {
      return StrictMath.log(x) + 0.693147180559945309417232121458176568d;
    }
    var t = x - 1.0d;
    return StrictMath.log1p(t + StrictMath.sqrt(t) * StrictMath.sqrt(x + 1.0d));
  }

  private static double asinhValue(double x) {
    var a = StrictMath.abs(x);
    if (a > 1.0e154d) {
      return StrictMath.copySign(StrictMath.log(a) + 0.693147180559945309417232121458176568d, x);
    }
    var h = StrictMath.hypot(a, 1.0d);
    var result = StrictMath.log1p(a + (a * a) / (1.0d + h));
    return StrictMath.copySign(result, x);
  }

  private static double atanhValue(double x) {
    var a = StrictMath.abs(x);
    if (a >= 1.0d) {
      throw domainError();
    }
    return 0.5d * (StrictMath.log1p(x) - StrictMath.log1p(-x));
  }

  private static double trigValue(String function, double x) {
    if (Double.isInfinite(x)) {
      throw domainError();
    }
    return switch (function) {
      case "sin" -> StrictMath.sin(x);
      case "cos" -> StrictMath.cos(x);
      case "tan" -> StrictMath.tan(x);
      default -> throw new AssertionError(function);
    };
  }

  private static double powValue(double x, double y) {
    if (x == 0.0d && y < 0.0d && !Double.isInfinite(y)) {
      throw domainError();
    }
    if (x == 0.0d && y == Double.NEGATIVE_INFINITY) {
      return Double.POSITIVE_INFINITY;
    }
    var result = StrictMath.pow(x, y);
    if (Double.isNaN(result) && Double.isFinite(x) && Double.isFinite(y)) {
      throw domainError();
    }
    if (Double.isInfinite(result) && Double.isFinite(x) && Double.isFinite(y)) {
      throw rangeError();
    }
    return result;
  }
}
