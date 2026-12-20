package coop;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Bounds the number of native light jobs handled in one server tick. */
class NativeLightLoader extends URLClassLoader {
    private final String world;
    private final String drain;
    private final String scheduled;

    NativeLightLoader(URL[] jars) {
        super(jars, null);
        boolean later = BuildProfile.CURRENT.infdevApril() || BuildProfile.CURRENT.infdevEarlyJune();
        world = JuneNativeAliases.className(later ? "net.minecraft.a.a.g" : "net.minecraft.a.a.f");
        drain = JuneNativeAliases.nativeMethod(world, later ? "h" : "g", "()");
        scheduled = JuneNativeAliases.nativeMethod(world, "a", "(Z)");
    }

    @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (!name.equals(world)) return super.findClass(name);
        try (InputStream bytes = getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (bytes == null) throw new ClassNotFoundException(name);
            ClassReader reader = new ClassReader(bytes);
            ClassWriter writer = new ClassWriter(reader, 0);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                           String signature, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                    boolean lighting = name.equals(drain) && descriptor.equals("()Z");
                    boolean enqueueLight = name.equals("a")
                            && (descriptor.endsWith(";IIIIII)V") || descriptor.endsWith(";IIIIIIZ)V"));
                    boolean scheduledBlocks = name.equals(scheduled) && descriptor.equals("(Z)Z");
                    if (!lighting && !enqueueLight && !scheduledBlocks) return next;
                    return new MethodVisitor(Opcodes.ASM9, next) {
                        @Override public void visitLdcInsn(Object value) {
                            // The native loop decrements before running a job.
                            if (Integer.valueOf(100000).equals(value)) {
                                if (lighting) value = 2;
                                // Server ticks drain the queue. Draining from inside an enqueue recurses.
                                if (enqueueLight) value = Integer.MAX_VALUE;
                            }
                            super.visitLdcInsn(value);
                        }

                        @Override public void visitIntInsn(int opcode, int operand) {
                            super.visitIntInsn(opcode, scheduledBlocks && opcode == Opcodes.SIPUSH && operand == 500
                                    ? 40 : operand);
                        }
                    };
                }
            }, 0);
            byte[] code = writer.toByteArray();
            return defineClass(name, code, 0, code.length);
        } catch (IOException failure) {
            throw new ClassNotFoundException(name, failure);
        }
    }
}
