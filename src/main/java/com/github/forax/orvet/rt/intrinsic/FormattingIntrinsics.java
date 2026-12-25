package com.github.forax.orvet.rt.intrinsic;

import com.github.forax.orvet.rt.ForeignIntrinsics;
import com.github.forax.orvet.rt.PyDict;
import com.github.forax.orvet.rt.PyForeignObject;
import com.github.forax.orvet.rt.PyList;
import com.github.forax.orvet.rt.PyRange;
import com.github.forax.orvet.rt.PyTuple;
import com.github.forax.orvet.rt.error.PyIndexError;
import com.github.forax.orvet.rt.error.PyKeyError;
import com.github.forax.orvet.rt.error.PyOverflowError;
import com.github.forax.orvet.rt.error.PyTypeError;
import com.github.forax.orvet.rt.error.PyValueError;
import com.github.forax.orvet.rt.error.UnimplementedFeatureError;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Locale;

import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.isInt;
import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.toBigInteger;
import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.toDouble;
import static com.github.forax.orvet.rt.intrinsic.IntrinsicSupport.typeName;

public final class FormattingIntrinsics {
  private FormattingIntrinsics() {
    throw new UnsupportedOperationException();
  }

  /// Largest string the JVM can allocate; anything bigger is rejected before allocating.
  private static final int MAX_STRING_LENGTH = Integer.MAX_VALUE - 8;

  /// The exact decimal expansion of a double has at most 1074 fractional digits
  /// and at most 767 significant digits, so asking for more only adds zeros.
  private static final int MAX_EXACT_FRACTION_DIGITS = 1074;
  private static final int MAX_EXACT_SIGNIFICANT_DIGITS = 800;

  /// CPython rejects a float precision above the C int range (format_float_internal)
  /// and above INT_MAX - 1024 (PyOS_double_to_string) with the same message,
  /// so the effective limit is INT_MAX - 1024.
  private static final long MAX_FLOAT_PRECISION = Integer.MAX_VALUE - 1024L;

  // -- printf-style string formatting ('%' operator)

  /// Python's printf-style string formatting (the `%` operator applied to a string).
  /// Follows CPython (`PyUnicode_Format`): a tuple argument provides the values in order,
  /// any other value is a single argument, and a dict argument additionally enables `%(key)`
  /// conversions. Conversions `s r a c d i u f F e E g G x X o %%` with flags `-+ 0#`,
  /// a width, a precision and `*` args.
  static String stringMod(String format, Object arg) {
    try {
      return render(format, arg);
    } catch (OutOfMemoryError e) {
      // The runtime does not translate JVM allocation limits into MemoryError yet.
      throw new UnimplementedFeatureError("formatted string too large for the JVM", e);
    }
  }

  private static String render(String format, Object arg) {
    var out = new StringBuilder(format.length() + 16);
    var cursor = new ArgCursor(arg);
    var length = format.length();
    var index = 0;
    while (index < length) {
      var percent = format.indexOf('%', index);
      if (percent < 0) {
        out.append(format, index, length);
        break;
      }
      out.append(format, index, percent);
      index = percent + 1;

      var keyed = false;
      if (index < length && format.charAt(index) == '(') {
        cursor.requireMapping();  // like CPython, the mapping is checked before the key is parsed
        // like CPython, a key may contain parentheses: count them to find the matching one
        var keyStart = ++index;
        var depth = 1;
        while (index < length) {
          var c = format.charAt(index++);
          if (c == '(') {
            depth++;
          } else if (c == ')' && --depth == 0) {
            break;
          }
        }
        if (depth != 0) {
          throw new PyValueError("incomplete format key");
        }
        cursor.selectKey(format.substring(keyStart, index - 1));
        keyed = true;
      }

      var leftAlign = false;
      var plusSign = false;
      var spaceSign = false;
      var zeroPad = false;
      var altForm = false;
      flags: for (;;) {
        if (index == length) {
          throw new PyValueError("incomplete format");
        }
        switch (format.charAt(index)) {
          case '-' -> { leftAlign = true; index++; }
          case '+' -> { plusSign = true; index++; }
          case ' ' -> { spaceSign = true; index++; }
          case '0' -> { zeroPad = true; index++; }
          case '#' -> { altForm = true; index++; }
          default -> { break flags; }
        }
      }

      long width = -1;
      if (format.charAt(index) == '*') {
        index++;
        width = sizeArg(cursor.next());
        if (width < 0) {
          leftAlign = true;
          width = -width;
          if (width < 0) {  // Long.MIN_VALUE cannot be negated
            throw new PyOverflowError("width too big");
          }
        }
      } else {
        while (index < length && isDigit(format.charAt(index))) {
          width = accumulate(width < 0 ? 0 : width, format.charAt(index++) - '0', "width", Long.MAX_VALUE);
        }
      }

      var precision = -1L;
      if (index < length && format.charAt(index) == '.') {
        index++;
        if (index < length && format.charAt(index) == '*') {
          index++;
          // CPython converts to a C int and clamps a negative precision to zero
          precision = Math.max(0L, sizeIntArg(cursor.next()));
        } else {
          precision = 0;
          while (index < length && isDigit(format.charAt(index))) {
            precision = accumulate(precision, format.charAt(index++) - '0', "precision", Integer.MAX_VALUE);
          }
        }
      }

      // CPython skips at most one C length modifier ("%hd", "%ld", "%Ld")
      var lengthModifierSkipped = false;
      if (index < length) {
        var c = format.charAt(index);
        if (c == 'h' || c == 'l' || c == 'L') {
          index++;
          lengthModifierSkipped = true;
        }
      }
      if (index == length) {
        throw new PyValueError("incomplete format");
      }

      var conversionIndex = index;
      var conversion = format.codePointAt(index);
      index += Character.charCount(conversion);
      var spec = new FormatSpec(width, precision, leftAlign, plusSign, spaceSign, zeroPad, altForm);
      switch (conversion) {
        case '%' -> {
          if (leftAlign || plusSign || spaceSign || zeroPad || altForm
              || width != -1 || precision != -1 || keyed || lengthModifierSkipped) {
            cursor.next();
            throw unsupportedFormat(format, conversionIndex, conversion);
          }
          out.append('%');
        }
        case 's', 'r', 'a' -> {
          var value = cursor.next();
          var text = switch (conversion) {
            case 's' -> StringIntrinsics.$str$(value);
            case 'r' -> StringIntrinsics.$repr$(value);
            default -> StringIntrinsics.ascii(value);
          };
          appendString(out, spec, truncate(text, precision));
        }
        case 'c' -> appendChar(out, spec, cursor.next());
        case 'd', 'i', 'u' -> appendInteger(out, spec, cursor.next(), (char) conversion, 10, false);
        case 'x', 'X', 'o' -> appendInteger(out, spec, cursor.next(), (char) conversion,
            conversion == 'o' ? 8 : 16, conversion == 'X');
        case 'e', 'E', 'f', 'F', 'g', 'G' -> appendFloat(out, spec, cursor.next(), (char) conversion);
        default -> {
          cursor.next();
          throw unsupportedFormat(format, conversionIndex, conversion);
        }
      }
    }
    cursor.checkAllConsumed();
    return out.toString();
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  /// Digits of a literal width or precision (CPython: ValueError "width too big").
  private static long accumulate(long value, int digit, String what, long limit) {
    if (value > (limit - digit) / 10) {
      throw new PyValueError(what + " too big");
    }
    return value * 10 + digit;
  }

  /// The integer argument of a `*` width (CPython converts it to a C ssize_t).
  /// Long.MIN_VALUE is valid here: the "width too big" error only happens later,
  /// when the negative width cannot be negated.
  private static long sizeArg(Object value) {
    if (!isInt(value)) {
      throw new PyTypeError("* wants int");
    }
    var big = toBigInteger(value);
    if (big.bitLength() > 63) {
      throw new PyOverflowError("Python int too large to convert to C ssize_t");
    }
    return big.longValue();
  }

  /// The integer argument of a `*` precision (CPython converts it to a C int).
  private static long sizeIntArg(Object value) {
    if (!isInt(value)) {
      throw new PyTypeError("* wants int");
    }
    var big = toBigInteger(value);
    if (big.bitLength() > 31) {
      throw new PyOverflowError("Python int too large to convert to C int");
    }
    return big.intValueExact();
  }

  /// Message and index follow CPython: the character is shown raw when it is in the
  /// range 31..126 (unicodeobject.c tests "31<=ch && ch<=126", so 0x1f is shown raw
  /// and 0x7f is not), as '?' otherwise; the index is in code points.
  private static PyValueError unsupportedFormat(String format, int conversionIndex, int codePoint) {
    var displayed = codePoint >= 0x1f && codePoint <= 0x7e
        ? "'" + (char) codePoint + "'"
        : "'?'";
    return new PyValueError("unsupported format character "
        + displayed
        + " (0x" + Integer.toHexString(codePoint) + ") at index "
        + format.codePointCount(0, conversionIndex));
  }

  // -- size guards

  private static UnimplementedFeatureError tooLarge() {
    return new UnimplementedFeatureError("formatted string larger than the maximum Java string size");
  }

  private static void checkSize(long size) {
    if (size > MAX_STRING_LENGTH) {
      throw tooLarge();
    }
  }

  private static void appendRepeated(StringBuilder out, char c, long count) {
    if (count > 0) {
      checkSize((long) out.length() + count);
      out.repeat(c, (int) count);
    }
  }

  private static String zeros(long count) {
    checkSize(count);
    return "0".repeat((int) count);
  }

  // -- conversion specification

  private record FormatSpec(
      long width,
      long precision,
      boolean leftAlign,
      boolean plusSign,
      boolean spaceSign,
      boolean zeroPad,
      boolean altForm) {
  }

  private static String sign(boolean negative, FormatSpec spec) {
    if (negative) {
      return "-";
    }
    if (spec.plusSign()) {
      return "+";
    }
    if (spec.spaceSign()) {
      return " ";
    }
    return "";
  }

  /// Layout of a number: prefix (sign, radix), `precisionZeros` extra zeros, then the body,
  /// padded to the width with spaces (left or right) or with zeros after the prefix.
  private static void appendNumber(StringBuilder out, FormatSpec spec, String prefix,
                                   long precisionZeros, String body) {
    var total = (long) prefix.length() + precisionZeros + body.length();
    var padding = Math.max(0L, spec.width() - total);
    checkSize((long) out.length() + total + padding);
    if (spec.leftAlign()) {
      out.append(prefix);
      appendRepeated(out, '0', precisionZeros);
      out.append(body);
      appendRepeated(out, ' ', padding);
    } else if (spec.zeroPad()) {
      out.append(prefix);
      appendRepeated(out, '0', precisionZeros + padding);
      out.append(body);
    } else {
      appendRepeated(out, ' ', padding);
      out.append(prefix);
      appendRepeated(out, '0', precisionZeros);
      out.append(body);
    }
  }

  private static void appendString(StringBuilder out, FormatSpec spec, String text) {
    var count = text.codePointCount(0, text.length());
    var padding = Math.max(0L, spec.width() - count);
    checkSize((long) out.length() + text.length() + padding);
    if (spec.leftAlign()) {
      out.append(text);
      appendRepeated(out, ' ', padding);
    } else {
      appendRepeated(out, ' ', padding);
      out.append(text);
    }
  }

  private static String truncate(String text, long precision) {
    if (precision == -1 || text.codePointCount(0, text.length()) <= precision) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, (int) precision));  // precision < code point count
  }

  private static void appendChar(StringBuilder out, FormatSpec spec, Object value) {
    var text = switch (value) {
      case Long l -> charFromCodePoint(l);
      case Boolean b -> charFromCodePoint(b ? 1L : 0L);
      case BigInteger b -> charFromCodePoint(b);
      case String s -> {
        var count = s.codePointCount(0, s.length());
        if (count != 1) {
          throw new PyTypeError("%c requires an int or a unicode character, not a string of length " + count);
        }
        yield s;
      }
      default -> throw new PyTypeError("%c requires an int or a unicode character, not " + typeName(value));
    };
    appendString(out, spec, text);
  }

  private static String charFromCodePoint(long code) {
    if (code < 0 || code >= 0x110000) {
      throw new PyOverflowError("%c arg not in range(0x110000)");
    }
    return String.valueOf(Character.toChars((int) code));
  }

  private static String charFromCodePoint(BigInteger code) {
    if (code.signum() < 0 || code.compareTo(BigInteger.valueOf(0x110000)) >= 0) {
      throw new PyOverflowError("%c arg not in range(0x110000)");
    }
    return String.valueOf(Character.toChars(code.intValueExact()));
  }

  // -- integers

  private static void appendInteger(StringBuilder out, FormatSpec spec, Object value,
                                    char conversion, int radix, boolean uppercase) {
    var number = radix == 10
        ? toIntegerArg(value, conversion)
        : toExactIntegerArg(value, conversion);
    if (spec.precision() > Integer.MAX_VALUE - 3L) {
      throw new PyOverflowError("precision too large");
    }
    var magnitude = number.abs();
    var digits = radix == 10
        ? StringIntrinsics.intString(magnitude)
        : magnitude.toString(radix);
    if (uppercase) {
      digits = digits.toUpperCase(Locale.ROOT);
    }
    var precisionZeros = Math.max(0L, spec.precision() - digits.length());
    var prefix = sign(number.signum() < 0, spec);
    if (spec.altForm()) {
      if (radix == 16) {
        prefix += uppercase ? "0X" : "0x";
      } else if (radix == 8) {
        prefix += "0o";
      }
    }
    appendNumber(out, spec, prefix, precisionZeros, digits);
  }

  /// Integer conversion for `%d`, `%i`, `%u`: floats are truncated towards zero.
  private static BigInteger toIntegerArg(Object value, char conversion) {
    return switch (value) {
      case Long l -> BigInteger.valueOf(l);
      case Boolean b -> b ? BigInteger.ONE : BigInteger.ZERO;
      case BigInteger b -> b;
      case Double d -> {
        if (Double.isNaN(d)) {
          throw new PyValueError("cannot convert float NaN to integer");
        }
        if (Double.isInfinite(d)) {
          throw new PyOverflowError("cannot convert float infinity to integer");
        }
        yield new BigDecimal(d).toBigInteger();
      }
      default -> throw new PyTypeError(
          "%" + conversion + " format: a real number is required, not " + IntrinsicSupport.typeName(value));
    };
  }

  /// Integer conversion for `%x`, `%X`, `%o`: floats are not accepted.
  private static BigInteger toExactIntegerArg(Object value, char conversion) {
    return switch (value) {
      case Long l -> BigInteger.valueOf(l);
      case Boolean b -> b ? BigInteger.ONE : BigInteger.ZERO;
      case BigInteger b -> b;
      default -> throw new PyTypeError(
          "%" + conversion + " format: an integer is required, not " + IntrinsicSupport.typeName(value));
    };
  }

  // -- floats

  private static void appendFloat(StringBuilder out, FormatSpec spec, Object value, char conversion) {
    var d = toDoubleArg(value);
    if (spec.precision() > MAX_FLOAT_PRECISION) {
      throw new PyValueError("precision too big");
    }
    var upper = conversion == 'E' || conversion == 'F' || conversion == 'G';
    String prefix;
    String body;
    if (Double.isNaN(d)) {
      prefix = sign(false, spec);
      body = upper ? "NAN" : "nan";
    } else if (Double.isInfinite(d)) {
      prefix = sign(d < 0, spec);
      body = upper ? "INF" : "inf";
    } else {
      prefix = sign(d < 0.0 || (d == 0.0 && 1.0 / d < 0.0), spec);
      body = formatDouble(new BigDecimal(Math.abs(d)), spec.precision(), conversion, spec.altForm());
      if (upper) {
        body = body.toUpperCase(Locale.ROOT);
      }
    }
    appendNumber(out, spec, prefix, 0, body);
  }

  private static double toDoubleArg(Object value) {
    return switch (value) {
      case Double d -> d;
      case Long l -> toDouble(l);
      case Boolean b -> toDouble(b);
      case BigInteger b -> toDouble(b);
      default -> throw new PyTypeError("must be real number, not " + IntrinsicSupport.typeName(value));
    };
  }

  private static String formatDouble(BigDecimal value, long precision, char conversion, boolean altForm) {
    var decimals = precision == -1 ? 6 : precision;
    return switch (conversion) {
      case 'f', 'F' -> {
        var text = fixed(value, decimals, true);
        yield decimals == 0 && altForm ? text + '.' : text;
      }
      case 'e', 'E' -> formatScientific(value, decimals, false, altForm);
      default -> formatGeneral(value, decimals, altForm, false);  // g/G
    };
  }

  /// Fixed notation with `decimals` decimals, rounded half-to-even like CPython.
  /// Digits beyond the exact expansion of the double are zeros: they are appended
  /// (when `padZeros`) instead of being asked from BigDecimal.
  private static String fixed(BigDecimal value, long decimals, boolean padZeros) {
    var scale = (int) Math.min(decimals, MAX_EXACT_FRACTION_DIGITS);
    var text = value.setScale(scale, RoundingMode.HALF_EVEN).toPlainString();
    if (padZeros && decimals > scale) {
      text += zeros(decimals - scale);
    }
    return text;
  }

  private static String formatGeneral(BigDecimal value, long significantDigits, boolean altForm, boolean addDotZero) {
    var sig = significantDigits == 0 ? 1 : significantDigits;
    if (value.signum() == 0) {
      if (addDotZero && sig == 1) {
        return formatScientific(value, 0, true, altForm);   // format(0.0, '.0') == '0e+00'
      }
      return altForm ? "0." + zeros(sig - 1) : (addDotZero ? "0.0" : "0");
    }
    var sci = value.round(roundingContext(sig));
    var exp = sci.precision() - sci.scale() - 1;
    if (exp >= -4 && exp < (addDotZero ? sig - 1 : sig)) {
      var text = fixed(value, sig - 1 - exp, altForm);
      if (altForm) {
        return text.indexOf('.') == -1 ? text + '.' : text;
      }
      text = stripFractionZeros(text);
      return addDotZero && text.indexOf('.') == -1 ? text + ".0" : text;
    }
    return formatScientific(value, sig - 1, !altForm, altForm);
  }

  /// Scientific notation with `decimals` digits after the point, exponent with at
  /// least two digits, trailing zeros stripped when requested (`%g`).
  private static String formatScientific(BigDecimal value, long decimals, boolean stripZeros, boolean altForm) {
    var sig = decimals + 1;
    int exp;
    String digits;
    if (value.signum() == 0) {
      exp = 0;
      digits = "0";
    } else {
      var sci = value.round(roundingContext(sig));
      exp = sci.precision() - sci.scale() - 1;
      digits = sci.unscaledValue().toString();
    }
    if (!stripZeros && digits.length() < sig) {
      digits += zeros(sig - digits.length());
    }
    var end = digits.length();
    if (stripZeros) {
      while (end > 1 && digits.charAt(end - 1) == '0') {
        end--;
      }
    }
    var mantissa = new StringBuilder(end + 5);
    mantissa.append(digits.charAt(0));
    if (end > 1) {
      mantissa.append('.').append(digits, 1, end);
    } else if (altForm) {
      mantissa.append('.');  // '#' keeps the decimal point with a zero precision
    }
    return mantissa
        .append('e')
        .append(exp < 0 ? '-' : '+')
        .append(Math.abs(exp) < 10 ? "0" : "")
        .append(Math.abs(exp))
        .toString();
  }

  private static MathContext roundingContext(long significantDigits) {
    return new MathContext((int) Math.min(significantDigits, MAX_EXACT_SIGNIFICANT_DIGITS),
        RoundingMode.HALF_EVEN);
  }

  private static String stripFractionZeros(String value) {
    var point = value.indexOf('.');
    if (point == -1) {
      return value;
    }
    var end = value.length();
    while (end > point && value.charAt(end - 1) == '0') {
      end--;
    }
    if (end == point + 1) {
      end--;  // also drop the decimal point
    }
    return value.substring(0, end);
  }

  private static final class ArgCursor {
    private final Object mapping;   // non-null if the argument is a mapping (not a tuple, not a str)
    private PyTuple tuple;
    private Object single;
    private int index;
    private boolean singleUsed;

    ArgCursor(Object arg) {
      this.mapping = isMapping(arg) ? arg : null;
      this.tuple = arg instanceof PyTuple t ? t : null;
      this.single = arg;
      super();
    }

    /// PyMapping_Check: list and range have __getitem__, so they count (tuple and str are excluded by CPython).
    private static boolean isMapping(Object arg) {
      return arg instanceof PyDict<?, ?> || arg instanceof PyList<?> || arg instanceof PyRange;
    }

    void requireMapping() {
      if (mapping == null) {
        throw new PyTypeError("format requires a mapping");
      }
    }

    void selectKey(String key) {
      requireMapping();
      single = ItemIntrinsics.$getItem$(mapping, key);   // KeyError for dict, TypeError for list/range
      tuple = null;
      singleUsed = false;
    }

    void checkAllConsumed() {
      if (mapping != null) {
        return;
      }
      if (tuple != null ? index < tuple.size() : !singleUsed) {
        throw new PyTypeError("not all arguments converted during string formatting");
      }
    }

    Object next() {
      if (tuple != null) {
        if (index >= tuple.size()) {
          throw notEnoughArguments();
        }
        return TupleIntrinsics.$get$(tuple, index++);
      }
      if (singleUsed) {
        throw notEnoughArguments();
      }
      singleUsed = true;
      return single;
    }

    private static PyTypeError notEnoughArguments() {
      return new PyTypeError("not enough arguments for format string");
    }
  }

  // -- format-spec mini-language (str.format fields and the format() builtin)

  public static String format(String self, Object... args) {
    return format(self, args, new PyDict<>());
  }

  public static String format(String self, Object[] args, PyDict<Object, Object> kwargs) {
    var out = new StringBuilder(self.length() + 16);
    formatFields(self, out, new FieldCursor(args, kwargs), 0);
    return out.toString();
  }

  /// Depth 0 is the template itself, depth 1 a format spec nested inside a field.
  private static void formatFields(String template, StringBuilder out, FieldCursor cursor, int depth) {
    var length = template.length();
    var index = 0;
    while (index < length) {
      switch (template.charAt(index)) {
        case '{' -> {
          if (index + 1 < length && template.charAt(index + 1) == '{') {
            out.append('{');
            index += 2;
          } else {
            index = formatField(template, index + 1, out, cursor, depth);
          }
        }
        case '}' -> {
          if (index + 1 < length && template.charAt(index + 1) == '}') {
            out.append('}');
            index += 2;
          } else {
            throw new PyValueError("Single '}' encountered in format string");
          }
        }
        default -> {
          out.append(template.charAt(index));
          index++;
        }
      }
    }
  }

  /// One element of the part of a field name that follows the first '.' or '['.
  /// Like CPython, the tail is validated lazily, after the argument has been
  /// resolved (unicode_format.h: get_field_object iterates a FieldNameIterator),
  /// so "Empty attribute" and "Only '.' or '[' may follow ']'" only surface
  /// after the KeyError/IndexError of the argument lookup.
  private sealed interface FieldStep permits AttrStep, ItemStep, JunkStep {}
  private record AttrStep(String name) implements FieldStep {}
  private record ItemStep(String text) implements FieldStep {}
  private enum JunkStep implements FieldStep { INSTANCE }

  /// Renders one replacement field starting just after its `{`; returns the offset after its `}`.
  private static int formatField(String template, int index, StringBuilder out, FieldCursor cursor, int depth) {
    var length = template.length();
    var end = scanFieldName(template, index);
    if (end == length) {
      throw new PyValueError(end == index
          ? "Single '{' encountered in format string"
          : "expected '}' before end of string");
    }
    var argName = template.substring(index, end);
    var steps = new ArrayList<FieldStep>();
    loop: while (end < length) {
      switch (template.charAt(end)) {
        case '{' -> throw new PyValueError("unexpected '{' in field name");
        case '}', ':', '!' -> { break loop; }
        case '.' -> {
          end++;
          var attrEnd = scanFieldName(template, end);
          steps.add(new AttrStep(template.substring(end, attrEnd)));
          end = attrEnd;
        }
        case '[' -> {
          end++;
          var itemEnd = end;
          while (itemEnd < length && template.charAt(itemEnd) != ']') {
            itemEnd++;
          }
          if (itemEnd == length) {
            throw new PyValueError("expected '}' before end of string");
          }
          steps.add(new ItemStep(template.substring(end, itemEnd)));
          end = itemEnd + 1;
        }
        default -> {
          // parse_field tolerates it, the FieldNameIterator rejects it lazily
          steps.add(JunkStep.INSTANCE);
          end++;
        }
      }
    }
    // -- conversion
    var conversion = 0;
    if (end < length && template.charAt(end) == '!') {
      end++;
      if (end >= length) {
        throw new PyValueError("end of string while looking for conversion specifier");
      }
      conversion = template.codePointAt(end);
      end += Character.charCount(conversion);
      if (end >= length) {
        // CPython falls through to the format-spec scan, which never finds the closing '}'
        throw new PyValueError("unmatched '{' in format spec");
      }
      var c = template.charAt(end);
      if (c != ':' && c != '}') {
        throw new PyValueError("expected ':' after conversion specifier");
      }
    }
    // -- format spec, which may itself contain replacement fields
    var spec = "";
    if (end < length && template.charAt(end) == ':') {
      var specStart = ++end;
      var braces = 0;
      var found = false;
      while (end < length) {
        var c = template.charAt(end);
        if (c == '{') {
          braces++;
        } else if (c == '}') {
          if (braces == 0) {
            found = true;
            break;
          }
          braces--;
        }
        end++;
      }
      if (!found) {
        throw new PyValueError("unmatched '{' in format spec");
      }
      spec = template.substring(specStart, end);
    }
    if (end >= length) {                       // FIX: was only checked when there was no conversion
      throw new PyValueError("expected '}' before end of string");
    }
    end++;  // the closing '}'

    // -- resolve the argument, then walk the tail lazily, then render.
    var value = cursor.resolve(argName);
    for (var step : steps) {
      value = switch (step) {
        case ItemStep(var text) -> {
          if (text.isEmpty()) {
            throw new PyValueError("Empty attribute in format string");
          }
          var itemIndex = fieldIndex(text);
          yield ItemIntrinsics.$getItem$(value, itemIndex == -1 ? text : (Object) itemIndex);
        }
        case AttrStep(var name) -> {
          if (name.isEmpty()) {
            throw new PyValueError("Empty attribute in format string");
          }
          throw new UnimplementedFeatureError("attribute access in format fields is not supported yet");
        }
        case JunkStep _ -> throw new PyValueError(
            "Only '.' or '[' may follow ']' in format field specifier");
      };
    }
    value = switch (conversion) {
      case 0 -> value;
      case 'r' -> StringIntrinsics.$repr$(value);
      case 'a' -> StringIntrinsics.ascii(value);
      case 's' -> StringIntrinsics.$str$(value);
      default -> throw new PyValueError(conversion > 32 && conversion < 127
          ? "Unknown conversion specifier " + (char) conversion
          : "Unknown conversion specifier \\x" + Integer.toHexString(conversion));
    };
    if (spec.indexOf('{') != -1) {
      if (depth != 0) {
        // like CPython, the recursion limit is enforced when the spec is expanded,
        // i.e. after the argument (and its items/conversion) have been resolved
        throw new PyValueError("Max string recursion exceeded");
      }
      var specOut = new StringBuilder(spec.length());
      formatFields(spec, specOut, cursor, depth + 1);
      spec = specOut.toString();
    }
    var rendered = FormattingIntrinsics.formatValue(value, spec);
    // each field is individually guarded by padField, but the sum of all the
    // fields must also stay below the JVM string limit (CPython only fails here
    // on MemoryError)
    checkSize((long) out.length() + rendered.length());
    out.append(rendered);
    return end;
  }

  private static int scanFieldName(String template, int index) {
    var length = template.length();
    while (index < length) {
      var c = template.charAt(index);
      // CPython: a ']' before any '[' is part of the base name ('{a]}' looks up the keyword 'a]')
      if (c == '.' || c == '[' || c == ':' || c == '!' || c == '}') {
        return index;
      }
      if (c == '{') {
        throw new PyValueError("unexpected '{' in field name");
      }
      index++;
    }
    return length;
  }

  /// CPython's get_integer: any Unicode decimal digit, leading zeros allowed, overflow is a ValueError.
  private static long fieldIndex(String digits) {
    var value = 0L;
    var anyDigit = false;
    for (var i = 0; i < digits.length(); ) {
      var codepoint = digits.codePointAt(i);
      var digit = Character.digit(codepoint, 10);
      if (digit < 0) {
        return -1;
      }
      if (value > (Long.MAX_VALUE - digit) / 10) {
        throw new PyValueError("Too many decimal digits in format string");
      }
      value = value * 10 + digit;
      i += Character.charCount(codepoint);
      anyDigit = true;
    }
    return anyDigit ? value : -1;
  }

  /// Resolves field names against positional arguments and keyword arguments.
  /// Automatic (`{}`) and manual (`{0}`) positional numbering cannot be mixed.
  private static final class FieldCursor {
    private final Object[] args;
    private final PyDict<Object, Object> kwargs;

    private int autoIndex;
    private boolean automatic;
    private boolean manual;

    FieldCursor(Object[] args, PyDict<Object, Object> kwargs) {
      this.args = args;
      this.kwargs = kwargs;
      super();
    }

    Object resolve(String name) {
      if (name.isEmpty()) {
        if (manual) {
          throw new PyValueError("cannot switch from manual field specification to automatic field numbering");
        }
        automatic = true;
        if (autoIndex >= args.length) {
          throw new PyIndexError("Replacement index " + autoIndex + " out of range for positional args tuple");
        }
        return args[autoIndex++];
      }
      var index = fieldIndex(name);
      if (index == -1) {
        // Named field: resolve from **kwargs.
        var value = kwargs.get(name);
        if (value == null) {
          throw new PyKeyError(new Object[] { name }, StringIntrinsics.$repr$(name));
        }
        return value;
      }
      // Numeric field: resolve from positional arguments.
      if (automatic) {
        throw new PyValueError("cannot switch from automatic field numbering to manual field specification");
      }
      manual = true;
      if (index >= args.length) {
        throw new PyIndexError("Replacement index " + index + " out of range for positional args tuple");
      }
      return args[(int) index];
    }
  }


  /// Python `format(value, spec)`. Only str, int, bool and float accept a non-empty spec.
  /// Known divergence: type `n` behaves like `d`/`g` in the C locale. A width beyond the
  /// JVM string limit raises UnimplementedFeatureError.
  public static String formatValue(Object value, String spec) {
    if (value instanceof PyForeignObject foreign) {
      return ForeignIntrinsics.format(foreign, spec);
    }
    if (spec.isEmpty()) {
      return switch (value) {
        case String s -> s;
        default -> StringIntrinsics.$str$(value);
      };
    }
    return switch (value) {
      case String s -> formatStrValue(s, spec);
      case Long _, BigInteger _, Boolean _ -> formatIntValue(value, spec);
      case Double d -> formatFloatValue(d, spec);
      default -> throw new PyTypeError("unsupported format string passed to "
          + IntrinsicSupport.typeName(value) + ".__format__");
    };
  }

  /// `[[fill]align][sign][z][#][0][width][,|_][.precision][type]`
  /// align is '\0' and type is 0 when absent; the type is a Unicode code point
  /// (a Py_UCS4 in CPython), so a supplementary character is a valid type.
  /// trailingJunk is set when more than one code point follows the parsed parts.
  record Pyspec(int fill, char align, char sign, boolean z, boolean alt, boolean zero,
                char grouping, char fracGrouping, long width, long precision, int type, boolean trailingJunk) {
  }

  static Pyspec parseSpec(String spec) {
    var index = 0;
    var length = spec.length();
    var fill = (int) ' ';
    var fillGiven = false;
    char align = '\0';
    if (length > 0) {
      var firstWidth = Character.charCount(spec.codePointAt(0));   // the fill may be a supplementary char
      if (length > firstWidth && isAlign(spec.charAt(firstWidth))) {
        fill = spec.codePointAt(0);
        fillGiven = true;
        align = spec.charAt(firstWidth);
        index = firstWidth + 1;
      } else if (isAlign(spec.charAt(0))) {
        align = spec.charAt(0);
        index = 1;
      }
    }
    var sign = '\0';
    if (index < length) {
      var c = spec.charAt(index);
      if (c == '+' || c == '-' || c == ' ') {
        sign = c;
        index++;
      }
    }
    var z = false;
    if (index < length && spec.charAt(index) == 'z') {
      z = true;
      index++;
    }
    var alt = false;
    if (index < length && spec.charAt(index) == '#') {
      alt = true;
      index++;
    }
    var zero = false;
    if (index < length && spec.charAt(index) == '0') {
      zero = true;
      if (!fillGiven) {
        fill = '0';
      }
      index++;
    }
    var width = -1L;
    var widthParsed = parseDigits(spec, index);
    if (widthParsed.count() != 0) {
      index = widthParsed.end();
      width = widthParsed.value();
    }
    var grouping = '\0';
    if (index < length && spec.charAt(index) == ',') {
      grouping = ',';
      index++;
    }
    if (index < length && spec.charAt(index) == '_') {
      if (grouping != '\0') {
        throw new PyValueError("Cannot specify both ',' and '_'.");
      }
      grouping = '_';
      index++;
    }
    if (index < length && spec.charAt(index) == ',') {
      if (grouping == '_') {
        throw new PyValueError("Cannot specify both ',' and '_'.");
      }
      // a repeated ',' is left in place: it becomes the type char, like CPython
    }
    var precision = -1L;
    var fracGrouping = '\0';
    if (index < length && spec.charAt(index) == '.') {
      index++;
      var parsed = parseDigits(spec, index);
      index = parsed.end();
      var consumed = parsed.count();
      // like CPython 3.14, a ',' or '_' after the precision groups the fraction
      // digits; with no digits at all, the precision stays unspecified
      if (index < length && (spec.charAt(index) == ',' || spec.charAt(index) == '_')) {
        precision = consumed == 0 ? -1 : parsed.value();
        fracGrouping = spec.charAt(index);
        index++;
        if (fracGrouping == ',' && index < length && spec.charAt(index) == '_') {
          // CPython checks for '_' right after the ',' of the fraction separator
          throw new PyValueError("Cannot specify both ',' and '_'.");
        }
      } else {
        if (consumed == 0) {
          throw new PyValueError("Format specifier missing precision");
        }
        precision = parsed.value();
      }
      if (fracGrouping == '_' && index < length && spec.charAt(index) == ',') {
        // CPython checks for ',' right after the '_' of the fraction separator;
        // a second '_' is left in place and becomes the presentation type
        throw new PyValueError("Cannot specify both ',' and '_'.");
      }
    }
    var type = 0;
    var trailingJunk = false;
    if (index < length) {
      var typeCodePoint = spec.codePointAt(index);
      var typeWidth = Character.charCount(typeCodePoint);
      if (index + typeWidth < length) {
        trailingJunk = true;
      } else {
        type = typeCodePoint;
      }
    }
    return new Pyspec(fill, align, sign, z, alt, zero, grouping, fracGrouping, width, precision, type, trailingJunk);
  }

  private record ParsedDigits(long value, int end, int count) {}

  /// CPython get_integer: any Unicode decimal digit (Py_UNICODE_TODECIMAL), leading zeros
  /// allowed, overflow is a ValueError. Returns the consumed end offset, the value, and the
  /// number of digits consumed (0 means nothing was consumed).
  private static ParsedDigits parseDigits(String spec, int index) {
    var value = 0L;
    var count = 0;
    while (index < spec.length()) {
      var cp = spec.codePointAt(index);
      var digit = Character.digit(cp, 10);
      if (digit < 0) {
        break;
      }
      if (value > (Long.MAX_VALUE - digit) / 10) {
        throw new PyValueError("Too many decimal digits in format string");
      }
      value = value * 10 + digit;
      index += Character.charCount(cp);
      count++;
    }
    return new ParsedDigits(value, index, count);
  }

  private static boolean isAlign(char c) {
    return c == '<' || c == '>' || c == '^' || c == '=';
  }

  private static PyValueError invalidSpec(String spec, String typeName) {
    return new PyValueError("Invalid format specifier '" + spec + "' for object of type '" + typeName + "'");
  }

  private static PyValueError unknownCode(int type, String typeName) {
    return new PyValueError(type > 32 && type < 128
        ? "Unknown format code '" + (char) type + "' for object of type '" + typeName + "'"
        : "Unknown format code '\\x" + Integer.toHexString(type) + "' for object of type '" + typeName + "'");
  }

  /// CPython validates the (grouping, type) pair at parse time, independently of the object
  /// being formatted (formatter_unicode.c): grouping is only valid with the decimal/float
  /// presentation types, and with 'b'/'o'/'x'/'X' only as '_'. The type defaults to the
  /// receiver's default presentation type ('s' for str, 'd' for int, none for float).
  private static void checkGroupingType(Pyspec p, char defaultType) {
    if (p.grouping() == '\0') {
      if (p.type() == 'n' && p.fracGrouping() != '\0') {
        // the fraction separator is checked against 'n' even without an integer separator
        throw cannotSpecifyGrouping(p.fracGrouping(), 'n');
      }
      return;
    }
    var type = p.type() == '\0' ? defaultType : p.type();
    switch (type) {
      case 'd', 'e', 'f', 'g', 'E', 'G', '%', 'F', '\0' -> { }
      case 'b', 'o', 'x', 'X' -> {
        if (p.grouping() != '_') {
          throw cannotSpecifyGrouping(p.grouping(), type);
        }
      }
      default -> throw cannotSpecifyGrouping(p.grouping(), type);
    }
  }

  private static PyValueError cannotSpecifyGrouping(char grouping, int type) {
    return new PyValueError(type > 32 && type < 128
        ? "Cannot specify '" + grouping + "' with '" + (char) type + "'."
        : "Cannot specify '" + grouping + "' with '\\x" + Integer.toHexString(type) + "'.");
  }

  private static String formatStrValue(String s, String spec) {
    var pyspec = parseSpec(spec);
    if (pyspec.trailingJunk()) {
      throw invalidSpec(spec, "str");
    }
    checkGroupingType(pyspec, 's');
    if (pyspec.type() != '\0' && pyspec.type() != 's') {
      throw unknownCode(pyspec.type(), "str");
    }
    if (pyspec.sign() == ' ') {
      throw new PyValueError("Space not allowed in string format specifier");
    }
    if (pyspec.sign() != '\0') {
      throw new PyValueError("Sign not allowed in string format specifier");
    }
    if (pyspec.z()) {
      throw new PyValueError("Negative zero coercion (z) not allowed in string format specifier");
    }
    if (pyspec.alt()) {
      throw new PyValueError("Alternate form (#) not allowed in string format specifier");
    }
    if (pyspec.align() == '=') {
      throw new PyValueError("'=' alignment not allowed in string format specifier");
    }
    var align = pyspec.align() == '\0' ? '<' : pyspec.align();
    return padField("", truncate(s, pyspec.precision()), pyspec.fill(), align, pyspec.width());
  }

  private static String formatIntValue(Object value, String spec) {
    var pyspec = parseSpec(spec);
    var typeName = IntrinsicSupport.typeName(value);
    var type = pyspec.type();
    if (pyspec.trailingJunk()) {
      throw invalidSpec(spec, typeName);
    }
    // like CPython, the grouping/type pair is validated at parse time, before any dispatch
    checkGroupingType(pyspec, 'd');
    // like CPython, float presentation types format an int as a float
    if (type == 'e' || type == 'E' || type == 'f' || type == 'F' || type == 'g' || type == 'G' || type == '%') {
      return formatFloatBody(IntrinsicSupport.toDouble(value), pyspec, spec, typeName);
    }
    switch (type) {
      case '\0', 'd', 'n', 'b', 'o', 'x', 'X', 'c' -> { }
      default -> throw unknownCode(type, typeName);
    }
    // like CPython, the precision check runs before the negative zero coercion check
    if (pyspec.precision() != -1) {
      throw new PyValueError("Precision not allowed in integer format specifier");
    }
    if (pyspec.z()) {
      throw new PyValueError("Negative zero coercion (z) not allowed in integer format specifier");
    }
    var groupSize = type == 'b' || type == 'o' || type == 'x' || type == 'X' ? 4 : 3;
    var align = pyspec.align() == '\0' ? (pyspec.zero() ? '=' : '>') : pyspec.align();
    if (type == 'c') {
      if (pyspec.sign() != '\0') {
        throw new PyValueError("Sign not allowed with integer format specifier 'c'");
      }
      if (pyspec.alt()) {
        throw new PyValueError("Alternate form (#) not allowed with integer format specifier 'c'");
      }
      return padField("", charForCodePoint(value), pyspec.fill(), align, pyspec.width());
    }
    var number = toBigInteger(value);
    var grouping = pyspec.grouping();
    var digits = switch (type) {
      case 'b' -> number.abs().toString(2);
      case 'o' -> number.abs().toString(8);
      case 'x', 'X' -> number.abs().toString(16);
      default -> StringIntrinsics.intString(number.abs());  // 'd', 'n' and no type
    };
    if (type == 'X') {
      digits = digits.toUpperCase(Locale.ROOT);
    }
    var prefix = signFor(number.signum() < 0, pyspec);
    if (pyspec.alt()) {
      prefix += switch (type) {
        case 'x' -> "0x";
        case 'X' -> "0X";
        case 'o' -> "0o";
        case 'b' -> "0b";
        default -> "";
      };
    }
    var body = digits;
    if (grouping != '\0') {
      if (align == '=' && pyspec.fill() == '0') {
        // fold the zero padding into the digits so the groups stay aligned
        checkSize(pyspec.width());  // fail eagerly instead of looping/allocating (like padField)
        var target = pyspec.width() - prefix.length();
        digits = "0".repeat(zeroPadForGrouping(digits.length(), groupSize, target)) + digits;
      }
      body = groupDigits(digits, grouping, groupSize);
    }
    return padField(prefix, body, pyspec.fill(), align, pyspec.width());
  }

  private static String formatFloatValue(double value, String spec) {
    return formatFloatBody(value, parseSpec(spec), spec, "float");
  }

  private static String formatFloatBody(double value, Pyspec pyspec, String spec, String typeName) {
    if (pyspec.trailingJunk()) {
      throw invalidSpec(spec, typeName);
    }
    checkGroupingType(pyspec, '\0');
    var type = pyspec.type();
    switch (type) {
      case '\0', 'e', 'E', 'f', 'F', 'g', 'G', 'n', '%' -> { }
      default -> throw unknownCode(type, typeName);
    }
    if (pyspec.precision() > MAX_FLOAT_PRECISION) {
      throw new PyValueError("precision too big");
    }
    var align = pyspec.align() == '\0' ? (pyspec.zero() ? '=' : '>') : pyspec.align();

    if (type == '\0' && pyspec.precision() == -1) {
      // no type and no precision: rendered like repr()
      var signed = StringIntrinsics.floatString(value);
      var negative = signed.startsWith("-");
      var body = negative ? signed.substring(1) : signed;
      if (pyspec.alt()) {
        // CPython: repr path with '#' (Py_DTSF_ALT) inserts a '.' before the exponent
        var e = body.indexOf('e');
        if (e != -1 && body.indexOf('.') == -1) {
          body = body.substring(0, e) + '.' + body.substring(e);
        }
      }
      if (negative && pyspec.z() && value == 0.0) {
        negative = false;
      }
      var prefix = signFor(negative, pyspec);
      if (pyspec.fracGrouping() != '\0') {
        body = groupFraction(body, pyspec.fracGrouping());
      }
      if (pyspec.grouping() != '\0') {
        body = groupFloatBody(body, pyspec, align, prefix.length(), "");
      }
      return padField(prefix, body, pyspec.fill(), align, pyspec.width());
    }

    var conversion = switch (type) {
      case '\0', 'n' -> 'g';  // without locale support, 'n' formats like 'g'
      case '%' -> 'f';
      default -> (char) type;
    };
    var scaled = type == '%' ? value * 100.0 : value;
    var upper = type == 'E' || type == 'F' || type == 'G';
    var suffix = type == '%' ? "%" : "";
    String prefix;
    String body;
    if (Double.isNaN(scaled)) {
      prefix = signFor(false, pyspec);
      body = upper ? "NAN" : "nan";
    } else if (Double.isInfinite(scaled)) {
      prefix = signFor(scaled < 0, pyspec);
      body = upper ? "INF" : "inf";
    } else {
      var negative = Double.doubleToRawLongBits(scaled) < 0;
      var abs = new BigDecimal(Math.abs(scaled));
      body = type == '\0'
          ? formatGeneral(abs, pyspec.precision(), pyspec.alt(), true)  // precision but no type: 'g' that keeps a ".0"
          : formatDouble(abs, pyspec.precision(), conversion, pyspec.alt());
      if (upper) {
        body = body.toUpperCase(Locale.ROOT);
      }
      if (negative && pyspec.z() && isAllZeros(body)) {          // z also applies to values that round to zero
        negative = false;
      }
      prefix = signFor(negative, pyspec);
    }
    if (pyspec.fracGrouping() != '\0') {
      body = groupFraction(body, pyspec.fracGrouping());
    }
    if (pyspec.grouping() != '\0') {
      body = groupFloatBody(body, pyspec, align, prefix.length(), suffix);
    }
    return padField(prefix, body + suffix, pyspec.fill(), align, pyspec.width());
  }

  private static boolean isAllZeros(String body) {
    for (var i = 0; i < body.length(); i++) {
      var c = body.charAt(i);
      if (c >= '1' && c <= '9') {
        return false;
      }
      if (c == 'e' || c == 'E') {
        break;
      }
    }
    return true;
  }

  /// Groups the integer digits of a float body; inf/nan bodies are left alone.
  /// Like CPython, the mantissa of an exponent body ("1e-320") is still grouped and,
  /// with '=' alignment, receives the zero padding.
  private static String groupFloatBody(String body, Pyspec p, char align, int prefixLength, String suffix) {
    var point = body.indexOf('.');
    var intEnd = point != -1 ? point : exponentStart(body);
    if (!isDigits(body, intEnd)) {
      return body;
    }
    var intPart = body.substring(0, intEnd);
    var rest = body.substring(intEnd);
    if (align == '=' && p.fill() == '0') {
      checkSize(p.width());  // fail eagerly instead of looping/allocating (like padField)
      var target = p.width() - prefixLength - rest.length() - suffix.length();
      intPart = "0".repeat(zeroPadForGrouping(intPart.length(), 3, target)) + intPart;
    }
    return groupDigits(intPart, p.grouping(), 3) + rest;
  }

  /// Start of the exponent part of a scientific body ("1e-320"), or the body length if none.
  private static int exponentStart(String body) {
    for (var i = 1; i < body.length(); i++) {
      var c = body.charAt(i);
      if (c == 'e' || c == 'E') {
        return i;
      }
    }
    return body.length();
  }

  /// Python 3.14 groups the fraction digits forward, from the decimal point
  /// (formatter_unicode.c: _PyUnicode_InsertThousandsGrouping with forward=1),
  /// unlike the integer digits which are grouped from the right. Bodies without
  /// a fraction ('inf', 'nan', "1e+03") are returned unchanged.
  private static String groupFraction(String body, char separator) {
    var point = body.indexOf('.');
    if (point == -1) {
      return body;
    }
    var end = point + 1;
    while (end < body.length() && isDigit(body.charAt(end))) {
      end++;
    }
    if (end - point <= 3) {   // fewer than 4 fraction digits need no separator
      return body;
    }
    var grouped = new StringBuilder(body.length() + (end - point - 2) / 3);
    grouped.append(body, 0, point + 1);
    for (var i = point + 1; i < end; i++) {
      if (i > point + 1 && (i - point - 1) % 3 == 0) {
        grouped.append(separator);
      }
      grouped.append(body.charAt(i));
    }
    return grouped.append(body, end, body.length()).toString();
  }

  /// Smallest pad >= 0 such that groupedLength(digits + pad, groupSize) >= target.
  /// The caller caps the target with checkSize, so the result fits in an int.
  private static int zeroPadForGrouping(int digits, int groupSize, long target) {
    if (target <= digits) {
      return 0;
    }
    var lo = 0L;
    var hi = target - digits;  // groupedLength(target, groupSize) >= target
    while (lo < hi) {
      var mid = (lo + hi) >>> 1;
      if (groupedLength(digits + mid, groupSize) < target) {
        lo = mid + 1;
      } else {
        hi = mid;
      }
    }
    return (int) lo;
  }

  private static boolean isDigits(String s, int to) {
    for (var i = 0; i < to; i++) {
      if (!isDigit(s.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static long groupedLength(long digits, int size) {
    return digits + (digits - 1) / size;
  }

  private static String groupDigits(String digits, char separator, int size) {
    var length = digits.length();
    var groups = (length - 1) / size;
    if (groups == 0) {
      return digits;
    }
    var builder = new StringBuilder(length + groups);
    var head = length - groups * size;
    builder.append(digits, 0, head);
    for (var index = head; index < length; index += size) {
      builder.append(separator).append(digits, index, index + size);
    }
    return builder.toString();
  }

  /// Places `prefix + body` in a field of `width` code points. With '=' the padding goes
  /// between the prefix and the body.
  private static String padField(String prefix, String body, int fill, char align, long width) {
    var total = (long) prefix.codePointCount(0, prefix.length()) + body.codePointCount(0, body.length());
    if (width <= total) {
      return prefix + body;
    }
    var padding = width - total;
    if (padding > MAX_STRING_LENGTH) {
      throw tooLarge();
    }
    var fillText = new String(Character.toChars(fill));
    checkSize((long) prefix.length() + body.length() + padding * fillText.length());
    return switch (align) {
      case '<' -> prefix + body + fillText.repeat((int) padding);
      case '>' -> fillText.repeat((int) padding) + prefix + body;
      case '=' -> prefix + fillText.repeat((int) padding) + body;
      default -> {  // '^': the extra character goes on the right
        var left = (int) (padding / 2);
        yield fillText.repeat(left) + prefix + body + fillText.repeat((int) padding - left);
      }
    };
  }

  private static String signFor(boolean negative, Pyspec p) {
    if (negative) {
      return "-";
    }
    return switch (p.sign()) {
      case '+' -> "+";
      case ' ' -> " ";
      default -> "";
    };
  }

  private static String charForCodePoint(Object value) {
    var code = toBigInteger(value);
    if (code.bitLength() > 63) {
      // unlike the % operator, the format-spec path converts through a C long first
      throw new PyOverflowError("Python int too large to convert to C long");
    }
    if (code.signum() < 0 || code.compareTo(BigInteger.valueOf(0x110000)) >= 0) {  // FIX: 0x10FFFF is valid
      throw new PyOverflowError("%c arg not in range(0x110000)");
    }
    return String.valueOf(Character.toChars(code.intValueExact()));
  }
}