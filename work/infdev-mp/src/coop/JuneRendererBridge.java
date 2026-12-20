package coop;

import java.net.URL;
import java.util.function.Consumer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;

/** Hosts world notifications in builds whose world listener is a concrete client renderer. */
final class JuneRendererBridge extends NativeLightLoader {
    private static final Type RENDERER = Type.getObjectType("br");
    private static final Type CALLBACK = Type.getType(Consumer.class);

    JuneRendererBridge(URL[] jars) { super(jars); }

    @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (!name.equals("br")) return super.findClass(name);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_5, Opcodes.ACC_PUBLIC, "br", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "events", CALLBACK.getDescriptor(), null, null).visitEnd();
        GeneratorAdapter init = new GeneratorAdapter(Opcodes.ACC_PUBLIC,
            new Method("<init>", "(Ljava/util/function/Consumer;)V"), null, null, writer);
        init.loadThis();
        init.invokeConstructor(Type.getType(Object.class), new Method("<init>", "()V"));
        init.loadThis();
        init.loadArg(0);
        init.putField(RENDERER, "events", CALLBACK);
        init.returnValue();
        init.endMethod();
        for (String signature : new String[] {"(III)V", "(IIIIII)V", "(Ljava/lang/String;DDDFF)V",
                    "(Ljava/lang/String;DDDDDD)V", "(Lem;)V", "()V"}) {
            notify(writer, "a", signature);
        }
        notify(writer, "b", "(Lem;)V");
        writer.visitEnd();
        byte[] bytes = writer.toByteArray();
        return defineClass(name, bytes, 0, bytes.length);
    }

    private static void notify(ClassWriter writer, String name, String signature) {
        GeneratorAdapter method = new GeneratorAdapter(Opcodes.ACC_PUBLIC, new Method(name, signature), null, null, writer);
        if (method.getArgumentTypes().length >= 3) {
            method.loadThis();
            method.getField(RENDERER, "events", CALLBACK);
            method.loadArgArray();
            method.invokeInterface(CALLBACK, new Method("accept", "(Ljava/lang/Object;)V"));
        }
        method.returnValue();
        method.endMethod();
    }
}
