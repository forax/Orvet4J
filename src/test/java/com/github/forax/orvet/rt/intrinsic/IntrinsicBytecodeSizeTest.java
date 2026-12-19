package com.github.forax.orvet.rt.intrinsic;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.objectweb.asm.*;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public final class IntrinsicBytecodeSizeTest {
  private static final int CONSTANT_UTF8 = 1;
  private static final int CONSTANT_INTEGER = 3;
  private static final int CONSTANT_FLOAT = 4;
  private static final int CONSTANT_LONG = 5;
  private static final int CONSTANT_DOUBLE = 6;
  private static final int CONSTANT_CLASS = 7;
  private static final int CONSTANT_STRING = 8;
  private static final int CONSTANT_FIELDREF = 9;
  private static final int CONSTANT_METHODREF = 10;
  private static final int CONSTANT_INTERFACE_METHODREF = 11;
  private static final int CONSTANT_NAME_AND_TYPE = 12;
  private static final int CONSTANT_METHOD_HANDLE = 15;
  private static final int CONSTANT_METHOD_TYPE = 16;
  private static final int CONSTANT_DYNAMIC = 17;
  private static final int CONSTANT_INVOKE_DYNAMIC = 18;
  private static final int CONSTANT_MODULE = 19;
  private static final int CONSTANT_PACKAGE = 20;

  private static final String INTRINSIC_DESCRIPTOR = Type.getDescriptor(Intrinsic.class);

  // We do not want the size to be too big, otherwise it will not be inlined
  private static final int MAX_CODE_LENGTH = 1_000;


  private static final class MethodInfo {
    final String name;
    final String descriptor;
    boolean intrinsic;

    MethodInfo(String name, String descriptor) {
      this.name = name;
      this.descriptor = descriptor;
      super();
    }
  }

  // Use ASM to identify methods annotated with @Intrinsic.
  private static List<MethodInfo> readMethods(byte[] bytes) {
    // Normalize the minor version because ASM 9 does not support Java 28 preview yet
    bytes[4] = 0;
    bytes[5] = 0;

    var methods = new ArrayList<MethodInfo>();

    var visitor = new ClassVisitor(Opcodes.ASM9) {
      @Override
      public MethodVisitor visitMethod(int access, String name, String descriptor,
          String signature, String[] exceptions) {

        var method = new MethodInfo(name, descriptor);
        methods.add(method);

        return new MethodVisitor(Opcodes.ASM9) {
          @Override
          public AnnotationVisitor visitAnnotation(String annotationDescriptor, boolean visible) {
            method.intrinsic = INTRINSIC_DESCRIPTOR.equals(annotationDescriptor);
            return null;
          }
        };
      }
    };

    new ClassReader(bytes)
        .accept(visitor, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES
    );

    return methods;
  }

  // Reads the original code_length of every method in class-file order.
  // ASM does not provide such info, so we are using a handwritten bytecode parser here
  // -1 means that the method has no Code attribute.
  private static int[] readCodeLengths(byte[] bytes) {
    var in = new Cursor(bytes);

    if (in.u4() != 0xCAFEBABEL) {
      throw new IllegalArgumentException("Not a class file");
    }

    in.skip(4);  // minor_version, major_version

    // Constant pool: we only need UTF8 entries to recognize "Code".
    var constantPoolCount = in.u2();
    var utf8 = new String[constantPoolCount];

    for (var i = 1; i < constantPoolCount; i++) {
      switch (in.u1()) {
        case CONSTANT_UTF8 -> {
          var length = in.u2();
          utf8[i] = new String(
              bytes, in.position(), length, StandardCharsets.US_ASCII);
          in.skip(length);
        }
        case CONSTANT_INTEGER, CONSTANT_FLOAT -> in.skip(4);
        case CONSTANT_LONG, CONSTANT_DOUBLE -> {
          in.skip(8);
          i++;  // Long and Double occupy two constant-pool entries.
        }
        case CONSTANT_CLASS, CONSTANT_STRING,
             CONSTANT_METHOD_TYPE, CONSTANT_MODULE, CONSTANT_PACKAGE -> in.skip(2);
        case CONSTANT_FIELDREF, CONSTANT_METHODREF, CONSTANT_INTERFACE_METHODREF,
             CONSTANT_NAME_AND_TYPE, CONSTANT_DYNAMIC, CONSTANT_INVOKE_DYNAMIC -> in.skip(4);
        case CONSTANT_METHOD_HANDLE -> in.skip(3);
        default -> throw new IllegalArgumentException(
            "Unknown constant-pool tag");
      }
    }

    in.skip(6); // access_flags, this_class, super_class

    var interfaceCount = in.u2();
    in.skip(2L * interfaceCount);

    // Skip fields.
    skipFields(in, in.u2());

    // Read methods.
    var methodCount = in.u2();
    var codeLengths = new int[methodCount];
    Arrays.fill(codeLengths, -1);

    for (var i = 0; i < methodCount; i++) {
      in.skip(6); // access_flags, name_index, descriptor_index

      var attributeCount = in.u2();

      for (var j = 0; j < attributeCount; j++) {
        var attributeNameIndex = in.u2();
        var attributeLength = in.u4();
        var consumed = 0L;

        if ("Code".equals(utf8[attributeNameIndex])) {
          if (attributeLength < 8) {
            throw new IllegalArgumentException("Invalid Code attribute");
          }

          in.skip(4); // max_stack, max_locals
          var codeLength = in.u4();

          if (codeLength > 65_535) {
            throw new IllegalArgumentException("Invalid code_length");
          }

          codeLengths[i] = (int) codeLength;
          consumed = 8;
        }

        in.skip(attributeLength - consumed);
      }
    }

    return codeLengths;
  }

  private static void skipFields(Cursor in, int count) {
    for (var i = 0; i < count; i++) {
      in.skip(6); // access_flags, name_index, descriptor_index

      var fieldCount = in.u2();
      for (var j = 0; j < fieldCount; j++) {
        in.skip(2); // attribute_name_index
        in.skip(in.u4());
      }
    }
  }

  private static final class Cursor {
    private final byte[] bytes;
    private int position;

    Cursor(byte[] bytes) {
      this.bytes = bytes;
    }

    int position() {
      return position;
    }

    int u1() {
      return bytes[position++] & 0xff;
    }

    int u2() {
      return (u1() << 8) | u1();
    }

    long u4() {
      return ((long) u1() << 24)
          | ((long) u1() << 16)
          | ((long) u1() << 8)
          | u1();
    }

    void skip(long length) {
      if (length < 0 || length > bytes.length - position) {
        throw new IllegalArgumentException("Invalid class-file offset");
      }
      position += (int) length;
    }
  }

  @Test
  @EnabledIfEnvironmentVariable(named = "CI", matches = "true")
  public void allIntrinsicMethodsAreSmallerThan2000Bytes() throws Exception {
    var classesDir = Path.of(
        Intrinsic.class.getProtectionDomain().getCodeSource().getLocation().toURI());

    var packageDir = classesDir.resolve(
        Path.of("com", "github", "forax", "orvet"));

    assertTrue(Files.isDirectory(packageDir),
        "Cannot find compiled Orvet4J classes: " + packageDir);

    var violations = new ArrayList<String>();
    var intrinsicCount = 0;

    try (var files = Files.walk(packageDir)) {
      for (var classFile : files
          .filter(path -> path.toString().endsWith(".class"))
          .toList()) {

        var bytes = Files.readAllBytes(classFile);
        var methods = readMethods(bytes);
        var codeLengths = readCodeLengths(bytes);

        assertEquals(methods.size(), codeLengths.length,
            "Method count mismatch in " + classFile);

        for (var i = 0; i < methods.size(); i++) {
          var method = methods.get(i);
          if (!method.intrinsic) {
            continue;
          }

          intrinsicCount++;

          var size = codeLengths[i];
          var fullname = classFile.getFileName() + "." + method.name + method.descriptor;

          //System.err.println(fullname + " " + size);

          assertTrue(size >= 0,
              "Intrinsic method has no Code attribute: " + fullname);

          if (size >= MAX_CODE_LENGTH) {
            violations.add(
                classFile.getFileName() + ": " + fullname + " = " + size + " bytes");
          }
        }
      }
    }

    assertTrue(intrinsicCount > 0, "No @Intrinsic methods found");

    assertTrue(violations.isEmpty(),
        () -> "Intrinsic methods must be smaller than "
            + MAX_CODE_LENGTH + " bytes:\n"
            + String.join("\n", violations));
  }
}