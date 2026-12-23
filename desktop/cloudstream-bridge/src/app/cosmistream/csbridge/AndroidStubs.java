package app.cosmistream.csbridge;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Generates do-nothing stand-ins for the Android framework classes a converted plugin references but the
 * desktop runtime lacks (settings dialogs, Toasts, views, AndroidX fragments …). Without them the JVM
 * refuses to load any plugin class that merely mentions one, even when that code never runs here.
 * Every referenced method exists and returns null / 0 / false; referenced fields exist with defaults.
 */
final class AndroidStubs {
  private static final String[] PREFIXES = {"android/", "androidx/", "com/google/android/"};

  private static final class Usage {
    boolean iface;
    final Set<String> methods = new LinkedHashSet<>(); // "S|name|desc" or "I|name|desc"
    final Set<String> fields = new LinkedHashSet<>();  // "S|name|desc" or "I|name|desc"
  }

  private AndroidStubs() {}

  /** Writes the stand-ins {@code pluginJar} needs into {@code stubsJar}; returns how many classes it made. */
  static int generate(Path pluginJar, Path stubsJar, ClassLoader parent) throws IOException {
    Map<String, ClassNode> own = new HashMap<>();
    try (ZipFile z = new ZipFile(pluginJar.toFile())) {
      for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
        ZipEntry en = e.nextElement();
        if (!en.getName().endsWith(".class")) continue;
        try (InputStream in = z.getInputStream(en)) {
          ClassNode n = new ClassNode();
          new ClassReader(in).accept(n, ClassReader.SKIP_DEBUG);
          own.put(n.name, n);
        }
      }
    }
    Map<String, Usage> missing = new TreeMap<>();
    Map<String, Boolean> resolvable = new HashMap<>();
    java.util.function.Function<String, Usage> use = name -> {
      if (name == null || own.containsKey(name) || !isAndroid(name)) return null;
      boolean found = resolvable.computeIfAbsent(name, n -> parent.getResource(n + ".class") != null);
      return found ? null : missing.computeIfAbsent(name, n -> new Usage());
    };
    java.util.function.Consumer<Type> useType = t -> {
      while (t.getSort() == Type.ARRAY) t = t.getElementType();
      if (t.getSort() == Type.OBJECT) use.apply(t.getInternalName());
    };
    java.util.function.Consumer<String> useDesc = desc -> {
      if (desc.startsWith("(")) {
        for (Type a : Type.getArgumentTypes(desc)) useType.accept(a);
        useType.accept(Type.getReturnType(desc));
      } else {
        useType.accept(Type.getType(desc));
      }
    };

    for (ClassNode c : own.values()) {
      use.apply(c.superName);
      for (String i : c.interfaces) {
        Usage u = use.apply(i);
        if (u != null) u.iface = true;
      }
      for (FieldNode f : c.fields) useDesc.accept(f.desc);
      for (MethodNode m : c.methods) {
        useDesc.accept(m.desc);
        if (m.tryCatchBlocks != null) for (TryCatchBlockNode t : m.tryCatchBlocks) use.apply(t.type);
        for (AbstractInsnNode in : m.instructions) {
          if (in instanceof MethodInsnNode mi) {
            useDesc.accept(mi.desc);
            Usage u = mi.owner.startsWith("[") ? null : use.apply(mi.owner);
            if (u != null) {
              if (mi.itf || mi.getOpcode() == Opcodes.INVOKEINTERFACE) u.iface = true;
              u.methods.add((mi.getOpcode() == Opcodes.INVOKESTATIC ? "S|" : "I|") + mi.name + "|" + mi.desc);
            }
          } else if (in instanceof FieldInsnNode fi) {
            useDesc.accept(fi.desc);
            Usage u = use.apply(fi.owner);
            boolean st = fi.getOpcode() == Opcodes.GETSTATIC || fi.getOpcode() == Opcodes.PUTSTATIC;
            if (u != null) u.fields.add((st ? "S|" : "I|") + fi.name + "|" + fi.desc);
          } else if (in instanceof TypeInsnNode ti) {
            if (ti.desc.startsWith("[")) useDesc.accept(ti.desc);
            else use.apply(ti.desc);
          } else if (in instanceof MultiANewArrayInsnNode ma) {
            useDesc.accept(ma.desc);
          } else if (in instanceof LdcInsnNode ldc && ldc.cst instanceof Type t) {
            useType.accept(t);
          }
        }
      }
    }

    Path tmp = stubsJar.resolveSibling(stubsJar.getFileName() + ".part");
    try (OutputStream fo = Files.newOutputStream(tmp); ZipOutputStream zo = new ZipOutputStream(fo)) {
      for (Map.Entry<String, Usage> e : missing.entrySet()) {
        zo.putNextEntry(new ZipEntry(e.getKey() + ".class"));
        zo.write(stub(e.getKey(), e.getValue()));
        zo.closeEntry();
      }
    }
    Files.move(tmp, stubsJar, StandardCopyOption.REPLACE_EXISTING);
    return missing.size();
  }

  private static boolean isAndroid(String name) {
    for (String p : PREFIXES) if (name.startsWith(p)) return true;
    return false;
  }

  private static byte[] stub(String name, Usage u) {
    ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
    int access = Opcodes.ACC_PUBLIC | (u.iface ? Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT : 0);
    cw.visit(Opcodes.V1_8, access | (u.iface ? 0 : Opcodes.ACC_SUPER), name, null, "java/lang/Object", null);

    Set<String> ctors = new LinkedHashSet<>();
    if (!u.iface) ctors.add("()V");
    for (String f : u.fields) {
      String[] p = f.split("\\|", 3);
      int fa = Opcodes.ACC_PUBLIC | (p[0].equals("S") ? Opcodes.ACC_STATIC : 0);
      if (u.iface) fa = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
      cw.visitField(fa, p[1], p[2], null, null).visitEnd();
    }
    Set<String> seen = new LinkedHashSet<>();
    for (String m : u.methods) {
      String[] p = m.split("\\|", 3);
      if (!seen.add(p[1] + p[2])) continue;
      if (p[1].equals("<init>")) {
        if (!u.iface) ctors.add(p[2]);
        continue;
      }
      if (p[1].equals("<clinit>")) continue;
      boolean st = p[0].equals("S");
      var mv = cw.visitMethod(Opcodes.ACC_PUBLIC | (st ? Opcodes.ACC_STATIC : 0), p[1], p[2], null, null);
      mv.visitCode();
      Type ret = Type.getReturnType(p[2]);
      switch (ret.getSort()) {
        case Type.VOID -> mv.visitInsn(Opcodes.RETURN);
        case Type.BOOLEAN, Type.CHAR, Type.BYTE, Type.SHORT, Type.INT -> {
          mv.visitInsn(Opcodes.ICONST_0);
          mv.visitInsn(Opcodes.IRETURN);
        }
        case Type.LONG -> {
          mv.visitInsn(Opcodes.LCONST_0);
          mv.visitInsn(Opcodes.LRETURN);
        }
        case Type.FLOAT -> {
          mv.visitInsn(Opcodes.FCONST_0);
          mv.visitInsn(Opcodes.FRETURN);
        }
        case Type.DOUBLE -> {
          mv.visitInsn(Opcodes.DCONST_0);
          mv.visitInsn(Opcodes.DRETURN);
        }
        default -> {
          // Builder-style calls (setTitle(...).setPositiveButton(...)) keep working: return this.
          if (!st && !u.iface && ret.getSort() == Type.OBJECT && ret.getInternalName().equals(name)) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
          } else {
            mv.visitInsn(Opcodes.ACONST_NULL);
          }
          mv.visitInsn(Opcodes.ARETURN);
        }
      }
      mv.visitMaxs(0, 0);
      mv.visitEnd();
    }
    for (String desc : ctors) {
      var mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
      mv.visitCode();
      mv.visitVarInsn(Opcodes.ALOAD, 0);
      mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
      mv.visitInsn(Opcodes.RETURN);
      mv.visitMaxs(0, 0);
      mv.visitEnd();
    }
    cw.visitEnd();
    return cw.toByteArray();
  }
}
